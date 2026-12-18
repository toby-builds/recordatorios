package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/**
 * The built-in "smart" lists, computed from dates rather than membership. All
 * but [COMPLETED] hold open tasks, except [TODAY], which also keeps the ones
 * completed today (see [TaskFiltering.isToday]).
 */
enum class SmartList { ALL, TODAY, UPCOMING, OVERDUE, NO_DATE, COMPLETED }

/** The smart list called [name]; null for none or an unknown one. */
fun smartListNamed(name: String?): SmartList? = SmartList.entries.firstOrNull { it.name == name }

/** What a task screen is showing: one real list, a smart list, or a tag. */
sealed interface TaskFilter {
    data class OfList(val listId: Long) : TaskFilter
    /** Several lists shown together, e.g. one widget covering more than one list. */
    data class OfLists(val listIds: Set<Long>) : TaskFilter
    data class Smart(val list: SmartList) : TaskFilter
    /** Every task carrying [tag], open and completed, across all lists. */
    data class Tagged(val tag: String) : TaskFilter
    /** A [SavedFilter] by id; the repository resolves it to its definition. */
    data class Saved(val id: Long) : TaskFilter

    /** Every task due on [date], open and completed: a day of the week strip. */
    data class DueOn(val date: LocalDate) : TaskFilter

    /**
     * Every task [rule] admits, open and completed: a block's custom rules,
     * read as a [Saved] filter's rule is. [title] names its screen.
     */
    data class Matching(val rule: Rule, val title: String? = null) : TaskFilter
}

/**
 * Pure smart-list predicate. [todayStart] is local midnight today and [todayEnd]
 * local midnight tomorrow (compute with [DayWindow]). Kept side-effect-free so it
 * unit-tests with a fixed clock.
 */
object TaskFiltering {

    /**
     * [saved] is the definition behind a [TaskFilter.Saved]; without one it matches nothing.
     * [upcomingEnd] caps Upcoming to dues before it (see [UpcomingRange.end]); `null` = no cap.
     * [ruleClock] reads [saved]'s rule; a saved filter without either matches nothing.
     */
    fun matches(
        task: Task,
        filter: TaskFilter,
        todayStart: Instant,
        todayEnd: Instant,
        saved: SavedFilter? = null,
        upcomingEnd: Instant? = null,
        ruleClock: RuleClock? = null,
    ): Boolean =
        when (filter) {
            is TaskFilter.OfList -> task.listId == filter.listId
            is TaskFilter.OfLists -> task.listId in filter.listIds
            is TaskFilter.Smart -> matchesSmart(task, filter.list, todayStart, todayEnd, upcomingEnd)
            is TaskFilter.Tagged -> filter.tag in task.tags
            is TaskFilter.Saved -> ruleClock != null &&
                saved?.takeIf { it.id == filter.id }?.matches(task, ruleClock) == true
            is TaskFilter.DueOn -> task.dateOf(TaskEnd.DUE, ruleClock?.zone ?: ZoneId.systemDefault()) == filter.date
            is TaskFilter.Matching -> ruleClock != null && filter.rule.matches(task, ruleClock)
        }

    /**
     * Whether [task] belongs in Today. An open task does when it is due today, or
     * starts today without being overdue; a completed one when it was completed today.
     */
    fun isToday(task: Task, todayStart: Instant, todayEnd: Instant, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        fun inToday(at: Instant?) = at != null && at >= todayStart && at < todayEnd
        if (task.isClosed) return task.isCompleted && inToday(task.completedAt)
        return when (dueWindowOf(task, todayStart, todayEnd, zone)) {
            DueWindow.TODAY -> true
            DueWindow.OVERDUE -> false
            DueWindow.UPCOMING, DueWindow.NO_DATE -> inToday(task.wallClock(TaskEnd.START, zone))
        }
    }

    /** Whether [task] carries every one of [tags]; an empty set matches everything. */
    fun hasAllTags(task: Task, tags: Set<String>): Boolean = task.tags.containsAll(tags)

    private fun matchesSmart(
        task: Task,
        list: SmartList,
        todayStart: Instant,
        todayEnd: Instant,
        upcomingEnd: Instant?,
    ): Boolean =
        when (list) {
            SmartList.COMPLETED -> task.isCompleted
            SmartList.ALL -> !task.isClosed
            SmartList.NO_DATE -> !task.isClosed && dueWindowOf(task, todayStart, todayEnd) == DueWindow.NO_DATE
            SmartList.OVERDUE -> !task.isClosed && dueWindowOf(task, todayStart, todayEnd) == DueWindow.OVERDUE
            SmartList.TODAY -> isToday(task, todayStart, todayEnd)
            SmartList.UPCOMING -> !task.isClosed && dueWindowOf(task, todayStart, todayEnd) == DueWindow.UPCOMING &&
                withinUpcoming(task, upcomingEnd)
        }
}
