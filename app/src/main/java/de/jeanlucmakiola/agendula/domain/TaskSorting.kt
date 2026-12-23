package de.jeanlucmakiola.agendula.domain

import java.time.ZoneId

/** Default task ordering, extracted so it's unit-testable without the repository. */
object TaskSorting {
    /**
     * Open before completed; within each: due-soonest (none last), priority,
     * title. A due without a time, all-day or not, counts from the start of its
     * day in [zone].
     */
    fun default(zone: ZoneId = ZoneId.systemDefault()): Comparator<Task> = TaskSort().comparator(zone)
}

/** The orders a user can pick for a task list, in the picker's order. Open tasks always come before closed ones. */
enum class TaskSortOrder { DUE, START, PRIORITY, TITLE, CREATED }

/**
 * An [order] and its direction. Each order has a natural direction (soonest,
 * highest, A–Z, newest first); [reversed] turns its own key round. Open still
 * come before completed and tasks without the key last, and ties keep their
 * natural order.
 */
data class TaskSort(val order: TaskSortOrder = TaskSortOrder.DUE, val reversed: Boolean = false)

/** A comparator for this sort, reading dates in [zone]. */
fun TaskSort.comparator(zone: ZoneId = ZoneId.systemDefault()): Comparator<Task> {
    fun Comparator<Task>.directed() = if (reversed) reversed() else this
    val dueSoonest = compareBy<Task>({ it.due == null }, { dateKey(it, TaskEnd.DUE, zone) })
    val highest = compareBy<Task> { -it.priority.ordinal }
    val title = compareBy<Task> { it.title.lowercase() }
    val open = compareBy<Task> { it.isCompleted }
    return when (order) {
        TaskSortOrder.DUE -> open
            .thenBy { it.due == null }
            .then(compareBy<Task> { dateKey(it, TaskEnd.DUE, zone) }.directed())
            .then(highest).then(title)
        TaskSortOrder.START -> open
            .thenBy { it.start == null }
            .then(compareBy<Task> { dateKey(it, TaskEnd.START, zone) }.directed())
            .then(dueSoonest).then(highest).then(title)
        TaskSortOrder.PRIORITY -> open
            .then(highest.directed())
            .then(dueSoonest).then(title)
        TaskSortOrder.TITLE -> open.then(title.directed())
        TaskSortOrder.CREATED -> open
            .thenBy { it.created == null }
            .then(compareBy<Task> { -(it.created?.toEpochMilliseconds() ?: 0L) }.directed())
            .then(title)
    }
}

/** A comparator for this order in its natural direction. */
fun TaskSortOrder.comparator(): Comparator<Task> = TaskSort(this).comparator()

private fun dateKey(task: Task, end: TaskEnd, zone: ZoneId): Long =
    task.wallClock(end, zone)?.toEpochMilliseconds() ?: Long.MAX_VALUE
