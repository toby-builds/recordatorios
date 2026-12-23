package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.domain.DefaultDueDate
import de.jeanlucmakiola.agendula.domain.DefaultStartDate
import de.jeanlucmakiola.agendula.domain.NewTaskDates
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.NewTaskOrigin
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.dueWindows
import de.jeanlucmakiola.agendula.domain.newTaskPreset
import de.jeanlucmakiola.agendula.domain.presetDue
import de.jeanlucmakiola.agendula.domain.showsIn
import de.jeanlucmakiola.floret.quickadd.QuickAddParse
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.quickAddDates
import de.jeanlucmakiola.agendula.domain.QuickAddDateSets
import de.jeanlucmakiola.agendula.domain.defaultTaskList
import de.jeanlucmakiola.agendula.domain.dueVerdict
import de.jeanlucmakiola.agendula.domain.listUniverse
import de.jeanlucmakiola.agendula.domain.openTaskDated
import de.jeanlucmakiola.agendula.domain.scopePreset
import de.jeanlucmakiola.agendula.domain.localeWeekStart
import de.jeanlucmakiola.agendula.domain.newTaskDates
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.calendarDate
import de.jeanlucmakiola.agendula.domain.TaskFormField
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.DAY_MINUTES
import de.jeanlucmakiola.agendula.domain.MIN_ALL_DAY_LEAD
import de.jeanlucmakiola.agendula.domain.TaskGroupKey
import de.jeanlucmakiola.agendula.domain.TaskGrouping
import de.jeanlucmakiola.agendula.domain.TaskSection
import de.jeanlucmakiola.agendula.domain.groupingKey
import de.jeanlucmakiola.agendula.domain.asTaskReminder
import de.jeanlucmakiola.agendula.domain.asReminderLead
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSortOrder
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.UpcomingRange
import de.jeanlucmakiola.agendula.domain.DefaultStartDestination
import de.jeanlucmakiola.agendula.domain.StartDestination
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.withHomeFirst
import de.jeanlucmakiola.agendula.domain.withinUpcoming
import de.jeanlucmakiola.floret.prefs.ActionStyle
import de.jeanlucmakiola.floret.prefs.AppearancePrefs
import de.jeanlucmakiola.floret.prefs.LayoutDensity
import de.jeanlucmakiola.floret.prefs.ThemeMode
import de.jeanlucmakiola.floret.prefs.get
import de.jeanlucmakiola.floret.prefs.set
import de.jeanlucmakiola.floret.reminders.ReminderLead
import de.jeanlucmakiola.floret.reminders.ReminderOverride
import de.jeanlucmakiola.floret.reminders.ReminderOverrideCodec
import de.jeanlucmakiola.floret.reminders.applyReminderOverride
import de.jeanlucmakiola.floret.reminders.normalizeReminders
import de.jeanlucmakiola.floret.reminders.reminderLeadsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Instant

/** Clock convention: AUTO follows the device's 24-hour switch. */
enum class TimeFormatPref { AUTO, TWELVE_HOUR, TWENTY_FOUR_HOUR }

fun TimeFormatPref.is24Hour(systemIs24Hour: Boolean): Boolean = when (this) {
    TimeFormatPref.AUTO -> systemIs24Hour
    TimeFormatPref.TWELVE_HOUR -> false
    TimeFormatPref.TWENTY_FOUR_HOUR -> true
}

/** What [Settings.viewOf] shows of a view's tasks, and whether the Upcoming range left some out. */
data class SmartView(val tasks: List<Task>, val hiddenByRange: Boolean)

/** A list's own take on [Settings.persistentReminders]; [INHERIT] follows the app setting. */
enum class ListPersistence { INHERIT, ALWAYS, NEVER }

/** How much of a task's description a due reminder shows when expanded. */
enum class ReminderDescription { HIDDEN, SHORT, FULL }

const val DEFAULT_SNOOZE_MINUTES = 10
/** Done starts folded away, to keep the open tasks in focus. */
val DEFAULT_COLLAPSED_GROUPS: Set<String> = setOf(TaskGroupKey.Section(TaskSection.COMPLETED).id)

/** The snooze lengths Settings offers. */
val SNOOZE_PRESETS = listOf(5, 10, 15, 30, 60)

/** Minutes between background syncs; 0 = only when asked. */
const val DEFAULT_SYNC_INTERVAL_MINUTES = 240

/** The sync intervals Settings offers; 15 minutes is WorkManager's floor. */
val SYNC_INTERVAL_PRESETS = listOf(15, 30, 60, 120, 240, 720, 1_440, 0)

/** 09:00. */
const val DEFAULT_ALL_DAY_REMINDER_MINUTE = 9 * 60

/** 08:00. */
val DEFAULT_OVERDUE_DIGEST_TIMES = listOf(8 * 60)

