package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.ical.AttendeeRelationship
import de.jeanlucmakiola.floret.ical.AttendeeStatus
import de.jeanlucmakiola.floret.ical.AttendeeType
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class CalendarResourceTest {

    private val berlin = TimeZone.of("Europe/Berlin")

    @Test
    fun `a series with an override and its invitation parties`() {
        val text = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VTIMEZONE
            TZID:Europe/Berlin
            END:VTIMEZONE
            BEGIN:VEVENT
            UID:standup@example.org
            DTSTART;TZID=Europe/Berlin:20261207T090000
            DTEND;TZID=Europe/Berlin:20261207T091500
            RRULE:FREQ=DAILY;COUNT=5
            SUMMARY:Standup
            ORGANIZER;CN=Ada:mailto:ada@example.org
            ATTENDEE;CN=Bob;PARTSTAT=ACCEPTED;ROLE=REQ-PARTICIPANT:mailto:bob@example.org
            ATTENDEE;PARTSTAT=TENTATIVE;ROLE=OPT-PARTICIPANT:mailto:cy@example.org
            ATTENDEE;CUTYPE=ROOM;CN=Room 1:mailto:room1@example.org
            BEGIN:VALARM
            ACTION:EMAIL
            TRIGGER:-PT10M
            ATTENDEE:mailto:alarm@example.org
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
        """.trimIndent()

        val resource = parseCalendarResource(text, berlin)

        assertThat(resource.uid).isEqualTo("standup@example.org")
        val master = resource.master!!
        assertThat(master.event.summary).isEqualTo("Standup")
        assertThat(master.event.recurrenceRule).isEqualTo("FREQ=DAILY;COUNT=5")
        assertThat(master.organizer!!.email).isEqualTo("ada@example.org")
        assertThat(master.organizer!!.relationship).isEqualTo(AttendeeRelationship.Organizer)
        assertThat(master.attendees.map { it.email })
            .containsExactly("bob@example.org", "cy@example.org", "room1@example.org").inOrder()
        assertThat(master.attendees.map { it.status })
            .containsExactly(AttendeeStatus.Accepted, AttendeeStatus.Tentative, AttendeeStatus.NeedsAction).inOrder()
        assertThat(master.attendees.map { it.type })
            .containsExactly(AttendeeType.Required, AttendeeType.Optional, AttendeeType.Resource).inOrder()
        assertThat(master.event.reminderMinutes).containsExactly(10)

        val override = resource.overrides.single()
        assertThat(override.event.summary).isEqualTo("Standup (moved)")
        assertThat(override.recurrenceId).isEqualTo(Instant.parse("2026-12-09T08:00:00Z"))
        assertThat(override.event.start).isEqualTo(Instant.parse("2026-12-09T09:00:00Z"))
        assertThat(override.event.recurrenceRule).isNull()
    }

    @Test
    fun `an all-day override names its date`() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:a
            DTSTART;VALUE=DATE:20261201
            RRULE:FREQ=WEEKLY
            SUMMARY:Weekly
            END:VEVENT
            BEGIN:VEVENT
            UID:a
            RECURRENCE-ID;VALUE=DATE:20261208
            DTSTART;VALUE=DATE:20261209
            SUMMARY:Shifted
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val resource = parseCalendarResource(text, berlin)

        assertThat(resource.master!!.event.isAllDay).isTrue()
        assertThat(resource.overrides.single().recurrenceId).isEqualTo(Instant.parse("2026-12-08T00:00:00Z"))
    }

    @Test
    fun `a resource with only a task has no events`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:t\r\nSUMMARY:Task\r\nEND:VTODO\r\nEND:VCALENDAR"
        assertThat(parseCalendarResource(text, berlin).events).isEmpty()
    }

    @Test
    fun `a component without a start is left out`() {
        val text = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:x\r\nSUMMARY:No start\r\nEND:VEVENT\r\nEND:VCALENDAR"
        assertThat(parseCalendarResource(text, berlin).events).isEmpty()
    }
}
