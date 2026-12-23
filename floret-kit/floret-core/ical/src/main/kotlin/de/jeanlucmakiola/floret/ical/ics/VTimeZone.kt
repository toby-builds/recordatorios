package de.jeanlucmakiola.floret.ical.ics

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.zone.ZoneOffsetTransitionRule
import java.util.Locale

/**
 * A `VTIMEZONE` for [zoneId] from the JDK's tz data, for a resource that names
 * the zone in a `TZID` but does not define it. RFC 5545 asks for the
 * definition; servers such as Nextcloud keep what they are sent, and other
 * clients read times by it.
 *
 * A zone with daylight saving gets a `STANDARD` and a `DAYLIGHT` part with the
 * yearly rule it follows today; one without, a single `STANDARD` part.
 * History before 1970 is not written: no event of ours reaches back there.
 */
fun vTimeZone(zoneId: String): List<String> {
    val rules = ZoneId.of(zoneId).rules
    val out = mutableListOf("BEGIN:VTIMEZONE", "TZID:$zoneId")
    val transitions = rules.transitionRules
    if (transitions.size == 2) {
        for (rule in transitions.sortedBy { it.offsetAfter.totalSeconds }) {
            val daylight = rule.offsetAfter.totalSeconds > rule.offsetBefore.totalSeconds
            out += if (daylight) "BEGIN:DAYLIGHT" else "BEGIN:STANDARD"
            out += "DTSTART:${firstLocalStart(rule)}"
            out += "TZOFFSETFROM:${offsetText(rule.offsetBefore)}"
            out += "TZOFFSETTO:${offsetText(rule.offsetAfter)}"
            out += "RRULE:FREQ=YEARLY;BYMONTH=${rule.month.value};BYDAY=${byDay(rule)}"
            out += if (daylight) "END:DAYLIGHT" else "END:STANDARD"
        }
    } else {
        val offset = rules.getOffset(Instant.now())
        out += "BEGIN:STANDARD"
        out += "DTSTART:19700101T000000"
        out += "TZOFFSETFROM:${offsetText(offset)}"
        out += "TZOFFSETTO:${offsetText(offset)}"
        out += "END:STANDARD"
    }
    out += "END:VTIMEZONE"
    return out
}

/** The rule's change in 1970, as the local wall clock before it. */
private fun firstLocalStart(rule: ZoneOffsetTransitionRule): String {
    val transition = rule.createTransition(1970)
    val local: LocalDateTime = transition.dateTimeBefore
    return "%04d%02d%02dT%02d%02d%02d".format(Locale.ROOT, local.year, local.monthValue, local.dayOfMonth, local.hour, local.minute, local.second)
}

/**
 * `BYDAY` of a rule: "last Sunday" (`-1SU`), or the n-th weekday on or after
 * the rule's day of month (`2SU` for the 8th–14th).
 */
private fun byDay(rule: ZoneOffsetTransitionRule): String {
    val day = rule.dayOfWeek ?: DayOfWeek.SUNDAY
    val code = day.name.take(2)
    val indicator = rule.dayOfMonthIndicator
    // "On or after the 25th" in a 31-day month is the last such weekday, as the JDK spells it.
    val last = indicator < 0 || indicator + 6 >= rule.month.length(false)
    return if (last) "-1$code" else "${(indicator - 1) / 7 + 1}$code"
}

private fun offsetText(offset: ZoneOffset): String {
    val total = offset.totalSeconds
    val sign = if (total < 0) "-" else "+"
    val abs = kotlin.math.abs(total)
    return "%s%02d%02d".format(Locale.ROOT, sign, abs / 3600, (abs % 3600) / 60)
}