data class Settings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    /** How tightly rows and tiles pack. */
    val density: LayoutDensity = LayoutDensity.COMFORTABLE,
    /** Plain icons or expressive shapes for header and top-bar actions (#118). */
    val actionStyle: ActionStyle = ActionStyle.ICONS,
    /** Stops looping animations; the system "Remove animations" does so regardless (#157). */
    val reduceMotion: Boolean = false,
    /** The list a new task defaults to; `null` = first available. */
    val defaultListId: Long? = null,
    /** Default reminders (0 before due = at due time); empty = none. */
    val defaultReminders: List<ReminderLead> = listOf(ReminderLead(0)),
    /**
     * Default reminders for all-day tasks, each naming its day and time (see
     * [TaskReminder.allDay], #189); a whole-day lead rings at [allDayReminderMinuteOfDay].
     */
    val defaultAllDayReminders: List<ReminderLead> = listOf(ReminderLead(0)),
    /**
     * Local time (minutes from midnight) of an all-day reminder that names none,
     * and the time a new all-day default starts with.
     */
    val allDayReminderMinuteOfDay: Int = DEFAULT_ALL_DAY_REMINDER_MINUTE,
    /** Master switch for due reminders; off clears every scheduled alarm. */
    val remindersEnabled: Boolean = true,
    /** Ring at once when a save puts a task's reminder in the past, instead of leaving it out (#106). */
    val remindPastOnSave: Boolean = false,
    /** Whether the inline "add a subtask" row shows on expanded task-list groups. */
    val showAddSubtaskRow: Boolean = true,
    /**
     * Add affordance for a list: `false` = the floating "New task" button (opens
     * the editor); `true` = a quick-add bar pinned to the bottom of a real list.
     * Smart lists always use the button (they have no single list to add into).
     */
    val bottomAddBar: Boolean = false,
    /**
     * Per-list overrides of [defaultReminders]: a list present in the map
     * overrides the global default (an empty list = no reminder); absent =
     * inherit.
     */
    val perListReminderOverride: Map<Long, List<ReminderLead>> = emptyMap(),
    /** Per-list overrides of [defaultAllDayReminders], same shape as [perListReminderOverride]. */
    val perListAllDayReminderOverride: Map<Long, List<ReminderLead>> = emptyMap(),
    /** Optional edit-form fields shown by default; the rest sit behind "More fields". */
    val defaultEditFields: Set<TaskFormField> = emptySet(),
    /** The sort of every view without one of its own in [sorts]. */
    val defaultSort: TaskSort = TaskSort(),
    /** How long a reminder's "Snooze" action puts it off. */
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val reminderDescription: ReminderDescription = ReminderDescription.SHORT,
    /** A swiped-away reminder comes straight back until the task is done or snoozed. */
    val persistentReminders: Boolean = false,
    /** Lists of the current store that override [persistentReminders]; [ListPersistence.INHERIT] is never stored. */
    val perListPersistentReminders: Map<Long, ListPersistence> = emptyMap(),
    val timeFormat: TimeFormatPref = TimeFormatPref.AUTO,
    /** The first day of the week; `null` follows the locale. */
    val weekStart: DayOfWeek? = null,
    /** Put the cursor in the title (and raise the keyboard) when a new task opens. */
    val autofocusTitle: Boolean = true,
    /** Minutes between background syncs of every account; 0 = manual only. */
    val syncIntervalMinutes: Int = DEFAULT_SYNC_INTERVAL_MINUTES,
    /** Take server changes by push when a UnifiedPush distributor is installed. */
    val pushEnabled: Boolean = true,
    /** Lists of the current store whose tasks the smart lists (and their counts) leave out. */
    val hiddenFromSmartLists: Set<Long> = emptySet(),
    /** The due date a new task's form starts with. */
    val defaultDueDate: DefaultDueDate = DefaultDueDate.NONE,
    /** The start date a new task's form starts with. */
    val defaultStartDate: DefaultStartDate = DefaultStartDate.NONE,
    /** What a single date typed into quick add sets. */
    val quickAddDateSets: QuickAddDateSets = QuickAddDateSets.DUE,
    /** Ids of the task-list groups folded away ([TaskGroupKey.id]); Done starts folded. */
    val collapsedGroups: Set<String> = DEFAULT_COLLAPSED_GROUPS,
    /** Each view's chosen grouping, keyed by [groupingKey]; absent = [TaskGrouping.DUE]. */
    val groupings: Map<String, TaskGrouping> = emptyMap(),
    /** Each view's own sort, keyed by [groupingKey]; absent = [defaultSort]. */
    val sorts: Map<String, TaskSort> = emptyMap(),
    /** How far ahead the Upcoming smart list reaches. */
    val upcomingRange: UpcomingRange = UpcomingRange.ALL,
    /** A daily notification listing the overdue tasks (#197). */
    val overdueDigestEnabled: Boolean = false,
    /** When the overdue digest goes out, as minutes from midnight, ascending. */
    val overdueDigestTimes: List<Int> = DEFAULT_OVERDUE_DIGEST_TIMES,
) {
    /** The first day of the week, the locale's when none is set. */
    val effectiveWeekStart: DayOfWeek get() = weekStart ?: localeWeekStart()

    /** Whether a save rings the reminders it puts in the past (#106). */
    val ringsPastOnSave: Boolean get() = remindersEnabled && remindPastOnSave

    fun groupingFor(filter: TaskFilter): TaskGrouping =
        filter.groupingKey()?.let { groupings[it] } ?: TaskGrouping.DUE

    /** [filter]'s own sort; `null` when it follows [defaultSort]. */
    fun ownSortFor(filter: TaskFilter): TaskSort? = filter.groupingKey()?.let { sorts[it] }

    fun sortFor(filter: TaskFilter): TaskSort = ownSortFor(filter) ?: defaultSort

    /**
     * [tasks] as [filter] shows them: a smart list drops the lists kept out of it,
     * and Upcoming whatever is due past [upcomingRange].
     */
    fun visibleIn(
        filter: TaskFilter,
        tasks: List<Task>,
        now: Instant = Clock.System.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Task> = viewOf(filter, tasks, now, zone).tasks

    /** [visibleIn], and whether [upcomingRange] kept any of [tasks] out, in one pass. */
    fun viewOf(
        filter: TaskFilter,
        tasks: List<Task>,
        now: Instant = Clock.System.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): SmartView {
        // A day of the week strip leaves out the same lists as the smart lists, as its dots do.
        if (filter !is TaskFilter.Smart && filter !is TaskFilter.DueOn) return SmartView(tasks, hiddenByRange = false)
        val end = if ((filter as? TaskFilter.Smart)?.list == SmartList.UPCOMING) upcomingRange.end(now, zone) else null
        if (hiddenFromSmartLists.isEmpty() && end == null) return SmartView(tasks, hiddenByRange = false)
        var hiddenByRange = false
        val kept = tasks.filter { task ->
            if (task.listId in hiddenFromSmartLists) return@filter false
            withinUpcoming(task, end, zone).also { if (!it) hiddenByRange = true }
        }
        return SmartView(kept, hiddenByRange)
    }

    /** The lead times for a task in [listId]: its override if set, else the global default. */
    fun reminderLeadsFor(listId: Long): List<ReminderLead> =
        perListReminderOverride.reminderLeadsFor(listId, defaultReminders)

    /** The lead times for an all-day task in [listId]. */
    fun allDayReminderLeadsFor(listId: Long): List<ReminderLead> =
        perListAllDayReminderOverride.reminderLeadsFor(listId, defaultAllDayReminders)

    /** The default reminders a task in [listId] takes — the one rule for which default applies. */
    fun defaultRemindersFor(listId: Long, allDay: Boolean): List<TaskReminder> =
        (if (allDay) allDayReminderLeadsFor(listId) else reminderLeadsFor(listId)).map { it.asTaskReminder() }

    /** Whether [listId] has its own default reminders for [allDay] tasks (an override, "none" included). */
    fun hasOwnReminders(listId: Long, allDay: Boolean): Boolean =
        listId in (if (allDay) perListAllDayReminderOverride else perListReminderOverride)

    /**
     * The dates a new task starts with, given the [presetDue] of the view it is
     * added from and whether that view would [show] it. A subtask takes no
     * default due, which could land after its parent's.
     */
    fun defaultNewTaskDates(
        today: LocalDate,
        now: Instant,
        presetDue: LocalDate? = null,
        subtask: Boolean = false,
        show: (NewTaskDates) -> Boolean = { true },
    ): NewTaskDates =
        newTaskDates(if (subtask) DefaultDueDate.NONE else defaultDueDate, defaultStartDate, presetDue, today, now, show)

    /** A title-only task for [listId], optionally under [parentId], with the default dates. */
    fun quickTask(
        title: String,
        listId: Long,
        parentId: Long? = null,
        now: Instant = Clock.System.now(),
        today: LocalDate = now.calendarDate(allDay = false),
    ): TaskForm {
        val dates = defaultNewTaskDates(today, now, subtask = parentId != null)
        return TaskForm(
            title = title,
            listId = listId,
            parentId = parentId,
            start = dates.start,
            due = dates.due,
            isAllDay = dates.isAllDay,
            startsNow = dates.start == now,
        )
    }

    /**
     * A task from the quick-add bar added from [origin], within [scope] (`null`
     * for none) read against [clock]; `null` when there is no list to put it in.
     * It goes where the editor would put one added there: the list [parse] names,
     * else [origin]'s list, else the one the scope keeps tasks to, else the
     * default list (one of the filter's or the scope's lists, where it can). It
     * takes the tags, priority and, without a date of its own, the due date that
     * keep it in both (see [scopePreset], [newTaskPreset]). [writable] are the lists that take tasks.
     */
    fun quickAddTask(
        parse: QuickAddParse<TaskList>,
        scope: Rule?,
        writable: List<TaskList>,
        clock: RuleClock,
        now: Instant = Clock.System.now(),
        origin: NewTaskOrigin = NewTaskOrigin(),
    ): TaskForm? {
        fun usable(id: Long?) = id?.takeIf { writable.any { it.id == id } }
        val preset = scope.scopePreset(clock)
        val filterPreset = origin.filter?.newTaskPreset(clock.today)
        val listId = usable(parse.list?.id)
            ?: usable(origin.listId)
            ?: usable(preset.listId)
            ?: defaultTaskList(
                writable,
                defaultListId,
                within = filterPreset?.listIds?.takeIf { it.isNotEmpty() } ?: scope?.listUniverse().orEmpty(),
            )
            ?: return null
        val due = parse.due
        val dates = when {
            due == null -> {
                val presetDue = filterPreset?.dueDate ?: preset.dueDate ?: origin.smartList?.dueWindows?.presetDue(clock.today)
                defaultNewTaskDates(clock.today, now, presetDue) { dates ->
                    val probe = openTaskDated(dates.start, dates.due, dates.isAllDay)
                    dates.showsIn(origin.smartList, origin.filter, clock.todayStart, clock.todayEnd, upcomingRange.end(now, clock.zone), clock) &&
                        (scope == null || scope.dueVerdict(probe, clock) != false)
                }
            }
            else -> quickAddDates(due.date, due.time, due.endTime, quickAddDateSets, defaultStartDate, clock.today, now, clock.zone)
        }
        return TaskForm(
            title = parse.title,
            listId = listId,
            start = dates.start,
            due = dates.due,
            isAllDay = dates.isAllDay,
            startsNow = dates.start == now,
            priority = maxOf(preset.priority, filterPreset?.priority ?: Priority.NONE),
            tags = (listOfNotNull(origin.tag) + filterPreset?.tags.orEmpty() + preset.tags).distinct(),
        )
    }

    fun persistenceFor(listId: Long): ListPersistence = perListPersistentReminders[listId] ?: ListPersistence.INHERIT

    /** Whether a reminder for a task in [listId] is persistent: its list's override, else the app setting. */
    fun persistentRemindersFor(listId: Long): Boolean = remindersEnabled && when (persistenceFor(listId)) {
        ListPersistence.INHERIT -> persistentReminders
        ListPersistence.ALWAYS -> true
        ListPersistence.NEVER -> false
    }

    /** Whether any list's reminders can be persistent. */
    val anyPersistentReminders: Boolean
        get() = remindersEnabled &&
            (persistentReminders || perListPersistentReminders.containsValue(ListPersistence.ALWAYS))

    /** [anyPersistentReminders], counting a list's own [ListPersistence.ALWAYS] only for one of [present]. */
    fun anyPersistentReminders(present: Set<Long>): Boolean = remindersEnabled &&
        (persistentReminders || perListPersistentReminders.any { (id, p) -> p == ListPersistence.ALWAYS && id in present })

    /** Whether [listId] has its own default reminders for timed or all-day tasks. */
    fun hasOwnReminders(listId: Long): Boolean =
        hasOwnReminders(listId, allDay = false) || hasOwnReminders(listId, allDay = true)
}

/** App preferences, backed by DataStore. Mirrors Calendula's prefs shape. */
@Singleton
class SettingsPrefs @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val resolver: ProviderResolver,
) {
    val settings: Flow<Settings> = dataStore.data.map { p ->
        val scope = scopeOf(p)
        Settings(
            themeMode = p[AppearancePrefs.themeMode],
            dynamicColor = p[AppearancePrefs.dynamicColor],
            density = p[AppearancePrefs.density],
            actionStyle = p[AppearancePrefs.actionStyle],
            reduceMotion = p[AppearancePrefs.reduceMotion],
            defaultListId = p[DEFAULT_LIST_ID]?.takeIf { it > 0 },
            // The single lead of earlier versions carries over until a list is saved.
            defaultReminders = p[DEFAULT_REMINDERS]?.let(::parseLeads)
                ?: listOf(ReminderLead(p[REMINDER_LEAD] ?: 0)),
            defaultAllDayReminders = allDayDefaultsOf(p),
            allDayReminderMinuteOfDay = allDayMinuteOf(p),
            remindersEnabled = p[REMINDERS_ENABLED] ?: true,
            remindPastOnSave = p[REMIND_PAST_ON_SAVE] ?: false,
            showAddSubtaskRow = p[SHOW_ADD_SUBTASK_ROW] ?: true,
            bottomAddBar = p[BOTTOM_ADD_BAR] ?: false,
            perListReminderOverride = reminderCodec.parseLeads(p[LIST_REMINDER_OVERRIDE]),
            perListAllDayReminderOverride = allDayOverridesOf(p),
            defaultEditFields = p[DEFAULT_EDIT_FIELDS].orEmpty()
                .mapNotNull { name -> runCatching { TaskFormField.valueOf(name) }.getOrNull() }
                .toSet(),
            defaultSort = TaskSort(
                order = p[SORT_ORDER]?.let { runCatching { TaskSortOrder.valueOf(it) }.getOrNull() } ?: TaskSortOrder.DUE,
                reversed = p[SORT_REVERSED] ?: false,
            ),
            snoozeMinutes = p[SNOOZE_MINUTES]?.takeIf { it > 0 } ?: DEFAULT_SNOOZE_MINUTES,
            reminderDescription = p[REMINDER_DESCRIPTION]
                ?.let { runCatching { ReminderDescription.valueOf(it) }.getOrNull() }
                ?: ReminderDescription.SHORT,
            persistentReminders = p[PERSISTENT_REMINDERS] ?: false,
            perListPersistentReminders = parseListPersistence(p[LIST_PERSISTENT_REMINDERS].orEmpty(), scope),
            timeFormat = p[TIME_FORMAT]?.let { runCatching { TimeFormatPref.valueOf(it) }.getOrNull() }
                ?: TimeFormatPref.AUTO,
            autofocusTitle = p[AUTOFOCUS_TITLE] ?: true,
            syncIntervalMinutes = p[SYNC_INTERVAL]?.takeIf { it == 0 || it >= 15 } ?: DEFAULT_SYNC_INTERVAL_MINUTES,
            weekStart = storedWeekStart(p),
            pushEnabled = p[PUSH_ENABLED] ?: true,
            hiddenFromSmartLists = scope.let { mode ->
                p[SMART_LIST_HIDDEN].orEmpty()
                    .mapNotNull { entry -> entry.substringAfter("$mode:", "").toLongOrNull() }
                    .toSet()
            },
            defaultDueDate = p[DEFAULT_DUE_DATE]?.let { runCatching { DefaultDueDate.valueOf(it) }.getOrNull() }
                ?: DefaultDueDate.NONE,
            // The "start today" switch of earlier versions carries over until a start is picked.
            defaultStartDate = p[DEFAULT_START_DATE]?.let { runCatching { DefaultStartDate.valueOf(it) }.getOrNull() }
                ?: if (p[DEFAULT_START_TODAY] == true) DefaultStartDate.TODAY else DefaultStartDate.NONE,
            quickAddDateSets = p[QUICK_ADD_DATE_SETS]?.let { runCatching { QuickAddDateSets.valueOf(it) }.getOrNull() }
                ?: QuickAddDateSets.DUE,
            collapsedGroups = (p[COLLAPSED_SECTIONS] ?: DEFAULT_COLLAPSED_GROUPS)
                .mapNotNullTo(HashSet()) { unscopeListKey(it, scope) },
            groupings = decodeGroupings(p[GROUPINGS].orEmpty(), scope),
            sorts = decodeSorts(p[SORTS].orEmpty(), scope),
            upcomingRange = p[UPCOMING_RANGE]?.let { runCatching { UpcomingRange.valueOf(it) }.getOrNull() }
                ?: UpcomingRange.ALL,
            overdueDigestEnabled = p[OVERDUE_DIGEST_ENABLED] ?: false,
            overdueDigestTimes = p[OVERDUE_DIGEST_TIMES]?.let(::parseMinutesOfDay)?.ifEmpty { null }
                ?: DEFAULT_OVERDUE_DIGEST_TIMES,
        )
    }.distinctUntilChanged() // Other stores write this DataStore too.

    private val locale = MutableStateFlow(Locale.getDefault())

    private fun storedWeekStart(p: Preferences): DayOfWeek? = p[WEEK_START]?.let { runCatching { DayOfWeek.valueOf(it) }.getOrNull() }

    /** Call when the device language changes: a week start left on automatic follows it. */
    fun onLocaleChanged() {
        locale.value = Locale.getDefault()
    }

    /** The first day of the week: the setting, or the current locale's when none is set. */
    val firstDayOfWeek: Flow<DayOfWeek> =
        combine(dataStore.data.map { storedWeekStart(it) }.distinctUntilChanged(), locale) { set, locale -> set ?: localeWeekStart(locale) }
            .distinctUntilChanged()

    /** Folds or unfolds the group with [id]; day groups that have passed are dropped on the way. */
    suspend fun setGroupCollapsed(id: String, collapsed: Boolean) = dataStore.edit { p ->
        val stored = scopeListKey(id, claimedScope(p))
        val current = dropPastDays(p[COLLAPSED_SECTIONS] ?: DEFAULT_COLLAPSED_GROUPS, LocalDate.now())
        p[COLLAPSED_SECTIONS] = if (collapsed) current + stored else current - stored
    }

    /** Remembers [grouping] for [filter]'s view. */
    suspend fun setGrouping(filter: TaskFilter, grouping: TaskGrouping) = dataStore.edit { p ->
        val key = filter.groupingKey()?.let { scopeListKey(it, claimedScope(p)) } ?: return@edit
        val kept = p[GROUPINGS].orEmpty().filterTo(HashSet()) { it.substringAfter(GROUPING_SEPARATOR) != key }
        p[GROUPINGS] = if (grouping == TaskGrouping.DUE) kept else kept + "${grouping.name}$GROUPING_SEPARATOR$key"
    }

    suspend fun setUpcomingRange(range: UpcomingRange) = dataStore.edit { it[UPCOMING_RANGE] = range.name }

    suspend fun setDefaultSort(sort: TaskSort) = dataStore.edit {
        it[SORT_ORDER] = sort.order.name
        it[SORT_REVERSED] = sort.reversed
    }

    /** Remembers [sort] for [filter]'s view; `null` makes it follow the default sort again. */
    suspend fun setSort(filter: TaskFilter, sort: TaskSort?) = dataStore.edit { p ->
        val key = filter.groupingKey()?.let { scopeListKey(it, claimedScope(p)) } ?: return@edit
        val kept = p[SORTS].orEmpty().filterTo(HashSet()) { it.substringAfter(GROUPING_SEPARATOR) != key }
        p[SORTS] = if (sort == null) kept else kept + "${encodeSort(sort)}$GROUPING_SEPARATOR$key"
    }

    suspend fun setSnoozeMinutes(minutes: Int) = dataStore.edit { it[SNOOZE_MINUTES] = minutes.coerceAtLeast(1) }

    suspend fun setReminderDescription(pref: ReminderDescription) =
        dataStore.edit { it[REMINDER_DESCRIPTION] = pref.name }

    suspend fun setPersistentReminders(enabled: Boolean) = dataStore.edit { it[PERSISTENT_REMINDERS] = enabled }

    /** Sets (or clears, via [ListPersistence.INHERIT]) a list's persistent-reminder override in the current store. */
    suspend fun setListPersistence(listId: Long, persistence: ListPersistence) = dataStore.edit { p ->
        val prefix = listPersistencePrefix(claimedScope(p), listId)
        val rest = p[LIST_PERSISTENT_REMINDERS].orEmpty().filterNotTo(HashSet()) { it.startsWith(prefix) }
        p[LIST_PERSISTENT_REMINDERS] = if (persistence == ListPersistence.INHERIT) rest else rest + "$prefix${persistence.name}"
    }

    /**
     * Drops what was remembered about [listIds], deleted from [store], so a later
     * list given one of their ids starts fresh. The one way to forget a list
     * explicitly: [forgetListsExcept], run on every read of the lists, cannot see
     * the last list deleted (a read finding none proves nothing) nor an account's
     * lists removed while another store is current. The reminder overrides are
     * keyed by bare id, shared by every store, so they stay.
     */
    suspend fun forgetDeletedLists(listIds: Collection<Long>, store: StorageMode) = dataStore.edit { p ->
        val mode = claimedScope(p, withAuthority(store))
        val prefixes = listIds.map { listPersistencePrefix(mode, it) }
        val hidden = listIds.mapTo(HashSet()) { "$mode:$it" }
        val keys = listIds.mapTo(HashSet()) { scopeListKey("${TaskGroupKey.LIST_PREFIX}$it", mode) }
        fun drop(key: Preferences.Key<Set<String>>, gone: (String) -> Boolean) {
            val entries = p[key] ?: return
            val kept = entries.filterNotTo(HashSet(), gone)
            if (kept.size != entries.size) p[key] = kept
        }
        drop(LIST_PERSISTENT_REMINDERS) { entry -> prefixes.any(entry::startsWith) }
        drop(SMART_LIST_HIDDEN) { it in hidden }
        drop(GROUPINGS) { it.substringAfter(GROUPING_SEPARATOR) in keys }
        drop(SORTS) { it.substringAfter(GROUPING_SEPARATOR) in keys }
        drop(COLLAPSED_SECTIONS) { it in keys }
        forgetInFilters(p, store, mode) { it in listIds }
    }

    /**
     * Drops what was remembered about [store]'s lists other than [present], the
     * ones a successful read of it, through [authority] for an external one,
     * just found. Another store's or provider's entries, and the reminder
     * overrides keyed by bare id, stay.
     */
    suspend fun forgetListsExcept(store: StorageMode, authority: String?, present: Set<Long>) = dataStore.edit { p ->
        val mode = claimedScope(p, store to authority)
        fun prune(key: Preferences.Key<Set<String>>, kind: ListEntry) {
            val entries = p[key] ?: return
            val kept = withoutGoneLists(entries, kind, mode, present)
            if (kept.size != entries.size) p[key] = kept
        }
        prune(LIST_PERSISTENT_REMINDERS, ListEntry.PERSISTENCE)
        prune(SMART_LIST_HIDDEN, ListEntry.HIDDEN)
        prune(GROUPINGS, ListEntry.GROUPING)
        prune(SORTS, ListEntry.GROUPING)
        prune(COLLAPSED_SECTIONS, ListEntry.COLLAPSED)
        forgetInFilters(p, store, mode) { it !in present }
    }

    /**
     * Drops the lists [gone] names from the saved filters. Those keep a store's
     * lists by its bare name, so only the store that owns the bare entries, as
     * [mode] says, prunes them.
     */
    private fun forgetInFilters(p: MutablePreferences, store: StorageMode, mode: String, gone: (Long) -> Boolean) {
        if (mode != store.name) return
        val raw = p[SAVED_FILTERS] ?: return
        val kept = SavedFilterCodec.withoutLists(raw, store.name, gone)
        if (kept != raw) p[SAVED_FILTERS] = kept
    }

    suspend fun setSyncIntervalMinutes(minutes: Int) = dataStore.edit { it[SYNC_INTERVAL] = minutes }

    suspend fun setPushEnabled(enabled: Boolean) = dataStore.edit { it[PUSH_ENABLED] = enabled }

    suspend fun setAutofocusTitle(enabled: Boolean) = dataStore.edit { it[AUTOFOCUS_TITLE] = enabled }

    suspend fun setDefaultDueDate(due: DefaultDueDate) = dataStore.edit { it[DEFAULT_DUE_DATE] = due.name }

    suspend fun setDefaultStartDate(start: DefaultStartDate) = dataStore.edit {
        it[DEFAULT_START_DATE] = start.name
        it.remove(DEFAULT_START_TODAY)
    }

    suspend fun setQuickAddDateSets(sets: QuickAddDateSets) = dataStore.edit { it[QUICK_ADD_DATE_SETS] = sets.name }

    suspend fun setRemindPastOnSave(enabled: Boolean) = dataStore.edit { it[REMIND_PAST_ON_SAVE] = enabled }

    suspend fun setTimeFormat(pref: TimeFormatPref) = dataStore.edit { it[TIME_FORMAT] = pref.name }

    suspend fun setWeekStart(day: DayOfWeek?) = dataStore.edit {
        if (day == null) it.remove(WEEK_START) else it[WEEK_START] = day.name
    }

    suspend fun setThemeMode(mode: ThemeMode) = dataStore.edit { it[AppearancePrefs.themeMode] = mode }
    suspend fun setDynamicColor(enabled: Boolean) = dataStore.edit { it[AppearancePrefs.dynamicColor] = enabled }
    suspend fun setDensity(density: LayoutDensity) = dataStore.edit { it[AppearancePrefs.density] = density }
    suspend fun setActionStyle(style: ActionStyle) = dataStore.edit { it[AppearancePrefs.actionStyle] = style }
    suspend fun setReduceMotion(enabled: Boolean) = dataStore.edit { it[AppearancePrefs.reduceMotion] = enabled }
    suspend fun setDefaultListId(id: Long?) = dataStore.edit {
        if (id == null) it.remove(DEFAULT_LIST_ID) else it[DEFAULT_LIST_ID] = id
    }

    suspend fun setDefaultReminders(leads: List<ReminderLead>) = dataStore.edit {
        it[DEFAULT_REMINDERS] = leads.normalizeReminders().joinToString(",") { lead -> lead.toToken() }
    }

    suspend fun setDefaultAllDayReminders(leads: List<ReminderLead>) = dataStore.edit {
        it[DEFAULT_ALL_DAY_REMINDERS_TIMED] = leads.normalizeReminders().joinToString(",") { lead -> lead.toToken() }
    }

    /** The all-day time; the defaults stored before #189 keep the time they rang at. */
    suspend fun setAllDayReminderMinuteOfDay(minuteOfDay: Int) = dataStore.edit { p ->
        if (p[DEFAULT_ALL_DAY_REMINDERS_TIMED] == null) {
            p[DEFAULT_ALL_DAY_REMINDERS_TIMED] = allDayDefaultsOf(p).joinToString(",") { it.toToken() }
        }
        if (p[LIST_ALL_DAY_REMINDER_OVERRIDE_TIMED] == null) {
            p[LIST_ALL_DAY_REMINDER_OVERRIDE_TIMED] = reminderCodec.serializeLeads(allDayOverridesOf(p))
        }
        p[ALL_DAY_REMINDER_MINUTE] = minuteOfDay.coerceIn(0, 24 * 60 - 1)
    }

    suspend fun setOverdueDigestEnabled(enabled: Boolean) = dataStore.edit { it[OVERDUE_DIGEST_ENABLED] = enabled }

    /** The overdue digest's times; an empty list keeps the ones there were. */
    suspend fun setOverdueDigestTimes(minutesOfDay: List<Int>) = dataStore.edit { p ->
        val times = minutesOfDay.filter { it in 0 until 24 * 60 }.distinct().sorted()
        if (times.isNotEmpty()) p[OVERDUE_DIGEST_TIMES] = times.joinToString(",")
    }

    /**
     * Which task store backs the app, or `null` while the user has not chosen —
     * which is the normal state, since most people never open Settings.
     *
     * Kept out of [Settings] on purpose. Everything in there is a rendering
     * preference collected by the UI; this one selects an authority in the data
     * layer, is read on paths that must not wait for a whole settings object, and
     * `null` genuinely means "undecided" rather than "default" — the difference
     * matters, because undecided is what lets `ProviderResolver.autoMode` keep an
     * upgrading Posture A user pointed at the provider that holds their data.
     */
    val storageMode: Flow<StorageMode?> = dataStore.data.map { p -> storedMode(p[STORAGE_MODE]) }

    private fun storedMode(stored: String?): StorageMode? = when (stored) {
        null -> null
        // 0.3.x's value for the bundled dmfs provider. That store is gone and
        // its data was imported into OWN, so read it as OWN rather than
        // letting it fall through to autoMode — someone who chose local
        // storage explicitly would otherwise be sent to an external provider.
        "LOCAL" -> StorageMode.OWN
        else -> runCatching { StorageMode.valueOf(stored) }.getOrNull()
    }

    /** The store list ids belong to; each store numbers its lists on its own. */
    private fun modeOf(p: Preferences): StorageMode = storedMode(p[STORAGE_MODE]) ?: resolver.autoMode()

    /**
     * What the current store's list entries are stored under; see [listScope].
     * Asks the resolver, a PackageManager lookup, only when the answer depends
     * on it: every write to this file maps the settings again.
     */
    private fun scopeOf(p: Preferences): String {
        val stored = storedMode(p[STORAGE_MODE])
        val owner = p[EXTERNAL_LISTS_OWNER]
        if (stored == StorageMode.OWN || (stored == StorageMode.EXTERNAL && owner == null)) return stored.name
        val (store, authority) = resolver.active(stored)
        return listScope(store, authority, owner)
    }

    /** The store [p] names, or the resolver's guess, with its provider. */
    private fun activeIn(p: Preferences): Pair<StorageMode, String?> = resolver.active(storedMode(p[STORAGE_MODE]))

    /** [store]'s scope, first making its provider the owner of the bare external entries if none is yet. */
    private fun claimedScope(p: MutablePreferences, store: Pair<StorageMode, String?> = activeIn(p)): String {
        val (mode, authority) = store
        if (mode == StorageMode.EXTERNAL && authority != null && p[EXTERNAL_LISTS_OWNER] == null) p[EXTERNAL_LISTS_OWNER] = authority
        return listScope(mode, authority, p[EXTERNAL_LISTS_OWNER])
    }

    private fun withAuthority(store: StorageMode): Pair<StorageMode, String?> =
        store to if (store == StorageMode.EXTERNAL) resolver.resolveExternal()?.authority else null

    /**
     * What tells the current store's task ids apart from another store's or
     * provider's, as persistent reminders and reminder actions record it: the
     * list scope, lower-cased, so the bare `own` and `external` of earlier
     * versions stay their store's.
     */
    suspend fun storeScope(): String = scopeOf(dataStore.data.first()).lowercase()

    /** [storeScope], first making the current provider the owner of the bare external entries if none is yet. */
    suspend fun claimStoreScope(): String {
        val p = dataStore.data.first()
        if (p[EXTERNAL_LISTS_OWNER] != null) return scopeOf(p).lowercase()
        val store = activeIn(p)
        if (store.first != StorageMode.EXTERNAL || store.second == null) return store.first.name.lowercase()
        var scope = ""
        dataStore.edit { scope = claimedScope(it, store) }
        return scope.lowercase()
    }

    suspend fun setStorageMode(mode: StorageMode) = dataStore.edit { it[STORAGE_MODE] = mode.name }

    /**
     * One-time first-run gate; false until the flow has been walked through.
     *
     * The key still says `reminder_onboarding_done` — it gated a single reminder
     * step before the flow grew around it, and renaming it would drag every
     * existing install back through onboarding.
     */
    val onboardingDone: Flow<Boolean> = dataStore.data.map { it[ONBOARDING_DONE] ?: false }

    suspend fun setOnboardingDone() = dataStore.edit { it[ONBOARDING_DONE] = true }

    suspend fun setRemindersEnabled(enabled: Boolean) = dataStore.edit { it[REMINDERS_ENABLED] = enabled }

    suspend fun setShowAddSubtaskRow(show: Boolean) = dataStore.edit { it[SHOW_ADD_SUBTASK_ROW] = show }

    suspend fun setBottomAddBar(enabled: Boolean) = dataStore.edit { it[BOTTOM_ADD_BAR] = enabled }

    /** Set (or clear, via [ReminderOverride.Inherit]) a list's reminder override. */
    suspend fun setListReminderOverride(listId: Long, override: ReminderOverride) = dataStore.edit { p ->
        val current = reminderCodec.parseLeads(p[LIST_REMINDER_OVERRIDE]).toMutableMap()
        current.applyReminderOverride(listId, override)
        p[LIST_REMINDER_OVERRIDE] = reminderCodec.serializeLeads(current)
    }

    /** Set (or clear) a list's all-day reminder override. */
    suspend fun setListAllDayReminderOverride(listId: Long, override: ReminderOverride) = dataStore.edit { p ->
        val current = allDayOverridesOf(p).toMutableMap()
        current.applyReminderOverride(listId, override)
        p[LIST_ALL_DAY_REMINDER_OVERRIDE_TIMED] = reminderCodec.serializeLeads(current)
    }

    suspend fun setHiddenFromSmartLists(listId: Long, hidden: Boolean) = dataStore.edit { p ->
        val entry = "${claimedScope(p)}:$listId"
        val current = p[SMART_LIST_HIDDEN].orEmpty()
        p[SMART_LIST_HIDDEN] = if (hidden) current + entry else current - entry
    }

    /** The saved filters, oldest first, with the list ids of the current store. */
    val savedFilters: Flow<List<SavedFilter>> =
        dataStore.data.map { p -> p[SAVED_FILTERS] to p[STORAGE_MODE] }
            .distinctUntilChanged()
            .map { (raw, mode) -> SavedFilterCodec.decode(raw, (storedMode(mode) ?: resolver.autoMode()).name) }
            .distinctUntilChanged()

    /** One saved filter; `null` while it doesn't exist. */
    fun savedFilter(id: Long): Flow<SavedFilter?> =
        savedFilters.map { all -> all.firstOrNull { it.id == id } }.distinctUntilChanged()

    /** Store [filter]; an id of 0 makes a new one. Returns the filter's id. */
    suspend fun saveFilter(filter: SavedFilter): Long {
        var id = filter.id
        dataStore.edit { p ->
            if (id <= 0) {
                id = p[SAVED_FILTER_NEXT_ID] ?: 1L
                p[SAVED_FILTER_NEXT_ID] = id + 1
            }
            p[SAVED_FILTERS] = SavedFilterCodec.upsert(p[SAVED_FILTERS], filter.copy(id = id), modeOf(p).name)
        }
        return id
    }

    suspend fun deleteFilter(id: Long) = dataStore.edit { p ->
        p[SAVED_FILTERS] = SavedFilterCodec.remove(p[SAVED_FILTERS], id)
        val key = TaskFilter.Saved(id).groupingKey()
        p[GROUPINGS] = p[GROUPINGS].orEmpty().filterTo(HashSet()) { it.substringAfter(GROUPING_SEPARATOR) != key }
        p[SORTS] = p[SORTS].orEmpty().filterTo(HashSet()) { it.substringAfter(GROUPING_SEPARATOR) != key }
    }

    /**
     * The views in order, with the list ids of the current store, Home first (see
     * [withHomeFirst]). Lists are qualified by the store alone, as the saved
     * filters' are, since both share one rule grammar.
     */
    val views: Flow<List<View>> =
        dataStore.data.map { p -> p[VIEWS] to p[STORAGE_MODE] }
            .distinctUntilChanged()
            .map { (raw, mode) -> ViewCodec.decode(raw, (storedMode(mode) ?: resolver.autoMode()).name).withHomeFirst() }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)

    /**
     * Stores [view] in place of the one with its id, or after the others; an id of
     * 0 makes a new one. Returns the view's id, or `null` when the views are stored
     * by another version and can't be written. Ids are never handed out twice, so
     * a launcher shortcut to a deleted view can't open a newer one.
     */
    suspend fun saveView(view: View): Long? {
        var id: Long? = view.id
        dataStore.edit { p ->
            if (!ViewCodec.writable(p[VIEWS])) {
                id = null
                return@edit
            }
            if (view.id <= 0) {
                val taken = maxOf(ViewCodec.maxId(p[VIEWS]) ?: 0L, View.HOME_ID)
                val next = maxOf(p[VIEW_NEXT_ID] ?: 0L, taken + 1)
                p[VIEW_NEXT_ID] = next + 1
                id = next
            }
            p[VIEWS] = ViewCodec.upsert(p[VIEWS], view.copy(id = id!!), modeOf(p).name)
        }
        return id
    }

    /**
     * Deletes view [id], never Home; the last used view and the start destination
     * fall back to Home. Returns false when the views are another version's and
     * can't be written.
     */
    suspend fun deleteView(id: Long): Boolean {
        if (id == View.HOME_ID) return false
        var written = false
        dataStore.edit { p ->
            if (!ViewCodec.writable(p[VIEWS])) return@edit
            written = true
            p[VIEWS] = ViewCodec.remove(p[VIEWS], id)
            if (p[ACTIVE_VIEW] == id) p.remove(ACTIVE_VIEW)
            if (decodeStart(p[START_DESTINATION], modeOf(p).name) == StartDestination.View(id)) p.remove(START_DESTINATION)
        }
        return written
    }

    /** Puts the views in the order of [ids]; Home stays first, as [views] reads it. False when they can't be written. */
    suspend fun reorderViews(ids: List<Long>): Boolean {
        var written = false
        dataStore.edit { p ->
            if (!ViewCodec.writable(p[VIEWS])) return@edit
            written = true
            p[VIEWS] = ViewCodec.reorder(p[VIEWS], ids)
        }
        return written
    }

    /**
     * Changes the stored view [id] by [transform], read and written in one edit.
     * False when there is no such view or the views can't be written.
     */
    suspend fun updateView(id: Long, transform: (View) -> View): Boolean {
        var written = false
        dataStore.edit { p ->
            if (!ViewCodec.writable(p[VIEWS])) return@edit
            val mode = modeOf(p).name
            val view = ViewCodec.decode(p[VIEWS], mode).firstOrNull { it.id == id } ?: return@edit
            p[VIEWS] = ViewCodec.upsert(p[VIEWS], transform(view), mode)
            written = true
        }
        return written
    }

    /** Whether the views are stored in a form this version can write. */
    suspend fun writableViews(): Boolean = ViewCodec.writable(dataStore.data.first()[VIEWS])

    /**
     * The ids of every stored view, also of one whose line doesn't read; `null`
     * while the views are another version's, when nothing can be said to be gone.
     */
    val storedViewIds: Flow<Set<Long>?> = dataStore.data.map { p ->
        if (ViewCodec.writable(p[VIEWS])) ViewCodec.ids(p[VIEWS]) + View.HOME_ID else null
    }.distinctUntilChanged()

    /** The view last shown; Home until another is. */
    val activeViewId: Flow<Long> = dataStore.data.map { it[ACTIVE_VIEW] ?: View.HOME_ID }.distinctUntilChanged()

    suspend fun setActiveView(id: Long) = dataStore.edit { it[ACTIVE_VIEW] = id }

    /** Where the app opens (#141); Home until chosen. A list of another store reads as the default. */
    val startDestination: Flow<StartDestination> =
        dataStore.data.map { p -> decodeStart(p[START_DESTINATION], modeOf(p).name) }.distinctUntilChanged()

    suspend fun setStartDestination(destination: StartDestination) = dataStore.edit { p ->
        p[START_DESTINATION] = encodeStart(destination, modeOf(p).name)
    }

    suspend fun setDefaultEditFields(fields: Set<TaskFormField>) = dataStore.edit {
        it[DEFAULT_EDIT_FIELDS] = fields.mapTo(mutableSetOf()) { field -> field.name }
    }

    private companion object {
        val DEFAULT_LIST_ID = longPreferencesKey("default_list_id")
        val REMINDER_LEAD = intPreferencesKey("reminder_lead_minutes")
        val DEFAULT_REMINDERS = stringPreferencesKey("default_reminder_minutes")
        val DEFAULT_ALL_DAY_REMINDERS = stringPreferencesKey("default_all_day_reminder_minutes")
        val LIST_ALL_DAY_REMINDER_OVERRIDE = stringPreferencesKey("list_all_day_reminder_override")
        val ALL_DAY_REMINDER_MINUTE = intPreferencesKey("all_day_reminder_minute")

        /** The all-day defaults since each names its time (#189); the keys above are read until these are written. */
        val DEFAULT_ALL_DAY_REMINDERS_TIMED = stringPreferencesKey("default_all_day_reminders_timed")
        val LIST_ALL_DAY_REMINDER_OVERRIDE_TIMED = stringPreferencesKey("list_all_day_reminder_override_timed")
        val OVERDUE_DIGEST_ENABLED = booleanPreferencesKey("overdue_digest_enabled")
        val OVERDUE_DIGEST_TIMES = stringPreferencesKey("overdue_digest_times")

        fun allDayMinuteOf(p: Preferences): Int =
            p[ALL_DAY_REMINDER_MINUTE]?.takeIf { it in 0 until 24 * 60 } ?: DEFAULT_ALL_DAY_REMINDER_MINUTE

        fun allDayDefaultsOf(p: Preferences): List<ReminderLead> =
            allDayDefaults(p[DEFAULT_ALL_DAY_REMINDERS_TIMED], p[DEFAULT_ALL_DAY_REMINDERS], allDayMinuteOf(p))

        fun allDayOverridesOf(p: Preferences): Map<Long, List<ReminderLead>> =
            allDayOverrides(p[LIST_ALL_DAY_REMINDER_OVERRIDE_TIMED], p[LIST_ALL_DAY_REMINDER_OVERRIDE], allDayMinuteOf(p))
        val REMINDERS_ENABLED = booleanPreferencesKey("reminders_enabled")
        val SHOW_ADD_SUBTASK_ROW = booleanPreferencesKey("show_add_subtask_row")
        val BOTTOM_ADD_BAR = booleanPreferencesKey("bottom_add_bar")
        val ONBOARDING_DONE = booleanPreferencesKey("reminder_onboarding_done")
        val STORAGE_MODE = stringPreferencesKey("storage_mode")

        /** The external provider the bare `EXTERNAL` list entries belong to. */
        val EXTERNAL_LISTS_OWNER = stringPreferencesKey("external_lists_owner")
        val LIST_REMINDER_OVERRIDE = stringPreferencesKey("list_reminder_override")
        val DEFAULT_EDIT_FIELDS = stringSetPreferencesKey("default_edit_fields")
        val SORT_ORDER = stringPreferencesKey("sort_order")
        val SORT_REVERSED = booleanPreferencesKey("sort_reversed")
        val SNOOZE_MINUTES = intPreferencesKey("snooze_minutes")
        val REMINDER_DESCRIPTION = stringPreferencesKey("reminder_description")
        val PERSISTENT_REMINDERS = booleanPreferencesKey("persistent_reminders")
        val LIST_PERSISTENT_REMINDERS = stringSetPreferencesKey("list_persistent_reminders")
        val TIME_FORMAT = stringPreferencesKey("time_format")
        val WEEK_START = stringPreferencesKey("week_start")
        val AUTOFOCUS_TITLE = booleanPreferencesKey("autofocus_title")
        val SYNC_INTERVAL = intPreferencesKey("sync_interval_minutes")
        val PUSH_ENABLED = booleanPreferencesKey("push_enabled")
        val SMART_LIST_HIDDEN = stringSetPreferencesKey("smart_list_hidden")
        val DEFAULT_START_TODAY = booleanPreferencesKey("default_start_today")
        val DEFAULT_START_DATE = stringPreferencesKey("default_start_date")
        val QUICK_ADD_DATE_SETS = stringPreferencesKey("quick_add_date_sets")
        val DEFAULT_DUE_DATE = stringPreferencesKey("default_due_date")
        val REMIND_PAST_ON_SAVE = booleanPreferencesKey("remind_past_on_save")
        val COLLAPSED_SECTIONS = stringSetPreferencesKey("collapsed_sections")
        val UPCOMING_RANGE = stringPreferencesKey("upcoming_range")
        val GROUPINGS = stringSetPreferencesKey("task_groupings")
        val SORTS = stringSetPreferencesKey("task_sorts")
        val SAVED_FILTERS = SavedFilterMigration.KEY
        val SAVED_FILTER_NEXT_ID = longPreferencesKey("saved_filter_next_id")
        val VIEWS = ViewsMigration.KEY
        val VIEW_NEXT_ID = longPreferencesKey("view_next_id")
        val ACTIVE_VIEW = longPreferencesKey("active_view")
        val START_DESTINATION = stringPreferencesKey("start_destination")
    }
}

