package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.ical.AttendeeStatus
import kotlinx.datetime.TimeZone
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class ImipTest {
    private val berlin = TimeZone.of("Europe/Berlin")
    private val now = Instant.parse("2026-12-14T12:00:00Z")

    private val request = """
        BEGIN:VCALENDAR
        VERSION:2.0
        PRODID:-//Example//EN
        METHOD:REQUEST
        BEGIN:VTIMEZONE
        TZID:Europe/Berlin
        END:VTIMEZONE
        BEGIN:VEVENT
        UID:review@example.org
        SEQUENCE:2
        DTSTAMP:20261210T090000Z
        DTSTART;TZID=Europe/Berlin:20261216T140000
        DTEND;TZID=Europe/Berlin:20261216T150000
        SUMMARY:Design review
        LOCATION:Room Aurora
        DESCRIPTION:Walk through the calendar.
        ORGANIZER;CN=Ana:mailto:ana@example.org
        ATTENDEE;CN=Sam;ROLE=REQ-PARTICIPANT;PARTSTAT=NEEDS-ACTION;RSVP=TRUE:mailto:sam@example.org
        ATTENDEE;CN=Lee;PARTSTAT=ACCEPTED:mailto:lee@example.org
        BEGIN:VALARM
        ACTION:EMAIL
        TRIGGER:-PT15M
        ATTENDEE:mailto:sam@example.org
        END:VALARM
        END:VEVENT
        END:VCALENDAR
    """.trimIndent().replace("\n", "\r\n")

    @Test
    fun `an invitation names its method, event and sequence`() {
        val invitation = parseInvitation(request, berlin)!!
        assertThat(invitation.method).isEqualTo(ImipMethod.Request)
        assertThat(invitation.uid).isEqualTo("review@example.org")
        assertThat(invitation.sequence).isEqualTo(2)
        val master = invitation.resource.master!!
        assertThat(master.event.summary).isEqualTo("Design review")
        assertThat(master.organizer!!.email).isEqualTo("ana@example.org")
        assertThat(master.attendees.map { it.email }).containsExactly("sam@example.org", "lee@example.org")
        assertThat(parseInvitation(request.replace("METHOD:REQUEST", "METHOD:CANCEL"), berlin)!!.method).isEqualTo(ImipMethod.Cancel)
    }

    @Test
    fun `a reply carries the event's identity and only this attendee's answer`() {
        val reply = unfoldLines(invitationReply(request, "SAM@example.org", AttendeeStatus.Tentative, "-//Pigeon//EN", now)).joinToString("\n")
        assertThat(reply).contains("METHOD:REPLY")
        assertThat(reply).contains("UID:review@example.org")
        assertThat(reply).contains("SEQUENCE:2")
        assertThat(reply).contains("ORGANIZER;CN=Ana:mailto:ana@example.org")
        assertThat(reply).contains("ATTENDEE;CN=Sam;ROLE=REQ-PARTICIPANT;PARTSTAT=TENTATIVE:mailto:sam@example.org")
        assertThat(reply).doesNotContain("lee@example.org")
        assertThat(reply).doesNotContain("LOCATION")
        assertThat(reply).doesNotContain("VALARM")
        assertThat(reply).contains("BEGIN:VTIMEZONE")
        val parsed = parseInvitation(reply, berlin)!!
        assertThat(parsed.method).isEqualTo(ImipMethod.Reply)
        assertThat(parsed.resource.master!!.attendees.single().status).isEqualTo(AttendeeStatus.Tentative)
        assertThat(parsed.resource.master!!.event.start).isEqualTo(Instant.parse("2026-12-16T13:00:00Z"))
    }

    @Test
    fun `the resource to keep has the answer, no method, and the organiser's scheduling left to us`() {
        val kept = unfoldLines(answeredResource(request, "sam@example.org", AttendeeStatus.Accepted)).joinToString("\n")
        assertThat(kept).contains("TRIGGER:-PT15M\nATTENDEE:mailto:sam@example.org")
        assertThat(kept).doesNotContain("METHOD:")
        assertThat(kept).contains("ORGANIZER;SCHEDULE-AGENT=CLIENT;CN=Ana:mailto:ana@example.org")
        assertThat(kept).contains("ATTENDEE;CN=Sam;ROLE=REQ-PARTICIPANT;PARTSTAT=ACCEPTED:mailto:sam@example.org")
        assertThat(kept).contains("ATTENDEE;CN=Lee;PARTSTAT=ACCEPTED:mailto:lee@example.org")
        assertThat(kept).contains("LOCATION:Room Aurora")
        val master = parseCalendarResource(kept, berlin).master!!
        assertThat(master.attendees.first { it.email == "sam@example.org" }.status).isEqualTo(AttendeeStatus.Accepted)
    }
}
