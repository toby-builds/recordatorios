package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/** How a task list groups its rows (#71). [DUE] is the classic Overdue / Today / Upcoming split. */
enum class TaskGrouping { DUE, DAY, PRIORITY, LIST }

/** What a group of rows is headed by. [id] is stable and is what collapse state keys on. */
sealed interface TaskGroupKey {
    val id: String

    /** A due-date bucket; its id is the section's name, as earlier versions stored it. */
    data class Section(val section: TaskSection) : TaskGroupKey {
        override val id: String get() = section.name
    }

    /** Open tasks due on [date], a day after today. */
    data class Day(val date: LocalDate) : TaskGroupKey {
        override val id: String get() = "$DAY_PREFIX$date"
    }

    data class OfPriority(val priority: Priority) : TaskGroupKey {
        override val id: String get() = "priority:${priority.name}"
    }

    data class OfList(val listId: Long, val name: String?, val accountName: String?) : TaskGroupKey {
        override val id: String get() = "$LIST_PREFIX$listId"
    }

    companion object {
        const val DAY_PREFIX = "day:"
        const val LIST_PREFIX = "list:"
        val COMPLETED: TaskGroupKey = Section(TaskSection.COMPLETED)
    }
}

/** A non-empty run of tasks under one [TaskGroupKey], already in display order. */
data class TaskGroup(val key: TaskGroupKey, val tasks: List<Task>)

/**
 * Groups already-sorted tasks for display. Completed tasks always close the list
 * in their own group, whatever the grouping; within a group the incoming order is
 * kept. [todayStart] / [todayEnd] bound the local day (see [DayWindow]); in the
 * Today list ([todayList]) the date groupings put every open task under Today.
 * List groups follow [listOrder] (the Lists screen's order); lists not in it go last.
 * The date groupings put dues from [upcomingEnd] on under Later, after No date.
 */
object TaskGroups {

    fun of(
        tasks: List<Task>,
        grouping: TaskGrouping,
        todayStart: Instant,
        todayEnd: Instant,
        todayList: Boolean = false,
        listOrder: List<Long> = emptyList(),
        zone: ZoneId = ZoneId.systemDefault(),
        upcomingEnd: Instant? = null,
    ): List<TaskGroup> {
        val (completed, open) = tasks.partition { it.isCompleted }
        val keyed: List<Pair<TaskGroupKey, List<Task>>> = when (grouping) {
            TaskGrouping.DUE, TaskGrouping.DAY -> open
                .groupBy { dueKey(it, grouping == TaskGrouping.DAY, todayStart, todayEnd, todayList, zone, upcomingEnd) }
                .toList()
                .sortedWith(compareBy({ dueRank(it.first) }, { (it.first as? TaskGroupKey.Day)?.date }))
            TaskGrouping.PRIORITY -> open
                .groupBy { TaskGroupKey.OfPriority(it.priority) }
                .toList()
                .sortedByDescending { it.first.priority.ordinal }
            TaskGrouping.LIST -> {
                val rank = listOrder.withIndex().associate { (i, id) -> id to i }
                open.groupBy { it.listId }
                    .map { (listId, rows) ->
                        TaskGroupKey.OfList(listId, rows.first().listName, rows.first().accountName) to rows
                    }
                    .sortedWith(compareBy({ rank[it.first.listId] ?: Int.MAX_VALUE }, { it.first.listId }))
            }
        }
        val groups = keyed.map { (key, rows) -> TaskGroup(key, rows) }
        return if (completed.isEmpty()) groups else groups + TaskGroup(TaskGroupKey.COMPLETED, completed)
    }

    /** The groupings worth offering for [filter]: ones that can change what it shows. */
    fun offeredFor(filter: TaskFilter, savedFilter: SavedFilter? = null): List<TaskGrouping> {
        val dropped: Set<TaskGrouping> = when (filter) {
            // Every task in it is done, and done tasks always share one group.
            is TaskFilter.Smart -> when (filter.list) {
                SmartList.COMPLETED -> return emptyList()
                // Today puts everything under Today; Overdue and No date have no later days.
                SmartList.TODAY, SmartList.OVERDUE, SmartList.NO_DATE -> setOf(TaskGrouping.DAY)
                SmartList.ALL, SmartList.UPCOMING -> emptySet()
            }
            // A single list is one list already.
            is TaskFilter.OfList -> setOf(TaskGrouping.LIST)
            // No task-list screen, so nowhere to remember a grouping.
            is TaskFilter.OfLists -> return emptyList()
            is TaskFilter.Saved -> buildSet {
                val criteria = savedFilter?.criteria
                if (criteria?.listIds?.size == 1) add(TaskGrouping.LIST)
                // Due windows without Upcoming leave no later days to split.
                val due = criteria?.due.orEmpty()
                if (due.isNotEmpty() && DueWindow.UPCOMING !in due) add(TaskGrouping.DAY)
            }
            is TaskFilter.Tagged -> emptySet()
            // A single day has no later days to split.
            is TaskFilter.DueOn -> setOf(TaskGrouping.DAY)
            is TaskFilter.Matching -> emptySet()
        }
        return TaskGrouping.entries - dropped
    }

    private fun dueKey(
        task: Task,
        perDay: Boolean,
        todayStart: Instant,
        todayEnd: Instant,
        todayList: Boolean,
        zone: ZoneId,
        upcomingEnd: Instant?,
    ): TaskGroupKey {
        val section = TaskSections.sectionOf(task, todayStart, todayEnd, todayList, zone, upcomingEnd)
        return if (perDay && section == TaskSection.UPCOMING) {
            TaskGroupKey.Day(requireNotNull(task.dateOf(TaskEnd.DUE, zone)))
        } else {
            TaskGroupKey.Section(section)
        }
    }

    /** Overdue → Today → Upcoming (or each later day) → No date → Later. */
    private fun dueRank(key: TaskGroupKey): Int = when (key) {
        is TaskGroupKey.Day -> TaskSection.UPCOMING.ordinal
        is TaskGroupKey.Section -> key.section.ordinal
        is TaskGroupKey.OfPriority, is TaskGroupKey.OfList -> error("not a due-date group: $key")
    }
}

/** The key a view's grouping is remembered under; `null` for views that have no task-list screen. */
fun TaskFilter.groupingKey(): String? = when (this) {
    is TaskFilter.OfList -> "${TaskGroupKey.LIST_PREFIX}$listId"
    is TaskFilter.Smart -> "smart:${list.name}"
    is TaskFilter.Tagged -> "tag:$tag"
    is TaskFilter.Saved -> "saved:$id"
    is TaskFilter.OfLists -> null
    // One grouping for every day the week strip opens.
    is TaskFilter.DueOn -> "dueOn"
    // One grouping for every block's custom rules.
    is TaskFilter.Matching -> "rules"
}
