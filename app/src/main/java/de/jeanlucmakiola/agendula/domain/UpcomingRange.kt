package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/** How far ahead the Upcoming smart list reaches; [ALL] has no limit. */
enum class UpcomingRange {
    ALL, WEEK, TWO_WEEKS, MONTH, THREE_MONTHS, YEAR;

    /** The last day Upcoming shows when today is [today]; `null` for no limit. */
    fun lastDay(today: LocalDate): LocalDate? = when (this) {
        ALL -> null
        WEEK -> today.plusWeeks(1)
        TWO_WEEKS -> today.plusWeeks(2)
        MONTH -> today.plusMonths(1)
        THREE_MONTHS -> today.plusMonths(3)
        YEAR -> today.plusYears(1)
    }

    /** Local midnight after [lastDay], the bound a due must fall before; `null` for no limit. */
    fun end(now: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val today = now.calendarDate(allDay = false, zone = zone)
        val last = lastDay(today) ?: return null
        return startOfDay(last.plusDays(1), zone)
    }
}

/** Local midnight starting [date] in [zone]. */
fun startOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant =
    Instant.fromEpochMilliseconds(date.atStartOfDay(zone).toInstant().toEpochMilli())

/** Whether [task] is due before [end]; an undated task never is. */
fun dueBefore(task: Task, end: Instant, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    task.wallClock(TaskEnd.DUE, zone)?.let { it < end } ?: false

/**
 * Whether [task] is within the reach of Upcoming that ends at [end] (see
 * [UpcomingRange.end]); `null` is no limit. The one place the range applies.
 */
fun withinUpcoming(task: Task, end: Instant?, zone: ZoneId = ZoneId.systemDefault()): Boolean =
    end == null || dueBefore(task, end, zone)