/**
 * Agendula's stored dialect for the per-list override map: `id:minutes` entries
 * joined by `;` (the family default). Fixed at release — don't change without a
 * data migration.
 */
private val reminderCodec = ReminderOverrideCodec.DEFAULT

/**
 * A start destination as stored: `last`, `view:3`, `filter:4`, or `list:OWN:5`
 * with the list qualified by its store, as the views' are.
 */
internal fun encodeStart(destination: StartDestination, mode: String): String = when (destination) {
    StartDestination.LastUsed -> "last"
    is StartDestination.View -> "view:${destination.id}"
    is StartDestination.List -> "list:$mode:${destination.id}"
    is StartDestination.Filter -> "filter:${destination.id}"
}

/** The start destination [stored] names; nothing, or a list of another store than [mode]'s, reads as the default. */
internal fun decodeStart(stored: String?, mode: String): StartDestination {
    val value = stored?.substringAfter(':')
    return when (stored?.substringBefore(':')) {
        "last" -> StartDestination.LastUsed
        "view" -> value?.toLongOrNull()?.let { StartDestination.View(it) }
        "filter" -> value?.toLongOrNull()?.let { StartDestination.Filter(it) }
        "list" -> value?.takeIf { it.startsWith("$mode:") }?.substringAfter(':')?.toLongOrNull()
            ?.let { StartDestination.List(it) }
        else -> null
    } ?: DefaultStartDestination
}

