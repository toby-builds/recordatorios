package de.jeanlucmakiola.agendula.data.tasks

import de.jeanlucmakiola.agendula.domain.TaskReminder
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Instances
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Lists
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Properties
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Tasks
import de.jeanlucmakiola.agendula.data.tasks.room.SPLIT_COUNT_CEILING
import de.jeanlucmakiola.agendula.data.tasks.room.TaskFormWriter
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.export.ExportTask
import de.jeanlucmakiola.agendula.domain.normalizeTags
import de.jeanlucmakiola.agendula.domain.statusFromInt
import de.jeanlucmakiola.agendula.domain.toInt
import de.jeanlucmakiola.agendula.domain.recurrence.ExpansionWindow
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceExpander
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceSpec
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Instant

/**
 * The only class that knows about the ContentResolver, [TasksContract] and the
 * active authority. Everything else works through [TasksDataSource] / domain
 * models, so swapping the provider (Posture B) never reaches above this file.
 */
@Singleton
class AndroidTasksDataSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val providerResolver: ProviderResolver,
) : TasksDataSource {

    private val resolver: ContentResolver get() = context.contentResolver

    private fun authority(): String =
        providerResolver.resolve()?.authority ?: throw ProviderUnavailableException()

    private fun taskUri(authority: String, taskId: Long): Uri =
        ContentUris.withAppendedId(TasksContract.tasksUri(authority), taskId)

    // --- reads ----------------------------------------------------------------

    override fun taskLists(): List<TaskList> {
        val authority = authority()
        val lists = resolver.query(TasksContract.listsUri(authority), TaskProjections.LISTS, null, null, null)?.use { c ->
            val reader = CursorColumnReader(c)
            buildList<TaskList> { while (c.moveToNext()) add(TaskMapper.taskList(reader)) }
        } ?: return emptyList()
        val order = synchronized(listOrderLock) {
            val stored = storedListOrder(authority)
            val known = lists.mapTo(HashSet()) { it.id }
            // A list gone from the provider takes its position along, as its id may be
            // reused — but not on an empty answer, which is as likely a provider mid-update.
            if (lists.isNotEmpty() && stored.keys.any { it !in known }) {
                stored.filterKeys { it in known }.also { storeListOrder(authority, it) }
            } else {
                stored
            }
        }
        return ListOrder.sorted(lists, order)
    }

    /** The order Agendula keeps for [authority]'s lists. */
    internal fun storedListOrder(authority: String = authority()): Map<Long, Int> =
        ListOrder.decode(listOrder.getString(authority, null))

    private val listOrder get() = context.getSharedPreferences(LIST_ORDER, Context.MODE_PRIVATE)

    private fun storeListOrder(authority: String, order: Map<Long, Int>) {
        listOrder.edit().putString(authority, ListOrder.encode(order)).commit()
    }

    /** Kept by Agendula, as the provider's lists table has no order of its own. */
    override fun reorderLists(listIds: List<Long>) {
        val authority = authority()
        synchronized(listOrderLock) {
            storeListOrder(authority, ListOrder.reordered(taskLists().map { it.id }, listIds))
        }
        // Wakes the observers on the lists without asking any sync adapter to upload: nothing changed in the provider.
        runCatching { resolver.notifyChange(TasksContract.listsUri(authority), null, 0) }
    }

    private val listOrderLock = Any()

    override fun tasks(query: TaskQuery): List<Task> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        query.listId?.let {
            clauses += "${Tasks.LIST_ID} = ?"
            args += it.toString()
        }
        if (!query.includeCompleted) clauses += "${Tasks.IS_CLOSED} = 0"
        val selection = clauses.takeIf { it.isNotEmpty() }?.joinToString(" AND ")
        return queryInstances(selection, args.takeIf { it.isNotEmpty() }?.toTypedArray())
    }

    override fun task(taskId: Long): Task? {
        roundLegacyAnchors()
        val rows = instanceRows(resolver.query(TasksContract.instancesUri(authority()), null, "${Instances.TASK_ID} = ?", arrayOf(taskId.toString()), null))
        return (rows.firstOrNull { it.task.distanceFromCurrent == 0 } ?: rows.firstOrNull())?.let { enrich(listOf(it)).single() }
    }

    override fun task(taskId: Long, occurrenceStart: Instant?): Task? {
        if (occurrenceStart == null) return task(taskId)
        roundLegacyAnchors()
        val rows = instanceRows(queryOccurrences(taskId))
        val chosen = rows.firstOrNull { it.anchor == occurrenceStart }
            ?: rows.firstOrNull { it.anchor?.let { a -> sameSecond(a, occurrenceStart) } == true }
        if (chosen != null) return enrich(listOf(chosen)).single()
        tickedCopy(taskId, occurrenceStart)?.let { copy -> return task(copy)?.copy(occurrenceStart = occurrenceStart) }
        // A plain task has one occurrence, whatever it was addressed by. A series
        // answers null rather than another occurrence a write would then land on.
        return if (seriesRules(listOf(taskId)).isEmpty()) task(taskId) else null
    }

    override fun subtasks(parentTaskId: Long): List<Task> =
        queryInstances("${Tasks.PARENT_ID} = ?", arrayOf(parentTaskId.toString()))

    /**
     * Read from the `tasks` table, so a recurring subtask with no occurrence in
     * the window still counts. All columns and a lenient `_deleted`, as in
     * [exportTasks], since the table's shape varies across providers.
     */
    override fun subtaskIds(parentTaskId: Long): List<Long> =
        childRows(authority(), parentTaskId, projection = null) { it.getLong(Tasks.ID) }

    /**
     * All columns and no sort: the instances view differs across provider
     * versions (tasks.org's has no `is_recurring`), the by-name mapper nulls what
     * is missing, and the repository re-sorts.
     */
    private fun queryInstances(selection: String?, args: Array<String>?): List<Task> {
        roundLegacyAnchors()
        return instanceTasks(resolver.query(TasksContract.instancesUri(authority()), null, selection, args, null))
    }

    /** Maps [cursor]'s instance rows, with the rule each series keeps on its `tasks` row, and their tags. */
    private fun instanceTasks(cursor: Cursor?): List<Task> = enrich(instanceRows(cursor))

    /** [cursor]'s instance rows, before their rules and tags are looked up. */
    private fun instanceRows(cursor: Cursor?): List<InstanceRow> {
        var flagged = false
        val rows = cursor?.use { c ->
            flagged = c.getColumnIndex(Instances.IS_RECURRING) >= 0
            val reader = CursorColumnReader(c)
            buildList { while (c.moveToNext()) add(TaskMapper.instance(reader)) }
        }.orEmpty()
        // Where the provider flags recurrence, only flagged rows need their rule looked up.
        return if (flagged) rows.map { if (it.task.isRecurring) it else it.copy(ruleOwner = NO_RULE) } else rows
    }

    /** [rows] completed with the rule each series keeps on its `tasks` row, and their tags. */
    private fun enrich(rows: List<InstanceRow>): List<Task> {
        if (rows.isEmpty()) return emptyList()
        val rules = seriesRules(rows.map { it.ruleOwner }.filter { it != NO_RULE })
        val tasks = rows.map { TaskMapper.withRule(it, rules[it.ruleOwner]) }
        val tags = categories(tasks.map { it.taskId })
        return tasks.map { task -> tags[task.taskId]?.let { task.copy(tags = it) } ?: task }
    }

    /** The recurrence of each of [taskIds] that is a series, keyed by task id. */
    private fun seriesRules(taskIds: Collection<Long>): Map<Long, SeriesRule> = queryByIds(
        TasksContract.tasksUri(authority()),
        arrayOf(Tasks.ID, Tasks.RRULE, Tasks.RDATE),
        Tasks.ID,
        taskIds,
        filter = "${Tasks.RRULE} IS NOT NULL OR ${Tasks.RDATE} IS NOT NULL",
    ) { r -> r.getLong(Tasks.ID)?.let { id -> TaskMapper.seriesRule(r)?.let { id to it } } }.toMap()

    /**
     * Rows of [uri] whose [idColumn] is one of [ids], in chunks that stay under
     * SQLite's bound-argument limit, each mapped by [read] (null rows dropped).
     * A null [projection] reads all columns, for tables whose shape varies.
     */
    private fun <T : Any> queryByIds(
        uri: Uri,
        projection: Array<String>?,
        idColumn: String,
        ids: Collection<Long>,
        filter: String? = null,
        filterArgs: List<String> = emptyList(),
        sortOrder: String? = null,
        read: (ColumnReader) -> T?,
    ): List<T> = inSelections(idColumn, ids, filter, filterArgs).flatMap { (selection, args) ->
        resolver.query(uri, projection, selection, args, sortOrder)?.use { c ->
            val reader = CursorColumnReader(c)
            buildList { while (c.moveToNext()) read(reader)?.let(::add) }
        } ?: emptyList()
    }

    override fun exportTasks(listId: Long): List<ExportTask> {
        // projection = null for the same reason queryInstances uses it: the tasks
        // table's shape varies across provider versions, and the by-name mapper
        // reads what's there.
        val uri = TasksContract.tasksUri(authority())
        val tasks = resolver.query(
            uri,
            null,
            // _deleted marks a row awaiting a sync round-trip. It's gone as far as
            // the user is concerned, so exporting it would resurrect deleted tasks
            // in the backup.
            "${Tasks.LIST_ID} = ? AND (${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0)",
            arrayOf(listId.toString()),
            null,
        )?.use { c ->
            val reader = CursorColumnReader(c)
            buildList { while (c.moveToNext()) add(TaskMapper.exportTask(reader)) }
        } ?: emptyList()
        if (tasks.isEmpty()) return tasks
        val tags = categories(tasks.map { it.taskId })
        return tasks.map { task -> tags[task.taskId]?.let { task.copy(tags = it) } ?: task }
    }

    // --- writes ---------------------------------------------------------------

    override fun insertTask(form: TaskForm, reminders: List<TaskReminder>?): Long {
        val values = TaskWriteMapper.seriesValues(form, ZoneId.systemDefault().id)
        // One batch, so a refused tag or alarm leaves no task behind for a retry
        // to duplicate.
        val authority = authority()
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(TasksContract.tasksUri(authority))
                .withValues(values.toContentValues())
                .build(),
        )
        normalizeTags(form.tags).forEach { tag ->
            ops += ContentProviderOperation.newInsert(TasksContract.propertiesUri(authority))
                .withValues(TaskWriteMapper.categoryValues(0, tag).toContentValues().apply { remove(Properties.TASK_ID) })
                .withValueBackReference(Properties.TASK_ID, 0)
                .build()
        }
        reminders.orEmpty().forEach { reminder ->
            ops += ContentProviderOperation.newInsert(TasksContract.propertiesUri(authority))
                .withValues(
                    TaskWriteMapper.alarmValues(0, reminder.minutesBefore, reminder.fromStart)
                        .toContentValues().apply { remove(Properties.TASK_ID) },
                )
                .withValueBackReference(Properties.TASK_ID, 0)
                .build()
        }
        val results = runCatching { resolver.applyBatch(authority, ops) }
            .getOrElse { throw TaskWriteFailedException("insert task", it) }
        return results.firstOrNull()?.uri?.lastPathSegment?.toLongOrNull()
            ?: throw TaskWriteFailedException("insert task: no id")
    }

    override fun updateTask(taskId: Long, form: TaskForm, reminders: List<TaskReminder>?) {
        val values = TaskWriteMapper.seriesValues(form, ZoneId.systemDefault().id)
        val rows = resolver.update(taskUri(authority(), taskId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("update task $taskId")
        setCategories(taskId, form.tags)
        writeReminders(taskId, reminders)
    }

    private fun writeReminders(taskId: Long, reminders: List<TaskReminder>?) {
        if (reminders == null) return
        setReminders(taskId, reminders)
    }

    override fun updateSeries(seriesId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?) {
        val occurrence = occurrence(seriesId, occurrenceStart) { TaskMapper.instance(it).task } ?: task(seriesId)
        val anchors = resolver.query(
            taskUri(authority(), seriesId), arrayOf(Tasks.DTSTART, Tasks.DUE), null, null, null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            val r = CursorColumnReader(c)
            r.getLong(Tasks.DTSTART) to r.getLong(Tasks.DUE)
        }
        val base = TaskWriteMapper.seriesValues(form, ZoneId.systemDefault().id)
        // Without an anchor to shift, the form's own value stands — already pinned for an all-day series.
        fun shifted(column: String, anchor: Long?, was: Instant?, now: Instant?): Any? =
            if (now == null || anchor == null || was == null) base[column]
            else providerMillis(anchor + (now - was).inWholeMilliseconds)
        val values = base +
            (Tasks.DTSTART to shifted(Tasks.DTSTART, anchors?.first, occurrence?.start, form.start)) +
            (Tasks.DUE to shifted(Tasks.DUE, anchors?.second, occurrence?.due, form.due))
        val rows = resolver.update(taskUri(authority(), seriesId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("update series $seriesId")
        setCategories(seriesId, form.tags)
        writeReminders(seriesId, reminders)
    }

    /**
     * The provider has no series split of its own, so it is done by hand: the
     * master's rule is ended with an `UNTIL` and the rest continues as a new
     * task. Per-occurrence edits past the split point are dropped rather than
     * carried over — the provider offers no way to re-parent an exception.
     */
    override fun splitSeries(seriesId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?): Long {
        val spec = seriesSpec(seriesId) ?: throw TaskWriteFailedException("split series $seriesId")
        if (spec.rrule == null || occurrenceStart <= spec.anchor) {
            updateSeries(seriesId, occurrenceStart, form, reminders)
            return seriesId
        }
        // COUNT counts before EXDATE is applied (RFC 5545 §3.8.5.3).
        val spent = RecurrenceExpander.expand(
            spec.copy(exdate = null),
            ExpansionWindow(from = spec.anchor, until = occurrenceStart, maxOccurrences = SPLIT_COUNT_CEILING),
        ).size
        endSeriesBefore(seriesId, spec, occurrenceStart)
        val rule = form.rrule?.let { if (it == spec.rrule) TaskFormWriter.remainingCount(it, spent) else it }
        return insertTask(form.copy(rrule = rule, percentComplete = null), reminders)
    }

    override fun deleteFollowing(seriesId: Long, occurrenceStart: Instant) {
        val spec = seriesSpec(seriesId) ?: return
        if (spec.rrule == null || occurrenceStart <= spec.anchor) return deleteWithSubtasks(seriesId)
        endSeriesBefore(seriesId, spec, occurrenceStart)
    }

    /** The series' rule set as stored on its master row, or null for a missing row. */
    private fun seriesSpec(seriesId: Long): RecurrenceSpec? = resolver.query(
        taskUri(authority(), seriesId),
        arrayOf(Tasks.RRULE, Tasks.RDATE, Tasks.EXDATE, Tasks.DTSTART, Tasks.DUE, Tasks.IS_ALLDAY, Tasks.TZ),
        null, null, null,
    )?.use { c ->
        if (c.moveToFirst()) TaskMapper.seriesSpec(CursorColumnReader(c)) else null
    }

    /** End the master's rule before [occurrenceStart], and drop the exceptions past it. */
    private fun endSeriesBefore(seriesId: Long, spec: RecurrenceSpec, occurrenceStart: Instant) {
        val rule = TaskFormWriter.ruleEndedBefore(
            spec.rrule ?: return,
            occurrenceStart,
            spec.isAllDay,
            spec.timeZone,
            ZoneId.systemDefault().id,
        )
        val values = mapOf<String, Any?>(Tasks.RRULE to rule)
        val rows = resolver.update(taskUri(authority(), seriesId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("end series $seriesId")
        exceptionsFrom(seriesId, occurrenceStart).forEach(::deleteTask)
    }

    /** Override rows of [seriesId] standing for [from] or a later occurrence. */
    private fun exceptionsFrom(seriesId: Long, from: Instant): List<Long> = resolver.query(
        TasksContract.tasksUri(authority()),
        arrayOf(Tasks.ID, Tasks.ORIGINAL_INSTANCE_TIME),
        "${Tasks.ORIGINAL_INSTANCE_ID} = ?",
        arrayOf(seriesId.toString()),
        null,
    )?.use { c ->
        val r = CursorColumnReader(c)
        buildList {
            while (c.moveToNext()) {
                val original = r.getLong(Tasks.ORIGINAL_INSTANCE_TIME) ?: continue
                if (providerMillis(original) >= providerMillis(from.toEpochMilliseconds())) r.getLong(Tasks.ID)?.let(::add)
            }
        }
    } ?: emptyList()

    /** Through the instances URI, which the provider turns into an exception on the series. */
    override fun deleteOccurrence(seriesId: Long, occurrenceStart: Instant) {
        val instanceId = instanceIdFor(seriesId, occurrenceStart) ?: return
        resolver.delete(TasksContract.instanceUri(authority(), instanceId), null, null)
    }

    override fun updateInstance(taskId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?) {
        val hit = instanceFor(taskId, occurrenceStart)
            ?: throw TaskWriteFailedException("update instance $taskId@$occurrenceStart: no such occurrence")
        hit.overrideId?.let { return updateOverride(it, form, reminders) }
        if (reminders == null) return writeInstance(taskId, hit.instanceId, form)
        // ⚠️ Written to the series, and then put back. Forking an occurrence
        // copies the task's *current* properties onto the new override row, so
        // setting the alarm beforehand is the only way to carry it across — and
        // leaving it there would silently give every other occurrence in the
        // series the reminder the user set on one of them.
        val seriesReminders = alarmRows(taskId).map { it.second }
        writeReminders(taskId, reminders)
        try {
            writeInstance(taskId, hit.instanceId, form)
        } finally {
            setReminders(taskId, seriesReminders)
        }
    }

    /**
     * An occurrence that already has its own row is written there directly. The
     * fork-and-restore dance in [updateInstance] would put its old tags and
     * reminders back over the new ones.
     */
    private fun updateOverride(overrideId: Long, form: TaskForm, reminders: List<TaskReminder>?) {
        val values = TaskWriteMapper.instanceValues(form, ZoneId.systemDefault().id)
        val rows = resolver.update(taskUri(authority(), overrideId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("update override $overrideId")
        setCategories(overrideId, form.tags)
        writeReminders(overrideId, reminders)
    }

    private fun writeInstance(taskId: Long, instanceId: Long, form: TaskForm) {
        val values = TaskWriteMapper.instanceValues(form, ZoneId.systemDefault().id)
        val uri = TasksContract.instanceUri(authority(), instanceId)
        // The fork copies the series' properties onto the override, so the tags
        // go onto the series first and are put back once the override exists.
        // Unchanged tags are inherited as they are, and the series is left alone.
        val seriesTags = categories(listOf(taskId))[taskId].orEmpty()
        val retag = normalizeTags(form.tags) != seriesTags
        if (retag) setCategories(taskId, form.tags)
        var failure: Throwable? = null
        try {
            val rows = resolver.update(uri, values.toContentValues(), null, null)
            if (rows == 0) throw TaskWriteFailedException("update instance $instanceId")
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            if (retag) {
                try {
                    setCategories(taskId, seriesTags)
                } catch (e: Throwable) {
                    failure?.addSuppressed(e) ?: throw e
                }
            }
        }
    }

    /** An occurrence's instance row, and the override row behind it if it has one. */
    private class InstanceHit(val instanceId: Long, val overrideId: Long?)

    /**
     * The provider's instance row for one occurrence.
     *
     * The seam addresses occurrences by `(taskId, occurrenceStart)`; writing
     * through the instances URI still needs the row id, so it is looked up here
     * rather than carried around above the data layer.
     */
    private fun instanceFor(taskId: Long, occurrenceStart: Instant): InstanceHit? {
        roundLegacyAnchors()
        return occurrence(taskId, occurrenceStart) { r ->
            r.getLong(Tasks.ID)?.let { id ->
                InstanceHit(id, r.getLong(Instances.TASK_ID)?.takeIf { r.getLong(Tasks.ORIGINAL_INSTANCE_ID) != null })
            }
        }
    }

    private fun instanceIdFor(taskId: Long, occurrenceStart: Instant): Long? = instanceFor(taskId, occurrenceStart)?.instanceId

    /**
     * [read] applied to the instance row of [taskId]'s occurrence at
     * [occurrenceStart] — its own, or an override's that replaced it — matched in
     * whole seconds, as the provider expands them. The anchor is matched in
     * Kotlin because `instance_original_time` is missing on older schemas.
     */
    private fun <T> occurrence(taskId: Long, occurrenceStart: Instant, read: (ColumnReader) -> T): T? =
        queryOccurrences(taskId)?.use { c ->
            val reader = CursorColumnReader(c)
            // An exact match first: a row of the same second is a fallback, not a peer.
            var near: Int? = null
            while (c.moveToNext()) {
                val anchor = TaskMapper.occurrenceAnchor(reader) ?: continue
                if (anchor == occurrenceStart) return@use read(reader)
                if (near == null && sameSecond(anchor, occurrenceStart)) near = c.position
            }
            near?.let { c.moveToPosition(it); read(reader) }
        }

    /**
     * Instance rows of [taskId] and of the overrides standing in for its
     * occurrences. A provider whose view lacks `original_instance_id` gets the
     * task's own rows only, rather than a failed query.
     */
    private fun queryOccurrences(taskId: Long): Cursor? {
        val authority = authority()
        val uri = TasksContract.instancesUri(authority)
        val id = taskId.toString()
        if (ownRowsOnlyFor != authority) {
            try {
                return resolver.query(uri, null, OCCURRENCE_OF, arrayOf(id, id), null)
            } catch (e: SQLiteException) {
                rememberIfMissingColumn(authority, e)
            } catch (e: IllegalArgumentException) {
                rememberIfMissingColumn(authority, e)
            }
        }
        return resolver.query(uri, null, "${Instances.TASK_ID} = ?", arrayOf(id), null)
    }

    /** Only a view without the column is remembered; any other failure falls back for this query alone. */
    private fun rememberIfMissingColumn(authority: String, e: Exception) {
        val message = e.message.orEmpty()
        if (Tasks.ORIGINAL_INSTANCE_ID in message || "no such column" in message || "Invalid column" in message) {
            ownRowsOnlyFor = authority
        } else {
            Log.w(TAG, "Occurrence query failed, reading the task's own rows", e)
        }
    }

    /** The provider whose instances view turned out to lack `original_instance_id`. */
    @Volatile
    private var ownRowsOnlyFor: String? = null

    @Volatile
    private var anchorsRoundedFor: String? = null

    private val roundingLock = Any()

    /**
     * Rounds the DTSTART/DUE a build before [providerMillis] stored with
     * milliseconds, which the provider cannot move past a completed occurrence.
     * Once per provider, before the first read: concurrent readers wait for it.
     * Written as the rows' sync adapter, since the server only ever had whole
     * seconds, so nothing is dirtied or re-uploaded. Overrides need nothing: the
     * provider forks them at its own whole-second instance times.
     *
     * Never fails a read. A row the provider refuses is left as it was and tried
     * again on the next start; only a pass that rounded everything is remembered.
     */
    private fun roundLegacyAnchors() {
        val authority = authority()
        if (anchorsRoundedFor == authority) return
        synchronized(roundingLock) {
            if (anchorsRoundedFor == authority) return
            val prefs = context.getSharedPreferences(MIGRATIONS, Context.MODE_PRIVATE)
            val key = "anchors_rounded:$authority"
            val done = prefs.getBoolean(key, false) || runCatching { roundAll(authority) }
                .onFailure { Log.w(TAG, "Rounding legacy anchors failed", it) }
                .getOrDefault(false)
            if (done) prefs.edit().putBoolean(key, true).apply()
            anchorsRoundedFor = authority
        }
    }

    /** True when every stale row was rounded. */
    private fun roundAll(authority: String): Boolean {
        val columns = listOf(Tasks.DTSTART, Tasks.DUE)
        val ops = resolver.query(
            TasksContract.tasksUri(authority),
            arrayOf(Tasks.ID, Tasks.ACCOUNT_NAME, Tasks.ACCOUNT_TYPE) + columns,
            // Only series: the provider moves nothing else, so nothing else needs rounding.
            "(${columns.joinToString(" OR ") { "$it % 1000 != 0" }}) AND (${Tasks.RRULE} IS NOT NULL OR ${Tasks.RDATE} IS NOT NULL)",
            null,
            null,
        )?.use { c ->
            val r = CursorColumnReader(c)
            buildList<ContentProviderOperation> {
                while (c.moveToNext()) {
                    val id = r.getLong(Tasks.ID) ?: continue
                    val values = buildMap<String, Any?> {
                        for (column in columns) {
                            val millis = r.getLong(column) ?: continue
                            if (providerMillis(millis) != millis) put(column, providerMillis(millis))
                        }
                    }
                    val name = r.getString(Tasks.ACCOUNT_NAME)
                    val type = r.getString(Tasks.ACCOUNT_TYPE)
                    val uri = if (name.isNullOrEmpty() || type.isNullOrEmpty()) taskUri(authority, id)
                    else TasksContract.asSyncAdapter(taskUri(authority, id), name, type)
                    add(ContentProviderOperation.newUpdate(uri).withValues(values.toContentValues()).build())
                }
            }
        } ?: return false
        if (ops.isEmpty()) return true
        val batch = runCatching { resolver.applyBatch(authority, ArrayList(ops)) }.getOrNull()
        if (batch != null) return batch.all { (it.count ?: 0) > 0 }
        // One refused row fails the whole batch; row by row, the rest still go.
        return ops.map { op -> runCatching { resolver.applyBatch(authority, arrayListOf(op)).single().count ?: 0 }.getOrDefault(0) > 0 }
            .all { it }
    }

    override fun setReminders(taskId: Long, reminders: List<TaskReminder>) {
        val uri = TasksContract.propertiesUri(authority())
        resolver.delete(
            uri,
            "${Properties.TASK_ID} = ? AND ${Properties.MIMETYPE} = ?",
            arrayOf(taskId.toString(), TasksContract.Alarm.MIMETYPE),
        )
        reminders.forEach {
            resolver.insert(uri, TaskWriteMapper.alarmValues(taskId, it.minutesBefore, it.fromStart).toContentValues())
                ?: throw TaskWriteFailedException("set alarms for task $taskId")
        }
    }

    override fun reminders(): Map<Long, List<TaskReminder>> =
        readAlarms(null).groupBy({ it.first }) { it.third }

    override fun reminders(taskId: Long): List<TaskReminder>? =
        readAlarms(taskId).map { it.third }.ifEmpty { null }

    /** `(property_id, reminder)` for [taskId]'s alarm rows, in stored order. */
    private fun alarmRows(taskId: Long): List<Pair<Long, TaskReminder>> =
        readAlarms(taskId).map { it.second to it.third }

    /** `(task_id, property_id, reminder)` rows, for one task or (with `null`) all. */
    private fun readAlarms(taskId: Long?): List<Triple<Long, Long, TaskReminder>> {
        val uri = TasksContract.propertiesUri(authority())
        val projection = arrayOf(
            Properties.PROPERTY_ID,
            Properties.TASK_ID,
            TasksContract.Alarm.MINUTES_BEFORE,
            TasksContract.Alarm.REFERENCE,
        )
        val selection = buildString {
            append("${Properties.MIMETYPE} = ?")
            if (taskId != null) append(" AND ${Properties.TASK_ID} = ?")
        }
        val args = listOfNotNull(TasksContract.Alarm.MIMETYPE, taskId?.toString()).toTypedArray()
        return resolver.query(uri, projection, selection, args, Properties.PROPERTY_ID)?.use { c ->
            val reader = CursorColumnReader(c)
            buildList {
                while (c.moveToNext()) {
                    val propertyId = reader.getLong(Properties.PROPERTY_ID)
                    val id = reader.getLong(Properties.TASK_ID)
                    val minutes = reader.getInt(TasksContract.Alarm.MINUTES_BEFORE)
                    val reference = reader.getInt(TasksContract.Alarm.REFERENCE)
                    if (propertyId != null && id != null && minutes != null) {
                        add(
                            Triple(
                                id,
                                propertyId,
                                TaskReminder(
                                    minutesBefore = minutes,
                                    fromStart = reference == TasksContract.Alarm.REFERENCE_START,
                                ),
                            ),
                        )
                    }
                }
            }
        } ?: emptyList()
    }

    /** Tags by task id for [taskIds], in stored order. */
    private fun categories(taskIds: Collection<Long>): Map<Long, List<String>> = queryByIds(
        TasksContract.propertiesUri(authority()),
        arrayOf(Properties.TASK_ID, TasksContract.Category.NAME),
        Properties.TASK_ID,
        taskIds,
        filter = "${Properties.MIMETYPE} = ?",
        filterArgs = listOf(TasksContract.Category.MIMETYPE),
        sortOrder = Properties.PROPERTY_ID,
    ) { r ->
        val id = r.getLong(Properties.TASK_ID)
        val name = r.getString(TasksContract.Category.NAME)
        if (id == null || name == null) null else id to name
    }.groupBy({ it.first }, { it.second }).mapValues { normalizeTags(it.value) }

    /**
     * Replaces [taskId]'s category rows in one batch, so a refused insert cannot
     * leave half the tags, and leaves them alone when nothing changed so the task
     * isn't dirtied.
     */
    private fun setCategories(taskId: Long, tags: List<String>) {
        val wanted = normalizeTags(tags)
        if (categories(listOf(taskId))[taskId].orEmpty() == wanted) return
        val authority = authority()
        val uri = TasksContract.propertiesUri(authority)
        val ops = arrayListOf(
            ContentProviderOperation.newDelete(uri)
                .withSelection(
                    "${Properties.TASK_ID} = ? AND ${Properties.MIMETYPE} = ?",
                    arrayOf(taskId.toString(), TasksContract.Category.MIMETYPE),
                )
                .build(),
        )
        wanted.forEach {
            ops += ContentProviderOperation.newInsert(uri)
                .withValues(TaskWriteMapper.categoryValues(taskId, it).toContentValues())
                .build()
        }
        runCatching { resolver.applyBatch(authority, ops) }
            .getOrElse { throw TaskWriteFailedException("set categories for task $taskId", it) }
    }

    override fun setCancelled(taskId: Long, cancelled: Boolean) {
        if (!cancelled && movedBack(taskId, null)) return
        val rows = resolver.update(taskUri(authority(), taskId), cancelValues(cancelled).toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("cancel task $taskId")
    }

    /** Through the instances URI, like [setCompletedInstance]. */
    override fun setCancelledInstance(taskId: Long, occurrenceStart: Instant, cancelled: Boolean) {
        if (!cancelled && movedBack(taskId, occurrenceStart)) return
        val instanceId = instanceIdFor(taskId, occurrenceStart)
            ?: return tickedCopy(taskId, occurrenceStart)?.let { setCancelled(it, cancelled) }
                ?: plainUnlessSeries(taskId, occurrenceStart) { setCancelled(taskId, cancelled) }
        val uri = TasksContract.instanceUri(authority(), instanceId)
        val rows = rememberingCopy(taskId, occurrenceStart, closing = cancelled) {
            resolver.update(uri, cancelValues(cancelled).toContentValues(), null, null)
        }
        if (rows == 0) throw TaskWriteFailedException("cancel instance $instanceId")
    }

    private fun cancelValues(cancelled: Boolean) = mapOf(
        Tasks.STATUS to if (cancelled) TasksContract.STATUS_CANCELLED else TasksContract.STATUS_NEEDS_ACTION,
        Tasks.COMPLETED to null,
    )

    override fun setCompleted(taskId: Long, completed: Boolean) {
        if (!completed && movedBack(taskId, null)) return
        val values = TaskWriteMapper.completionValues(completed, System.currentTimeMillis())
        val rows = resolver.update(taskUri(authority(), taskId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("complete task $taskId")
    }

    /**
     * Through the instances URI, which is what makes the provider fork an override
     * rather than close the series. No instance row for the anchor on a task that
     * is not a series means the plain write is the right one.
     */
    override fun setCompletedInstance(taskId: Long, occurrenceStart: Instant, completed: Boolean) {
        if (!completed && movedBack(taskId, occurrenceStart)) return
        val instanceId = instanceIdFor(taskId, occurrenceStart)
            ?: return tickedCopy(taskId, occurrenceStart)?.let { setCompleted(it, completed) }
                ?: plainUnlessSeries(taskId, occurrenceStart) { setCompleted(taskId, completed) }
        val values = TaskWriteMapper.completionValues(completed, System.currentTimeMillis())
        val uri = TasksContract.instanceUri(authority(), instanceId)
        val rows = rememberingCopy(taskId, occurrenceStart, closing = completed) {
            resolver.update(uri, values.toContentValues(), null, null)
        }
        if (rows == 0) throw TaskWriteFailedException("complete instance $instanceId")
    }

    /**
     * Runs [write], and when it closed an occurrence the provider then detached
     * into a task of its own, remembers that copy, so the occurrence can still be
     * read and reopened, and how the series moved, so reopening can move it back.
     * When the series moved on, its sub-tasks start over for the next occurrence
     * (#160). With a copy, [resets] remembers how they were, so unticking gives
     * that back; without one there is no tick to undo, and the reset stays.
     */
    private fun rememberingCopy(taskId: Long, occurrenceStart: Instant, closing: Boolean, write: () -> Int): Int {
        if (!closing) return write()
        val authority = authority()
        val lastId = runCatching { lastTaskId(authority) }.getOrNull() ?: return write()
        val series = runCatching { readSeries(authority, taskId) }.getOrNull()
        val before = series?.state
        return write().also { rows ->
            if (rows > 0) {
                val after = before?.let {
                    runCatching { readSeries(authority, taskId)?.state }
                        .onFailure { Log.w(TAG, "Reading the series after the tick failed", it) }
                        .getOrNull()?.takeIf { it != before }
                }
                val copy = runCatching { detachedSince(authority, lastId) }
                    .onFailure { Log.w(TAG, "Looking up the detached copy failed", it) }
                    .getOrNull()
                if (series != null && before != null && after != null && SubtaskReset.movedOn(before, after)) {
                    runCatching { resetSubtasks(authority, taskId, series, before, after, record = copy != null) }
                        .onFailure { Log.w(TAG, "Resetting the sub-tasks failed", it) }
                }
                if (copy != null) {
                    runCatching {
                        val parentUid = series?.parentId?.let { uidOf(authority, it) }
                        parentUid?.let { markCopy(authority, copy, it) }
                        val tick = Tick(
                            copy, taskId.takeIf { after != null }, before.takeIf { after != null }, after, System.currentTimeMillis(),
                            parentUid = parentUid,
                        )
                        ticks.put(ticks.key(authority, taskId, occurrenceStart), tick)
                    }.onFailure { Log.w(TAG, "Recording the tick failed", it) }
                }
            }
        }
    }

    /**
     * Marks [copyId], left by ticking a recurring sub-task, with the UID of the
     * parent it sits under, where DAVx5 keeps and uploads unknown properties, so
     * other installs know it too.
     */
    private fun markCopy(authority: String, copyId: Long, parentUid: String) {
        val values = mapOf(
            Properties.TASK_ID to copyId,
            Properties.MIMETYPE to SubtaskReset.UNKNOWN_PROPERTY_MIMETYPE,
            Properties.DATA0 to SubtaskReset.copyMarkerJson(parentUid),
        )
        runCatching { resolver.insert(TasksContract.propertiesUri(authority), values.toContentValues()) }
            .onFailure { Log.w(TAG, "Marking the ticked copy failed", it) }
    }

    private fun uidOf(authority: String, taskId: Long): String? =
        resolver.query(taskUri(authority, taskId), null, null, null, null)
            ?.use { c -> if (c.moveToFirst()) CursorColumnReader(c).getString(Tasks.UID) else null }

    /** The parent UID each of [taskIds] carries a copy marker for. */
    private fun markerParents(authority: String, taskIds: Collection<Long>): Map<Long, String> = runCatching {
        queryByIds(
            TasksContract.propertiesUri(authority),
            arrayOf(Properties.TASK_ID, Properties.DATA0),
            Properties.TASK_ID,
            taskIds,
            filter = "${Properties.MIMETYPE} = ?",
            filterArgs = listOf(SubtaskReset.UNKNOWN_PROPERTY_MIMETYPE),
        ) { r ->
            val id = r.getLong(Properties.TASK_ID) ?: return@queryByIds null
            SubtaskReset.markerParentFromJson(r.getString(Properties.DATA0))?.let { id to it }
        }.toMap()
    }.onFailure { Log.w(TAG, "Reading the copy markers failed", it) }.getOrDefault(emptyMap())

    /** One `tasks` row as a reset reads it. */
    private class SubtaskRow(
        val id: Long,
        val parentId: Long?,
        val isOverride: Boolean,
        val rrule: String?,
        val rdate: String?,
        val state: SubtaskState,
        val dates: SubtaskDates,
        val isAllDay: Boolean,
        val lastModified: Long?,
        val uid: String?,
    )

    private fun subtaskRow(r: ColumnReader): SubtaskRow? = r.getLong(Tasks.ID)?.let { id ->
        SubtaskRow(
            id = id,
            parentId = r.getLong(Tasks.PARENT_ID),
            isOverride = r.getLong(Tasks.ORIGINAL_INSTANCE_ID) != null,
            rrule = r.getString(Tasks.RRULE),
            rdate = r.getString(Tasks.RDATE),
            state = subtaskState(r),
            dates = SubtaskDates(r.getLong(Tasks.DTSTART), r.getLong(Tasks.DUE)),
            isAllDay = r.getBoolean(Tasks.IS_ALLDAY),
            lastModified = r.getLong(Tasks.LAST_MODIFIED),
            uid = r.getString(Tasks.UID),
        )
    }

    /**
     * Resets what [SubtaskReset] picks under [seriesId], dated ones moved as the
     * series moved from [before] to [after], and with [record] keeps it in
     * [resets] first, under the anchor the series moved to. The series' list is
     * read once and walked in memory, with the sub-tasks filed in other lists
     * found by parent, one chunked query per level of the routine's tree.
     */
    private fun resetSubtasks(
        authority: String,
        seriesId: Long,
        series: SeriesRead,
        before: Map<String, Any?>,
        after: Map<String, Any?>,
        record: Boolean,
    ) {
        val listId = series.listId ?: return
        val projection = SUBTASK_COLUMNS.filter { it in series.columns }.toTypedArray()
        if (Tasks.ID !in projection || Tasks.PARENT_ID !in projection) return
        val probe = arrayOf(Tasks.ID, Tasks.ORIGINAL_INSTANCE_ID).filter { it in series.columns }.toTypedArray()
        if (childRows(authority, seriesId, probe) { it.getLong(Tasks.ID) }.isEmpty()) return
        val listRows = resolver.query(
            TasksContract.tasksUri(authority),
            projection,
            "${Tasks.LIST_ID} = ? AND (${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0)",
            arrayOf(listId.toString()),
            null,
        )?.use { c ->
            val r = CursorColumnReader(c)
            buildList { while (c.moveToNext()) subtaskRow(r)?.let(::add) }
        }.orEmpty()
        val rows = SubtaskReset.mergeSubtree(seriesId, listRows.filter { !it.isOverride }, { it.id }, { it.parentId }) { parents ->
            queryByIds(
                TasksContract.tasksUri(authority), projection, Tasks.PARENT_ID, parents,
                filter = "${Tasks.LIST_ID} != ? AND (${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0)",
                filterArgs = listOf(listId.toString()),
            ) { r -> subtaskRow(r)?.takeUnless { it.isOverride } }
        }
        val byId = rows.associateBy { it.id }
        val children = rows.filter { !it.isOverride && it.parentId != null }.groupBy { it.parentId }
        val known = knownCopies(authority, byId.keys)
        val markers = markerParents(authority, children.values.flatten().map { it.id })
        val uidOf = { id: Long -> if (id == seriesId) series.uid else byId[id]?.uid }
        val from = SubtaskReset.anchor(before)
        val to = SubtaskReset.anchor(after)
        val reset = SubtaskReset.toReset(
            seriesId,
            SubtaskReset.shiftOf(before, after),
            since = if (from != null && to != null) SubtaskReset.cycleStart(from, to) else null,
        ) { id ->
            children[id].orEmpty().filter { it.id != id }.map {
                SubtaskNode(
                    it.id,
                    SubtaskReset.recursOrCopy(it.rrule, it.rdate, known[it.id], markers[it.id], uidOf(id)),
                    it.state, it.dates, it.isAllDay, it.lastModified,
                )
            }
        }
        if (reset.isEmpty()) return
        if (record && to != null) resets.put(authority, seriesId, to, SubtaskReset.encode(reset), System.currentTimeMillis())
        val ops = reset.map { subtaskOp(authority, it.id, SubtaskState.FRESH, it.dates.takeIf { d -> d != it.priorDates }) }
        resolver.applyBatch(authority, ArrayList(ops))
    }

    /** The copies this install knows of, the ones whose rows are gone forgotten; [present] are rows known to exist. */
    private fun knownCopies(authority: String, present: Set<Long>): Map<Long, String> {
        val copies = ticks.copies(authority)
        val elsewhere = copies.keys - present
        if (elsewhere.isEmpty()) return copies
        val existing = queryByIds(
            TasksContract.tasksUri(authority), arrayOf(Tasks.ID), Tasks.ID, elsewhere,
            filter = "${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0",
        ) { it.getLong(Tasks.ID) }.toSet()
        val gone = elsewhere - existing
        ticks.forget(authority, gone)
        return copies - gone
    }

    private fun subtaskState(r: ColumnReader) =
        SubtaskState(statusFromInt(r.getInt(Tasks.STATUS)), r.getInt(Tasks.PERCENT_COMPLETE), r.getLong(Tasks.COMPLETED))

    /** [state] and [dates] onto sub-task [id], each only where non-null. */
    private fun subtaskOp(authority: String, id: Long, state: SubtaskState?, dates: SubtaskDates?): ContentProviderOperation {
        val values = buildMap<String, Any?> {
            if (state != null) {
                put(Tasks.STATUS, state.status.toInt())
                put(Tasks.PERCENT_COMPLETE, state.percent)
                put(Tasks.COMPLETED, state.completedAt)
            }
            if (dates != null) {
                put(Tasks.DTSTART, dates.start)
                put(Tasks.DUE, dates.due)
            }
        }
        return ContentProviderOperation.newUpdate(taskUri(authority, id)).withValues(values.toContentValues()).build()
    }

    /** What [SubtaskReset.toRestore] gives back to the sub-tasks of [reset]. */
    private fun subtaskRestore(authority: String, reset: String): List<ContentProviderOperation> {
        val entries = SubtaskReset.decode(reset)
        if (entries.isEmpty()) return emptyList()
        val current = queryByIds(
            TasksContract.tasksUri(authority),
            null,
            Tasks.ID,
            entries.map { it.id },
            filter = "${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0",
        ) { r -> subtaskRow(r)?.let { it.id to SubtaskNow(it.state, it.dates, it.isAllDay) } }.toMap()
        val outcome = SubtaskReset.toRestore(entries, current::get)
        if (outcome.changed.isNotEmpty()) Log.i(TAG, "Sub-tasks ${outcome.changed} changed since the reset and keep that")
        return outcome.restore.map { subtaskOp(authority, it.id, it.state, it.dates) }
    }

    /** Walks [parentId]'s direct sub-task rows, overrides left out, with [read] on each. */
    private fun <T : Any> childRows(authority: String, parentId: Long, projection: Array<String>?, read: (ColumnReader) -> T?): List<T> =
        resolver.query(
            TasksContract.tasksUri(authority),
            projection,
            "${Tasks.PARENT_ID} = ? AND (${Tasks.DELETED} IS NULL OR ${Tasks.DELETED} = 0)",
            arrayOf(parentId.toString()),
            null,
        )?.use { c ->
            val r = CursorColumnReader(c)
            buildList {
                while (c.moveToNext()) {
                    if (r.getLong(Tasks.ORIGINAL_INSTANCE_ID) != null || r.getLong(Tasks.ID) == parentId) continue
                    read(r)?.let(::add)
                }
            }
        } ?: emptyList()

    /**
     * Undoes the tick that left [taskId]'s occurrence at [occurrenceStart] — or,
     * with no occurrence, the tick that left the copy [taskId]: the series goes
     * back where it was and the copy goes, as long as the series is still where
     * the tick moved it and the copy has nothing filed under it. The sub-tasks
     * the tick reset get back what [resets] kept. False when it cannot, so the
     * caller reopens the copy as a task of its own.
     */
    private fun movedBack(taskId: Long, occurrenceStart: Instant?): Boolean = runCatching {
        val authority = authority()
        val (key, tick) = occurrenceStart?.let { at -> ticks.key(authority, taskId, at).let { k -> ticks.get(k)?.let { k to it } } }
            ?: ticks.forCopy(authority, taskId)
            ?: return false
        val series = tick.seriesId ?: return false
        val before = tick.before ?: return false
        val after = tick.after ?: return false
        // Compared on what the tick recorded: one from before IS_ALLDAY and TZ were read has neither.
        val now = readSeries(authority, series)?.state ?: return false
        if (after.any { (column, value) -> now[column] != value } || subtaskIds(tick.copyId).isNotEmpty()) return false
        val restore = before.filter { (column, value) -> after[column] != value }
        val ops = arrayListOf(
            ContentProviderOperation.newUpdate(taskUri(authority, series)).withValues(restore.toContentValues()).build(),
            ContentProviderOperation.newDelete(taskUri(authority, tick.copyId)).build(),
        )
        val anchor = SubtaskReset.anchor(after)
        val record = anchor?.let { resets.get(authority, series, it) }
        val subtasks = record?.let {
            runCatching { subtaskRestore(authority, it) }.onFailure { e -> Log.w(TAG, "Reading the reset sub-tasks failed", e) }.getOrNull()
        }
        subtasks?.let(ops::addAll)
        resolver.applyBatch(authority, ops)
        ticks.remove(key)
        // Kept when the sub-tasks could not be read, rather than lost with nothing restored.
        if (anchor != null && subtasks != null) resets.remove(authority, series, anchor)
        true
    }.onFailure { Log.w(TAG, "Moving the series back failed", it) }.getOrDefault(false)

    /**
     * A series row as a tick reads it: [state], the columns a tick changes and
     * an undo changes back, null when the row does not recur; where it sits;
     * and which columns the provider's `tasks` table has.
     */
    private class SeriesRead(
        val state: Map<String, Any?>?,
        val listId: Long?,
        val parentId: Long?,
        val uid: String?,
        val columns: Set<String>,
    )

    /** All columns, so a provider without one of [SERIES_STATE]'s still answers; the missing ones are left out. */
    private fun readSeries(authority: String, taskId: Long): SeriesRead? =
        resolver.query(taskUri(authority, taskId), null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val r = CursorColumnReader(c)
            val state = SERIES_STATE.mapNotNull { column ->
                val i = c.getColumnIndex(column)
                if (i < 0) return@mapNotNull null
                column to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    else -> c.getString(i)
                }
            }.toMap()
            SeriesRead(
                state = state.takeIf { listOf(Tasks.RRULE, Tasks.RDATE).any { !(state[it] as? String).isNullOrBlank() } },
                listId = r.getLong(Tasks.LIST_ID),
                parentId = r.getLong(Tasks.PARENT_ID),
                uid = r.getString(Tasks.UID),
                columns = c.columnNames.toSet(),
            )
        }

    private fun lastTaskId(authority: String): Long =
        resolver.query(TasksContract.tasksUri(authority), arrayOf(Tasks.ID), null, null, "${Tasks.ID} DESC")
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L

    /** The one plain task the provider created after [afterId], or null when it was not exactly one. */
    private fun detachedSince(authority: String, afterId: Long): Long? =
        resolver.query(TasksContract.tasksUri(authority), null, "${Tasks.ID} > ?", arrayOf(afterId.toString()), null)
            ?.use { c ->
                val r = CursorColumnReader(c)
                buildList {
                    while (c.moveToNext()) {
                        val plain = r.getString(Tasks.RRULE) == null && r.getString(Tasks.RDATE) == null &&
                            r.getLong(Tasks.ORIGINAL_INSTANCE_ID) == null
                        if (plain) r.getLong(Tasks.ID)?.let(::add)
                    }
                }
            }?.singleOrNull()

    private val ticks = TickedCopies(
        prefs = { context.getSharedPreferences(TICKED_COPIES, Context.MODE_PRIVATE) },
        known = { context.getSharedPreferences(KNOWN_COPIES, Context.MODE_PRIVATE) },
    )

    private val resets = TickResets { context.getSharedPreferences(TICK_RESETS, Context.MODE_PRIVATE) }

    /** The copy a tick left for [taskId]'s occurrence at [occurrenceStart], if one was remembered. */
    private fun tickedCopy(taskId: Long, occurrenceStart: Instant): Long? =
        ticks.get(ticks.key(authority(), taskId, occurrenceStart))?.copyId

    /**
     * [write] for a task that turned out not to be a series. A series whose
     * occurrence was not found fails instead: the plain write would close all of it.
     */
    private fun plainUnlessSeries(taskId: Long, occurrenceStart: Instant, write: () -> Unit) {
        if (seriesRules(listOf(taskId)).isNotEmpty()) {
            throw TaskWriteFailedException("instance $taskId@$occurrenceStart: no such occurrence")
        }
        write()
    }

    override fun deleteTask(taskId: Long) {
        resolver.delete(taskUri(authority(), taskId), null, null)
    }

    /**
     * Through its instance, which the provider turns into an EXDATE on the master,
     * as the Room store does. Deleting the row alone leaves the master without one.
     */
    override fun deleteOverride(taskId: Long, occurrenceStart: Instant) {
        val instanceId = instanceIdFor(taskId, occurrenceStart) ?: return deleteTask(taskId)
        resolver.delete(TasksContract.instanceUri(authority(), instanceId), null, null)
    }

    override fun createLocalList(name: String, color: Int): Long {
        val uri = TasksContract.asSyncAdapter(
            TasksContract.listsUri(authority()),
            TasksContract.LOCAL_ACCOUNT_NAME,
            TasksContract.LOCAL_ACCOUNT_TYPE,
        )
        val values = TaskWriteMapper.localListValues(name, color)
        val result = resolver.insert(uri, values.toContentValues())
            ?: throw TaskWriteFailedException("create local list")
        return result.lastPathSegment?.toLongOrNull() ?: throw TaskWriteFailedException("create local list: no id")
    }

    override fun updateList(listId: Long, name: String, color: Int) {
        val values = TaskWriteMapper.listValues(name, color)
        val rows = resolver.update(listSyncUri(listId), values.toContentValues(), null, null)
        if (rows == 0) throw TaskWriteFailedException("update list $listId")
    }

    override fun deleteList(listId: Long) {
        val rows = resolver.delete(listSyncUri(listId), null, null)
        if (rows == 0) throw TaskWriteFailedException("delete list $listId")
    }

    /**
     * A list row addressed as its own account's sync adapter — the provider only
     * lets that caller write the `tasklists` table, and the account has to be the
     * row's own (the params are matched against it, not merely accepted).
     */
    private fun listSyncUri(listId: Long): Uri {
        val authority = authority()
        val uri = TasksContract.listUri(authority, listId)
        val account = resolver.query(uri, arrayOf(Lists.ACCOUNT_NAME, Lists.ACCOUNT_TYPE), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() to c.getString(1).orEmpty() else null }
            ?: throw TaskWriteFailedException("list $listId not found")
        return TasksContract.asSyncAdapter(uri, account.first, account.second)
    }

    // --- observation ----------------------------------------------------------

    override fun registerObserver(onChange: () -> Unit): AutoCloseable {
        val provider = providerResolver.resolve() ?: return AutoCloseable { }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = onChange()
        }
        // Register both or neither: if the second call throws, the first
        // registration would otherwise leak (no AutoCloseable was handed back yet).
        try {
            resolver.registerContentObserver(TasksContract.instancesUri(provider.authority), true, observer)
            resolver.registerContentObserver(TasksContract.listsUri(provider.authority), true, observer)
        } catch (e: RuntimeException) {
            runCatching { resolver.unregisterContentObserver(observer) }
            throw e
        }
        return AutoCloseable { runCatching { resolver.unregisterContentObserver(observer) } }
    }

    private fun Map<String, Any?>.toContentValues(): ContentValues {
        val cv = ContentValues(size)
        for ((key, value) in this) when (value) {
            null -> cv.putNull(key)
            is Long -> cv.put(key, value)
            is Int -> cv.put(key, value)
            is Boolean -> cv.put(key, if (value) 1 else 0)
            is String -> cv.put(key, value)
            else -> cv.put(key, value.toString())
        }
        return cv
    }
}

private const val LIST_ORDER = "provider_list_order"

/** An instance row of the task, or of an override standing in for one of its occurrences. */
private const val OCCURRENCE_OF = "${Instances.TASK_ID} = ? OR ${Tasks.ORIGINAL_INSTANCE_ID} = ?"

private const val MIGRATIONS = "provider_migrations"

private const val TICKED_COPIES = "provider_ticked_copies"

/**
 * Every recurring sub-task's copy a tick on this install left, with the parent
 * it sits under, kept past [TickedCopies.HORIZON_MS] alongside the marker on the row.
 */
private const val KNOWN_COPIES = "provider_known_copy_parents"

/** The sub-tasks each tick reset, kept apart from its copy. */
private const val TICK_RESETS = "provider_tick_resets"

/**
 * What resetting a sub-task reads: where it sits, whether it recurs, its
 * progress and its dates. Only the ones the provider's table has are asked for.
 */
private val SUBTASK_COLUMNS = listOf(
    Tasks.ID, Tasks.PARENT_ID, Tasks.ORIGINAL_INSTANCE_ID, Tasks.RRULE, Tasks.RDATE, Tasks.STATUS, Tasks.PERCENT_COMPLETE,
    Tasks.COMPLETED, Tasks.LAST_MODIFIED, Tasks.DTSTART, Tasks.DUE, Tasks.IS_ALLDAY, Tasks.UID,
)

/** What a tick changes on a series, and an undo changes back; with what its rule is read in. */
private val SERIES_STATE = arrayOf(
    Tasks.DTSTART, Tasks.DUE, Tasks.DURATION, Tasks.RRULE, Tasks.RDATE, Tasks.EXDATE,
    Tasks.STATUS, Tasks.COMPLETED, Tasks.PERCENT_COMPLETE, Tasks.IS_ALLDAY, Tasks.TZ,
)

private const val TAG = "AndroidTasksDataSource"

/** No rule to look up: the provider says the row does not recur. */
private const val NO_RULE = -1L

