package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant

/**
 * The overdue digest (#197): one notification at the times the user picks,
 * listing the open tasks whose date has passed.
 */
object OverdueDigest {

    /**
     * The date a task is overdue by: its due, or its start when it has no due.
     * Unlike the Overdue smart list, which goes by the due day alone.
     */
    fun anchorOf(task: Task): TaskEnd? = when {
        task.due != null -> TaskEnd.DUE
        task.start != null -> TaskEnd.START
        else -> null
    }

    /**
     * Whether [task] is open and its [anchorOf] has passed by [now]: a time
     * once it is behind, a date without a time once its day is over.
     */
    fun isOverdue(task: Task, now: Instant, zone: ZoneId): Boolean {
        if (task.isClosed) return false
        val end = anchorOf(task) ?: return false
        if (task.hasTime(end)) return task.valueOf(end)!! < now
        val date = task.dateOf(end, zone) ?: return false
        return date < java.time.Instant.ofEpochMilli(now.toEpochMilliseconds()).atZone(zone).toLocalDate()
    }

    /**
     * The tasks a digest at [now] lists, longest overdue first: of [tasks], those
     * [isOverdue], but not of a list in [hidden] (kept out of the smart lists),
     * and a recurring series once, by its earliest occurrence.
     */
    fun select(tasks: List<Task>, hidden: Set<Long>, now: Instant, zone: ZoneId): List<Task> =
        tasks.asSequence()
            .filter { it.listId !in hidden && isOverdue(it, now, zone) }
            .sortedWith(compareBy<Task> { sortKey(it, zone) }.thenBy { it.title })
            .distinctBy { it.seriesId ?: it.taskId }
            .toList()

    /** When [task] became overdue, for ordering: a date without a time counts from the start of its day. */
    private fun sortKey(task: Task, zone: ZoneId): Long {
        val end = anchorOf(task) ?: return Long.MAX_VALUE
        if (task.hasTime(end)) return task.valueOf(end)!!.toEpochMilliseconds()
        return task.dateOf(end, zone)!!.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /**
     * The next digest after [now] (epoch millis) at one of [times] (minutes from
     * midnight) in [zone]; null without any. A time a clock change skips moves
     * on with it, as [java.time.ZonedDateTime] does.
     */
    fun nextAt(times: List<Int>, now: Long, zone: ZoneId): Long? {
        if (times.isEmpty()) return null
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return (0L..1L).asSequence()
            .flatMap { days -> times.asSequence().map { today.plusDays(days) to it } }
            .map { (date, minute) -> date.atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone).toInstant().toEpochMilli() }
            .filter { it > now }
            .minOrNull()
    }
}
