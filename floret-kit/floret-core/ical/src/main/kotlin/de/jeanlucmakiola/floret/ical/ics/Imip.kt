package de.jeanlucmakiola.floret.ical.ics

import de.jeanlucmakiola.floret.ical.AttendeeStatus
import kotlinx.datetime.TimeZone
import kotlin.time.Instant

/** What an iMIP message (RFC 6047) asks; the `METHOD` of its iCalendar. */
enum class ImipMethod { Request, Reply, Cancel, Add, Refresh, Counter, DeclineCounter, Publish, Unknown }

/**
 * An invitation, an answer to one, or a cancellation, as it came by mail:
 * its [method], the event's [uid] and [sequence] (a later one supersedes an
 * earlier), and its events as a CalDAV resource holds them.
 */
data class Invitation(
    val method: ImipMethod,
    val uid: String,
    val sequence: Int,
    val resource: CalendarResource,
)

/** The invitation in [text] (a `text/calendar` part); `null` when it holds no event with a UID. */
fun parseInvitation(text: String, zone: TimeZone = TimeZone.currentSystemDefault()): Invitation? {
    val lines = unfoldLines(text)
    val method = lines.asSequence().mapNotNull(::parseContentLine).firstOrNull { it.name == "METHOD" }?.value?.trim()?.uppercase()
    val resource = parseCalendarResource(text, zone)
    val uid = resource.uid ?: return null
    val sequence = lines.asSequence().mapNotNull(::parseContentLine).firstOrNull { it.name == "SEQUENCE" }?.value?.trim()?.toIntOrNull() ?: 0
    return Invitation(
        method = when (method) {
            null, "REQUEST" -> ImipMethod.Request
            "REPLY" -> ImipMethod.Reply
            "CANCEL" -> ImipMethod.Cancel
            "ADD" -> ImipMethod.Add
            "REFRESH" -> ImipMethod.Refresh
            "COUNTER" -> ImipMethod.Counter
            "DECLINECOUNTER" -> ImipMethod.DeclineCounter
            "PUBLISH" -> ImipMethod.Publish
            else -> ImipMethod.Unknown
        },
        uid = uid,
        sequence = sequence,
        resource = resource,
    )
}

/**
 * The answer of [attendee] (an address) to the invitation [text], as the
 * iCalendar of an iMIP `REPLY`: per event of the invitation its UID,
 * `RECURRENCE-ID`, `SEQUENCE`, times, summary and organiser, and only this
 * attendee, with their [status]. The invitation's `VTIMEZONE`s come along, so
 * its times read the same.
 */
fun invitationReply(text: String, attendee: String, status: AttendeeStatus, prodId: String, now: Instant): String {
    val lines = unfoldLines(text)
    val out = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:$prodId", "METHOD:REPLY")
    var i = 0
    while (i < lines.size) {
        val line = parseContentLine(lines[i])
        when {
            line != null && line.name == "BEGIN" && line.value.trim().equals("VTIMEZONE", true) -> {
                val end = endOfBlock(lines, i + 1, "VTIMEZONE")
                out += lines.subList(i, minOf(end + 1, lines.size))
                i = end + 1
            }
            line != null && line.name == "BEGIN" && line.value.trim().equals("VEVENT", true) -> {
                val end = endOfBlock(lines, i + 1, "VEVENT")
                out += "BEGIN:VEVENT"
                out += replyBody(lines.subList(i + 1, minOf(end, lines.size)), attendee, status, now)
                out += "END:VEVENT"
                i = end + 1
            }
            else -> i++
        }
    }
    out += "END:VCALENDAR"
    return out.joinToString(ICS_CRLF, postfix = ICS_CRLF) { foldLine(it) }
}

private val REPLY_PROPERTIES = setOf("UID", "RECURRENCE-ID", "SEQUENCE", "DTSTART", "DTEND", "DURATION", "SUMMARY", "ORGANIZER")

private fun replyBody(body: List<String>, attendee: String, status: AttendeeStatus, now: Instant): List<String> {
    val kept = topLevel(body).filter { parseContentLine(it)?.name in REPLY_PROPERTIES }
    val own = topLevel(body).firstOrNull { raw ->
        val line = parseContentLine(raw)
        line?.name == "ATTENDEE" && line.value.addressIs(attendee)
    }
    val attendeeLine = own?.let { withPartStat(it, status) } ?: "ATTENDEE;PARTSTAT=${partStatValue(status)}:mailto:$attendee"
    return kept + "DTSTAMP:${now.toUtcBasic()}" + attendeeLine
}

