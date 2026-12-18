package de.jeanlucmakiola.agendula.data.tasks

import android.util.Log
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.reminders.ReminderPlanner
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.reminders.ScheduledReminder
import de.jeanlucmakiola.floret.time.DayWindow
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SeriesCollapse
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskDetail
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskSorting
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.readsWeekStart
import de.jeanlucmakiola.agendula.domain.recurrence.RecurringScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Instant

@Singleton
class TasksRepositoryImpl @Inject constructor(
    private val dataSource: TasksDataSource,
    private val providerResolver: ProviderResolver,
    private val startupGate: StartupGate,
    private val settingsPrefs: SettingsPrefs,
    private val reminderScheduler: ReminderScheduler,
    @ApplicationScope private val appScope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : TasksRepository {

    override fun taskLists(): Flow<List<TaskList>> = observing {
        // The store read, auto mode and provider included: a switch meanwhile leaves the lists of the other.
        val store = providerResolver.active()
        dataSource.taskLists().also { lists -> if (providerResolver.active() == store) forgetGoneLists(store, lists) }
    }

    private val listsPrunedFor = AtomicReference<Pair<Pair<StorageMode, String?>, Set<Long>>?>(null)

    /**
     * Forgets the settings of [store]'s lists a read no longer found, once per
     * change of what it finds. A read finding no list proves nothing.
     */
    private fun forgetGoneLists(store: Pair<StorageMode, String?>, lists: List<TaskList>) {
        if (lists.isEmpty()) return
        val read = store to lists.mapTo(HashSet()) { it.id }
        if (listsPrunedFor.getAndSet(read) == read) return
        appScope.launch(io) {
            runCatching { settingsPrefs.forgetListsExcept(store.first, store.second, read.second) }
                .onFailure {
                    listsPrunedFor.compareAndSet(read, null)
                    Log.w(TAG, "Forgetting gone lists failed", it)
                }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun filteredTasks(filter: TaskFilter): Flow<FilteredTasks> = when (filter) {
        // A deleted filter shows nothing rather than failing the screen or widget on it.
        is TaskFilter.Saved -> settingsPrefs.savedFilter(filter.id)
            .flatMapLatest { saved ->
                if (saved == null) return@flatMapLatest flowOf(FilteredTasks(emptyList()))
                // Only a rule with weeks in it reloads when the week start moves; others never read it.
                val weekStarts = if (saved.rule.readsWeekStart) settingsPrefs.firstDayOfWeek else flowOf(DayOfWeek.MONDAY)
                weekStarts.flatMapLatest { weekStart ->
                    observing {
                        // A deleted list's id would otherwise leave the filter quietly empty.
                        val current = saved.withListsIn(dataSource.taskLists().mapTo(HashSet()) { it.id })
                        FilteredTasks(loadTasks(filter, current, weekStart), current)
                    }
                }
            }
        // Read as a saved filter's rule is, with the week start only when the rule has weeks in it.
        is TaskFilter.Matching -> (if (filter.rule.readsWeekStart) settingsPrefs.firstDayOfWeek else flowOf(DayOfWeek.MONDAY))
            .flatMapLatest { weekStart -> observing { FilteredTasks(loadTasks(filter, weekStart = weekStart)) } }
        else -> observing { FilteredTasks(loadTasks(filter)) }
    }

    override fun subtasks(parentId: Long): Flow<List<Task>> = observing {
        SeriesCollapse.visible(dataSource.subtasks(parentId))
            .filter { it.taskId != parentId }
            .sortedWith(TaskSorting.default())
    }

    override fun taskDetail(taskId: Long, occurrenceStart: Instant?): Flow<TaskDetail?> = observing {
        dataSource.task(taskId, occurrenceStart)?.let { task ->
            // A series' subtasks hang off its master, also when this occurrence is an override.
            val owner = task.seriesId ?: resolvedRow(task, taskId)
            TaskDetail(
                task = task,
                subtasks = SeriesCollapse.visible(dataSource.subtasks(owner)).filter { it.taskId != owner },
                parent = task.parentId?.takeIf { it > 0 }?.let { dataSource.task(it) },
            )
        }
    }

    /** [weekStart] is where [saved]'s weeks begin. */
    private fun loadTasks(filter: TaskFilter, saved: SavedFilter? = null, weekStart: DayOfWeek = DayOfWeek.MONDAY): List<Task> {
        val query = when (filter) {
            is TaskFilter.OfList -> TaskQuery(listId = filter.listId, includeCompleted = true)
            // Read completed tasks too, then let [TaskFiltering.matches] enforce each
            // smart list's own open/closed semantics. We over-read on purpose so a
            // parent's subtask-progress reflects ALL its children — completed ones
            // included — even on smart lists that hide completed tasks themselves.
            is TaskFilter.Smart -> TaskQuery(includeCompleted = true)
            // Same over-read as Smart: TaskQuery.listId only narrows to one list, so
            // several lists are read in full and membership is filtered in-memory.
            is TaskFilter.OfLists -> TaskQuery(includeCompleted = true)
            is TaskFilter.Tagged -> TaskQuery(includeCompleted = true)
            is TaskFilter.Saved -> TaskQuery(includeCompleted = true)
            is TaskFilter.DueOn -> TaskQuery(includeCompleted = true)
            is TaskFilter.Matching -> TaskQuery(includeCompleted = true)
        }
        val zone = ZoneId.systemDefault()
        val (todayStart, todayEnd) = DayWindow.today(Clock.System.now(), zone)
        val clock = if (saved != null || filter is TaskFilter.Matching) RuleClock(todayStart, todayEnd, zone, weekStart) else null
        val all = SeriesCollapse.visible(dataSource.tasks(query))
        // (done, total) of direct children per parent, over the unfiltered set.
        val progress: Map<Long, Pair<Int, Int>> = all
            .filter { (it.parentId ?: 0L) > 0L }
            .groupingBy { it.parentId!! }
            .fold(0 to 0) { (done, total), t ->
                (if (t.isCompleted) done + 1 else done) to (total + 1)
            }
        return all
            .filter { TaskFiltering.matches(it, filter, todayStart, todayEnd, saved, ruleClock = clock) }
            .map { task ->
                progress[task.taskId]?.let { (done, total) ->
                    task.copy(subtaskDone = done, subtaskTotal = total)
                } ?: task
            }
            .sortedWith(TaskSorting.default())
    }

    override suspend fun createTask(form: TaskForm): Long =
        withContext(io) {
            val settings = settingsPrefs.settings.first()
            val now = Clock.System.now().toEpochMilliseconds()
            val before = remindersBeforeSave(form, current = null, settings)
            val reminders = storedRemindersFor(form, current = null, settings, now)
            dataSource.insertTask(form, reminders.reminders)
                .also { id -> before?.let { remindPastOnSave(id, it, form, reminders.pastDefaults, settings) } }
        }

    override suspend fun verifyAlertArmed(taskId: Long, triggerAt: Long): Boolean =
        reminderScheduler.syncAndVerify(taskId, triggerAt)

    private fun storedRemindersFor(form: TaskForm, current: Task?, settings: Settings, now: Long): StoredReminders.ForSave =
        StoredReminders.forSave(form, current, settings, now, ZoneId.systemDefault())

    override suspend fun duplicateTask(taskId: Long, occurrenceStart: Instant?): Long =
        withContext(io) {
            val task = checkNotNull(dataSource.task(taskId, occurrenceStart)) { "Task $taskId is gone" }
            copyOf(task, task.parentId, depth = 0)
        }

    private fun copyOf(task: Task, parentId: Long?, depth: Int): Long {
        // In the same write as the copy: inserted first and given its reminders
        // after, a sync landing in between uploads the copy without them.
        val reminders = dataSource.reminders(task.taskId).orEmpty().map { it.lead }
        val id = dataSource.insertTask(
            TaskForm(
                title = task.title,
                listId = task.listId,
                description = task.description,
                start = task.formValueOf(TaskEnd.START),
                due = task.formValueOf(TaskEnd.DUE),
                isAllDay = task.isAllDay,
                untimed = task.untimed,
                priority = task.priority,
                parentId = parentId,
                location = task.location,
                url = task.url,
                tags = task.tags,
            ),
            reminders,
        )
        if (depth < MAX_COPY_DEPTH) {
            SeriesCollapse.visible(dataSource.subtasks(task.taskId))
                .filter { it.taskId != task.taskId && it.status != TaskStatus.CANCELLED }
                .forEach { copyOf(it, id, depth + 1) }
        }
        return id
    }

    override suspend fun remindersFor(taskId: Long): List<TaskReminder> =
        withContext(io) { runCatching { dataSource.reminders(taskId).orEmpty() }.getOrDefault(emptyList()) }

    override suspend fun setReminders(taskId: Long, reminders: List<TaskReminder>) =
        withContext(io) { dataSource.setReminders(taskId, reminders) }

    override suspend fun updateTask(
        taskId: Long,
        form: TaskForm,
        expectedLastModified: Instant?,
        occurrenceStart: Instant?,
        scope: RecurringScope,
    ) = withContext(io) {
        // Re-read just before writing: it settles the conflict check *and* tells
        // us which URI to write through.
        // An occurrence that is gone is not written through to its series.
        val current = dataSource.task(taskId, occurrenceStart)
            ?: if (occurrenceStart != null) throw TaskWriteFailedException("update task $taskId@$occurrenceStart: gone") else null
        // Conflict-safe overwrite: bail if the provider's last_modified moved
        // since the form captured it (external sync / another app). A null
        // baseline means "force / overwrite anyway".
        if (expectedLastModified != null) {
            val seen = current?.lastModified
            if (seen != null && seen != expectedLastModified) throw TaskConflictException(taskId)
        }
        val settings = settingsPrefs.settings.first()
        val now = Clock.System.now().toEpochMilliseconds()
        val stored = storedRemindersFor(form, current, settings, now)
        val reminders = stored.reminders
        val seriesId = current?.seriesId
        val occurrence = current?.occurrenceStart
        if (seriesId != null && occurrence != null) {
            when (scope) {
                RecurringScope.AllOccurrences -> {
                    dataSource.updateSeries(seriesId, occurrence, form, reminders)
                    return@withContext
                }
                RecurringScope.ThisAndFollowing -> {
                    dataSource.splitSeries(seriesId, occurrence, form, reminders)
                    return@withContext
                }
                RecurringScope.ThisOccurrence -> Unit
            }
        }
        // A recurring task's start/due are one occurrence's resolved times, so
        // writing them back to the task row would re-anchor the whole series.
        // Going through the occurrence forks an override instead, which takes
        // the reminders on its own row and leaves the series' alone.
        val instance = current?.takeIf { it.isRecurring }?.occurrenceStart
        if (instance == null) {
            // A task that could not be read has no baseline to tell its new reminders by.
            val before = current?.let { remindersBeforeSave(form, it, settings) }
            val row = resolvedRow(current, taskId)
            dataSource.updateTask(row, form, reminders)
            before?.let { remindPastOnSave(row, it, form, stored.pastDefaults, settings) }
        } else {
            dataSource.updateInstance(taskId, instance, form, reminders)
        }
    }

    override suspend fun setCancelled(taskId: Long, occurrenceStart: Instant?, cancelled: Boolean) =
        withContext(io) {
            if (occurrenceStart != null) dataSource.setCancelledInstance(taskId, occurrenceStart, cancelled)
            else dataSource.setCancelled(taskId, cancelled)
        }

    override suspend fun setCompleted(taskId: Long, occurrenceStart: Instant?, completed: Boolean) =
        withContext(io) {
            if (occurrenceStart != null) {
                dataSource.setCompletedInstance(taskId, occurrenceStart, completed)
            } else {
                dataSource.setCompleted(taskId, completed)
                // Done means done with the parts too; reopening leaves them as they are.
                if (completed) {
                    SeriesCollapse.visible(dataSource.subtasks(taskId))
                        .filter { it.taskId != taskId && !it.isClosed }
                        .forEach { sub ->
                            val occurrence = sub.occurrenceStart
                            if (occurrence != null) dataSource.setCompletedInstance(sub.taskId, occurrence, true)
                            else dataSource.setCompleted(sub.taskId, true)
                        }
                }
            }
        }

    override suspend fun deleteTask(taskId: Long, occurrenceStart: Instant?, scope: RecurringScope) =
        withContext(io) {
            val current = dataSource.task(taskId, occurrenceStart)
            // An occurrence that is gone leaves nothing to delete; its series stays.
            if (current == null && occurrenceStart != null) return@withContext
            val seriesId = current?.seriesId
            val occurrence = current?.occurrenceStart
            if (seriesId == null || occurrence == null) return@withContext dataSource.deleteWithSubtasks(resolvedRow(current, taskId))
            when (scope) {
                RecurringScope.ThisOccurrence ->
                    // An override row deletes itself into an EXDATE; a generated
                    // occurrence has no row to delete.
                    if (current.taskId != seriesId) dataSource.deleteOverride(current.taskId, occurrence)
                    else dataSource.deleteOccurrence(seriesId, occurrence)
                RecurringScope.ThisAndFollowing -> dataSource.deleteFollowing(seriesId, occurrence)
                RecurringScope.AllOccurrences -> dataSource.deleteWithSubtasks(seriesId)
            }
        }

    override suspend fun createLocalList(name: String, color: Int): Long =
        withContext(io) { dataSource.createLocalList(name, color) }

    override suspend fun updateList(listId: Long, name: String, color: Int) =
        withContext(io) { dataSource.updateList(listId, name, color) }

    override suspend fun deleteList(listId: Long) =
        withContext(io) {
            val store = providerResolver.mode()
            dataSource.deleteList(listId)
            runCatching { settingsPrefs.forgetDeletedLists(listOf(listId), store) }
                .onFailure { Log.w(TAG, "Forgetting a deleted list failed", it) }
            Unit
        }

    override suspend fun reorderLists(listIds: List<Long>) =
        withContext(io) { dataSource.reorderLists(listIds) }

    override fun supportsRepeatFromCompletion(): Boolean = providerResolver.mode() == StorageMode.OWN
    override fun supportsUntimedEnds(): Boolean = providerResolver.mode() == StorageMode.OWN

    override fun providerStatus(): ProviderStatus {
        // Our own store is always ready: it ships with the app, needs no provider
        // and no grant. The permission gate only ever applied to External mode —
        // now that is visibly true rather than a special case inside it.
        if (providerResolver.mode() == StorageMode.OWN) return ProviderStatus.READY
        val provider = providerResolver.resolve() ?: return ProviderStatus.NO_PROVIDER
        return if (providerResolver.hasPermission(provider)) ProviderStatus.READY
        else ProviderStatus.NEEDS_PERMISSION
    }

    /**
     * Emits an initial load, then re-loads on every store change. The observer
     * callback (main thread) only pokes a conflated channel; the actual blocking
     * query runs on [io].
     */
    private fun <T> observing(load: () -> T): Flow<T> = callbackFlow {
        // Nothing reads a store before the stored mode has landed and a v0.3.x
        // install has been imported — otherwise the first emission comes from the
        // wrong store, or from an empty one.
        startupGate.awaitReady()
        val ticks = Channel<Unit>(Channel.CONFLATED)
        val handle = dataSource.registerObserver { ticks.trySend(Unit) }
        ticks.trySend(Unit) // prime the initial emission
        val job = launch {
            ticks.consumeEach { send(load()) }
        }
        awaitClose {
            handle.close()
            job.cancel()
            ticks.close()
        }
    }.flowOn(io)

    /**
     * The row a read for [taskId] resolved to — a past occurrence the series moved
     * past is a task of its own — which is the one a write has to address.
     */
    private fun resolvedRow(resolved: Task?, taskId: Long): Long = resolved?.taskId ?: taskId

    /**
     * The reminders [current] (null: a new task) has before a save of [form],
     * past ones and defaults older than the task included; null when the save
     * rings nothing at once (#106) — as for a task that had a reminder go off
     * already: it rang for that, and moving an overdue task about is no news.
     */
    private fun remindersBeforeSave(form: TaskForm, current: Task?, settings: Settings): List<ScheduledReminder>? {
        if (!settings.ringsPastOnSave || form.rrule != null || (form.start == null && form.due == null)) return null
        if (current == null) return emptyList()
        if (current.isRecurring) return null
        return logFailure("Reading the reminders before a save failed") {
            val own = dataSource.reminders(current.taskId)
            val now = Clock.System.now().toEpochMilliseconds()
            val zone = ZoneId.systemDefault()
            if (ReminderPlanner.anyRung(current, own, settings, zone, now)) return null
            ReminderPlanner.triggers(current, own, settings, zone, sinceCreated = false)
        }
    }

    /**
     * Rings [taskId] for the reminders its save put at or before now that it
     * did not have [before], [pastDefaults] being the defaults it left out as
     * past. Worked out here, against the task as this save
     * left it, so a later save cannot change what this one rings; the ringing
     * itself runs off the save's path, which neither waits on a scheduler pass
     * nor fails with it.
     */
    private fun remindPastOnSave(
        taskId: Long,
        before: List<ScheduledReminder>,
        form: TaskForm,
        pastDefaults: List<TaskReminder>,
        settings: Settings,
    ) {
        logFailure("Ringing a reminder on save failed") {
            val zone = ZoneId.systemDefault()
            val saved = dataSource.task(taskId) ?: return@logFailure
            val after = ReminderPlanner.afterSave(saved, dataSource.reminders(taskId), pastDefaults, settings, zone, form.startsNow)
            val past = ReminderPlanner.pastOnSave(before, after, Clock.System.now().toEpochMilliseconds())
            if (past.isEmpty()) return@logFailure
            appScope.launch {
                logFailure("Ringing a reminder on save failed") { reminderScheduler.remindPastOnSave(taskId, past, pastDefaults, form.startsNow) }
            }
        }
    }

    private inline fun <T> logFailure(what: String, block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, what, e)
            null
        }

}

private const val TAG = "TasksRepository"

/** Subtask levels a duplicate follows; deeper than any real list, short of a cycle. */
private const val MAX_COPY_DEPTH = 8