private fun listPersistencePrefix(mode: String, listId: Long) = "$mode:$listId="

/** `MODE:listId=ALWAYS|NEVER` entries, [mode]'s only. */
internal fun parseListPersistence(entries: Set<String>, mode: String): Map<Long, ListPersistence> =
    entries.mapNotNull { entry ->
        val (id, value) = entry.removePrefix("$mode:").takeIf { it != entry }?.split('=')
            ?.takeIf { it.size == 2 } ?: return@mapNotNull null
        val listId = id.toLongOrNull() ?: return@mapNotNull null
        when (value) {
            ListPersistence.ALWAYS.name -> listId to ListPersistence.ALWAYS
            ListPersistence.NEVER.name -> listId to ListPersistence.NEVER
            else -> null
        }
    }.toMap()

/** `s5,30` → [5 before start, 30 before due]; an empty string is an explicit "no reminder". */
private fun parseLeads(stored: String): List<ReminderLead> =
    stored.split(',').mapNotNull { ReminderLead.parse(it)?.takeIf { lead -> lead.minutes >= 0 } }.normalizeReminders()

/**
 * All-day defaults as whole days. Before 1.2 an all-day default could be hours
 * before the all-day time; a lead that is not whole days now names a time of day.
 */
private fun List<ReminderLead>.inWholeDays(): List<ReminderLead> =
    map { it.asTaskReminder().inWholeDays().asReminderLead() }.normalizeReminders()

