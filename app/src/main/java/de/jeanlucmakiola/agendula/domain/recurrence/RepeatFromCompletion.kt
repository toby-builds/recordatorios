package de.jeanlucmakiola.agendula.domain.recurrence

import de.jeanlucmakiola.agendula.domain.ical.ICalParser
import org.dmfs.rfc5545.DateTime
import org.dmfs.rfc5545.recur.Freq
import org.dmfs.rfc5545.recur.RecurrenceRule
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * A series whose next occurrence counts from when the current one was
 * completed rather than from its schedule, as tasks.org's "repeat from
 * completion date" (#79).
 *
 * No standard property says so, and tasks.org keeps its flag to itself, so it
 * travels as the `X-` property [PROPERTY] on the series' `VTODO`: other clients
 * keep it untouched (RFC 5545 §3.1) and read the plain `RRULE` from wherever
 * the series was last moved to.
 */
object RepeatFromCompletion {

    const val PROPERTY = "X-AGENDULA-REPEAT-FROM"
    const val COMPLETION = "COMPLETION"
    private const val LINE = "$PROPERTY:$COMPLETION"

    /** Only bounds the search for the next occurrence, so a rule that never fires again cannot hold a tick for long. */
    private val LOOKAHEAD = (366 * 100).days

    /** Bounds stepping past the occurrence ticked. */
    private const val MAX_STEPS = 100_000

    /** Bounds one expansion of [onScheduleAmong]; past it each instant is looked up on its own. */
    private const val MAX_SCHEDULE = 2_000

    private val SUB_DAY_SECONDS = mapOf(Freq.HOURLY to 3600L, Freq.MINUTELY to 60L, Freq.SECONDLY to 1L)

    /** Lazy: lib-recur's `Part` cannot initialise before `RecurrenceRule` has. */
    private val BY_PARTS by lazy {
        listOf(
            RecurrenceRule.Part.BYMONTH, RecurrenceRule.Part.BYWEEKNO, RecurrenceRule.Part.BYYEARDAY,
            RecurrenceRule.Part.BYMONTHDAY, RecurrenceRule.Part.BYDAY, RecurrenceRule.Part.BYHOUR,
            RecurrenceRule.Part.BYMINUTE, RecurrenceRule.Part.BYSECOND, RecurrenceRule.Part.BYSETPOS,
        )
    }

    /**
     * Whether a task can repeat from completion: only where a tick moves its
     * series on — one without `RDATE`s, and not a sub-task's.
     */
    fun possible(hasRecurrenceDates: Boolean, isSubtask: Boolean): Boolean = !hasRecurrenceDates && !isSubtask

    /** [possible], for a task that has a rule [rrule]. */
    fun applies(rrule: String?, hasRecurrenceDates: Boolean, isSubtask: Boolean): Boolean =
        !rrule.isNullOrBlank() && possible(hasRecurrenceDates, isSubtask)

    /** Whether the stored residue [residue] marks its series as repeating from completion. */
    fun isSet(residue: String?): Boolean {
        if (residue == null || !residue.contains(PROPERTY, ignoreCase = true)) return false
        var depth = 0
        return ICalParser.unfold(residue).any { line ->
            when {
                line.startsWith("BEGIN:", ignoreCase = true) -> { depth++; false }
                line.startsWith("END:", ignoreCase = true) -> { depth--; false }
                else -> depth == 0 && isMarker(line) && line.substringAfter(':').trim().equals(COMPLETION, ignoreCase = true)
            }
        }
    }

    /** [residue] with the marker set or cleared; null once nothing is left. */
    fun applied(residue: String?, on: Boolean): String? {
        val kept = withoutMarker(residue)
        return if (on) LINE + "\r\n" + kept.orEmpty() else kept
    }

