package de.jeanlucmakiola.agendula.data.tasks.room

import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.untimedDate
import de.jeanlucmakiola.agendula.domain.untimedMoved
import de.jeanlucmakiola.agendula.domain.zoneOr
import java.time.temporal.ChronoUnit
import android.util.Log
import androidx.room.InvalidationTracker
import de.jeanlucmakiola.agendula.data.tasks.ResetSubtask
import de.jeanlucmakiola.agendula.data.tasks.SeriesShift
import de.jeanlucmakiola.agendula.data.tasks.SubtaskDates
import de.jeanlucmakiola.agendula.data.tasks.SubtaskNode
import de.jeanlucmakiola.agendula.data.tasks.SubtaskNow
import de.jeanlucmakiola.agendula.data.tasks.SubtaskReset
import de.jeanlucmakiola.agendula.data.tasks.SubtaskState
import de.jeanlucmakiola.agendula.data.tasks.TaskQuery
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.TaskReminderOrder
import de.jeanlucmakiola.agendula.data.tasks.TaskWriteFailedException
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.data.tasks.sameSecond
import de.jeanlucmakiola.agendula.data.tasks.wholeSecond
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.export.ExportTask
import de.jeanlucmakiola.agendula.domain.normalizeTags
import de.jeanlucmakiola.agendula.domain.recurrence.ExpansionWindow
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceExpander
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceSpec
import de.jeanlucmakiola.agendula.domain.recurrence.RepeatFromCompletion
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** How far either side of now a series is expanded. */
private val WINDOW_BACK = 365.days
private val WINDOW_FORWARD = 730.days

/** Residue lines that describe the old series and must not follow the new one. */
private val SERIES_LINES = listOf("EXDATE", "RDATE", "RRULE", "RECURRENCE-ID", "UID", RepeatFromCompletion.PROPERTY)

/** How long a record keeps mapping a ticked occurrence to its copy. */
private val RECORD_HORIZON = 30.days

/** Only bounds the search: the occurrence count is what stops expansion, so no real gap is cut off. */
private val SERIES_LOOKAHEAD = (366 * 1000).days

/** Enough to count every occurrence before a split point without bounding a real series. */
internal const val SPLIT_COUNT_CEILING = 100_000

/** The window every read of the store expands a series over. */
internal fun expansionWindow(now: Instant) = ExpansionWindow(
    from = now - WINDOW_BACK,
    until = now + WINDOW_FORWARD,
    pivot = now,
)

/**
 * One occurrence's resolved start and due. A timed series keeps each
 * occurrence's duration; a due-anchored one has no start to offset from, so
 * the anchor *is* the due date. A due without a time (#101) keeps its distance
 * in days instead, so a clock change in between cannot push it onto the next day.
 */
internal fun occurrenceTimes(master: TaskEntity, anchor: Instant): Pair<Instant?, Instant?> {
    if (master.dtstart == null) return null to anchor
    val due = master.due ?: return anchor to null
    if (master.untimed == TaskEnd.DUE && !master.isAllDay) {
        val days = ChronoUnit.DAYS.between(master.dtstart.untimedDate(master.timezone), due.untimedDate(master.timezone))
        return anchor to untimedMoved(TaskEnd.DUE, anchor, days, master.timezone, zoneOr(master.timezone))
    }
    return anchor to anchor + (due - master.dtstart)
}

/** One occurrence of a series: its anchor, the override replacing it if any, and its resolved times. */
internal class SeriesOccurrence(
    val anchor: Instant,
    val override: TaskEntity?,
    val start: Instant?,
    val due: Instant?,
    val distance: Int?,
)

/**
 * Every occurrence of [master] inside the expansion window, with any
 * `RECURRENCE-ID` override substituted for the occurrence it replaces, or
 * `null` when [master] does not recur.
 */
internal fun seriesOccurrences(master: TaskEntity, overrides: List<TaskEntity>, now: Instant): List<SeriesOccurrence>? {
    val spec = master.recurrenceSpec() ?: return null
    val anchors = RecurrenceExpander.expand(spec, expansionWindow(now))
    val distances = RecurrenceExpander.distancesFromCurrent(anchors, now)
    val byAnchor = overrides.associateBy { it.recurrenceId }
    return anchors.mapIndexed { index, anchor ->
        val override = byAnchor[anchor]
        val (start, due) = if (override != null) override.dtstart to override.due else occurrenceTimes(master, anchor)
        SeriesOccurrence(anchor, override, start, due, distances.getOrNull(index))
    }
}

/**
 * Whether ticking [anchor] may move the series past it, given the series'
 * occurrences from its start: each one before it is closed, or the tick is of
 * an overdue occurrence and those before it are older ones nobody touched, which
 * it skips as Apple Reminders and tasks.org do. The list shows only the latest
 * of those, and a completed override for it left the series open at its old date
 * for every client that reads the master alone (#195).
 */
internal fun movesPast(leading: List<Instant>, anchor: Instant, now: Instant, overrideAt: (Instant) -> TaskEntity?): Boolean {
    val index = leading.indexOfFirst { sameSecond(it, anchor) }
    if (index < 0) return false
    val before = leading.take(index).map(overrideAt)
    if (before.all { it?.isClosed == true }) return true
    return anchor < now && before.all { it == null || it.isClosed }
}

internal val OBSERVED_TABLES = arrayOf("tasks", "task_lists", "task_alarms", "accounts")
private val TASK_TABLES = arrayOf("tasks", "task_lists", "task_alarms")

/** Distinct alarm texts whose `ACKNOWLEDGED` is remembered between scheduler passes. */
private const val ACK_CACHE_SIZE = 512

private const val TAG = "RoomTasksDataSource"

/**
 * [TasksDataSource] over Agendula's own Room store.
 *
 * The one structural difference from [de.jeanlucmakiola.agendula.data.tasks
 * .AndroidTasksDataSource]: there is no materialised instances table, so a
 * recurring series is expanded here, at read time, by [RecurrenceExpander].
 * Nothing above this cares — the repository already filters and sorts in Kotlin.
 */