/**
 * Whole-day all-day defaults, from before each named its time (#189), each at
 * [minuteOfDay], the time they rang at. Midnight reads as 00:01, the earliest
 * an all-day reminder can name.
 */
internal fun List<ReminderLead>.atAllDayTime(minuteOfDay: Int): List<ReminderLead> =
    inWholeDays().map { lead ->
        TaskReminder.allDay(lead.minutes / DAY_MINUTES, minuteOfDay, lead.fromStart).asReminderLead()
    }.normalizeReminders()

/** `-540,s360` → all-day leads, each no later than the day's last minute. */
private fun parseAllDayLeads(stored: String): List<ReminderLead> =
    stored.split(',').mapNotNull { ReminderLead.parse(it)?.takeIf { lead -> lead.minutes >= MIN_ALL_DAY_LEAD } }
        .normalizeReminders()

/**
 * The all-day defaults: [timed] as stored since #189, else the whole-day
 * [legacy] ones at [minuteOfDay], else on the day at it.
 */
internal fun allDayDefaults(timed: String?, legacy: String?, minuteOfDay: Int): List<ReminderLead> =
    timed?.let(::parseAllDayLeads)
        ?: (legacy?.let(::parseLeads) ?: listOf(ReminderLead(0))).atAllDayTime(minuteOfDay)

