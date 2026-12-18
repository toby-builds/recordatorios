package de.jeanlucmakiola.agendula.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.DEFAULT_ALL_DAY_REMINDER_MINUTE
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.reminders.ReminderPlanner
import kotlinx.coroutines.CancellationException
import de.jeanlucmakiola.agendula.data.tasks.TaskConflictException
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskFormError
import de.jeanlucmakiola.agendula.domain.TaskFormField
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.ui.common.toLocalTime
import de.jeanlucmakiola.agendula.domain.TaskDates
import de.jeanlucmakiola.agendula.domain.calendarDate
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import de.jeanlucmakiola.agendula.domain.untimedWall
import de.jeanlucmakiola.agendula.ui.common.localToInstant
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.taskReminderDisplayOrder
import de.jeanlucmakiola.agendula.data.tasks.StoredReminders
import java.time.ZoneId
import de.jeanlucmakiola.agendula.domain.populatedFields
import de.jeanlucmakiola.agendula.domain.htmlToPlainText
import de.jeanlucmakiola.agendula.domain.looksLikeHtml
import de.jeanlucmakiola.agendula.domain.DefaultStartDate
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.dueWindows
import de.jeanlucmakiola.agendula.domain.showsIn
import de.jeanlucmakiola.floret.time.DayWindow
import de.jeanlucmakiola.agendula.domain.presetDue
import de.jeanlucmakiola.agendula.domain.appliedScope
import de.jeanlucmakiola.agendula.domain.datesForTimedDue
import de.jeanlucmakiola.agendula.domain.defaultTaskList
import de.jeanlucmakiola.agendula.domain.dueVerdict
import de.jeanlucmakiola.agendula.domain.listUniverse
import de.jeanlucmakiola.agendula.domain.openTaskDated
import de.jeanlucmakiola.agendula.domain.scopePreset
import de.jeanlucmakiola.agendula.domain.newTaskPreset
import de.jeanlucmakiola.agendula.domain.normalizeTags
import de.jeanlucmakiola.agendula.domain.tagsInUse
import de.jeanlucmakiola.agendula.domain.readableDescription
import de.jeanlucmakiola.agendula.domain.recurrence.RecurringScope
import de.jeanlucmakiola.agendula.domain.recurrence.RepeatFromCompletion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Editable form state for creating or editing a task. The screen renders these
 * fields and calls the `on*` setters; [save] validates, writes, re-syncs
 * reminders, and flips [TaskEditUiState.saved] for the screen to navigate back.
 */
