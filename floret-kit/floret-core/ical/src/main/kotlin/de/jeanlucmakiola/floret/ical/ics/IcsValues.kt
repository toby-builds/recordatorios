package de.jeanlucmakiola.floret.ical.ics

import de.jeanlucmakiola.floret.ical.zoneOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

/**
 * Value codecs for [IcsProperty] values that are written back: TEXT lists,
 * DATE / DATE-TIME and DURATION. Unlike [IcsParser], a value is read only in
 * its exact basic form, and one that cannot be written back the same way says
 * so ([TimeValue.Unrepresentable]).
 */
object IcsValues {

    // java.time's SMART resolution, as Agendula read these before: an impossible
    // day such as 20260230 is clamped to the month's last, not rejected.
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    /**
     * A multi-valued TEXT property (`CATEGORIES`, §3.8.1.2): split on the
     * commas that are not escaped, then unescape each value.
     */
    fun parseTextList(value: String): List<String> {
        val values = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '\\' && i + 1 < value.length -> {
                    current.append(c).append(value[i + 1])
                    i += 2
                    continue
                }
                c == ',' -> {
                    values += unescapeText(current.toString(), keepUnknownEscapes = true)
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        values += unescapeText(current.toString(), keepUnknownEscapes = true)
        return values
    }

    /** The inverse of [parseTextList]. */
    fun formatTextList(values: List<String>): String = values.joinToString(",", transform = ::escapeText)

    /** How a DATE / DATE-TIME property was written, and whether it can be written the same way again. */
    sealed interface TimeValue {
        /** `VALUE=DATE`, as UTC midnight of the date. */
        data class Date(val instant: Instant) : TimeValue

        /** A UTC instant (`…Z`), or a zoned one whose `TZID` this JVM knows. */
        data class Timed(val instant: Instant, val tzid: String?) : TimeValue

        /**
         * A form that reads but does not write back: a floating time (no `Z`,
         * no `TZID`), or a `TZID` absent from this JVM's tz data. [instant] is
         * a best-effort reading, wall clock as UTC.
         */
        data class Unrepresentable(val instant: Instant?, val reason: String) : TimeValue
    }

    /**
     * Reads a DATE or DATE-TIME property. An unknown `TZID` is
     * [TimeValue.Unrepresentable], not UTC: RFC 5545 lets a file define a zone
     * of its own, and guessing would move the time by hours.
     */
    fun parseTime(property: IcsProperty): TimeValue {
        val raw = property.value.trim()
        val isDate = property.param("VALUE").equals("DATE", ignoreCase = true) ||
            (raw.length == 8 && !raw.contains('T'))

        if (isDate) {
            val date = parseDate(raw)
                ?: return TimeValue.Unrepresentable(null, "unparseable DATE")
            return TimeValue.Date(date.atStartOfDayIn(TimeZone.UTC))
        }

        val utc = raw.endsWith("Z")
        val local = parseDateTime(raw.removeSuffix("Z"))
            ?: return TimeValue.Unrepresentable(null, "unparseable DATE-TIME")
        val asUtc = local.toInstant(TimeZone.UTC)

        if (utc) return TimeValue.Timed(asUtc, null)

        val tzid = property.param("TZID")
            ?: return TimeValue.Unrepresentable(asUtc, "floating time")
        val zone = zoneOrNull(tzid)
            ?: return TimeValue.Unrepresentable(asUtc, "unknown TZID $tzid")
        return TimeValue.Timed(local.toInstant(zone), tzid)
    }

    /** The instant [value] denotes, however well it could be read. */
    fun readInstant(value: TimeValue): Instant? = when (value) {
        is TimeValue.Date -> value.instant
        is TimeValue.Timed -> value.instant
        is TimeValue.Unrepresentable -> value.instant
    }

    /** The wall clock of a floating date-time (no `Z`, no `TZID`), or null for any other value. */
    fun floatingWall(property: IcsProperty): LocalDateTime? {
        val raw = property.value.trim()
        if (property.param("TZID") != null || raw.endsWith("Z") || !raw.contains('T')) return null
        if (property.param("VALUE").equals("DATE", ignoreCase = true)) return null
        return parseDateTime(raw)
    }

    private fun parseDate(raw: String): LocalDate? =
        runCatching { java.time.LocalDate.parse(raw, DATE).toKotlinLocalDate() }.getOrNull()

    private fun parseDateTime(raw: String): LocalDateTime? =
        runCatching { java.time.LocalDateTime.parse(raw, DATE_TIME).toKotlinLocalDateTime() }.getOrNull()

    /** `20260904`, the date of [instant] in UTC — the all-day form. */
    fun formatDate(instant: Instant): String = instant.toLocalDateTime(TimeZone.UTC).date.toBasic()

    /** `20260904T080000Z`, or the wall clock in [tzid] when it names a zone this JVM knows. */
    fun formatDateTime(instant: Instant, tzid: String?): String {
        val zone = tzid?.let(::zoneOrNull) ?: return instant.toUtcBasic()
        return instant.toLocalDateTime(zone).toBasic()
    }

    private val DURATION = Regex(
        "([+-])?P(?:(\\d+)W|(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * RFC 5545 §3.3.6 `dur-value` in signed seconds: `-PT15M` → -900, `P1W` →
     * 604800. Null when it does not parse. A little laxer than the grammar
     * (`PT1H5S` skips the minutes), so another client's alarm is not left unread
     * over a form nobody misreads.
     */
    fun parseDuration(value: String): Long? {
        val match = DURATION.matchEntire(value.trim()) ?: return null
        val (sign, weeks, days, hours, minutes, seconds) = match.destructured
        // "P" and "PT" alone match the pattern and mean nothing.
        if (listOf(weeks, days, hours, minutes, seconds).all(String::isEmpty)) return null
        if (value.trim().endsWith("T", ignoreCase = true)) return null
        fun part(text: String, scale: Long): Long =
            if (text.isEmpty()) 0L else Math.multiplyExact(text.toLong(), scale)
        val total = runCatching {
            listOf(
                part(weeks, 7 * 86_400L), part(days, 86_400L),
                part(hours, 3_600L), part(minutes, 60L), part(seconds, 1L),
            ).reduce(Math::addExact)
        }.getOrNull() ?: return null
        return if (sign == "-") -total else total
    }

    /** The inverse of [parseDuration], in days and time, never weeks: `-PT15M`, `-P1D`, `PT0S`. */
    fun formatDuration(seconds: Long): String {
        if (seconds == 0L) return "PT0S"
        val magnitude = kotlin.math.abs(seconds)
        val days = magnitude / 86_400
        val hours = magnitude % 86_400 / 3_600
        val minutes = magnitude % 3_600 / 60
        val rest = magnitude % 60
        return buildString {
            if (seconds < 0) append('-')
            append('P')
            if (days > 0) append(days).append('D')
            if (hours > 0 || minutes > 0 || rest > 0) {
                append('T')
                if (hours > 0) append(hours).append('H')
                if (minutes > 0) append(minutes).append('M')
                if (rest > 0) append(rest).append('S')
            }
        }
    }
}