/** The lists' all-day defaults, read as [allDayDefaults] reads the app's. */
internal fun allDayOverrides(timed: String?, legacy: String?, minuteOfDay: Int): Map<Long, List<ReminderLead>> =
    if (timed != null) {
        reminderCodec.parseLeads(timed).mapNotNull { (id, leads) ->
            val kept = leads.filter { it.minutes >= MIN_ALL_DAY_LEAD }
            // Nothing readable left is garbage, not an explicit "none": the list inherits.
            if (leads.isNotEmpty() && kept.isEmpty()) null else id to kept
        }.toMap()
    } else {
        reminderCodec.parseLeads(legacy).mapValues { it.value.atAllDayTime(minuteOfDay) }
    }

/** `480,1200` → minutes from midnight, ascending. */
private fun parseMinutesOfDay(stored: String): List<Int> =
    stored.split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { m -> m in 0 until 24 * 60 } }.distinct().sorted()

private const val GROUPING_SEPARATOR = '|'

/**
 * What a store's list entries are stored under. A provider's list ids mean
 * nothing to another, so an external provider other than [owner], the one the
 * bare `EXTERNAL` entries of earlier versions belong to, gets its own:
 * `EXTERNAL@org.tasks.opentasks`.
 */
internal fun listScope(store: StorageMode, authority: String?, owner: String?): String =
    if (store != StorageMode.EXTERNAL || authority == null || owner == null || owner == authority) store.name
    else "${store.name}@$authority"

