package de.jeanlucmakiola.floret.time

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

/**
 * Locale-aware display formatting for the [kotlin.time.Instant]s the domain
 * uses. Kept tiny and dependency-free; the data layer stores instants, the UI
 * renders them in the device's zone and locale.
 */
// Every formatter takes the default FORMAT locale when it formats, not when this
// file loads: the kits' core-locale switches the app language in-process. FORMAT,
// not the display locale, is what java.time's localized styles use, and it can
// differ from the display language on the desktop (regional settings).
private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

private fun formatLocale(): Locale = Locale.getDefault(Locale.Category.FORMAT)

private fun DateTimeFormatter.inDefaultLocale(): DateTimeFormatter = withLocale(formatLocale())

private fun Instant.atSystemZone() =
    java.time.Instant.ofEpochMilli(toEpochMilliseconds())
        .atZone(ZoneId.systemDefault())

/**
 * The zone an instant should be read in to recover the date it denotes.
 *
 * All-day items are date-only in iCalendar and are stored as **UTC midnight** of
 * their calendar date (the convention the tasks/calendar providers read back).
 * Rendering one in the device zone shows the previous day for anyone west of
 * UTC — so all-day values resolve against UTC, timed values against the device.
 */
private fun Instant.atDisplayZone(allDay: Boolean) =
    if (allDay) java.time.Instant.ofEpochMilli(toEpochMilliseconds()).atZone(ZoneOffset.UTC)
    else atSystemZone()

/** Medium localized date, e.g. "18 Jun 2026". */
fun Instant.formatDate(allDay: Boolean = false): String =
    atDisplayZone(allDay).format(dateFormatter.inDefaultLocale())

private val timeFormatter24: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val timeFormatter12: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

/**
 * Short time, e.g. "14:30". [is24Hour] forces a 12- or 24-hour clock; null keeps
 * the locale's own short pattern.
 */
fun Instant.formatTime(is24Hour: Boolean? = null): String {
    val formatter = when (is24Hour) {
        null -> timeFormatter
        true -> timeFormatter24
        false -> timeFormatter12
    }.inDefaultLocale()
    return atSystemZone().format(formatter)
}

/** Date alone for all-day items, otherwise date + time. */
fun Instant.formatDateTime(allDay: Boolean, is24Hour: Boolean? = null): String =
    if (allDay) formatDate(allDay = true) else "${formatDate()} · ${formatTime(is24Hour)}"

// The locale's medium date pattern with the year token stripped, e.g. "20 Jun" /
// "Jun 20" — derived from the pattern so day/month order still follows the locale.
// Built once per locale.
private val dateNoYearFormatters = ConcurrentHashMap<Locale, DateTimeFormatter>()

private fun dateNoYearFormatter(): DateTimeFormatter =
    dateNoYearFormatters.computeIfAbsent(formatLocale()) { locale ->
        val medium = DateTimeFormatterBuilder.getLocalizedDateTimePattern(
            FormatStyle.MEDIUM, null, IsoChronology.INSTANCE, locale,
        )
        runCatching { DateTimeFormatter.ofPattern(stripYear(medium), locale) }
            .getOrDefault(dateFormatter.withLocale(locale))
    }

/**
 * Removes the year field from a [DateTimeFormatter] pattern together with the
 * literals that belong to it — the separator after it, or before it when it is
 * the last field (keeping a dot that closes the previous field). Quoted literals
 * stay whole, so ru-RU's "d MMM y 'г'." becomes "d MMM" rather than an
 * unterminated quote.
 */
internal fun stripYear(pattern: String): String {
    val tokens = tokenizePattern(pattern)
    val year = tokens.indexOfFirst { it.isField && it.text.first() in "yu" }
    if (year < 0) return pattern
    var end = year + 1
    while (end < tokens.size && !tokens[end].isField) end++
    var start = year
    if (end == tokens.size) {
        while (start > 0 && !tokens[start - 1].isField) start--
        // An abbreviation dot ends the previous field, as in de-DE "05.03." — keep it.
        if (start < year && tokens[start].text == ".") start++
    }
    return (tokens.subList(0, start) + tokens.subList(end, tokens.size))
        .joinToString("") { it.text }
        .trim()
}

private class PatternToken(val text: String, val isField: Boolean)

private fun tokenizePattern(pattern: String): List<PatternToken> {
    val tokens = mutableListOf<PatternToken>()
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        val start = i
        when {
            c == '\'' -> {
                i++
                while (i < pattern.length) {
                    if (pattern[i] == '\'') {
                        if (i + 1 < pattern.length && pattern[i + 1] == '\'') i += 2 else { i++; break }
                    } else i++
                }
                tokens += PatternToken(pattern.substring(start, i), isField = false)
            }
            c in 'a'..'z' || c in 'A'..'Z' -> {
                while (i < pattern.length && pattern[i] == c) i++
                tokens += PatternToken(pattern.substring(start, i), isField = true)
            }
            else -> {
                i++
                tokens += PatternToken(pattern.substring(start, i), isField = false)
            }
        }
    }
    return tokens
}

/**
 * Compact form for dense list rows: the year is dropped when the date is in the
 * current year, and the time is dropped when it carries no information (all-day
 * items, or a midnight time). Examples: "20 Jun", "20 Jun · 14:30", "20 Jun 2027".
 */
fun Instant.formatDateTimeCompact(allDay: Boolean, is24Hour: Boolean? = null): String {
    val zdt = atDisplayZone(allDay)
    val datePart =
        if (zdt.year == LocalDate.now(ZoneId.systemDefault()).year) zdt.format(dateNoYearFormatter())
        else formatDate(allDay)
    return if (allDay || zdt.toLocalTime() == LocalTime.MIDNIGHT) datePart
    else "$datePart · ${formatTime(is24Hour)}"
}
