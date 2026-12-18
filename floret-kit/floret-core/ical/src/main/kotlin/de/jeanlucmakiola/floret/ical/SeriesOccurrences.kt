package de.jeanlucmakiola.floret.ical

import de.jeanlucmakiola.floret.ical.ics.parseBasicDate
import de.jeanlucmakiola.floret.ical.ics.parseBasicDateTime
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The parts of a stored event that decide when it occurs: a series master or a
 * one-off. [exDates] and [rDates] are in the shape [de.jeanlucmakiola.floret.ical.ics.IcsParser]
 * reads them into: `yyyyMMdd` for an all-day series, a UTC `yyyyMMddTHHmmssZ`
 * stamp (or a floating one, in [zoneId]) otherwise.
 */
data class SeriesTiming(
    val start: Instant,
    val end: Instant,
    val isAllDay: Boolean,
    /** IANA zone the series' wall clock lives in; `UTC` for all-day and for UTC-anchored series. */
    val zoneId: String,
    val recurrenceRule: String? = null,
    val exDates: List<String> = emptyList(),
    val rDates: List<String> = emptyList(),
)

/**
 * How long one occurrence lasts. An all-day event whose end is missing or
 * equal to its start still covers its day; the end is the exclusive next midnight.
 */
val SeriesTiming.occurrenceMillis: Long
    get() {
        val span = (end.toEpochMilliseconds() - start.toEpochMilliseconds()).coerceAtLeast(0L)
        return if (isAllDay) span.coerceAtLeast(DAY_MILLIS) else span
    }

/**
 * The occurrence starts of this event that overlap `[from, to)`, ascending:
 * the rule's dates at the start's wall-clock time in [SeriesTiming.zoneId], the
 * `RDATE`s added and the `EXDATE`s taken out. A one-off event yields its own
 * start when it overlaps.
 *
 * Only the rules [parseSimpleRecurrence] reads are expanded. Any other rule
 * yields the first occurrence alone: a half-right RRULE engine would put events
 * on wrong days, which is worse than showing too few. Overrides
 * (`RECURRENCE-ID`) are the caller's: it drops the starts they replace and
 * adds the overrides themselves.
 *
 * Ported from calendula-desktop's `StoreInstances`.
 */
fun SeriesTiming.occurrenceStarts(from: Instant, to: Instant): List<Instant> {
    val duration = occurrenceMillis
    val rangeBegin = from.toEpochMilliseconds()
    val rangeEnd = to.toEpochMilliseconds()
    val zone = zoneOrNull(zoneId) ?: TimeZone.currentSystemDefault()
    val excluded = exDates.mapNotNullTo(HashSet()) { stampInstant(it, zone)?.toEpochMilliseconds() }
    val out = sortedSetOf<Long>()
    fun consider(begin: Long) {
        if (begin !in excluded && overlaps(begin, begin + duration, rangeBegin, rangeEnd)) out += begin
    }
    rDates.forEach { stamp -> stampInstant(stamp, zone)?.let { consider(it.toEpochMilliseconds()) } }

    val rule = recurrenceRule?.takeIf { it.isNotBlank() }?.let { parseSimpleRecurrence(it, zone) }
    if (rule == null) {
        consider(start.toEpochMilliseconds())
        return out.map(Instant::fromEpochMilliseconds)
    }

    val startLocal = start.toLocalDateTime(zone)
    val until = (rule.end as? RecurrenceEnd.Until)?.date
    val maxCount = (rule.end as? RecurrenceEnd.Count)?.times ?: Int.MAX_VALUE
    // upcomingOccurrences is limit-based and gives up after its own period cap,
    // so a long series is walked in chunks anchored on the last date it
    // returned. COUNT would restart in every chunk, so the end is applied here
    // and the rule handed on without one.
    val unbounded = rule.copy(end = RecurrenceEnd.Never)
    var anchor = startLocal.date
    var seeded = false
    var count = 0
    var scanned = 0
    walk@ while (true) {
        val dates = unbounded.upcomingOccurrences(anchor, OCCURRENCE_CHUNK)
        // Every chunk after the first starts with its anchor, already counted.
        val fresh = if (seeded) dates.drop(1) else dates
        seeded = true
        if (fresh.isEmpty()) break
        for (date in fresh) {
            if (until != null && date > until) break@walk
            if (++count > maxCount) break@walk
            if (++scanned > MAX_OCCURRENCES) break@walk
            val begin = LocalDateTime(date, startLocal.time).toInstant(zone).toEpochMilliseconds()
            if (begin >= rangeEnd) break@walk
            consider(begin)
        }
        anchor = dates.last()
    }
    return out.map(Instant::fromEpochMilliseconds)
}

/** An EXDATE/RDATE stamp as the instant it names; `null` for one it cannot read. */
private fun stampInstant(stamp: String, zone: TimeZone): Instant? {
    val value = stamp.trim()
    return when {
        value.length == 8 -> parseBasicDate(value)?.atStartOfDayIn(TimeZone.UTC)
        value.endsWith("Z", ignoreCase = true) -> parseBasicDateTime(value)?.toInstant(TimeZone.UTC)
        else -> parseBasicDateTime(value)?.toInstant(zone)
    }
}

/** Half-open overlap; a zero-length event still occupies its own instant. */
private fun overlaps(begin: Long, end: Long, rangeBegin: Long, rangeEnd: Long): Boolean =
    begin < rangeEnd && maxOf(end, begin + 1) > rangeBegin

private const val DAY_MILLIS = 86_400_000L

/** Dates requested per [upcomingOccurrences] call while chunking a series. */
private const val OCCURRENCE_CHUNK = 512

/**
 * How many occurrences of one series may be examined before the walk gives up:
 * enough for a daily series running for half a century, bounded so an endless
 * rule asked about the far future cannot spin.
 */
private const val MAX_OCCURRENCES = 20_000
