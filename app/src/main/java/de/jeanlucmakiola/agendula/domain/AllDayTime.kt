package de.jeanlucmakiola.agendula.domain

import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Instant

/**
 * All-day tasks are date-only in iCalendar. OpenTasks reads them back through
 * `DateTime.toAllDay()`, which discards the time-of-day and resolves the
 * remaining date against UTC — so the storage convention is **UTC midnight of
 * the intended calendar date, with a null timezone**. Timed tasks, by contrast,
 * are ordinary instants rendered in the device's zone.
 *
 * These two conventions disagree about which day a given instant is, which is
 * why every all-day value needs an explicit conversion rather than a raw
 * `Instant` passed straight through.
 */

/** UTC midnight of [date] — the storage form for an all-day value. */
fun allDayInstantOf(date: java.time.LocalDate): Instant =
    Instant.fromEpochMilliseconds(date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())

/**
 * The calendar date this instant denotes: read in UTC for [allDay] values,
 * in [zone] for timed ones.
 */
fun Instant.calendarDate(allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): java.time.LocalDate =
    java.time.Instant.ofEpochMilli(toEpochMilliseconds())
        .atZone(if (allDay) ZoneOffset.UTC else zone)
        .toLocalDate()

/**
 * Move an instant across the two conventions when the all-day switch flips, so
 * the day the user is looking at stays put. Without this, toggling all-day off
 * turns a UTC-midnight value into "02:00" in Berlin (or the previous day, 19:00,
 * in New York) — reading to the user as "the time reset itself".
 */
fun Instant.rebasedForAllDay(allDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): Instant =
    if (allDay) allDayInstantOf(calendarDate(allDay = false, zone = zone))
    else Instant.fromEpochMilliseconds(
        calendarDate(allDay = true).atStartOfDay(zone).toInstant().toEpochMilli(),
    )

/**
 * The one end of a task's span that has a date but no time of day while the
 * other end has one (#101). Both ends without a time are an all-day task.
 *
 * RFC 5545 makes `DTSTART` and `DUE` share a value type, so such a task is
 * timed on the wire and in storage: the untimed end is the start of its day
 * ([START]) or its last second ([DUE]) in the task's zone, and only this flag
 * (`X-AGENDULA-NO-TIME` on the property) says it carries no time. Its date is
 * read back in that same zone ([untimedDate]), never in the device's.
 */
enum class TaskEnd {
    START,
    DUE,
    ;

    val other: TaskEnd get() = if (this == START) DUE else START
}

/**
 * A task's two ends and how to read them: all-day, one end [untimed], or both
 * timed. [timeZone] is the zone an untimed end was written in; null reads it in
 * the device's.
 */
data class TaskDates(
    val start: Instant?,
    val due: Instant?,
    val isAllDay: Boolean,
    val untimed: TaskEnd? = null,
    val timeZone: String? = null,
) {
    fun valueOf(end: TaskEnd): Instant? = if (end == TaskEnd.START) start else due

    /** Whether [end] carries a time of day. */
    fun hasTime(end: TaskEnd): Boolean = !isAllDay && untimed != end

    /** The end a reminder counts from: its own when the task has it, else the other. */
    fun reminderEnd(fromStart: Boolean): TaskEnd = when {
        fromStart -> if (start != null) TaskEnd.START else TaskEnd.DUE
        else -> if (due != null) TaskEnd.DUE else TaskEnd.START
    }

    /** Whether a reminder [fromStart] counts from an end without a time beside a timed one. */
    fun countsFromUntimed(fromStart: Boolean): Boolean = !isAllDay && untimed == reminderEnd(fromStart)
}

/**
 * Marks the date-time `DTSTART` or `DUE` that stands for a date without a time
 * ([TaskEnd]). A parameter rather than a property, so a client that rewrites the
 * value drops the mark with it.
 */
const val NO_TIME_PARAM = "X-AGENDULA-NO-TIME"

/** [timeZone] when it names a zone this device knows, else null. */
fun knownZone(timeZone: String?): String? = timeZone?.takeIf { runCatching { ZoneId.of(it) }.isSuccess }

/** [timeZone] when it names a zone this device knows, else [fallback]. */
fun zoneOr(timeZone: String?, fallback: ZoneId = ZoneId.systemDefault()): ZoneId =
    knownZone(timeZone)?.let(ZoneId::of) ?: fallback

/**
 * The wall clock an untimed [end] on [date] is written at where no zone
 * applies (a floating value): the first or the last second of the day.
 */
fun untimedWall(end: TaskEnd, date: java.time.LocalDate): java.time.LocalDateTime = when (end) {
    TaskEnd.START -> date.atStartOfDay()
    TaskEnd.DUE -> date.atTime(23, 59, 59)
}

/**
 * The stored instant for [date] on an untimed [end]: the first or the last
 * second of the day. A day starting in a clock change starts at its first
 * valid moment, not at a 00:00 that does not exist.
 */
fun untimedInstantOf(end: TaskEnd, date: java.time.LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant {
    val at = if (end == TaskEnd.START) date.atStartOfDay(zone) else untimedWall(end, date).atZone(zone)
    return Instant.fromEpochMilliseconds(at.toInstant().toEpochMilli())
}

/**
 * The untimed [end] stored at [value] in [fromZone], moved by [days] whole
 * days and written in [toZone]: whole days, so a clock change on the way
 * cannot push it off its date.
 */
fun untimedMoved(
    end: TaskEnd,
    value: Instant,
    days: Long,
    fromZone: String?,
    toZone: ZoneId = ZoneId.systemDefault(),
): Instant = untimedInstantOf(end, value.untimedDate(fromZone).plusDays(days), toZone)

/** The date an untimed end stored at this instant stands for, read in the task's [timeZone]. */
fun Instant.untimedDate(timeZone: String?, fallback: ZoneId = ZoneId.systemDefault()): java.time.LocalDate =
    calendarDate(allDay = false, zone = zoneOr(timeZone, fallback))