/**
 * The invitation [text] as the resource to keep in a calendar: no `METHOD`
 * (a CalDAV resource has none), [attendee]'s answer set on their `ATTENDEE`
 * lines (no `RSVP` left), and `SCHEDULE-AGENT=CLIENT` on the organiser so a
 * scheduling server leaves the answer to this client instead of sending one
 * of its own (RFC 6638).
 */
fun answeredResource(text: String, attendee: String, status: AttendeeStatus): String {
    // Inside a VEVENT's sub-components (a VALARM's attendee is whom it mails) nothing changes.
    var depth = 0
    val lines = unfoldLines(text).mapNotNull { raw ->
        val line = parseContentLine(raw) ?: return@mapNotNull raw
        val component = line.value.trim().uppercase()
        if (line.name == "BEGIN" && component != "VCALENDAR" && component != "VEVENT") depth++
        if (line.name == "END" && component != "VCALENDAR" && component != "VEVENT") depth--
        when {
            line.name == "METHOD" -> null
            depth > 0 -> raw
            line.name == "ATTENDEE" && line.value.addressIs(attendee) -> withPartStat(raw, status)
            line.name == "ORGANIZER" && "SCHEDULE-AGENT" !in line.params -> raw.replaceFirst("ORGANIZER", "ORGANIZER;SCHEDULE-AGENT=CLIENT")
            else -> raw
        }
    }
    return lines.joinToString(ICS_CRLF, postfix = ICS_CRLF) { foldLine(it) }
}

/** The `ATTENDEE` line [raw] with `PARTSTAT` set to [status] and its `RSVP` request taken out. */
private fun withPartStat(raw: String, status: AttendeeStatus): String {
    val colon = valueColon(raw)
    val head = raw.substring(0, colon)
    val value = raw.substring(colon)
    val params = splitParams(head).drop(1).filterNot { p ->
        val key = p.substringBefore('=').trim().uppercase()
        key == "PARTSTAT" || key == "RSVP"
    }
    return (listOf("ATTENDEE") + params + "PARTSTAT=${partStatValue(status)}").joinToString(";") + value
}

private fun partStatValue(status: AttendeeStatus): String = when (status) {
    AttendeeStatus.Accepted -> "ACCEPTED"
    AttendeeStatus.Declined -> "DECLINED"
    AttendeeStatus.Tentative -> "TENTATIVE"
    AttendeeStatus.NeedsAction, AttendeeStatus.Unknown -> "NEEDS-ACTION"
}

private fun String.addressIs(address: String): Boolean =
    trim().removePrefix("mailto:").removePrefix("MAILTO:").trim().equals(address.trim(), ignoreCase = true)

/** The index of the colon that starts [raw]'s value: the first one outside a quoted parameter. */
private fun valueColon(raw: String): Int {
    var quoted = false
    for (i in raw.indices) {
        when (raw[i]) {
            '"' -> quoted = !quoted
            ':' -> if (!quoted) return i
        }
    }
    return raw.length
}

private fun splitParams(head: String): List<String> {
    val parts = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    for (c in head) {
        when {
            c == '"' -> { quoted = !quoted; current.append(c) }
            c == ';' && !quoted -> { parts += current.toString(); current.clear() }
            else -> current.append(c)
        }
    }
    parts += current.toString()
    return parts
}

/** [body]'s lines outside its sub-components (a `VALARM`'s attendee is not a guest). */
private fun topLevel(body: List<String>): List<String> {
    val out = mutableListOf<String>()
    var depth = 0
    for (raw in body) {
        val line = parseContentLine(raw)
        if (line?.name == "BEGIN") depth++
        if (depth == 0) out += raw
        if (line?.name == "END") depth--
    }
    return out
}

private fun endOfBlock(lines: List<String>, from: Int, component: String): Int {
    for (i in from until lines.size) {
        val line = parseContentLine(lines[i]) ?: continue
        if (line.name == "END" && line.value.trim().equals(component, true)) return i
    }
    return lines.size
}
