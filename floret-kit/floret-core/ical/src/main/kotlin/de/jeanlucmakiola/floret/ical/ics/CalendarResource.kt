package de.jeanlucmakiola.floret.ical.ics

import de.jeanlucmakiola.floret.ical.Attendee
import de.jeanlucmakiola.floret.ical.AttendeeRelationship
import de.jeanlucmakiola.floret.ical.AttendeeStatus
import de.jeanlucmakiola.floret.ical.AttendeeType
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/**
 * One `VEVENT` of a CalDAV resource: the series master (or a one-off event)
 * when [recurrenceId] is null, otherwise the override that replaces the
 * master's occurrence starting at [recurrenceId].
 *
 * [organizer] and [attendees] are what an invitation shows. [IcsParser] leaves
 * them out because an import does not keep them, but a synced event does.
 */
data class ResourceEvent(
    val event: ParsedIcsEvent,
    val recurrenceId: Instant? = null,
    val organizer: Attendee? = null,
    val attendees: List<Attendee> = emptyList(),
)

/**
 * A CalDAV calendar object resource as RFC 4791 defines it: every component
 * shares one UID, with at most one master and any number of overrides. A
 * resource holding no `VEVENT` (only a `VTODO`, say) has no [events].
 */
data class CalendarResource(val events: List<ResourceEvent>) {
    val uid: String? get() = events.firstNotNullOfOrNull { it.event.uid?.takeIf(String::isNotBlank) }
    val master: ResourceEvent? get() = events.firstOrNull { it.recurrenceId == null }
    val overrides: List<ResourceEvent> get() = events.filter { it.recurrenceId != null }
}

/**
 * Reads a CalDAV resource's `VEVENT`s, overrides and invitation parties
 * included. Each component goes through [IcsParser] on its own, so a time, a
 * rule or a reminder means the same here as in an import. A `RECURRENCE-ID` is
 * read the way a `DTSTART` is, `VALUE` and `TZID` included. A component that
 * does not parse (no `DTSTART`, for one) is left out.
 */
fun parseCalendarResource(text: String, zone: TimeZone = TimeZone.currentSystemDefault()): CalendarResource {
    val parser = IcsParser(zone)
    val lines = unfoldLines(text)
    val out = mutableListOf<ResourceEvent>()
    var i = 0
    while (i < lines.size) {
        val line = parseContentLine(lines[i])
        if (line == null || !line.isBeginOf("VEVENT")) {
            i++
            continue
        }
        val end = indexOfEndOf(lines, i + 1, "VEVENT")
        readComponent(lines.subList(i + 1, end), parser)?.let(out::add)
        i = end + 1
    }
    return CalendarResource(out)
}

private fun readComponent(body: List<String>, parser: IcsParser): ResourceEvent? {
    var recurrenceIdLine: String? = null
    var organizer: Attendee? = null
    val attendees = mutableListOf<Attendee>()
    val rest = ArrayList<String>(body.size)
    // Only the component's own properties: a VALARM's ATTENDEE is whom the
    // alarm mails, not a guest.
    var depth = 0
    for (raw in body) {
        val line = parseContentLine(raw)
        if (line != null && line.name == "BEGIN") depth++
        if (line != null && line.name == "END") depth--
        if (depth == 0 && line != null) {
            when (line.name) {
                "RECURRENCE-ID" -> { recurrenceIdLine = raw; continue }
                "ORGANIZER" -> { organizer = line.toParty(organizer = true); continue }
                "ATTENDEE" -> { line.toParty(organizer = false)?.let(attendees::add); continue }
            }
        }
        rest += raw
    }
    val event = parseSingle(rest, parser) ?: return null
    val recurrenceId = recurrenceIdLine?.let { recurrenceIdOf(it, parser) ?: return null }
    return ResourceEvent(event, recurrenceId, organizer, attendees)
}

/** The instant a `RECURRENCE-ID` names, read as a `DTSTART` with the same parameters. */
private fun recurrenceIdOf(line: String, parser: IcsParser): Instant? {
    val cut = line.indexOfFirst { it == ';' || it == ':' }
    if (cut <= 0) return null
    return parseSingle(listOf("DTSTART" + line.substring(cut)), parser)?.start
}

private fun parseSingle(body: List<String>, parser: IcsParser): ParsedIcsEvent? {
    val text = (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT") + body + listOf("END:VEVENT", "END:VCALENDAR"))
        .joinToString("\r\n")
    return runCatching { parser.parse(text).events.firstOrNull() }.getOrNull()
}

private fun IcsContentLine.isBeginOf(component: String) =
    name == "BEGIN" && value.trim().equals(component, ignoreCase = true)

/** The index of [component]'s `END` line; the end of [lines] when there is none. */
private fun indexOfEndOf(lines: List<String>, from: Int, component: String): Int {
    var depth = 0
    for (i in from until lines.size) {
        val line = parseContentLine(lines[i]) ?: continue
        when {
            line.isBeginOf(component) -> depth++
            line.name == "END" && line.value.trim().equals(component, ignoreCase = true) -> {
                if (depth == 0) return i
                depth--
            }
        }
    }
    return lines.size
}

/** An `ORGANIZER` or `ATTENDEE` line as an [Attendee]; `null` without an address or a name. */
private fun IcsContentLine.toParty(organizer: Boolean): Attendee? {
    val email = value.trim().let { if (it.startsWith("mailto:", ignoreCase = true)) it.substring(7) else it }
        .trim().takeIf { it.isNotEmpty() && '@' in it }
    val name = params["CN"]?.trim()?.takeIf { it.isNotEmpty() }
    if (email == null && name == null) return null
    return Attendee(
        name = name ?: email.orEmpty(),
        email = email,
        status = if (organizer) AttendeeStatus.Accepted else partStat(params["PARTSTAT"]),
        relationship = if (organizer) AttendeeRelationship.Organizer else AttendeeRelationship.Attendee,
        type = when {
            organizer -> AttendeeType.None
            params["CUTYPE"]?.uppercase() in RESOURCE_TYPES -> AttendeeType.Resource
            params["ROLE"]?.uppercase() == "OPT-PARTICIPANT" -> AttendeeType.Optional
            params["ROLE"]?.uppercase() == "NON-PARTICIPANT" -> AttendeeType.None
            else -> AttendeeType.Required
        },
    )
}

/** RFC 5545 `PARTSTAT`; absent means `NEEDS-ACTION`. */
private fun partStat(value: String?): AttendeeStatus = when (value?.uppercase()) {
    "ACCEPTED" -> AttendeeStatus.Accepted
    "DECLINED" -> AttendeeStatus.Declined
    "TENTATIVE" -> AttendeeStatus.Tentative
    null, "NEEDS-ACTION" -> AttendeeStatus.NeedsAction
    else -> AttendeeStatus.Unknown
}

private val RESOURCE_TYPES = setOf("RESOURCE", "ROOM")