data class TaskEditUiState(
    val loading: Boolean = true,
    val isNew: Boolean = true,
    val title: String = "",
    val description: String = "",
    /** The stored description when it was HTML, written back as-is unless its text is edited. */
    val descriptionHtml: String? = null,
    val listId: Long? = null,
    val start: Instant? = null,
    val due: Instant? = null,
    val isAllDay: Boolean = false,
    /** The end without a time beside a timed one; see [TaskEnd]. */
    val untimed: TaskEnd? = null,
    /** Whether the store keeps [untimed]; otherwise both ends have a time or neither does. */
    val untimedEnds: Boolean = true,
    /** How long the task takes, in minutes. Edited in the recordatorios form; carried through here so saving this screen keeps it. */
    val estimatedMinutes: Int? = null,
    val priority: Priority = Priority.NONE,
    val parentId: Long? = null,
    val percentComplete: Int? = null,
    val reminders: List<TaskReminder> = emptyList(),
    /** Whether the user added or removed a reminder; until then the defaults follow the form. */
    val remindersTouched: Boolean = false,
    /** Whether [reminders] are stored as they are — see [TaskForm.remindersChosen]. */
    val remindersChosen: Boolean = false,
    /** See [TaskForm.pastReminders]; gone once the user picks reminders. */
    val pastReminders: List<TaskReminder> = emptyList(),
    /** The time an all-day reminder without one of its own rings at. */
    val allDayMinuteOfDay: Int = DEFAULT_ALL_DAY_REMINDER_MINUTE,
    /** Set while the defaults being applied are the list's own rather than the general ones. */
    val listDefaultsHint: ListDefaultsHint? = null,
    val location: String = "",
    val url: String = "",
    val tags: List<String> = emptyList(),
    /** What is typed in the tag field and not added yet. Saving still takes it. */
    val tagDraft: String = "",
    /** Every tag already in use, for completing what the user types. */
    val tagSuggestions: List<String> = emptyList(),
    val rrule: String? = null,
    /** The next occurrence counts from completion rather than the schedule (#79). */
    val fromCompletionChoice: Boolean = false,
    /** [savesFromCompletion] as loaded. */
    val originalFromCompletion: Boolean = false,
    /** Whether the active store can repeat from completion. */
    val repeatFromAvailable: Boolean = false,
    /** The series has `RDATE`s, so it cannot repeat from completion. */
    val hasRecurrenceDates: Boolean = false,
    /** Editing one occurrence of a series: saving asks how far the edit reaches. */
    val isOccurrence: Boolean = false,
    /** The series' rule as loaded; a changed rule rules out "only this task". */
    val originalRule: String? = null,
    /** Something differs from what was loaded — back asks before discarding it. */
    val isDirty: Boolean = false,
    val lists: List<TaskList> = emptyList(),
    /** Top-level tasks in the current list this task can be filed under (reparent). */
    val parentCandidates: List<Task> = emptyList(),
    /** Optional sections currently shown (core Title / List / When are always on). */
    val visibleFields: Set<TaskFormField> = emptySet(),
    /** Optional sections still tucked behind "More fields". */
    val hiddenFields: List<TaskFormField> = emptyList(),
    val errors: Set<TaskFormError> = emptySet(),
    val saveFailed: Boolean = false,
    /** The task changed underneath us; the screen asks to overwrite or cancel. */
    val saveConflict: Boolean = false,
    val saved: Boolean = false,
    val alertNotArmed: Boolean = false,
    /** A fresh task whose title should take focus once the form shows. */
    val autofocusTitle: Boolean = false,
) {
    /** The currently-selected parent task, if this task is filed under one. */
    val parent: Task? get() = parentCandidates.firstOrNull { it.taskId == parentId }

    /** Lists a task can be saved into: read-only shares drop out, except the one it is already in. */
    val writableLists: List<TaskList> get() = lists.filter { it.acceptsWrites || it.id == listId }

    /** Whether the picker offers "Repeat from": see [RepeatFromCompletion.possible]. */
    val repeatFromOffered: Boolean
        get() = repeatFromAvailable && RepeatFromCompletion.possible(hasRecurrenceDates, isSubtask = parentId != null)

    /** [fromCompletionChoice] as it will be saved. */
    val savesFromCompletion: Boolean get() = rrule != null && fromCompletionChoice && repeatFromOffered

    val recurrenceChanged: Boolean
        get() = rrule != originalRule || savesFromCompletion != originalFromCompletion

    val dates: TaskDates get() = TaskDates(start, due, isAllDay, untimed)

    fun valueOf(end: TaskEnd): Instant? = dates.valueOf(end)

    /** Whether [end] carries a time of day, as opposed to a date alone. */
    fun hasTime(end: TaskEnd): Boolean = dates.hasTime(end)

    /**
     * [end] as a local date-time, for the picker to keep the other end on its
     * side of: a date without a time is the start of its day for a start, the
     * end of it for a due.
     */
    fun localValueOf(end: TaskEnd): LocalDateTime? {
        val value = valueOf(end) ?: return null
        if (hasTime(end)) return LocalDateTime.of(value.calendarDate(allDay = false), value.toLocalTime())
        return untimedWall(end, value.calendarDate(isAllDay))
    }
}

