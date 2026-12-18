package de.jeanlucmakiola.agendula.domain.recurrence

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.ZoneId
import kotlin.time.Instant

class RepeatFromCompletionTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(text: String) = Instant.parse(text)

    private fun allDay(rrule: String?, anchor: String) =
        RecurrenceSpec(rrule, rdate = null, exdate = null, anchor = at(anchor), isAllDay = true, timeZone = null)

    private fun timed(rrule: String?, anchor: String) =
        RecurrenceSpec(rrule, rdate = null, exdate = null, anchor = at(anchor), isAllDay = false, timeZone = "Europe/Berlin")

    private fun next(spec: RecurrenceSpec, completed: String) =
        RepeatFromCompletion.nextAnchor(spec, at(completed), berlin)?.toString()

    // --- the next anchor -----------------------------------------------------

    @Test
    fun `a late tick moves the series a week on from the day it was done`() {
        val spec = allDay("FREQ=DAILY;INTERVAL=7", "2026-03-02T00:00:00Z")

        assertThat(next(spec, "2026-03-10T15:00:00Z")).isEqualTo("2026-03-17T00:00:00Z")
    }

    @Test
    fun `the day of the tick is the user's, not UTC's`() {
        val spec = allDay("FREQ=DAILY;INTERVAL=7", "2026-03-02T00:00:00Z")

        // 00:30 on 11 March in Berlin.
        assertThat(next(spec, "2026-03-10T23:30:00Z")).isEqualTo("2026-03-18T00:00:00Z")
    }

    @Test
    fun `a timed series keeps its wall time across a DST change`() {
        // 09:00 CET; the clocks go forward on 29 March.
        val spec = timed("FREQ=DAILY;INTERVAL=7", "2026-03-02T08:00:00Z")

        assertThat(next(spec, "2026-03-24T17:00:00Z")).isEqualTo("2026-03-31T07:00:00Z")
    }

    @Test
    fun `an early tick moves the series earlier`() {
        val spec = allDay("FREQ=WEEKLY", "2026-03-06T00:00:00Z")

        assertThat(next(spec, "2026-03-02T12:00:00Z")).isEqualTo("2026-03-09T00:00:00Z")
    }

    @Test
    fun `a tick always moves past the occurrence ticked`() {
        val spec = allDay("FREQ=DAILY", "2026-03-11T00:00:00Z")

        // Done on the 10th, a day early: the 11th is the one ticked, so the 12th.
        assertThat(
            RepeatFromCompletion.nextAnchor(spec, at("2026-03-10T12:00:00Z"), berlin, after = at("2026-03-11T00:00:00Z")).toString(),
        ).isEqualTo("2026-03-12T00:00:00Z")
    }

    @Test
    fun `a timed series counts the day in its own zone`() {
        val newYork = RecurrenceSpec("FREQ=DAILY", null, null, at("2026-03-02T03:00:00Z"), isAllDay = false, timeZone = "America/New_York")

        // 22:00 in New York; ticked at 02:00 Tuesday in Berlin, still Monday 21:00 there.
        assertThat(next(newYork, "2026-03-10T01:00:00Z")).isEqualTo("2026-03-11T02:00:00Z")
    }

    @Test
    fun `weekdays pick the first one after the day it was done`() {
        val spec = allDay("FREQ=WEEKLY;BYDAY=MO,TH", "2026-03-02T00:00:00Z")

        // Tuesday 10 March.
        assertThat(next(spec, "2026-03-10T12:00:00Z")).isEqualTo("2026-03-12T00:00:00Z")
    }

    @Test
    fun `a month on from the 31st is the last day of a short month`() {
        val spec = allDay("FREQ=MONTHLY", "2026-01-05T00:00:00Z")

        assertThat(next(spec, "2026-01-31T12:00:00Z")).isEqualTo("2026-02-28T00:00:00Z")
    }

    @Test
    fun `weekdays every other week wait out all but the last week`() {
        val spec = allDay("FREQ=WEEKLY;INTERVAL=2;BYDAY=FR", "2026-03-06T00:00:00Z")

        // Done Wednesday 11 March: a week on is the 18th, and the Friday after it the 20th.
        assertThat(next(spec, "2026-03-11T12:00:00Z")).isEqualTo("2026-03-20T00:00:00Z")
    }

    @Test
    fun `an occurrence is on a schedule only where it generates one`() {
        val spec = allDay("FREQ=WEEKLY", "2026-03-02T00:00:00Z")

        assertThat(RepeatFromCompletion.onSchedule(spec, at("2026-03-16T00:00:00Z"), berlin)).isTrue()
        assertThat(RepeatFromCompletion.onSchedule(spec, at("2026-03-17T00:00:00Z"), berlin)).isFalse()
    }

    @Test
    fun `many instants are looked up on a schedule at once, as one by one`() {
        val spec = timed("FREQ=DAILY;COUNT=40", "2026-03-02T08:00:00Z")
        val asked = listOf(
            at("2026-03-02T08:00:00Z"), at("2026-03-05T08:00:00Z"), at("2026-03-05T09:00:00Z"),
            at("2026-04-01T07:00:00Z"), at("2026-05-01T07:00:00Z"),
        )
        val expected = asked.filter { RepeatFromCompletion.onSchedule(spec, it, berlin) }.map { it.epochSeconds }

        assertThat(expected).hasSize(3)
        assertThat(RepeatFromCompletion.onScheduleAmong(spec, asked, berlin)).containsExactlyElementsIn(expected)
        assertThat(RepeatFromCompletion.onScheduleAmong(spec, asked, berlin, cap = 2)).containsExactlyElementsIn(expected)
    }

    @Test
    fun `undoing a move off the schedule lets go of the overrides it no longer generates`() {
        val spec = allDay("FREQ=WEEKLY", "2026-03-02T00:00:00Z")
        val overrides = listOf(at("2026-03-09T00:00:00Z"), at("2026-03-12T00:00:00Z"))

        assertThat(RepeatFromCompletion.strandedByUndo(spec, at("2026-03-10T00:00:00Z"), overrides, berlin))
            .containsExactly(at("2026-03-12T00:00:00Z"))
    }

    @Test
    fun `undoing a move along the schedule leaves every override be`() {
        val spec = allDay("FREQ=WEEKLY", "2026-03-02T00:00:00Z")
        val overrides = listOf(at("2026-03-09T00:00:00Z"), at("2026-03-12T00:00:00Z"))

        assertThat(RepeatFromCompletion.strandedByUndo(spec, at("2026-03-09T00:00:00Z"), overrides, berlin)).isEmpty()
    }

    @Test
    fun `COUNT is left to the caller`() {
        val spec = allDay("FREQ=DAILY;COUNT=1", "2026-03-02T00:00:00Z")

        assertThat(next(spec, "2026-03-10T12:00:00Z")).isEqualTo("2026-03-11T00:00:00Z")
    }

    @Test
    fun `a passed UNTIL ends the series`() {
        val spec = allDay("FREQ=DAILY;UNTIL=20260305", "2026-03-02T00:00:00Z")

        assertThat(next(spec, "2026-03-10T12:00:00Z")).isNull()
    }

    @Test
    fun `a rule repeating within a day counts from the tick itself`() {
        val spec = timed("FREQ=HOURLY;INTERVAL=4", "2026-03-02T08:00:00Z")

        assertThat(next(spec, "2026-03-10T13:17:42.500Z")).isEqualTo("2026-03-10T17:17:42Z")
    }

    @Test
    fun `no rule has no next anchor`() {
        assertThat(next(allDay(null, "2026-03-02T00:00:00Z"), "2026-03-10T12:00:00Z")).isNull()
    }

    // --- the marker ----------------------------------------------------------

    @Test
    fun `the marker is read from the residue, in any case`() {
        assertThat(RepeatFromCompletion.isSet("X-FOO:bar\r\nx-agendula-repeat-from:completion\r\n")).isTrue()
        assertThat(RepeatFromCompletion.isSet("X-FOO:bar\r\n")).isFalse()
        assertThat(RepeatFromCompletion.isSet(null)).isFalse()
        assertThat(RepeatFromCompletion.isSet("X-AGENDULA-REPEAT-FROM:DUE\r\n")).isFalse()
        assertThat(RepeatFromCompletion.isSet("X-AGENDULA-REPEAT-FROM-X:COMPLETION\r\n")).isFalse()
    }

    @Test
    fun `a marker inside a nested component is not the series'`() {
        val residue = "BEGIN:VALARM\r\nX-AGENDULA-REPEAT-FROM:COMPLETION\r\nEND:VALARM\r\n"

        assertThat(RepeatFromCompletion.isSet(residue)).isFalse()
        assertThat(RepeatFromCompletion.withoutMarker(residue)).isEqualTo(residue)
    }

    @Test
    fun `setting the marker keeps the rest of the residue, once`() {
        val residue = "X-FOO:bar\r\nBEGIN:VALARM\r\nACTION:DISPLAY\r\nEND:VALARM\r\n"

        val set = RepeatFromCompletion.applied(RepeatFromCompletion.applied(residue, true), true)

        assertThat(set).isEqualTo("X-AGENDULA-REPEAT-FROM:COMPLETION\r\n$residue")
        assertThat(RepeatFromCompletion.applied(null, true)).isEqualTo("X-AGENDULA-REPEAT-FROM:COMPLETION\r\n")
    }

    @Test
    fun `clearing the marker drops it with its folded lines`() {
        val residue = "X-FOO:bar\r\nX-AGENDULA-REPEAT-FROM;X-P=1:COMP\r\n LETION\r\nX-BAZ:qux\r\n"

        assertThat(RepeatFromCompletion.isSet(residue)).isTrue()
        assertThat(RepeatFromCompletion.applied(residue, false)).isEqualTo("X-FOO:bar\r\nX-BAZ:qux\r\n")
        assertThat(RepeatFromCompletion.applied("X-AGENDULA-REPEAT-FROM:COMPLETION\r\n", false)).isNull()
    }
}