@Singleton
class RoomTasksDataSource @Inject constructor(
    private val database: TasksDatabase,
    private val writes: LocalWriteListener,
) : TasksDataSource {

    /** Without a listener, for tests that exercise the store alone. */
    constructor(database: TasksDatabase) : this(database, LocalWriteListener.NONE)

    private val clock: Clock = Clock.System

    private val tasks get() = database.tasks()
    private val lists get() = database.taskLists()
    private val alarms get() = database.alarms()
    private val advanced get() = database.advancedOccurrences()

    // --- reads ----------------------------------------------------------------

    override fun taskLists(): List<TaskList> = lists.lists().map(RoomTaskMapper::taskList)

    override fun tasks(query: TaskQuery): List<Task> {
        val now = clock.now()
        val overrides = tasks.allOverrides(query.listId).groupBy { it.masterId }
        return tasks.tasks(query.listId, query.includeCompleted)
            .flatMap { occurrencesOf(it, overrides[it.task.id].orEmpty(), now) }
            .filter { query.includeCompleted || !it.isClosed }
    }

    override fun task(taskId: Long): Task? {
        val row = tasks.task(taskId) ?: return null
        // An override row is one occurrence in its own right; it names the
        // occurrence it replaces rather than expanding to a series.
        row.task.recurrenceId?.let { return overrideTask(row, it) }
        val now = clock.now()
        val occurrences = occurrencesOf(row, tasks.overrides(taskId), now)
        return occurrences.firstOrNull { it.distanceFromCurrent == 0 } ?: occurrences.firstOrNull()
    }

    override fun task(taskId: Long, occurrenceStart: Instant?): Task? {
        if (occurrenceStart == null) return task(taskId)
        val row = tasks.task(taskId) ?: return null
        if (row.task.recurrenceId != null || !row.task.isRecurring) return task(taskId)
        val occurrences = occurrencesOf(row, tasks.overrides(taskId), clock.now())
        // Null rather than another occurrence: a write addressed to this one must not land on that.
        return occurrences.firstOrNull { it.occurrenceStart == occurrenceStart }
            ?: occurrences.firstOrNull { it.occurrenceStart?.let { a -> sameSecond(a, occurrenceStart) } == true }
            ?: copyAt(row.task, occurrenceStart)?.let { copy ->
                tasks.task(copy.id)?.let { RoomTaskMapper.task(it).copy(occurrenceStart = occurrenceStart) }
            }
    }

    private fun overrideTask(row: TaskRow, anchor: Instant): Task = RoomTaskMapper.task(
        row,
        occurrenceStart = anchor,
        series = row.task.masterId?.let { tasks.entity(it) } ?: row.task,
        seriesId = row.task.masterId,
    )

    override fun subtasks(parentTaskId: Long): List<Task> {
        val now = clock.now()
        return tasks.subtasks(parentTaskId)
            .flatMap { occurrencesOf(it, tasks.overrides(it.task.id), now) }
    }

    /** One transaction, so a failure part-way leaves the subtree whole. */
    override fun deleteWithSubtasks(taskId: Long) = tx { super.deleteWithSubtasks(taskId) }

    override fun subtaskIds(parentTaskId: Long): List<Long> =
        tasks.subtasks(parentTaskId).map { it.task.id }.filter { it != parentTaskId }

    override fun exportTasks(listId: Long): List<ExportTask> =
        tasks.exportTasks(listId).map(RoomTaskMapper::exportTask)

    override fun reminders(): Map<Long, List<TaskReminder>> {
        val stored = alarms.all().groupBy({ it.taskId }, ::reminderOf)
        // Turned off elsewhere: present and empty, so nothing falls back to a default.
        return stored + alarms.remindersOff().filterNot(stored::containsKey).associateWith { emptyList() }
    }

    override fun reminders(taskId: Long): List<TaskReminder>? {
        val stored = alarms.forTask(taskId).map(::reminderOf)
        return stored.ifEmpty { if (alarms.remindersOff(taskId) == true) emptyList() else null }
    }

    private fun reminderOf(row: TaskAlarmEntity): TaskReminder = row.asReminder().copy(acknowledgedAt = acknowledged(row))

    /** `raw` → its `ACKNOWLEDGED`, so a scheduler pass does not re-parse every alarm. */
    private val acknowledgements = object : LinkedHashMap<String, Instant?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Instant?>) = size > ACK_CACHE_SIZE
    }

    private fun acknowledged(row: TaskAlarmEntity): Instant? {
        val raw = row.raw ?: return null
        return synchronized(acknowledgements) {
            if (raw in acknowledgements) acknowledgements[raw] else row.acknowledgedAt().also { acknowledgements[raw] = it }
        }
    }

    /**
     * Every occurrence of [row] inside the expansion window, with any
     * `RECURRENCE-ID` override substituted for the occurrence it replaces.
     *
     * A non-recurring task is its own single occurrence and carries a null
     * [Task.occurrenceStart], so it keys and edits by task id exactly as before.
     */
    private fun occurrencesOf(row: TaskRow, overrides: List<TaskEntity>, now: Instant): List<Task> {
        val occurrences = seriesOccurrences(row.task, overrides, now) ?: return listOf(RoomTaskMapper.task(row))
        val fromCompletion = row.task.repeatsFromCompletion
        return occurrences.map { occurrence ->
            val override = occurrence.override
            if (override != null) {
                RoomTaskMapper.task(
                    row = row.copy(task = override),
                    occurrenceStart = occurrence.anchor,
                    start = occurrence.start,
                    due = occurrence.due,
                    distanceFromCurrent = occurrence.distance,
                    series = row.task,
                    repeatFromCompletion = fromCompletion,
                )
            } else {
                RoomTaskMapper.task(
                    row = row,
                    occurrenceStart = occurrence.anchor,
                    start = occurrence.start,
                    due = occurrence.due,
                    distanceFromCurrent = occurrence.distance,
                    repeatFromCompletion = fromCompletion,
                )
            }
        }
    }

    // --- writes ---------------------------------------------------------------

    override fun insertTask(form: TaskForm, reminders: List<TaskReminder>?): Long {
        if (lists.exists(form.listId) == 0) throw TaskWriteFailedException("insert task: no list ${form.listId}")
        val entity = TaskFormWriter.newTask(form, uid = UUID.randomUUID().toString(), now = clock.now(), tzId = zone())
        var id = 0L
        tx {
            id = tasks.insert(TaskFormWriter.withRule(entity, form.rrule, form.repeatFromCompletion))
            reminders?.let { alarms.syncForTask(id, it) }
            writes.onWritten(setOf(form.listId))
        }
        return id
    }

    /**
     * [reminders] as [taskId]'s own, inside the caller's transaction.
     *
     * ⚠️ Part of the task write rather than a second call after it. Once
     * reminders sync, a sync landing between the two would upload the task
     * without them, or with the ones it is about to lose.
     */
    private fun writeReminders(taskId: Long, reminders: List<TaskReminder>?): Boolean =
        reminders != null && alarms.syncForTask(taskId, reminders)

    private fun storedReminders(taskId: Long): List<TaskReminder> =
        alarms.forTask(taskId).map { it.asReminder() }.sortedWith(TaskReminderOrder)

    override fun updateTask(taskId: Long, form: TaskForm, reminders: List<TaskReminder>?) = tx {
        val current = tasks.entity(taskId) ?: throw TaskWriteFailedException("update task $taskId")
        val edited = TaskFormWriter.apply(current, form, clock.now(), zone())
        val remindersChanged = writeReminders(taskId, reminders)
        if (current.masterId == null && edited.listId != current.listId) {
            if (lists.exists(edited.listId) == 0) throw TaskWriteFailedException("move task: no list ${edited.listId}")
            move(current, TaskFormWriter.withRule(edited, form.rrule, form.repeatFromCompletion))
            writes.onWritten(setOf(current.listId, edited.listId))
            return@tx
        }
        // ⚠️ An override's list and parent are the master's, the rule
        // [updateInstance] states and this path has to keep. An overridden
        // occurrence maps with `isRecurring = false`, so the repository routes
        // it here and the edit screen offers its list picker — and a row that
        // took `list_id = B` while its `master_id` stayed in list A is invisible
        // in both (the task query skips non-null `master_id`, and the override
        // query finds no master in B) while still uploading as part of A's
        // resource.
        saveRow(
            current,
            if (current.masterId == null) {
                TaskFormWriter.withRule(edited, form.rrule, form.repeatFromCompletion)
            } else {
                edited.copy(listId = current.listId, parentId = current.parentId)
            },
            changedBesides = remindersChanged,
        )
        writes.onWritten(setOf(current.listId))
    }

    /** See [TaskMove]: the rows move, and the old collection is left a tombstone. */
    private fun move(current: TaskEntity, edited: TaskEntity) {
        // A copy moved elsewhere is a task of its own now.
        advanced.keepAsOwnTask(current.id)
        advanced.unlinkDetached(current.id)
        val plan = TaskMove.plan(
            edited = edited,
            previous = current,
            overrides = tasks.allOverridesOf(current.id),
            sourceSynced = lists.entity(current.listId)?.accountId != null,
            targetTombstone = tasks.byUid(edited.listId, current.uid),
        )
        if (plan.delete.isNotEmpty()) tasks.deleteAll(plan.delete)
        plan.update.forEach { tasks.update(it) }
        plan.tombstone?.let { tasks.insert(it) }
    }

    override fun updateSeries(seriesId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?) = tx {
        val master = seriesMaster(seriesId)
        // ⚠️ The overrides too, where they still carry the series' reminders.
        // A fork copies them as a snapshot — completing one occurrence is
        // enough — and each override uploads its own VALARMs, so leaving them
        // would keep ringing those occurrences at the old lead everywhere. One
        // whose reminders were set for that occurrence alone keeps them.
        if (reminders != null) {
            val before = storedReminders(master.id)
            tasks.overrides(master.id)
                .filter { storedReminders(it.id) == before }
                .forEach {
                    writeReminders(it.id, reminders)
                    if (form.remindersChosen && reminders.isEmpty()) alarms.setRemindersOff(it.id, true)
                }
        }
        writeReminders(master.id, reminders)
        val (start, due) = resolvedTimes(master, occurrenceStart)
        val edited = TaskFormWriter.seriesEdit(master, start, due, form, clock.now(), zone())
        // A moved or re-ruled series no longer generates the anchors its
        // overrides name, so they would hang off nothing.
        val reshaped = edited.dtstart != master.dtstart || edited.due != master.due || edited.rrule != master.rrule
        if (reshaped) tasks.overrides(master.id).forEach { tasks.delete(it.id) }
        if (edited.listId != master.listId) {
            if (lists.exists(edited.listId) == 0) throw TaskWriteFailedException("move series: no list ${edited.listId}")
            move(master, edited)
        } else {
            tasks.update(edited)
        }
        writes.onWritten(setOf(master.listId, edited.listId))
    }

    override fun splitSeries(seriesId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?): Long {
        var created = seriesId
        tx {
            val master = seriesMaster(seriesId)
            val spec = master.recurrenceSpec()
            val anchor = master.recurrenceAnchor
            if (spec == null || anchor == null || occurrenceStart <= anchor) {
                updateSeries(seriesId, occurrenceStart, form, reminders)
                return@tx
            }
            val now = clock.now()
            val spent = spentBefore(spec, occurrenceStart)
            val (start, due) = resolvedTimes(master, occurrenceStart)
            tasks.update(TaskFormWriter.endedBefore(master, occurrenceStart, now, zone()))

            val sameRule = form.rrule == master.rrule
            val rule = form.rrule?.let { if (sameRule) TaskFormWriter.remainingCount(it, spent) else it }
            val fresh = TaskFormWriter.splitTail(
                // Recurrence lines belong to the old series; everything else carries over.
                master.copy(unknownProperties = seriesFreeText(master.unknownProperties)),
                occurrenceStart, start, due, form, rule, UUID.randomUUID().toString(), now, zone(),
            )
            val newId = tasks.insert(fresh)
            // A new UID, so a new resource: the alarms are copies, not the same ones.
            alarms.copyToTask(master.id, newId, sameResource = false)
            writeReminders(newId, reminders)

            val unmoved = fresh.dtstart == start && fresh.due == due && sameRule
            tasks.overrides(master.id)
                .filter { it.recurrenceId != null && it.recurrenceId >= occurrenceStart }
                .forEach { override ->
                    if (unmoved && override.recurrenceId != occurrenceStart) {
                        tasks.update(
                            override.copy(masterId = newId, uid = fresh.uid, listId = fresh.listId, href = null, etag = null, isDirty = true),
                        )
                    } else {
                        tasks.delete(override.id)
                    }
                }
            created = newId
            writes.onWritten(setOf(master.listId, fresh.listId))
        }
        return created
    }

    override fun deleteOccurrence(seriesId: Long, occurrenceStart: Instant) = tx {
        tasks.override(seriesId, occurrenceStart)?.let {
            deleteTask(it.id)
            return@tx
        }
        val master = tasks.entity(seriesId) ?: return@tx
        val synced = lists.entity(master.listId)?.accountId != null
        tasks.update(TaskFormWriter.excepting(master, occurrenceStart, clock.now(), zone(), dirty = synced))
        writes.onWritten(setOf(master.listId))
    }

    override fun deleteFollowing(seriesId: Long, occurrenceStart: Instant) = tx {
        val master = tasks.entity(seriesId) ?: return@tx
        val anchor = master.recurrenceAnchor
        if (anchor == null || occurrenceStart <= anchor) {
            deleteWithSubtasks(seriesId)
            return@tx
        }
        tasks.update(TaskFormWriter.endedBefore(master, occurrenceStart, clock.now(), zone()))
        tasks.overrides(seriesId)
            .filter { it.recurrenceId != null && it.recurrenceId >= occurrenceStart }
            .forEach { tasks.delete(it.id) }
        writes.onWritten(setOf(master.listId))
    }

    private inline fun tx(crossinline block: () -> Unit) = database.runInTransaction(Runnable { block() })

    private fun seriesMaster(seriesId: Long): TaskEntity = rowAndMaster(seriesId).second

    /** [taskId]'s row, and its series' master — the row itself unless it is an override. */
    private fun rowAndMaster(taskId: Long): Pair<TaskEntity, TaskEntity> {
        val row = tasks.entity(taskId) ?: throw TaskWriteFailedException("series $taskId")
        return row to (row.masterId?.let { tasks.entity(it) } ?: row)
    }

    /** The occurrence's own times: its override's if it has one, else generated. */
    private fun resolvedTimes(master: TaskEntity, occurrenceStart: Instant): Pair<Instant?, Instant?> =
        tasks.override(master.id, occurrenceStart)?.let { it.dtstart to it.due }
            ?: occurrenceTimes(master, occurrenceStart)

    /**
     * Writes one occurrence as a `RECURRENCE-ID` override — RFC 5545's model, and
     * what every other CalDAV client expects to receive. The dmfs provider
     * detached the occurrence into a brand-new task with its own UID instead,
     * which is the model least compatible with sync; the override shares its
     * master's UID, which is exactly what makes it an override.
     *
     * The series' first open occurrence is the exception: clients that show only
     * the master, Nextcloud Tasks among them, never show an override of it, so it
     * leaves the series as a task of its own and the series moves on, as a tick
     * does (#200).
     */
    override fun updateInstance(taskId: Long, occurrenceStart: Instant, form: TaskForm, reminders: List<TaskReminder>?) = tx {
        val master = tasks.entity(taskId) ?: throw TaskWriteFailedException("update instance $taskId")
        val now = clock.now()
        val existing = tasks.override(taskId, occurrenceStart)
        // The list and parent are the master's, whatever the form was carrying.
        val edit = { row: TaskEntity ->
            TaskFormWriter.apply(row, form, now, zone()).copy(listId = master.listId, parentId = master.parentId)
        }
        val anchor = existing?.recurrenceId ?: occurrenceStart
        // Sub-tasks belong to the series and would move on with it, so a series with any keeps the override.
        val splits = !master.isClosed && tasks.subtasks(master.id).isEmpty()
        if (splits && advance(master, anchor, existing, completing = false, close = edit) { writeReminders(it, reminders) }) {
            return@tx
        }
        if (existing != null) {
            tasks.update(edit(existing))
            writeReminders(existing.id, reminders)
            writes.onWritten(setOf(master.listId))
            return@tx
        }
        val (start, due) = occurrenceTimes(master, occurrenceStart)
        // Moving one occurrence between lists or parents is not something the override model expresses.
        val id = tasks.insert(edit(newOverride(master, taskId, occurrenceStart, start, due)))
        // The occurrence starts out with the series' reminders and then takes
        // the form's — the master's own are never touched.
        alarms.copyToTask(taskId, id, sameResource = true)
        writeReminders(id, reminders)
        writes.onWritten(setOf(master.listId))
    }

    override fun setReminders(taskId: Long, reminders: List<TaskReminder>) = tx {
        if (!alarms.syncForTask(taskId, reminders)) return@tx
        advanced.keepAsOwnTask(taskId)
        advanced.unlinkDetached(taskId)
        // The reminders are part of the VTODO now, so changing them is an edit.
        val current = tasks.entity(taskId) ?: return@tx
        tasks.update(current.copy(isDirty = true, lastModified = clock.now()))
        writes.onWritten(setOf(current.listId))
    }

    /** Reopening the copy a ticked occurrence left behind moves its series back, as in [setCompletedInstance]. */
    override fun setCancelled(taskId: Long, cancelled: Boolean) = tx {
        val current = tasks.entity(taskId) ?: throw TaskWriteFailedException("cancel task $taskId")
        saveRow(current, TaskFormWriter.cancelled(current, cancelled, clock.now()))
        writes.onWritten(setOf(current.listId))
    }

    /** Reopening the copy a ticked occurrence left behind moves its series back, as in [setCompletedInstance]. */
    override fun setCompleted(taskId: Long, completed: Boolean) = tx {
        val current = tasks.entity(taskId) ?: throw TaskWriteFailedException("complete task $taskId")
        saveRow(current, TaskFormWriter.completed(current, completed, clock.now()))
        writes.onWritten(setOf(current.listId))
    }

    /**
     * Ticking a series' first open occurrence, or the overdue one the list shows
     * past older missed ones, moves the series on to its next
     * open one and keeps a completed copy, as tasks.org and Apple Reminders do — a
     * completed `RECURRENCE-ID` override alone leaves the series showing as open
     * in most other clients (#137). Closed overrides between become copies too.
     * Reopening the copy while the series is still where that left it moves it
     * back. Any other occurrence forks an override carrying the completion, the
     * same model [updateInstance] writes. Writing the status onto the master
     * instead would close the series.
     */
    override fun setCompletedInstance(taskId: Long, occurrenceStart: Instant, completed: Boolean) = tx {
        closeOccurrence(taskId, occurrenceStart, completed, completing = true) { TaskFormWriter.completed(it, completed, clock.now()) }
    }

    /** Same model as [setCompletedInstance]. */
    override fun setCancelledInstance(taskId: Long, occurrenceStart: Instant, cancelled: Boolean) = tx {
        closeOccurrence(taskId, occurrenceStart, cancelled, completing = false) { TaskFormWriter.cancelled(it, cancelled, clock.now()) }
    }

    private fun closeOccurrence(taskId: Long, occurrenceStart: Instant, closing: Boolean, completing: Boolean, close: (TaskEntity) -> TaskEntity) {
        val (row, master) = rowAndMaster(taskId)
        if (master.recurrenceSpec() == null) {
            // A plain task, or the copy a ticked occurrence left: this row is the occurrence.
            saveRow(row, close(row))
            writes.onWritten(setOf(row.listId))
            return
        }
        val override = if (row.masterId != null) row else tasks.override(master.id, occurrenceStart)
        val anchor = override?.recurrenceId ?: occurrenceStart
        val seriesStart = master.recurrenceAnchor ?: return
        if (anchor < seriesStart && !sameSecond(anchor, seriesStart)) {
            // The series has moved past it, so a tick has nothing left to close;
            // a reopen goes to the copy that occurrence left.
            when {
                override != null -> writeInstance(master, override, anchor, close)
                !closing -> copyAt(master, anchor)?.let { copy ->
                    saveRow(copy, close(copy))
                    writes.onWritten(setOf(copy.listId))
                }
            }
            return
        }
        if (master.isClosed) {
            // A series ends with its last occurrence; reopening that one reopens the
            // series. An override reopens alone while other occurrences are closed
            // only through the master, which reopening it would reopen too.
            val reopensSeries = !closing && (override == null || !closedThroughMaster(master, anchor))
            if (reopensSeries) closeSeries(master, override, close) else writeInstance(master, override, anchor, close)
            return
        }
        if (!closing || !advance(master, anchor, override, completing, close)) writeInstance(master, override, anchor, close)
    }

    /**
     * Writes [edited] over [current]. A copy whose only change is that it
     * reopens moves its series back instead; any other edit, [changedBesides]
     * included, makes it a task of its own, and it no longer stands for the
     * series' occurrence. So does any edit to an occurrence detached with it.
     */
    private fun saveRow(current: TaskEntity, edited: TaskEntity, changedBesides: Boolean = false) {
        advanced.unlinkDetached(current.id)
        val record = advanced.forCopy(current.id)?.takeIf { it.undoable }
        if (record != null) {
            val unchanged = !changedBesides && sameApartFromState(current, edited)
            if (unchanged && current.isClosed && !edited.isClosed && reopenCopy(current, edited, record)) return
            if (!unchanged || !edited.isClosed) advanced.keepAsOwnTask(current.id)
        }
        tasks.update(edited)
    }

    /**
     * Nothing a user sees changed but its state — what saving a reopened copy
     * from the editor amounts to. Compared as the editor writes them back:
     * trimmed, blank as none, tags normalised.
     */
    private fun sameApartFromState(a: TaskEntity, b: TaskEntity): Boolean {
        fun text(value: String?) = value?.trim()?.ifEmpty { null }
        return text(a.title) == text(b.title) && text(a.description) == text(b.description) &&
            text(a.location) == text(b.location) && text(a.url) == text(b.url) &&
            a.priority == b.priority && a.dtstart == b.dtstart && a.due == b.due && a.isAllDay == b.isAllDay &&
            a.untimed == b.untimed &&
            a.listId == b.listId && a.parentId == b.parentId && a.rrule == b.rrule && a.rdate == b.rdate &&
            normalizeTags(a.categories) == normalizeTags(b.categories) && a.color == b.color
    }

    /** Whether an occurrence of [master] other than [except] has no override, so its state is the master's. */
    private fun closedThroughMaster(master: TaskEntity, except: Instant): Boolean {
        val spec = master.recurrenceSpec() ?: return false
        val overridden = tasks.overrides(master.id).mapNotNull { it.recurrenceId?.let(::wholeSecond) }.toSet()
        return expandFrom(spec, maxOccurrences = overridden.size + 2)
            .any { !sameSecond(it, except) && wholeSecond(it) !in overridden }
    }

    /** [close] applied to the master — and to [override], its last occurrence — which ends the series. */
    private fun closeSeries(master: TaskEntity, override: TaskEntity?, close: (TaskEntity) -> TaskEntity) {
        tasks.update(close(master))
        override?.let { tasks.update(close(it)) }
        writes.onWritten(setOf(master.listId))
    }

    /**
     * Moves [master] past [anchor] when that is its first open occurrence, or an
     * overdue one past untouched older ones ([movesPast]); false otherwise, so the
     * caller writes an override. Series with `RDATE`s keep
     * the override model (anchoring on one would re-align the `RRULE`), and so do
     * recurring subtasks, whose copies would pile up under the parent.
     *
     * [completing] an occurrence of a series repeating from completion (#79)
     * moves it to the first occurrence of its rule after the day it was ticked
     * instead, and always past [anchor]; skipping one keeps to the schedule.
     * That leaves the old schedule behind: its `EXDATE`s go, and of the
     * overrides the new one does not generate a closed one becomes a task of its
     * own and an open one is deleted. Those ticked early that it drops spend its
     * `COUNT` too. Undoing the tick brings them all back.
     *
     * With [split] the occurrence is edited rather than closed ([updateInstance]):
     * the last one stays an override, sub-tasks are left alone, reopening the copy
     * does not move the series back, and [split] gets the copy's id.
     */
    private fun advance(
        master: TaskEntity,
        anchor: Instant,
        override: TaskEntity?,
        completing: Boolean,
        close: (TaskEntity) -> TaskEntity,
        split: ((Long) -> Unit)? = null,
    ): Boolean {
        val rule = master.rrule?.takeIf { it.isNotBlank() } ?: return false
        if (!master.rdate.isNullOrBlank() || master.parentId != null) return false
        val spec = master.recurrenceSpec() ?: return false
        val overrides = tasks.overrides(master.id).associateBy { it.recurrenceId?.epochSeconds }
        fun closedAt(at: Instant) = overrides[at.epochSeconds]?.isClosed == true
        val now = clock.now()
        val upTo = RecurrenceExpander.expand(
            spec,
            ExpansionWindow(from = wholeSecond(spec.anchor), until = wholeSecond(anchor) + 1.seconds, maxOccurrences = SPLIT_COUNT_CEILING),
        ).size
        val leading = expandFrom(spec, maxOccurrences = upTo + overrides.values.count { it.isClosed } + 2)
        if (!movesPast(leading, anchor, now) { overrides[it.epochSeconds] }) return false
        val index = leading.indexOfFirst { sameSecond(it, anchor) }
        // An edit is no tick: it never skips missed occurrences nobody closed.
        if (split != null && !leading.take(index).all { closedAt(it) }) return false
        val zone = master.timezone ?: zone()
        val fromCompletion = completing && master.repeatsFromCompletion
        val newAnchor: Instant
        var spent: Int
        val toDetach: List<Pair<Instant, TaskEntity>>
        var toDelete: List<TaskEntity> = emptyList()
        // Which EXDATEs the moved series keeps; the rest are recorded, to come back with an undo.
        val keepsExdate: (Instant) -> Boolean
        // Where the cycle the tick closes ends on the schedule, which measures it for the sub-tasks.
        var cycleEnd: Instant? = null
        // Expansion drops the anchor's sub-second part; the series keeps it.
        val subSecond = spec.anchor - wholeSecond(spec.anchor)
        if (fromCompletion) {
            val floating = ZoneId.of(zone())
            // A rule lib-recur cannot follow keeps the override model.
            fun nextAfter(at: Instant) = runCatching { RepeatFromCompletion.nextAnchor(spec, now, floating, after = at) }
            var next = nextAfter(anchor).getOrElse { return false } ?: return true.also { closeSeries(master, override, close) }
            // An occurrence already ticked on its own is no place to move to.
            var hops = 0
            while (closedAt(next) && hops++ < overrides.size) {
                next = nextAfter(next).getOrElse { return false } ?: return true.also { closeSeries(master, override, close) }
            }
            newAnchor = next + subSecond
            cycleEnd = leading.getOrNull(index + 1)
            val others = overrides.values.filter { it.id != override?.id && it.recurrenceId != null }
            val ticked = spentBefore(spec, wholeSecond(anchor)) + 1
            val tickedEarly = others.filter { it.isClosed && it.recurrenceId!! > anchor }
            // All the moved schedule is asked about, so each COUNT tried expands it once.
            val asked = (others.map { it.recurrenceId!! } + TaskFormWriter.instantsWhere(master.exdate, zone) { true })
                .filter { it >= newAnchor }
            fun schedule(spending: Int): (Instant) -> Boolean {
                val moved = spec.copy(rrule = TaskFormWriter.remainingCount(rule, spending), exdate = null, anchor = newAnchor)
                val on = RepeatFromCompletion.onScheduleAmong(moved, asked, floating)
                return { at -> at >= newAnchor && at.epochSeconds in on }
            }
            // Settles within tickedEarly.size steps: a shorter COUNT keeps fewer.
            spent = ticked
            var onMoved = schedule(spent)
            while (true) {
                val counted = ticked + tickedEarly.count { !onMoved(it.recurrenceId!!) }
                if (counted == spent) break
                spent = counted
                onMoved = schedule(spent)
            }
            val left = TaskFormWriter.countOf(rule)?.let { it - spent }
            if (left != null && left < 1) return true.also { closeSeries(master, override, close) }
            keepsExdate = onMoved
            val stranded = others.filter { !onMoved(it.recurrenceId!!) }
            toDetach = stranded.filter { it.isClosed }.map { it.recurrenceId!! to it }
            toDelete = stranded.filterNot { it.isClosed }
        } else {
            var nextIndex = index + 1
            while (nextIndex < leading.size && closedAt(leading[nextIndex])) nextIndex++
            val next = leading.getOrNull(nextIndex)
                ?: return if (split != null) false else true.also { closeSeries(master, override, close) }
            newAnchor = next + subSecond
            spent = spentBefore(spec, next)
            keepsExdate = { it >= newAnchor }
            toDetach = (leading.take(index) + leading.subList(index + 1, nextIndex)).mapNotNull { at ->
                overrides[at.epochSeconds]?.let { at to it }
            }
        }
        val detached = toDetach.map { (at, row) -> at to detach(row, now) }
        val deleted = toDelete.map { row ->
            AdvancedDeletedEntity.of(copyId = 0, anchor = row.recurrenceId!!, row = row, alarms = alarms.forTask(row.id))
                .also { tasks.delete(row.id) }
        }
        val (start, due) = occurrenceTimes(master, newAnchor)
        val ruleAfter = TaskFormWriter.remainingCount(rule, spent)
        tasks.update(
            master.copy(
                dtstart = start,
                due = due,
                rrule = ruleAfter,
                exdate = TaskFormWriter.valuesWhere(master.exdate, zone, keepsExdate),
                status = TaskStatus.NEEDS_ACTION,
                percentComplete = null,
                completedAt = null,
                lastModified = now,
                isDirty = true,
            ),
        )
        val (reset, resetLists) = if (split != null) emptyList<ResetSubtask>() to emptySet()
        else resetSubtasks(master, newAnchor, now, cycleEnd ?: newAnchor)
        val dropped = TaskFormWriter.instantsWhere(master.exdate, zone) { !keepsExdate(it) }
        val copyId = if (override != null) {
            detach(override, now, close)
        } else {
            val (copyStart, copyDue) = occurrenceTimes(master, anchor)
            val id = tasks.insert(close(asCopy(master, now).copy(dtstart = copyStart, due = copyDue)))
            alarms.copyToTask(master.id, id, sameResource = false)
            id
        }
        split?.invoke(copyId)
        advanced.at(master.id, wholeSecond(anchor))?.let { advanced.delete(it.copyId) }
        advanced.pruneTickedBefore(master.id, now - RECORD_HORIZON)
        advanced.insert(
            AdvancedOccurrenceEntity(
                copyId = copyId,
                masterId = master.id,
                anchor = anchor,
                advancedTo = newAnchor,
                priorDtstart = master.dtstart,
                priorDue = master.due,
                priorStatus = master.status,
                priorPercentComplete = master.percentComplete,
                priorCompletedAt = master.completedAt,
                spent = spent,
                ruleAfter = ruleAfter,
                droppedExdates = AdvancedOccurrenceEntity.encode(dropped),
                fromOverride = override != null,
                resetSubtasks = SubtaskReset.encode(reset),
                undoable = split == null,
            ),
        )
        advanced.insertDetached(detached.map { (at, id) -> AdvancedDetachedEntity(copyId = copyId, anchor = at, taskId = id) })
        advanced.insertDeleted(deleted.map { it.copy(copyId = copyId) })
        writes.onWritten(setOf(master.listId) + resetLists)
        return true
    }

    /**
     * Resets what [SubtaskReset] picks under [master] for the series' next
     * occurrence at [newAnchor], dated ones moved along; the lists it wrote to.
     * The cycle the tick closes is one step of the schedule, to [cycleEnd].
     * A copy a provider tick of a recurring sub-task left, synced in, is known by
     * its marker while it stays under the parent the marker names.
     */
    private fun resetSubtasks(
        master: TaskEntity,
        newAnchor: Instant,
        now: Instant,
        cycleEnd: Instant,
    ): Pair<List<ResetSubtask>, Set<Long>> {
        val from = master.recurrenceAnchor?.toEpochMilliseconds()
        val to = newAnchor.toEpochMilliseconds()
        val shift = from?.let { SeriesShift.of(it, to, master.isAllDay, master.timezone, ZoneId.of(zone())) }
        val loaded = HashMap<Long, TaskEntity>().apply { put(master.id, master) }
        val since = from?.let { SubtaskReset.cycleStart(it, cycleEnd.toEpochMilliseconds()) }
        val reset = SubtaskReset.toReset(master.id, shift, since = since) { id ->
            val parentUid = loaded[id]?.uid
            tasks.subtasks(id).map { row ->
                val sub = row.task.also { loaded[it.id] = it }
                val copy = SubtaskReset.isCopyOf(SubtaskReset.markerParentFromResidue(sub.unknownProperties), parentUid)
                SubtaskNode(
                    sub.id, sub.isRecurring || copy, sub.progress, sub.dates, sub.isAllDay,
                    sub.lastModified?.toEpochMilliseconds(), sub.untimed, sub.timezone,
                )
            }
        }
        val lists = reset.mapNotNull { entry ->
            loaded[entry.id]?.also { tasks.update(it.withProgress(SubtaskState.FRESH, entry.dates, now)) }?.listId
        }
        return reset to lists.toSet()
    }

    /** What [resetSubtasks] reset for [record], back as it was where nothing changed it since. */
    private fun restoreSubtasks(record: AdvancedOccurrenceEntity, now: Instant): Set<Long> {
        val entries = SubtaskReset.decode(record.resetSubtasks)
        val current = entries.mapNotNull { entry -> tasks.entity(entry.id)?.takeUnless { it.isDeleted } }.associateBy { it.id }
        val outcome = SubtaskReset.toRestore(entries) { id -> current[id]?.let { SubtaskNow(it.progress, it.dates, it.isAllDay) } }
        if (outcome.changed.isNotEmpty()) Log.i(TAG, "Sub-tasks ${outcome.changed} changed since the reset and keep that")
        return outcome.restore.mapNotNull { back ->
            current[back.id]?.also { tasks.update(it.withProgress(back.state, back.dates, now)) }?.listId
        }.toSet()
    }

    private val TaskEntity.progress get() = SubtaskState(status, percentComplete, completedAt?.toEpochMilliseconds())

    private val TaskEntity.dates get() = SubtaskDates(dtstart?.toEpochMilliseconds(), due?.toEpochMilliseconds())

    /** [state] and [dates] onto the row, each only where non-null. */
    private fun TaskEntity.withProgress(state: SubtaskState?, dates: SubtaskDates?, now: Instant) = copy(
        status = state?.status ?: status,
        percentComplete = if (state == null) percentComplete else state.percent,
        completedAt = if (state == null) completedAt else state.completedAt?.let(Instant::fromEpochMilliseconds),
        dtstart = if (dates == null) dtstart else dates.start?.let(Instant::fromEpochMilliseconds),
        due = if (dates == null) due else dates.due?.let(Instant::fromEpochMilliseconds),
        lastModified = now,
        isDirty = true,
    )

    /** Occurrences `COUNT` has spent before [cut]: counted before `EXDATE` (RFC 5545 §3.8.5.3). */
    private fun spentBefore(spec: RecurrenceSpec, cut: Instant): Int = RecurrenceExpander.expand(
        spec.copy(exdate = null),
        ExpansionWindow(from = wholeSecond(spec.anchor), until = cut, maxOccurrences = SPLIT_COUNT_CEILING),
    ).size

    /**
     * Turns the override [row] into a task of its own, in place so its id keeps
     * working: a new UID, unlinked from the series, a resource of its own — and
     * so its alarms are fresh copies, not the series' ones.
     */
    private fun detach(row: TaskEntity, now: Instant, close: (TaskEntity) -> TaskEntity = { it }): Long {
        tasks.update(close(asCopy(row, now).copy(id = row.id)))
        refreshAlarms(row.id)
        return row.id
    }

    private fun refreshAlarms(taskId: Long) {
        val current = alarms.forTask(taskId)
        alarms.deleteForTask(taskId)
        current.forEach { alarms.insert(it.freshCopy(taskId)) }
    }

    /** [source] as a standalone task: no series fields, never uploaded. */
    private fun asCopy(source: TaskEntity, now: Instant): TaskEntity = source.copy(
        id = 0,
        uid = UUID.randomUUID().toString(),
        masterId = null,
        recurrenceId = null,
        href = null,
        etag = null,
        rrule = null,
        rdate = null,
        exdate = null,
        createdAt = now,
        sequence = 0,
        isDeleted = false,
        isDirty = true,
        unknownProperties = seriesFreeText(source.unknownProperties),
    )

    /**
     * Undoes [advance] for the copy [row] while the series still sits where it
     * moved it under the same rule, and the copy is still just that — same list,
     * nothing filed under it. The anchor goes back, `COUNT` gets back what it
     * spent, and the dropped `EXDATE`s return in the list's own shape; any other
     * edit made since stays. The occurrence takes [reopened]'s state: as a plain
     * occurrence again, or as an override where that state is its own. The
     * occurrences detached with it become overrides again, or are excluded where
     * their row is gone or has a life of its own. False when it cannot, so the
     * caller reopens the copy as a task of its own.
     */
    private fun reopenCopy(row: TaskEntity, reopened: TaskEntity, record: AdvancedOccurrenceEntity): Boolean {
        val master = tasks.entity(record.masterId)?.takeIf {
            !it.isDeleted && !it.isClosed && row.listId == it.listId && sameRule(it.rrule, record.ruleAfter) &&
                it.recurrenceAnchor?.let { a -> sameSecond(a, record.advancedTo) } == true
        }
        if (master == null || tasks.subtasks(row.id).isNotEmpty()) return false
        val now = clock.now()
        val zone = master.timezone ?: zone()
        val synced = lists.entity(master.listId)?.accountId != null
        val (start, due) = occurrenceTimes(master, record.priorDtstart ?: record.priorDue ?: record.anchor)
        var back = master.copy(
            dtstart = start,
            due = due,
            rrule = master.rrule?.let { TaskFormWriter.remainingCount(it, -record.spent) },
            status = if (master.status == TaskStatus.NEEDS_ACTION) record.priorStatus else master.status,
            percentComplete = master.percentComplete ?: record.priorPercentComplete,
            completedAt = master.completedAt ?: record.priorCompletedAt,
            lastModified = now,
            isDirty = true,
        )
        record.dropped.forEach { back = TaskFormWriter.excepting(back, it, now, zone, dirty = synced) }
        // A detached row given a parent or subtasks since has a life of its own, and stays out.
        fun returns(task: TaskEntity?) = task != null && !task.isDeleted && task.listId == master.listId &&
            task.parentId == master.parentId && tasks.subtasks(task.id).isEmpty()
        val detached = advanced.detachedFor(row.id).map { it.anchor to it.taskId?.let(tasks::entity) }
        detached.forEach { (at, task) -> if (!returns(task)) back = TaskFormWriter.excepting(back, at, now, zone, dirty = synced) }
        tasks.update(back)
        // Moved from completion, the series may have taken overrides the schedule it returns to never generates.
        back.recurrenceSpec()?.let { spec ->
            val overrides = tasks.overrides(back.id).filter { it.recurrenceId != null }
            val stranded = RepeatFromCompletion.strandedByUndo(spec, record.advancedTo, overrides.map { it.recurrenceId!! }, ZoneId.of(zone()))
                .toSet()
            overrides.filter { it.recurrenceId in stranded }.forEach { detach(it, now) }
        }
        detached.forEach { (at, task) -> if (returns(task)) toOverride(task!!, back, at, now) }
        advanced.deletedFor(row.id).forEach { restoreDeleted(it, back, now) }
        advanced.delete(row.id)
        val plain = reopened.status == TaskStatus.NEEDS_ACTION && reopened.percentComplete == null
        if (record.fromOverride || !plain) toOverride(reopened, back, record.anchor, now)
        else deleteTask(row.id)
        writes.onWritten(setOf(master.listId) + restoreSubtasks(record, now))
        return true
    }

    /** The same `RRULE` however a server re-serialised it: parts in any order and case. */
    private fun sameRule(a: String?, b: String?): Boolean {
        fun parts(rule: String?) = rule?.trim()?.removePrefix("RRULE:")?.split(';')
            ?.map { it.trim().uppercase() }?.filter { it.isNotEmpty() }?.toSet()
        return parts(a) == parts(b)
    }

    /** An override [advance] deleted, back on [master] unless its occurrence has a row again. */
    private fun restoreDeleted(deleted: AdvancedDeletedEntity, master: TaskEntity, now: Instant) {
        if (tasks.byUid(master.listId, master.uid, deleted.anchor) != null) return
        val read = deleted.read() ?: return
        val id = tasks.insert(
            read.entity.copy(
                id = 0,
                listId = master.listId,
                uid = master.uid,
                masterId = master.id,
                recurrenceId = deleted.anchor,
                parentId = master.parentId,
                href = null,
                etag = null,
                isDeleted = false,
                isDirty = true,
                lastModified = now,
            ),
        )
        AdvancedDeletedEntity.decodeAlarms(deleted.alarms, id).forEach { alarms.insert(it) }
        read.alarms.forEach { alarms.insert(it.copy(taskId = id)) }
    }

    /** [row], a detached occurrence, back as [master]'s override for [anchor]. */
    private fun toOverride(row: TaskEntity, master: TaskEntity, anchor: Instant, now: Instant) {
        val back = row.copy(
            uid = master.uid,
            masterId = master.id,
            recurrenceId = anchor,
            href = null,
            etag = null,
            isDirty = true,
            lastModified = now,
            unknownProperties = seriesFreeText(row.unknownProperties),
        )
        if (row.href == null) {
            tasks.update(back)
            refreshAlarms(row.id)
        } else {
            // Already uploaded as a resource of its own: that one goes, a fresh override comes.
            val id = tasks.insert(back.copy(id = 0))
            alarms.copyToTask(row.id, id, sameResource = false)
            deleteTask(row.id)
        }
    }

    /** The copy [advance] left for [master]'s occurrence at [anchor], if it is still there. */
    private fun copyAt(master: TaskEntity, anchor: Instant): TaskEntity? =
        advanced.at(master.id, wholeSecond(anchor))?.let { tasks.entity(it.copyId) }?.takeUnless { it.isDeleted }

    /** The series' occurrences from its anchor on, at most [maxOccurrences]. */
    private fun expandFrom(spec: RecurrenceSpec, maxOccurrences: Int): List<Instant> {
        val from = wholeSecond(spec.anchor)
        return RecurrenceExpander.expand(spec, ExpansionWindow(from = from, until = from + SERIES_LOOKAHEAD, maxOccurrences = maxOccurrences))
    }

    /**
     * The residue without the series' own lines, as a new resource must not
     * carry them. Lines inside a nested component (a `VALARM`'s `UID`) are its
     * own and stay.
     */
    private fun seriesFreeText(unknown: String?): String? {
        var depth = 0
        return unknown?.lines()?.filter { line ->
            when {
                line.startsWith("BEGIN:", ignoreCase = true) -> { depth++; true }
                line.startsWith("END:", ignoreCase = true) -> { depth--; true }
                else -> depth > 0 || (line.isNotBlank() && SERIES_LINES.none { line.startsWith(it, ignoreCase = true) })
            }
        }?.joinToString("\r\n")?.ifBlank { null }
    }

    /** Applies [write] to [override], or to a new one forked from [master] for [occurrenceStart]. */
    private fun writeInstance(master: TaskEntity, override: TaskEntity?, occurrenceStart: Instant, write: (TaskEntity) -> TaskEntity) {
        if (override != null) {
            tasks.update(write(override))
        } else {
            val (start, due) = occurrenceTimes(master, occurrenceStart)
            val id = tasks.insert(write(newOverride(master, master.id, occurrenceStart, start, due)))
            alarms.copyToTask(master.id, id, sameResource = true)
        }
        writes.onWritten(setOf(master.listId))
    }

    /**
     * A blank override row for one occurrence of [master]: same UID (that is what
     * makes it an override rather than a separate task), the series fields
     * stripped, and no `href`/`etag` because the server has never seen it.
     */
    private fun newOverride(
        master: TaskEntity,
        masterId: Long,
        occurrenceStart: Instant,
        start: Instant?,
        due: Instant?,
    ): TaskEntity = master.copy(
        id = 0,
        masterId = masterId,
        recurrenceId = occurrenceStart,
        dtstart = start,
        due = due,
        rrule = null,
        rdate = null,
        exdate = null,
        href = null,
        etag = null,
        // The series' own setting, not the occurrence's.
        unknownProperties = RepeatFromCompletion.withoutMarker(master.unknownProperties),
    )

    /**
     * Hard delete for a row no server knows about, tombstone for one that is
     * still owed to a collection — and an `EXDATE` when what is being deleted is
     * a single occurrence of a series.
     *
     * ⚠️ Removing an override does not delete the occurrence, it *un-overrides*
     * it: per RFC 5545 the master's `RRULE` regenerates it as a plain instance,
     * on the server and on every other client. The exception has to be written
     * down on the master, which is also what keeps the occurrence hidden in a
     * device-only list, where there is no tombstone to hide it.
     */
    override fun deleteTask(taskId: Long) {
        val current = tasks.entity(taskId) ?: return
        val listAccount = lists.entity(current.listId)?.accountId
        val masterId = current.masterId
        val occurrence = current.recurrenceId
        if (masterId != null && occurrence != null) {
            tasks.entity(masterId)?.let { master ->
                tasks.update(
                    TaskFormWriter.excepting(
                        master,
                        occurrence,
                        clock.now(),
                        zone(),
                        // A device-only list owes nobody a PUT.
                        dirty = listAccount != null,
                    ),
                )
            }
            // The master's EXDATE *is* the deletion, so the override has no job
            // left. Leaving a tombstone behind would upload a body with the
            // occurrence merely absent, which says the opposite.
            tasks.delete(taskId)
            writes.onWritten(setOf(current.listId))
            return
        }
        if (listAccount == null) tasks.delete(taskId) else tasks.markDeleted(taskId, clock.now())
        writes.onWritten(setOf(current.listId))
    }

    // --- whole-row writes, for the published provider --------------------------

    /** Inserts [entity] as it stands, for a client that wrote the row itself. */
    internal fun insertEntity(entity: TaskEntity): Long {
        if (lists.exists(entity.listId) == 0) throw TaskWriteFailedException("insert task: no list ${entity.listId}")
        return tasks.insert(entity).also { writes.onWritten(setOf(entity.listId)) }
    }

    /**
     * Writes [edited] over [current] under the rules [updateTask] and
     * [updateSeries] keep: a task moves lists through [TaskMove], an override
     * keeps its master's list and parent, and a series whose anchor or rule
     * changed drops the overrides it no longer generates.
     */
    internal fun replaceEntity(current: TaskEntity, edited: TaskEntity) {
        tx {
            val reshaped = current.masterId == null && current.recurrenceSpec() != null &&
                (edited.dtstart != current.dtstart || edited.due != current.due || edited.rrule != current.rrule)
            if (reshaped) tasks.overrides(current.id).forEach { tasks.delete(it.id) }
            when {
                current.masterId != null -> tasks.update(edited.copy(listId = current.listId, parentId = current.parentId))
                edited.listId != current.listId -> {
                    if (lists.exists(edited.listId) == 0) throw TaskWriteFailedException("move task: no list ${edited.listId}")
                    move(current, edited)
                }
                else -> saveRow(current, edited)
            }
        }
        writes.onWritten(setOf(current.listId, edited.listId))
    }

    /** Adds, changes or removes one reminder, and marks its task changed so the reminder syncs. */
    internal fun writeAlarm(taskId: Long, write: () -> Unit) {
        val task = tasks.entity(taskId) ?: throw TaskWriteFailedException("alarm on task $taskId")
        tx {
            write()
            tasks.update(task.copy(lastModified = clock.now(), isDirty = true))
        }
        writes.onWritten(setOf(task.listId))
    }

    override fun createLocalList(name: String, color: Int): Long =
        lists.insert(TaskListEntity(name = name.trim(), color = color))

    /**
     * ⚠️ Device-only lists. An account-backed collection is renamed through
     * [de.jeanlucmakiola.agendula.data.sync.RemoteLists], which sends
     * the PROPPATCH first and writes here only once the server has taken it.
     *
     * This used to set `is_dirty` for an account list instead, on the theory
     * that a later sync would push it. Nothing ever read that flag: the rename
     * never left the phone, and the next run that re-read the collection's
     * `displayname` quietly put the old name back.
     */
    override fun updateList(listId: Long, name: String, color: Int) {
        val current = lists.entity(listId) ?: throw TaskWriteFailedException("update list $listId")
        lists.update(current.copy(name = name.trim(), color = color))
    }

    override fun reorderLists(listIds: List<Long>) = tx {
        listIds.forEachIndexed { index, id -> lists.setSortOrder(id, index) }
    }

    /** `tasks.list_id` is `ON DELETE CASCADE`, so the list's tasks go with it. */
    override fun deleteList(listId: Long) = lists.delete(listId)

    // --- observation ----------------------------------------------------------

    override fun registerObserver(onChange: () -> Unit): AutoCloseable = observe(OBSERVED_TABLES, onChange)

    override fun registerTaskObserver(onChange: () -> Unit): AutoCloseable = observe(TASK_TABLES, onChange)

    private fun observe(tables: Array<String>, onChange: () -> Unit): AutoCloseable {
        val observer = object : InvalidationTracker.Observer(tables) {
            override fun onInvalidated(tables: Set<String>) = onChange()
        }
        database.invalidationTracker.addObserver(observer)
        return AutoCloseable { database.invalidationTracker.removeObserver(observer) }
    }

    private fun zone(): String = ZoneId.systemDefault().id
}
