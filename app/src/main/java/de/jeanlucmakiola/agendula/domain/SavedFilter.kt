package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/** Where an open task's due date falls, relative to today. */
enum class DueWindow { OVERDUE, TODAY, UPCOMING, NO_DATE }

/** How a [SavedFilter] with several tags reads them. */
enum class TagMatch { ANY, ALL }

/** A user-made view over the open tasks: the ones that pass [rule]. */
data class SavedFilter(
    val id: Long,
    val name: String,
    val rule: Rule = Rule.Everything,
) {
    constructor(id: Long, name: String, criteria: FilterCriteria) : this(id, name, criteria.toRule())

    /** [rule] in the flat form the filter editor shows; `null` when it has none. */
    val criteria: FilterCriteria? by lazy(LazyThreadSafetyMode.PUBLICATION) { FilterCriteria.of(rule) }

    /**
     * This filter without the list ids missing from [existing], e.g. lists since
     * deleted. A read finding no list at all proves nothing, so it keeps them.
     */
    fun withListsIn(existing: Set<Long>): SavedFilter =
        if (existing.isEmpty()) this else copy(rule = rule.withoutLists { it !in existing })

    fun matches(task: Task, clock: RuleClock): Boolean = !task.isClosed && rule.matches(task, clock)

    /** Whether an open task dated like [probe] can pass this filter, going by its due conditions only. */
    fun admitsDueOf(probe: Task, clock: RuleClock): Boolean = rule.dueVerdict(probe, clock) != false
}

/**
 * Where [task]'s due falls against local today ([todayStart] to [todayEnd], from
 * [DayWindow] in [zone]). An all-day due is stored as UTC midnight, so it is read
 * as its calendar date first rather than compared as a raw instant.
 */
fun dueWindowOf(
    task: Task,
    todayStart: Instant,
    todayEnd: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): DueWindow = windowOf(task.wallClock(TaskEnd.DUE, zone), todayStart, todayEnd)

/** Where the local instant [at] falls against today ([todayStart] to [todayEnd]); no instant is [DueWindow.NO_DATE]. */
fun windowOf(at: Instant?, todayStart: Instant, todayEnd: Instant): DueWindow = when {
    at == null -> DueWindow.NO_DATE
    at < todayStart -> DueWindow.OVERDUE
    at < todayEnd -> DueWindow.TODAY
    else -> DueWindow.UPCOMING
}

/**
 * The due date that keeps a new task in a view of these windows: today, then
 * tomorrow; a view that admits undated tasks, or only overdue ones, leaves it empty.
 */
fun Set<DueWindow>.presetDue(today: LocalDate): LocalDate? = when {
    isEmpty() || DueWindow.NO_DATE in this -> null
    DueWindow.TODAY in this -> today
    DueWindow.UPCOMING in this -> today.plusDays(1)
    else -> null
}

/** The due windows this smart list shows; empty for the lists that don't go by due date. */
val SmartList.dueWindows: Set<DueWindow>
    get() = when (this) {
        SmartList.TODAY -> setOf(DueWindow.TODAY)
        SmartList.UPCOMING -> setOf(DueWindow.UPCOMING)
        SmartList.OVERDUE -> setOf(DueWindow.OVERDUE)
        SmartList.NO_DATE -> setOf(DueWindow.NO_DATE)
        SmartList.ALL, SmartList.COMPLETED -> emptySet()
    }

/** [end] as a local instant: a date without a time is read as the start of its day. */
fun Task.wallClock(end: TaskEnd, zone: ZoneId = ZoneId.systemDefault()): Instant? {
    if (hasTime(end)) return valueOf(end)
    return dateOf(end, zone)?.let { startOfDay(it, zone) }
}

/** What a task created from a [SavedFilter] starts with, so it lands in that filter. */
data class NewTaskPreset(
    val listIds: Set<Long> = emptySet(),
    val tags: List<String> = emptyList(),
    val dueDate: LocalDate? = null,
    val priority: Priority = Priority.NONE,
)

/**
 * The preset for a new task in this filter; its due is [presetDue]. A filter
 * without a flat form presets nothing.
 */
fun SavedFilter.newTaskPreset(today: LocalDate): NewTaskPreset {
    val criteria = criteria ?: return NewTaskPreset()
    return NewTaskPreset(
        listIds = criteria.listIds,
        tags = when {
            criteria.tagMatch == TagMatch.ALL -> criteria.tags.sorted()
            else -> listOfNotNull(criteria.tags.minOrNull())
        },
        dueDate = criteria.due.presetDue(today),
        priority = criteria.minPriority,
    )
}
