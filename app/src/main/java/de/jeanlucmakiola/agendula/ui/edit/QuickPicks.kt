package de.jeanlucmakiola.agendula.ui.edit

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The one-tap dates the start / due picker offers above its calendar row. */
internal enum class QuickDate(val daysFromToday: Long) {
    Today(0),
    Tomorrow(1),
    NextWeek(7),
    ;

    fun resolve(today: LocalDate): LocalDate = today.plusDays(daysFromToday)

    companion object {
        /** The quick date [date] matches, or null when it needs the calendar. */
        fun of(date: LocalDate, today: LocalDate): QuickDate? = entries.firstOrNull { it.resolve(today) == date }
    }
}

/** The one-tap times of day the start / due picker offers. */
internal enum class QuickTime(val time: LocalTime) {
    Morning(LocalTime.of(8, 0)),
    Noon(LocalTime.of(12, 0)),
    Afternoon(LocalTime.of(15, 0)),
    Evening(LocalTime.of(20, 0)),
    ;

    companion object {
        fun of(time: LocalTime): QuickTime? = time.truncatedTo(ChronoUnit.MINUTES).let { t -> entries.firstOrNull { it.time == t } }
    }
}

/**
 * Time to stage for a date picked without one: the next full hour after now
 * (or [floor], when later) on that day, the morning preset on any other day,
 * and never past [ceiling] on its day.
 */
internal fun defaultPickerTime(
    date: LocalDate,
    now: LocalDateTime,
    floor: LocalDateTime? = null,
    ceiling: LocalDateTime? = null,
): LocalTime {
    val from = if (floor != null && floor > now) floor else now
    val time = when {
        date != from.toLocalDate() -> QuickTime.Morning.time
        from.hour == 23 -> LocalTime.of(23, 59)
        else -> LocalTime.of(from.hour + 1, 0)
    }
    val cap = ceiling?.takeIf { it.toLocalDate() == date }?.toLocalTime()?.truncatedTo(ChronoUnit.MINUTES)
    return if (cap != null && time > cap) cap else time
}

/**
 * Date for a time picked without one: the first day on which [time] is not
 * behind now or [floor], pulled back to the last day that keeps it within
 * [ceiling].
 */
internal fun defaultPickerDate(
    time: LocalTime,
    now: LocalDateTime,
    floor: LocalDateTime? = null,
    ceiling: LocalDateTime? = null,
): LocalDate {
    val from = (if (floor != null && floor > now) floor else now).truncatedTo(ChronoUnit.MINUTES)
    val day = from.toLocalDate().let { if (it.atTime(time) < from) it.plusDays(1) else it }
    if (ceiling == null || day.atTime(time) <= ceiling) return day
    val last = ceiling.toLocalDate()
    return if (last.atTime(time) <= ceiling) last else last.minusDays(1)
}

/** Date for "No time" picked without one: today, or the nearest day [floor] and [ceiling] allow. */
internal fun defaultNoTimeDate(today: LocalDate, floor: LocalDateTime? = null, ceiling: LocalDateTime? = null): LocalDate {
    val day = floor?.toLocalDate()?.takeIf { it > today } ?: today
    val last = ceiling?.toLocalDate()
    return if (last != null && day > last) last else day
}