/** List ids belong to one store, so a stored list key carries the store's [mode]: `list:5` → `list:OWN:5`. */
private fun scopeListKey(key: String, mode: String): String =
    if (key.startsWith(TaskGroupKey.LIST_PREFIX)) "${TaskGroupKey.LIST_PREFIX}$mode:${key.removePrefix(TaskGroupKey.LIST_PREFIX)}" else key

/** The reverse of [scopeListKey]; `null` for a list of another store. */
internal fun unscopeListKey(stored: String, mode: String): String? {
    if (!stored.startsWith(TaskGroupKey.LIST_PREFIX)) return stored
    val id = stored.removePrefix("${TaskGroupKey.LIST_PREFIX}$mode:").takeIf { it != stored } ?: return null
    return "${TaskGroupKey.LIST_PREFIX}$id"
}

/** The shapes a stored set entry naming a list of one store comes in. */
internal enum class ListEntry {
    /** `MODE:id=ALWAYS` */
    PERSISTENCE,

    /** `MODE:id` */
    HIDDEN,

    /** `GROUPING|list:MODE:id`, and a sort's `ORDER:R|list:MODE:id` */
    GROUPING,

    /** `list:MODE:id` */
    COLLAPSED;

    /** The list of [mode] [entry] names; null for another store's, or an entry naming no list. */
    fun listId(entry: String, mode: String): Long? = when (this) {
        PERSISTENCE -> storedListId(entry.substringBefore('='), mode)
        HIDDEN -> storedListId(entry, mode)
        GROUPING -> scopedListId(entry.substringAfter(GROUPING_SEPARATOR), mode)
        COLLAPSED -> scopedListId(entry, mode)
    }
}

