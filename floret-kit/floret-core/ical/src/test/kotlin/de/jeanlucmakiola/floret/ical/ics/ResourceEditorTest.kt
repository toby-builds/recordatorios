package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.ical.AttendeeStatus
import de.jeanlucmakiola.floret.ical.SeriesTiming
import de.jeanlucmakiola.floret.ical.occurrenceStarts
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class ResourceEditorTest {
    private val stamp = Instant.parse("2026-12-14T12:00:00Z")
    private val editor = ResourceEditor("-//Test//Test//EN") { stamp }
    private val berlin = TimeZone.of("Europe/Berlin")

    private fun at(iso: String) = Instant.parse(iso)

    private fun fields(
        summary: String = "Standup",
        start: String = "2026-12-07T08:00:00Z",
        end: String = "2026-12-07T08:15:00Z",
        rule: String? = "FREQ=DAILY;COUNT=5",
        reminders: List<Int>? = null,
    ) = EventFields(summary, at(start), at(end), false, "Europe/Berlin", rule, reminderMinutes = reminders)

    private val serverCopy = """
        BEGIN:VCALENDAR
        VERSION:2.0
        PRODID:-//Nextcloud//EN
        BEGIN:VTIMEZONE
        TZID:Europe/Berlin
        X-KEEP-ME:zone
        END:VTIMEZONE
        BEGIN:VEVENT
        UID:standup@example.org
        DTSTAMP:20261201T000000Z
        SEQUENCE:3
        DTSTART;TZID=Europe/Berlin:20261207T090000
        DTEND;TZID=Europe/Berlin:20261207T091500
        RRULE:FREQ=DAILY;COUNT=5
        EXDATE:20261210T080000Z
        SUMMARY:Standup
        CATEGORIES:Work
        X-CUSTOM:keep me
        ORGANIZER;CN=Ada:mailto:ada@example.org
        ATTENDEE;CN=Bob;PARTSTAT=ACCEPTED:mailto:bob@example.org
        BEGIN:VALARM
        ACTION:AUDIO
        TRIGGER:-PT10M
        END:VALARM
        END:VEVENT
        BEGIN:VEVENT
        UID:standup@example.org
        RECURRENCE-ID;TZID=Europe/Berlin:20261209T090000
        DTSTART;TZID=Europe/Berlin:20261209T100000
        DTEND;TZID=Europe/Berlin:20261209T101500
        SUMMARY:Standup (moved)
        END:VEVENT
        END:VCALENDAR
    """.trimIndent().replace("\n", "\r\n")

    @Test
    fun `a new resource reads back as written, with its zone defined`() {
        val text = editor.create("new@pigeon", fields(reminders = listOf(15)))
        val master = parseCalendarResource(text, berlin).master!!
        assertThat(master.event.uid).isEqualTo("new@pigeon")
        assertThat(master.event.summary).isEqualTo("Standup")
        assertThat(master.event.start).isEqualTo(at("2026-12-07T08:00:00Z"))
        assertThat(master.event.recurrenceRule).isEqualTo("FREQ=DAILY;COUNT=5")
        assertThat(master.event.reminderMinutes).containsExactly(15)
        assertThat(text).contains("BEGIN:VTIMEZONE\r\nTZID:Europe/Berlin")
        assertThat(text).contains("SEQUENCE:0")
        assertThat(text.indexOf("BEGIN:VTIMEZONE")).isLessThan(text.indexOf("BEGIN:VEVENT"))
    }

    @Test
    fun `an edit of the series keeps what the editor does not own`() {
        val text = editor.updateMaster(serverCopy, fields(summary = "Daily", start = "2026-12-07T09:00:00Z", end = "2026-12-07T09:30:00Z"))
        val resource = parseCalendarResource(text, berlin)
        val master = resource.master!!
        assertThat(master.event.summary).isEqualTo("Daily")
        assertThat(master.event.start).isEqualTo(at("2026-12-07T09:00:00Z"))
        assertThat(master.event.exDates).containsExactly("20261210T080000Z")
        assertThat(master.organizer!!.email).isEqualTo("ada@example.org")
        assertThat(master.attendees.single().status).isEqualTo(AttendeeStatus.Accepted)
        assertThat(resource.overrides.single().event.summary).isEqualTo("Standup (moved)")
        assertThat(text).contains("X-CUSTOM:keep me")
        assertThat(text).contains("CATEGORIES:Work")
        assertThat(text).contains("ACTION:AUDIO")
        assertThat(text).contains("SEQUENCE:4")
        assertThat(text).contains("X-KEEP-ME:zone")
        assertThat(text.split("BEGIN:VTIMEZONE")).hasSize(2)
    }

    @Test
    fun `new reminders replace the alarms`() {
        val text = editor.updateMaster(serverCopy, fields(reminders = listOf(30)))
        assertThat(text).doesNotContain("ACTION:AUDIO")
        assertThat(parseCalendarResource(text, berlin).master!!.event.reminderMinutes).containsExactly(30)
    }

    @Test
    fun `one occurrence is overridden in the master's form, an existing override in place`() {
        val moved = editor.updateOccurrence(
            serverCopy,
            at("2026-12-08T08:00:00Z"),
            fields(summary = "Late standup", start = "2026-12-08T13:00:00Z", end = "2026-12-08T13:15:00Z"),
        )
        assertThat(moved).contains("RECURRENCE-ID;TZID=Europe/Berlin:20261208T090000")
        val overrides = parseCalendarResource(moved, berlin).overrides.associateBy { it.recurrenceId }
        assertThat(overrides.keys).containsExactly(at("2026-12-08T08:00:00Z"), at("2026-12-09T08:00:00Z"))
        assertThat(overrides.getValue(at("2026-12-08T08:00:00Z")).event.summary).isEqualTo("Late standup")

        val again = editor.updateOccurrence(moved, at("2026-12-09T08:00:00Z"), fields(summary = "Moved again", start = "2026-12-09T14:00:00Z", end = "2026-12-09T14:15:00Z"))
        assertThat(parseCalendarResource(again, berlin).overrides).hasSize(2)
        assertThat(parseCalendarResource(again, berlin).overrides.first { it.recurrenceId == at("2026-12-09T08:00:00Z") }.event.summary).isEqualTo("Moved again")
    }

    @Test
    fun `cancelling an occurrence excludes it and drops its override`() {
        val text = editor.cancelOccurrence(serverCopy, at("2026-12-09T08:00:00Z"))
        val resource = parseCalendarResource(text, berlin)
        assertThat(resource.overrides).isEmpty()
        assertThat(resource.master!!.event.exDates).containsExactly("20261210T080000Z", "20261209T080000Z")
        val m = resource.master!!.event
        val starts = SeriesTiming(m.start, m.end, false, m.zoneId, m.recurrenceRule, m.exDates)
            .occurrenceStarts(at("2026-12-01T00:00:00Z"), at("2027-01-01T00:00:00Z"))
        assertThat(starts).containsExactly(at("2026-12-07T08:00:00Z"), at("2026-12-08T08:00:00Z"), at("2026-12-11T08:00:00Z")).inOrder()
    }

    @Test
    fun `ending a series before an occurrence keeps the ones before it`() {
        val text = editor.endSeriesBefore(serverCopy, at("2026-12-09T08:00:00Z"))!!
        val resource = parseCalendarResource(text, berlin)
        val m = resource.master!!.event
        assertThat(m.recurrenceRule).doesNotContain("COUNT")
        assertThat(m.exDates).isEmpty()
        assertThat(resource.overrides).isEmpty()
        val starts = SeriesTiming(m.start, m.end, false, m.zoneId, m.recurrenceRule, m.exDates)
            .occurrenceStarts(at("2026-12-01T00:00:00Z"), at("2027-01-01T00:00:00Z"))
        assertThat(starts).containsExactly(at("2026-12-07T08:00:00Z"), at("2026-12-08T08:00:00Z")).inOrder()
    }

    @Test
    fun `an all-day series ends with a date`() {
        val day = editor.create("d", EventFields("Bins", at("2026-12-04T00:00:00Z"), at("2026-12-05T00:00:00Z"), true, "UTC", "FREQ=WEEKLY"))
        val ended = editor.endSeriesBefore(day, at("2026-12-18T00:00:00Z"))!!
        assertThat(ended).contains("UNTIL=20261217")
        assertThat(ended).doesNotContain("UNTIL=20261217T")
    }

    @Test
    fun `a one-off has no rule to end and drops its overrides when the rule goes`() {
        assertThat(editor.endSeriesBefore(editor.create("x", fields(rule = null)), at("2026-12-09T08:00:00Z"))).isNull()
        val single = editor.updateMaster(serverCopy, fields(rule = null))
        assertThat(parseCalendarResource(single, berlin).overrides).isEmpty()
        assertThat(parseCalendarResource(single, berlin).master!!.event.exDates).isEmpty()
    }

    @Test
    fun `a zone's definition follows its daylight saving rules`() {
        val zone = vTimeZone("Europe/Berlin").joinToString("\n")
        assertThat(zone).contains("BEGIN:DAYLIGHT\nDTSTART:19700329T020000\nTZOFFSETFROM:+0100\nTZOFFSETTO:+0200\nRRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU")
        assertThat(zone).contains("RRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU")
        assertThat(vTimeZone("Asia/Tokyo").joinToString("\n")).contains("TZOFFSETTO:+0900")
    }
}