@HiltViewModel
class TaskEditViewModel @Inject constructor(
    private val repository: TasksRepository,
    private val settingsPrefs: SettingsPrefs,
) : ViewModel() {

    private val _state = MutableStateFlow(TaskEditUiState())
    val state: StateFlow<TaskEditUiState> = _state.asStateFlow()

    private var editingTaskId: Long? = null
    private var editingOccurrence: Instant? = null

    /** The form as loaded, to tell a real edit from an untouched one. */
    private var baseline: TaskForm? = null

    /**
     * Whether the form has already been populated. The host `LaunchedEffect`
     * re-fires whenever the composition restarts — an Activity recreation
     * (rotation, theme/font/display-size change, split-screen, unfolding) — while
     * this ViewModel survives on the nav back stack. Without this guard the
     * rebind would overwrite in-progress edits with the untouched provider row.
     */
    private var bound = false

    /** `last_modified` captured when the form loaded — the conflict-check baseline. */
    private var baselineLastModified: Instant? = null

    /** Sections shown by default (a setting); the rest unfold via [revealField]. */
    private var defaultFields: Set<TaskFormField> = emptySet()

    /** The start a new task was given by default, until the start is picked; null for an existing task. */
    private var defaultStart: DefaultStart? = null

    /** The settings as the form was bound, for the defaults an all-day switch swaps in. */
    private var settings: Settings = Settings()

    /** The reminders before the last all-day switch, and what it made of them. */
    private var lastSwitch: Pair<List<TaskReminder>, List<TaskReminder>>? = null

    /** The reminders the task was loaded with, and the dates it had then. */
    private var storedReminders: Set<TaskReminder> = emptySet()

    /** [storedReminders] as the task's current kind, timed or all-day. */
    private var loadedReminders: List<TaskReminder> = emptyList()
    private var loadedStart: Instant? = null
    private var loadedDue: Instant? = null
    private var loadedAllDay = false
    private var loadedUntimed: TaskEnd? = null

    /** Whether [loadedReminders] are all-day ones; a task without dates converts them once it gets one. */
    private var loadedKindAllDay = false

    /** The reminders the user picked before clearing the task's last date, until a date comes back. */
    private val setAside = mutableListOf<SetAside>()

    /**
     * Start a fresh task, optionally pre-selecting a list / parent. Added from a
     * saved filter or [presetSmartList], it takes the default due date where that
     * view still shows it, else a due date that keeps it there. Added within the
     * scope of view [scopeViewId], it also takes what keeps it in that scope (see
     * [scopePreset]). [presetDueTime] puts a time on [presetDueDate].
     */
    fun bindNew(
        presetListId: Long? = null,
        parentId: Long? = null,
        initialTitle: String? = null,
        presetTags: List<String> = emptyList(),
        presetFilterId: Long? = null,
        presetSmartList: SmartList? = null,
        presetDueDate: LocalDate? = null,
        presetRule: Rule? = null,
        scopeViewId: Long? = null,
        presetDueTime: LocalTime? = null,
    ) {
        if (bound) return
        bound = true
        editingTaskId = null
        setAside.clear()
        baselineLastModified = null
        viewModelScope.launch {
            val settings = settingsPrefs.settings.first()
            this@TaskEditViewModel.settings = settings
            defaultFields = settings.defaultEditFields
            val lists = runCatching { repository.taskLists().first() }.getOrElse { emptyList() }
            // A block's custom rules preset a new task as a saved filter with that rule does.
            val filter = presetFilterId?.let { settingsPrefs.savedFilter(it).first() }
                ?: presetRule?.let { SavedFilter(0, "", it) }
            val now = Clock.System.now()
            val today = now.calendarDate(allDay = false)
            val preset = filter?.newTaskPreset(today)
            val zone = ZoneId.systemDefault()
            val (todayStart, todayEnd) = DayWindow.today(now, zone)
            val upcomingEnd = settings.upcomingRange.end(now, zone)
            val ruleClock = RuleClock(todayStart, todayEnd, zone, settingsPrefs.firstDayOfWeek.first())
            val scope = scopeViewId?.let { id -> settingsPrefs.views.first().firstOrNull { it.id == id } }
                ?.appliedScope(lists.mapTo(HashSet()) { it.id })?.rule
            val scopePreset = scope.scopePreset(ruleClock)
            val presetDue = presetDueDate ?: preset?.dueDate ?: scopePreset.dueDate ?: presetSmartList?.dueWindows?.presetDue(today)
            val dates = if (presetDueDate != null && presetDueTime != null) {
                datesForTimedDue(presetDueDate, presetDueTime, settings.defaultStartDate, today, now, zone)
            } else {
                settings.defaultNewTaskDates(today, now, presetDue, subtask = parentId != null) { dates ->
                    // A day's list wants the task on that day, whatever the default due date.
                    if (presetDueDate != null) {
                        dates.due?.calendarDate(dates.isAllDay, zone) == presetDueDate
                    } else {
                        dates.showsIn(presetSmartList, filter, todayStart, todayEnd, upcomingEnd, ruleClock) &&
                            (scope == null || scope.dueVerdict(openTaskDated(dates.start, dates.due, dates.isAllDay), ruleClock) != false)
                    }
                }
            }
            // A read-only or vanished default — or a widget's preset list, if it was
            // since deleted or turned read-only — would give the task a list it
            // cannot be saved to.
            val writable = lists.filter { it.acceptsWrites }
            val defaultList = presetListId?.takeIf { id -> writable.any { it.id == id } }
                ?: scopePreset.listId?.takeIf { id -> writable.any { it.id == id } }
                ?: defaultTaskList(writable, settings.defaultListId, within = preset?.listIds?.takeIf { it.isNotEmpty() } ?: scope?.listUniverse().orEmpty())
            defaultStart = dates.start?.let { start ->
                DefaultStart(
                    at = start,
                    timed = !dates.isAllDay,
                    isNow = start == now,
                    followsDue = settings.defaultStartDate.takeIf { dates.due != null },
                )
            }
            _state.value = withFields(
                TaskEditUiState(
                    loading = false,
                    isNew = true,
                    autofocusTitle = settings.autofocusTitle,
                    allDayMinuteOfDay = settings.allDayReminderMinuteOfDay,
                    listId = defaultList,
                    start = dates.start,
                    due = dates.due,
                    isAllDay = dates.isAllDay,
                    untimedEnds = repository.supportsUntimedEnds(),
                    priority = maxOf(preset?.priority ?: Priority.NONE, scopePreset.priority),
                    parentId = parentId,
                    lists = lists,
                    repeatFromAvailable = repository.supportsRepeatFromCompletion(),
                    parentCandidates = loadParents(defaultList, selfId = null),
                    title = initialTitle.orEmpty(),
                    tags = (presetTags + preset?.tags.orEmpty() + scopePreset.tags).distinct(),
                ).withDefaultReminders(),
            ).also { baseline = it.toForm().copy(title = "") }
        }
    }

    /** Load an existing task for editing. */
    fun bindEdit(taskId: Long, occurrenceStart: Instant? = null) {
        if (bound && editingTaskId == taskId) return
        bound = true
        editingTaskId = taskId
        editingOccurrence = occurrenceStart
        defaultStart = null
        setAside.clear()
        viewModelScope.launch {
            val settings = settingsPrefs.settings.first()
            this@TaskEditViewModel.settings = settings
            defaultFields = settings.defaultEditFields
            val lists = runCatching { repository.taskLists().first() }.getOrElse { emptyList() }
            val task = runCatching { repository.taskDetail(taskId, occurrenceStart).first()?.task }.getOrNull()
            if (task == null) {
                _state.value = _state.value.copy(loading = false, lists = lists)
                return@launch
            }
            baselineLastModified = task.lastModified
            loadedReminders = repository.remindersFor(taskId).map { it.lead }.distinct()
            storedReminders = loadedReminders.toSet()
            loadedStart = task.formValueOf(TaskEnd.START)
            loadedDue = task.formValueOf(TaskEnd.DUE)
            loadedAllDay = task.isAllDay
            loadedUntimed = task.untimed
            loadedKindAllDay = task.isAllDay
            _state.value = withFields(
                TaskEditUiState(
                    loading = false,
                    isNew = false,
                    title = task.title,
                    description = task.description?.readableDescription().orEmpty(),
                    descriptionHtml = task.description?.takeIf { it.looksLikeHtml() },
                    listId = task.listId,
                    start = loadedStart,
                    due = loadedDue,
                    isAllDay = task.isAllDay,
                    untimed = task.untimed,
                    untimedEnds = repository.supportsUntimedEnds(),
                    estimatedMinutes = task.estimatedMinutes,
                    priority = task.priority,
                    parentId = task.parentId,
                    percentComplete = task.percentComplete,
                    reminders = loadedReminders
                        .sortedWith(taskReminderDisplayOrder(task.isAllDay, settings.allDayReminderMinuteOfDay)),
                    allDayMinuteOfDay = settings.allDayReminderMinuteOfDay,
                    location = task.location.orEmpty(),
                    url = task.url.orEmpty(),
                    tags = task.tags,
                    rrule = task.recurrenceRule,
                    originalRule = task.recurrenceRule,
                    fromCompletionChoice = task.repeatFromCompletion,
                    originalFromCompletion = task.repeatFromCompletion,
                    repeatFromAvailable = repository.supportsRepeatFromCompletion(),
                    hasRecurrenceDates = task.hasRecurrenceDates,
                    isOccurrence = task.isOccurrence,
                    lists = lists,
                    parentCandidates = loadParents(task.listId, selfId = taskId),
                ).let {
                    // Reminders stored on a task without dates can't ring; they don't come back with a date either.
                    if (it.hasDates) return@let it
                    loadedReminders = emptyList()
                    it.withoutReminders()
                },
            ).also { baseline = it.toForm() }
            editingOccurrence = task.occurrenceStart
        }
    }

    /**
     * Tasks the edited task can be filed under: active, top-level tasks in
     * [listId], minus the task itself (a task can't parent itself). Restricting to
     * top-level keeps the hierarchy one level deep (matching the detail screen),
     * and to active so you don't file work under something already done/cancelled.
     */
    private suspend fun loadParents(listId: Long?, selfId: Long?): List<Task> {
        if (listId == null) return emptyList()
        val tasks = runCatching { repository.tasks(TaskFilter.OfList(listId)).first() }.getOrElse { emptyList() }
        return tasks.filter { !it.isClosed && !it.isSubtask && it.taskId != selfId }
    }

    private var suggestionsRequested = false

    /** Tags on open tasks, read once the user starts typing one rather than on every bind. */
    private fun loadTagSuggestions() {
        if (suggestionsRequested) return
        suggestionsRequested = true
        viewModelScope.launch {
            val tasks = runCatching { repository.tasks(TaskFilter.Smart(SmartList.ALL)).first() }.getOrElse { emptyList() }
            _state.value = _state.value.copy(tagSuggestions = tagsInUse(tasks))
        }
    }

    /** Reveal an optional section (one tap from the "More fields" picker). */
    fun revealField(field: TaskFormField) = update {
        val visible = it.visibleFields + field
        it.copy(visibleFields = visible, hiddenFields = hiddenOf(visible))
    }

    /**
     * Resolve which optional sections are visible: the default set, plus any
     * field that already carries a value (so editing never hides real data).
     */
    private fun withFields(state: TaskEditUiState): TaskEditUiState {
        val visible = defaultFields + state.toForm().populatedFields() +
            setOfNotNull(TaskFormField.Reminder.takeIf { state.listDefaultsHint != null })
        return state.copy(visibleFields = visible, hiddenFields = hiddenOf(visible))
    }

    private fun hiddenOf(visible: Set<TaskFormField>): List<TaskFormField> =
        TaskFormField.entries.filterNot { it in visible }

    fun onTitleChange(value: String) = update { it.copy(title = value, errors = emptySet()) }
    fun onDescriptionChange(value: String) = update { it.copy(description = value) }

    /** Switching list invalidates the parent (it lived in the old list); reload candidates. */
    fun onListChange(listId: Long) {
        if (_state.value.listId == listId) return // re-picking the same list keeps the parent
        update { it.copy(listId = listId, parentId = null, errors = emptySet()).withDatedReminders() }
        viewModelScope.launch {
            val candidates = loadParents(listId, selfId = editingTaskId)
            update { it.copy(parentCandidates = candidates) }
        }
    }

    fun onStartChange(value: Instant?) = onValueChange(TaskEnd.START, value)

    fun onDueChange(value: Instant?) = onValueChange(TaskEnd.DUE, value)

    fun onAlertWhenChange(date: LocalDate, time: LocalTime) {
        onWhenChange(TaskEnd.DUE, date, time)
        update { it.copy(reminders = listOf(TaskReminder(0, fromStart = false)),
            remindersTouched = true, remindersChosen = true, pastReminders = emptyList(), listDefaultsHint = null) }
    }


    /**
     * [end] set to [value] in the form's current kind, or cleared. Clearing the
     * timed end leaves the other one alone without a time, which is all-day.
     */
    private fun onValueChange(end: TaskEnd, value: Instant?) = update { s ->
        if (end == TaskEnd.START) defaultStart = null
        val withValue = if (end == TaskEnd.START) s.copy(start = value) else s.copy(due = value)
        val loneUntimed = value == null && s.untimed == end.other
        if (loneUntimed) {
            val date = checkNotNull(s.valueOf(end.other)).calendarDate(allDay = false)
            val allDay = withValue.copy(isAllDay = true, untimed = null).let {
                if (end.other == TaskEnd.START) it.copy(start = allDayInstantOf(date)) else it.copy(due = allDayInstantOf(date))
            }
            return@update switchedKind(s, allDay)
        }
        val next = withValue.copy(untimed = s.untimed.takeUnless { it == end && value == null })
        next.withDatedReminders(lostDates = s.hasDates && !next.hasDates)
    }

    /**
     * Sets [end] to [date] at [time], or to the date alone when [time] is null
     * (#101). With the other end also without a time, or a store that cannot
     * keep one end apart, that makes the whole task all-day; a time on one end
     * of an all-day task leaves the other end's date without one, or, where the
     * store cannot keep that, gives it the same time.
     */
    fun onWhenChange(end: TaskEnd, date: LocalDate, time: LocalTime?) = update { s ->
        val other = end.other
        val otherValue = s.valueOf(other)
        // A new task's untouched "now" start goes along with a due picked without a time.
        val otherFollows = end == TaskEnd.DUE && defaultStart?.timed == true
        val follow = defaultStart?.followsDue.takeIf { end == TaskEnd.DUE }
        if (end == TaskEnd.START) defaultStart = null
        val allDay = time == null && (otherValue == null || !s.hasTime(other) || !s.untimedEnds || otherFollows)
        val value = when {
            time != null -> localToInstant(date, time)
            allDay -> allDayInstantOf(date)
            else -> untimedInstantOf(end, date)
        }
        val otherNext = otherValue?.let { at ->
            when {
                allDay == s.isAllDay -> at
                allDay -> allDayInstantOf(at.calendarDate(allDay = false))
                s.untimedEnds -> untimedInstantOf(other, at.calendarDate(allDay = true))
                else -> localToInstant(at.calendarDate(allDay = true), checkNotNull(time))
            }
        }
        val untimed = when {
            allDay -> null
            time == null -> end
            s.isAllDay -> other.takeIf { otherValue != null && s.untimedEnds }
            else -> s.untimed.takeUnless { e -> e == end }
        }
        val followed = follow?.takeIf { allDay }?.dateFor(date, LocalDate.now())?.let(::allDayInstantOf)
        val next = s.copy(
            start = if (end == TaskEnd.START) value else followed ?: otherNext,
            due = if (end == TaskEnd.DUE) value else otherNext,
            isAllDay = allDay,
            untimed = untimed,
        )
        if (allDay == s.isAllDay) next.withDatedReminders() else switchedKind(s, next)
    }
    /** [switched], [it] made all-day or timed, with its reminders made the new kind. */
    private fun switchedKind(it: TaskEditUiState, switched: TaskEditUiState): TaskEditUiState {
        if (!it.remindersTouched) {
            val before = loadedReminders
            val next = switched.withDatedReminders()
            // The loaded reminders only change kind on a dated task; the list's defaults swapped in show the hint.
            val swapped = before.isNotEmpty() && loadedReminders !== before &&
                StoredReminders.keptAcrossSwitch(before, switched.toForm(), settings) == null
            return if (swapped && next.listDefaultsHint == null) {
                next.withListHint(applied = true, wanted = emptyList())
            } else {
                next
            }
        }
        return switched.copy(reminders = carried(it.reminders, switched).sortedForDisplay(switched))
    }

    /** [reminders] as [switched]'s kind; straight back after a switch, the ones before it. */
    private fun carried(reminders: List<TaskReminder>, switched: TaskEditUiState): List<TaskReminder> {
        val previous = lastSwitch
        val carried = if (previous != null && previous.second == reminders) {
            previous.first
        } else {
            switchedFor(reminders, switched)
        }
        lastSwitch = reminders to carried
        return carried
    }

    /** [reminders] made [state]'s kind, timed or all-day. */
    private fun switchedFor(reminders: List<TaskReminder>, state: TaskEditUiState): List<TaskReminder> =
        StoredReminders.switched(reminders, state.toForm(), settings, nowMillis(), ZoneId.systemDefault())

    /**
     * [withDefaultReminders] for a task that may have lost its dates: with none
     * left its reminders have nothing to count from and go (#159). Those the user
     * picked are set aside when the last date goes and come back with the next
     * one; untouched ones come back from [loadedReminders] anyway. Reminders
     * picked while the task has no date stay, for the form to point out.
     */
    private fun TaskEditUiState.withDatedReminders(lostDates: Boolean = false): TaskEditUiState {
        if (!hasDates) {
            if (!remindersTouched) return if (reminders.isEmpty()) this else withoutReminders()
            if (!lostDates || reminders.isEmpty()) return this
            setAside += SetAside(reminders, isAllDay)
            return withoutReminders()
        }
        if (loadedKindAllDay != isAllDay) {
            loadedReminders = carried(loadedReminders, this)
            loadedKindAllDay = isAllDay
        }
        if (setAside.isEmpty()) return withDefaultReminders()
        val restored = setAside.flatMap { if (it.allDay == isAllDay) it.reminders else switchedFor(it.reminders, this) }
        setAside.clear()
        return copy(reminders = (reminders + restored).distinct().sortedForDisplay(this), remindersChosen = true)
    }

    /**
     * The reminders the task will be saved with while the user has not
     * touched them: those it was loaded with, plus the defaults of the dates
     * it has gained — all of them, for a new task. Shown so they are noted
     * before saving rather than added unseen.
     */
    private fun TaskEditUiState.withDefaultReminders(): TaskEditUiState {
        if (remindersTouched) return this
        val defaulted = StoredReminders.defaulted(
            savedForm().copy(reminders = loadedReminders),
            loadedStart,
            loadedDue,
            loadedAllDay,
            settings,
            nowMillis(),
            ZoneId.systemDefault(),
            loadedUntimed,
        )
        val reminders = defaulted.reminders.sortedForDisplay(this)
        val visible = if (reminders.isEmpty()) visibleFields else visibleFields + TaskFormField.Reminder
        return copy(
            reminders = reminders,
            pastReminders = defaulted.past,
            // A new task's, or defaults added to the ones it had: stored as shown.
            remindersChosen = isNew || reminders.toSet() != storedReminders,
            visibleFields = visible,
            hiddenFields = hiddenOf(visible),
        ).withListHint(defaulted.applied, loadedReminders)
    }

    /**
     * Sets [TaskEditUiState.listDefaultsHint] for defaults just applied over [wanted]
     * (see [listDefaultsHint]), unfolding the reminders so the hint shows.
     */
    private fun TaskEditUiState.withListHint(applied: Boolean, wanted: List<TaskReminder>): TaskEditUiState {
        val hint = listDefaultsHint(
            listName = lists.firstOrNull { it.id == listId }?.name,
            ownDefaults = listId?.let { settings.hasOwnReminders(it, isAllDay) } == true,
            applied = applied,
            wanted = wanted,
            result = reminders,
        )
        if (hint == null) return copy(listDefaultsHint = null)
        val visible = visibleFields + TaskFormField.Reminder
        return copy(listDefaultsHint = hint, visibleFields = visible, hiddenFields = hiddenOf(visible))
    }

    internal fun reminderPreview(state: TaskEditUiState): ReminderPreview {
        if (!settings.remindersEnabled) return ReminderPreview.Off
        if (state.start == null && state.due == null) return ReminderPreview.None
        val now = nowMillis()
        val zone = ZoneId.systemDefault()
        val next = state.reminders.asSequence().map {
            ReminderPlanner.ringsAt(state.dates, it.fromStart, it.minutesBefore, state.allDayMinuteOfDay, zone)
        }.filter { it > now }.minOrNull()
        return if (next != null) ReminderPreview.Upcoming(next)
        else if (state.reminders.isNotEmpty() || state.pastReminders.isNotEmpty()) ReminderPreview.Past
        else ReminderPreview.None
    }

    private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()

    /** [toForm] with [TaskForm.startsNow] when the start is still the default "now". */
    private fun TaskEditUiState.savedForm(): TaskForm = toForm().let { form ->
        val nowStart = defaultStart?.takeIf { it.isNow }?.at
        form.copy(startsNow = nowStart != null && !form.isAllDay && form.start == nowStart)
    }
    fun onPriorityChange(value: Priority) = update { it.copy(priority = value) }
    fun onPercentChange(value: Int?) = update { it.copy(percentComplete = value?.coerceIn(0, 100)) }
    fun onParentChange(parentId: Long?) = update { it.copy(parentId = parentId) }
    fun addReminder(reminder: TaskReminder) = update {
        it.copy(
            reminders = (it.reminders + reminder).distinct().sortedForDisplay(it),
            remindersTouched = true,
            remindersChosen = true,
            pastReminders = emptyList(),
            listDefaultsHint = null,
            errors = emptySet(),
        )
    }
    fun removeReminder(reminder: TaskReminder) = update {
        it.copy(
            reminders = it.reminders - reminder,
            remindersTouched = true,
            remindersChosen = true,
            pastReminders = emptyList(),
            listDefaultsHint = null,
        )
    }
    fun onLocationChange(value: String) = update { it.copy(location = value) }
    fun onUrlChange(value: String) = update { it.copy(url = value) }
    fun addTag(name: String) = update { it.copy(tags = normalizeTags(it.tags + name), tagDraft = "") }

    /** A typed comma adds what came before it. */
    fun onTagDraftChange(value: String) {
        loadTagSuggestions()
        update {
            if (',' in value) it.copy(tags = it.withDraft(value), tagDraft = "") else it.copy(tagDraft = value)
        }
    }

    fun commitTagDraft() = update { it.copy(tags = it.withDraft(it.tagDraft), tagDraft = "") }
    fun removeTag(name: String) = update { it.copy(tags = it.tags - name) }
    /** "Does not repeat" also forgets "Repeat from", so a rule picked after it starts from the schedule. */
    fun onRecurrenceChange(rrule: String?) = update {
        it.copy(rrule = rrule, fromCompletionChoice = rrule != null && it.fromCompletionChoice, errors = emptySet())
    }
    fun onRepeatFromCompletionChange(value: Boolean) = update { it.copy(fromCompletionChoice = value) }

    /** Dismiss the conflict prompt without saving (the user keeps editing). */
    fun dismissConflict() = update { it.copy(saveConflict = false) }

    /** Whether saving needs the "this / following / all" choice first. */
    fun needsScope(): Boolean {
        val current = _state.value
        return !current.isNew && current.isOccurrence && current.toForm().validate().isEmpty()
    }

    /**
     * [force] = overwrite even if the task changed since it loaded (conflict prompt).
     * [scope] only matters when editing one occurrence of a series.
     */
    fun save(force: Boolean = false, scope: RecurringScope = lastScope) {
        lastScope = scope
        val current = _state.value
        val upcoming = reminderPreview(current) as? ReminderPreview.Upcoming
        val form = current.savedForm()
        val errors = form.validate()
        if (errors.isNotEmpty()) {
            _state.value = current.copy(errors = errors)
            return
        }
        viewModelScope.launch {
            runCatching {
                val id = editingTaskId
                if (id == null) {
                    // ⚠️ Remembered. A second Save on this screen would otherwise
                    // take the create path again and write a second task —
                    // whatever sent the user back to it.
                    editingTaskId = repository.createTask(form)
                } else {
                    repository.updateTask(
                        taskId = id,
                        form = form,
                        expectedLastModified = if (force) null else baselineLastModified,
                        occurrenceStart = editingOccurrence,
                        scope = scope,
                    )
                }
            }.onSuccess {
                val id = editingTaskId
                val fallsInWindow = upcoming != null && upcoming.atMillis - nowMillis() <= ReminderPlanner.WINDOW_MS
                val armed = if (id != null && upcoming != null && fallsInWindow && !current.isOccurrence && current.rrule == null) {
                    try {
                        repository.verifyAlertArmed(id, upcoming.atMillis)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                } else true
                _state.value = _state.value.copy(saved = armed, alertNotArmed = !armed, saveFailed = false, saveConflict = false)
            }.onFailure { error ->
                _state.value = if (error is TaskConflictException) {
                    _state.value.copy(saveConflict = true, saveFailed = false)
                } else {
                    _state.value.copy(saveFailed = true)
                }
            }
        }
    }

    fun dismissAlertNotArmed() {
        _state.value = _state.value.copy(alertNotArmed = false, saved = true)
    }

    private var lastScope: RecurringScope = RecurringScope.ThisOccurrence

    private inline fun update(block: (TaskEditUiState) -> TaskEditUiState) {
        val next = block(_state.value)
        _state.value = next.copy(isDirty = baseline != null && next.toForm() != baseline)
    }
}

/** The order the editor lists [state]'s reminders in. */
private fun List<TaskReminder>.sortedForDisplay(state: TaskEditUiState): List<TaskReminder> =
    sortedWith(taskReminderDisplayOrder(state.isAllDay, state.allDayMinuteOfDay))

private val TaskEditUiState.hasDates: Boolean get() = start != null || due != null

/** No reminders shown; saved, the task keeps none of its own without turning reminders off. */
private fun TaskEditUiState.withoutReminders(): TaskEditUiState =
    copy(reminders = emptyList(), remindersChosen = false, pastReminders = emptyList(), listDefaultsHint = null)

/** Reminders put away while the task has no date, as the kind they were picked in. */
private class SetAside(val reminders: List<TaskReminder>, val allDay: Boolean)

/**
 * A new task's default start [at]: [timed], a due picked without a time takes
 * it along (#101); [isNow], no default from it rings on save (see
 * [TaskForm.startsNow]); [followsDue], it keeps counting from the due (#107).
 */
private class DefaultStart(val at: Instant, val timed: Boolean, val isNow: Boolean, val followsDue: DefaultStartDate?)

/** Snapshot the editable state as a validated [TaskForm]. */
private fun TaskEditUiState.toForm(): TaskForm = TaskForm(
    title = title,
    listId = listId ?: 0L,
    description = descriptionHtml?.takeIf { it.htmlToPlainText() == description } ?: description.ifBlank { null },
    start = start,
    due = due,
    isAllDay = isAllDay,
    untimed = untimed,
    estimatedMinutes = estimatedMinutes,
    priority = priority,
    parentId = parentId,
    percentComplete = percentComplete,
    reminders = reminders,
    remindersChosen = remindersChosen,
    pastReminders = pastReminders,
    location = location.ifBlank { null },
    url = url.ifBlank { null },
    tags = withDraft(tagDraft),
    rrule = rrule,
    repeatFromCompletion = savesFromCompletion,
)

private fun TaskEditUiState.withDraft(draft: String): List<String> = normalizeTags(tags + draft.split(','))

internal sealed interface ReminderPreview {
    data object Off : ReminderPreview
    data object None : ReminderPreview
    data object Past : ReminderPreview
    data class Upcoming(val atMillis: Long) : ReminderPreview
}