    /** [residue] without any [PROPERTY] line, folded continuations included. */
    fun withoutMarker(residue: String?): String? {
        if (residue == null || !residue.contains(PROPERTY, ignoreCase = true)) return residue?.ifEmpty { null }
        var depth = 0
        var dropping = false
        val kept = residue.split("\r\n", "\n").filter { line ->
            if (dropping && (line.startsWith(" ") || line.startsWith("\t"))) return@filter false
            dropping = false
            when {
                line.startsWith("BEGIN:", ignoreCase = true) -> depth++
                line.startsWith("END:", ignoreCase = true) -> depth--
                depth == 0 && isMarker(line) -> dropping = true
            }
            !dropping && line.isNotEmpty()
        }
        return kept.joinToString("\r\n").ifEmpty { null }?.let { "$it\r\n" }
    }

    /**
     * The anchor [spec]'s series moves to once completed at [completedAt],
     * counted from the day it was completed at the series' own time of day —
     * or, for a rule repeating within a day, from the completion itself.
     *
     * A plain rule steps its `INTERVAL` on from there, the last day of a short
     * month standing in for a day it lacks, as tasks.org does. A rule with
     * `BY…` parts takes its first match after all but the last step. Ticked
     * early, the series still moves past [after], the occurrence ticked.
     * `COUNT` is the caller's to spend. Null when an `UNTIL` passed, the rule
     * has nothing left, or there is no `RRULE`.
     *
     * [floatingZone] is the user's zone: the day an all-day series was
     * completed on, and the zone of a timed series without one of its own.
     */
    fun nextAnchor(spec: RecurrenceSpec, completedAt: Instant, floatingZone: ZoneId, after: Instant? = null): Instant? {
        val rule = ruleOf(spec.rrule) ?: return null
        val freq = rule.freq ?: return null
        val interval = rule.interval.coerceAtLeast(1)
        val byParts = BY_PARTS.any(rule::hasPart)

        // An all-day series' dates are UTC midnights; the user's zone says which day it is.
        val zone = if (spec.isAllDay) ZoneOffset.UTC else dateZone(false, spec.timeZone, floatingZone)
        val dayZone = if (spec.isAllDay) floatingZone else zone
        val completedDay = java.time.Instant.ofEpochMilli(completedAt.toEpochMilliseconds()).atZone(dayZone).toLocalDate()
        val base: LocalDateTime = when {
            freq in SUB_DAY_SECONDS -> LocalDateTime.ofInstant(java.time.Instant.ofEpochSecond(completedAt.epochSeconds), zone)
            spec.isAllDay -> completedDay.atStartOfDay()
            else -> LocalDateTime.of(completedDay, java.time.Instant.ofEpochSecond(spec.anchor.epochSeconds).atZone(zone).toLocalTime())
        }
        fun steps(n: Int): LocalDateTime = when (freq) {
            Freq.DAILY -> base.plusDays(n.toLong())
            Freq.WEEKLY -> base.plusWeeks(n.toLong())
            Freq.MONTHLY -> base.plusMonths(n.toLong())
            Freq.YEARLY -> base.plusYears(n.toLong())
            else -> base.plusSeconds(n * SUB_DAY_SECONDS.getValue(freq))
        }
        fun LocalDateTime.instant() = Instant.fromEpochSeconds(atZone(zone).toEpochSecond())
        val floor = after?.let { Instant.fromEpochSeconds(it.epochSeconds) }

        if (!byParts) {
            val until = untilOf(rule, zone)
            var k = 1
            var candidate = steps(interval).instant()
            while (floor != null && candidate <= floor && k < MAX_STEPS) candidate = steps(interval * ++k).instant()
            return candidate.takeUnless { until != null && it > until }
        }
        val search = rule.apply {
            this.interval = 1
            // No UNTIL beside a COUNT, so this drops the COUNT alone.
            if (count != null) until = null
        }.toString()
        val from = maxOf(steps(interval - 1).instant(), floor ?: base.instant())
        val fresh = spec.copy(rrule = search, rdate = null, exdate = null, anchor = base.instant())
        return RecurrenceExpander.expand(
            fresh,
            ExpansionWindow(from = from, until = from + LOOKAHEAD, maxOccurrences = 2),
            floatingZone,
        ).firstOrNull { it > from }
    }

