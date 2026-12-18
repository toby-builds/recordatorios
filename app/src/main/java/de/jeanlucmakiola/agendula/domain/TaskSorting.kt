package de.jeanlucmakiola.agendula.domain

import java.time.ZoneId

/** Default task ordering, extracted so it's unit-testable without the repository. */
object TaskSorting {
    /**
     * Open before completed; within each: due-soonest (none last), priority,
     * title. A due without a time, all-day or not, counts from the start of its
     * day in [zone].
     */
    fun default(zone: ZoneId = ZoneId.systemDefault()): Comparator<Task> = compareBy(
        { it.isCompleted },
        { it.due == null },
        { dueKey(it, zone) },
        { -it.priority.ordinal },
        { it.title.lowercase() },
    )
}

private fun dueKey(task: Task, zone: ZoneId): Long =
    task.wallClock(TaskEnd.DUE, zone)?.toEpochMilliseconds() ?: Long.MAX_VALUE

/** The orders a user can pick for a task list. Open tasks always come before closed ones. */
enum class TaskSortOrder { DUE, PRIORITY, TITLE, CREATED }

/** A comparator for this order, reading dates in this device's zone as it is now. */
fun TaskSortOrder.comparator(): Comparator<Task> = when (this) {
    TaskSortOrder.DUE -> TaskSorting.default()
    TaskSortOrder.PRIORITY -> ZoneId.systemDefault().let { zone ->
        compareBy<Task>(
            { it.isCompleted },
            { -it.priority.ordinal },
            { dueKey(it, zone) },
            { it.title.lowercase() },
        )
    }
    TaskSortOrder.TITLE -> compareBy({ it.isCompleted }, { it.title.lowercase() })
    TaskSortOrder.CREATED -> compareBy<Task>(
        { it.isCompleted },
        { -(it.created?.toEpochMilliseconds() ?: 0L) },
        { it.title.lowercase() },
    )
}