/** [entries] without those naming a list of [mode] that is not [present]. */
internal fun withoutGoneLists(entries: Set<String>, kind: ListEntry, mode: String, present: Set<Long>): Set<String> =
    entries.filterTo(HashSet()) { entry -> kind.listId(entry, mode)?.let { it in present } ?: true }

private fun storedListId(entry: String, mode: String): Long? =
    entry.removePrefix("$mode:").takeIf { it != entry }?.toLongOrNull()

private fun scopedListId(stored: String, mode: String): Long? =
    stored.removePrefix(TaskGroupKey.LIST_PREFIX).takeIf { it != stored }?.let { storedListId(it, mode) }

/** `GROUPING|key` entries → view key to grouping, keeping only the lists of the current [mode]. */
internal fun decodeGroupings(entries: Set<String>, mode: String): Map<String, TaskGrouping> =
    entries.mapNotNull { entry ->
        val grouping = runCatching { TaskGrouping.valueOf(entry.substringBefore(GROUPING_SEPARATOR)) }
            .getOrNull() ?: return@mapNotNull null
        val stored = entry.substringAfter(GROUPING_SEPARATOR, "")
        stored.takeIf { it.isNotEmpty() }?.let { unscopeListKey(it, mode) }?.let { it to grouping }
    }.toMap()

/** A view's sort as stored: `TITLE`, or `TITLE:R` reversed. */
internal fun encodeSort(sort: TaskSort): String = if (sort.reversed) "${sort.order.name}:$REVERSED_MARK" else sort.order.name

/** The sort [stored] names; `null` for one that doesn't read. */
internal fun decodeSort(stored: String): TaskSort? {
    val order = runCatching { TaskSortOrder.valueOf(stored.substringBefore(':')) }.getOrNull() ?: return null
    return when (stored.substringAfter(':', "")) {
        "" -> TaskSort(order)
        REVERSED_MARK -> TaskSort(order, reversed = true)
        else -> null
    }
}

private const val REVERSED_MARK = "R"

/** `SORT|key` entries → view key to sort, keeping only the lists of the current [mode]. */
internal fun decodeSorts(entries: Set<String>, mode: String): Map<String, TaskSort> =
    entries.mapNotNull { entry ->
        val sort = decodeSort(entry.substringBefore(GROUPING_SEPARATOR)) ?: return@mapNotNull null
        val stored = entry.substringAfter(GROUPING_SEPARATOR, "")
        stored.takeIf { it.isNotEmpty() }?.let { unscopeListKey(it, mode) }?.let { it to sort }
    }.toMap()

/** [collapsed] without the day groups before [today], which can never show again. */
internal fun dropPastDays(collapsed: Set<String>, today: LocalDate): Set<String> =
    collapsed.filterTo(HashSet()) { entry ->
        if (!entry.startsWith(TaskGroupKey.DAY_PREFIX)) return@filterTo true
        runCatching { !LocalDate.parse(entry.removePrefix(TaskGroupKey.DAY_PREFIX)).isBefore(today) }.getOrDefault(false)
    }