    /** Whether [spec]'s schedule has an occurrence at [at], to the second. */
    fun onSchedule(spec: RecurrenceSpec, at: Instant, floatingZone: ZoneId): Boolean {
        val second = Instant.fromEpochSeconds(at.epochSeconds)
        return RecurrenceExpander.expand(spec, ExpansionWindow(from = second, until = second + 1.seconds, maxOccurrences = 1), floatingZone)
            .isNotEmpty()
    }

    /**
     * The seconds of those of [instants] [spec]'s schedule has an occurrence at:
     * [onSchedule] for all of them over one expansion, at most [cap] long.
     */
    fun onScheduleAmong(spec: RecurrenceSpec, instants: Collection<Instant>, floatingZone: ZoneId, cap: Int = MAX_SCHEDULE): Set<Long> {
        if (instants.isEmpty()) return emptySet()
        val seconds = instants.mapTo(HashSet()) { it.epochSeconds }
        val window = ExpansionWindow(
            from = Instant.fromEpochSeconds(seconds.min()),
            until = Instant.fromEpochSeconds(seconds.max() + 1),
            maxOccurrences = cap,
        )
        val expanded = RecurrenceExpander.expand(spec, window, floatingZone)
        val found = expanded.mapTo(HashSet()) { it.epochSeconds }
        val reached = if (expanded.size < cap) Long.MAX_VALUE else expanded.last().epochSeconds
        return seconds.filterTo(HashSet()) { at ->
            if (at <= reached) at in found else onSchedule(spec, Instant.fromEpochSeconds(at), floatingZone)
        }
    }

    /**
     * The overrides, by recurrence id, that a series moved back to [spec] from
     * [advancedTo] no longer generates: only after a move off [spec]'s schedule,
     * which only a tick repeating from completion makes. Others are left be.
     */
    fun strandedByUndo(spec: RecurrenceSpec, advancedTo: Instant, overrides: List<Instant>, floatingZone: ZoneId): List<Instant> {
        val schedule = spec.copy(exdate = null)
        if (onSchedule(schedule, advancedTo, floatingZone)) return emptyList()
        val later = overrides.filter { it >= spec.anchor }
        val on = onScheduleAmong(schedule, later, floatingZone)
        return later.filter { it.epochSeconds !in on }
    }

    /** [rrule] as lib-recur reads it; null without one, or one it cannot read. */
    fun ruleOf(rrule: String?): RecurrenceRule? {
        val value = rrule?.trim()?.removePrefix("RRULE:")?.trim()?.ifEmpty { null } ?: return null
        return runCatching { RecurrenceRule(value) }.getOrNull()
    }

    /** The last instant [rule]'s `UNTIL` admits, read as [RecurrenceExpander] reads it; null without one. */
    private fun untilOf(rule: RecurrenceRule, zone: ZoneId): Instant? {
        val until = rule.until ?: return null
        if (!until.isFloating) return Instant.fromEpochMilliseconds(until.timestamp)
        val date = until.isAllDay
        val local = DateTime(
            TimeZone.getTimeZone(zone),
            until.year,
            until.month,
            until.dayOfMonth,
            if (date) 23 else until.hours,
            if (date) 59 else until.minutes,
            if (date) 59 else until.seconds,
        )
        return Instant.fromEpochMilliseconds(local.timestamp)
    }

    /** Whether [line] is a [PROPERTY] content line. */
    private fun isMarker(line: String): Boolean {
        if (!line.startsWith(PROPERTY, ignoreCase = true)) return false
        val next = line.getOrNull(PROPERTY.length)
        return next == ':' || next == ';'
    }
}
