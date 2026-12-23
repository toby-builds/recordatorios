package de.jeanlucmakiola.floret.ical.ics

import de.jeanlucmakiola.floret.ical.Availability
import de.jeanlucmakiola.floret.ical.EventStatus
import de.jeanlucmakiola.floret.ical.rruleTruncatedAt
import de.jeanlucmakiola.floret.ical.zoneOrNull
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * What an editor sets on a `VEVENT`. Everything else the event carries —
 * organiser, guests and their answers, categories, `X-` properties, alarms an
 * edit does not touch, foreign sub-components — stays as it is.
 *
 * @property reminderMinutes lead times before the start; `null` leaves the
 *   event's alarms alone, an empty list removes them
 */
data class EventFields(
    val summary: String,
    val start: Instant,
    /** Exclusive; for an all-day event the next day's UTC midnight. */
    val end: Instant,
    val isAllDay: Boolean,
    /** IANA zone the wall clock of a timed series lives in. */
    val zoneId: String,
    val recurrenceRule: String? = null,
    val location: String? = null,
    val description: String? = null,
    val status: EventStatus = EventStatus.Confirmed,
    val availability: Availability = Availability.Busy,
    val reminderMinutes: List<Int>? = null,
)

/**
 * Edits on a CalDAV calendar object resource, at the level of its text: the
 * properties an editor owns are rewritten through [IcsWriter], and every other
 * line of the resource is carried over as it was. Each edit bumps `SEQUENCE`
 * and `LAST-MODIFIED` on the components it touches, and adds a `VTIMEZONE` for
 * a zone the resource names but does not define.
 *
 * Ported from calendula-desktop's `StoreWrites`, on typed fields rather than
 * provider column maps.
 */
class ResourceEditor(private val prodId: String, private val now: () -> Instant) {

    /** A new resource with one event, [uid] its UID. */
    fun create(uid: String, fields: EventFields): String {
        val parts = parseParts(IcsWriter(prodId).writeCalendar(emptyList(), now())).toMutableList()
        val body = render(fields.toIcsEvent(uid, emptyList(), emptyList()), null, null, rewriteAlarms = true)
        parts.add(parts.lastIndex, VEventPart(body))
        return withTimeZones(parts)
    }

    /** [text] with its series master (or one-off event) set to [fields]; its exclusions and overrides stay. */
    fun updateMaster(text: String, fields: EventFields): String {
        val parts = parseParts(text).toMutableList()
        val at = parts.indexOfFirst { it is VEventPart && !it.isOverride }
        val block = parts.getOrNull(at) as? VEventPart ?: return text
        val current = block.parsed() ?: return text
        val uid = block.uid ?: current.uid ?: return text
        // A series that stops recurring drops its exclusions with its rule.
        val recurs = !fields.recurrenceRule.isNullOrBlank()
        val event = fields.toIcsEvent(uid, if (recurs) current.exDates else emptyList(), if (recurs) current.recurrenceDates else emptyList())
        parts[at] = VEventPart(render(event, null, block, rewriteAlarms = fields.reminderMinutes != null))
        if (!recurs) parts.removeAll { it is VEventPart && it.isOverride }
        return withTimeZones(parts)
    }

    /**
     * [text] with the occurrence starting at [recurrenceId] overridden by
     * [fields]: an override there already is rewritten in place, otherwise one
     * is added after the last event.
     */
    fun updateOccurrence(text: String, recurrenceId: Instant, fields: EventFields): String {
        val parts = parseParts(text).toMutableList()
        val master = parts.firstOrNull { it is VEventPart && !it.isOverride } as? VEventPart ?: return text
        val masterEvent = master.parsed() ?: return text
        val uid = master.uid ?: masterEvent.uid ?: return text
        val at = parts.indexOfFirst { it is VEventPart && it.recurrenceId == recurrenceId }
        val existing = parts.getOrNull(at) as? VEventPart
        val idLine = recurrenceIdLine(recurrenceId, masterEvent.isAllDay, masterEvent.zoneId, master.isZoned)
        val event = fields.copy(recurrenceRule = null).toIcsEvent(uid, emptyList(), emptyList())
        val body = render(event, idLine, existing, rewriteAlarms = fields.reminderMinutes != null || existing == null)
        if (existing == null) {
            parts.add(parts.indexOfLast { it is VEventPart } + 1, VEventPart(body))
        } else {
            parts[at] = VEventPart(body)
        }
        return withTimeZones(parts)
    }

    /**
     * [text] without the occurrence starting at [recurrenceId]: an `EXDATE` on
     * the master, and any override of it removed.
     */
    fun cancelOccurrence(text: String, recurrenceId: Instant): String {
        val parts = parseParts(text).toMutableList()
        parts.removeAll { it is VEventPart && it.recurrenceId == recurrenceId }
        val at = parts.indexOfFirst { it is VEventPart && !it.isOverride }
        val block = parts.getOrNull(at) as? VEventPart ?: return render(parts)
        val master = block.parsed() ?: return render(parts)
        val stamp = formatExdateStamp(recurrenceId.toEpochMilliseconds(), master.isAllDay)
        if (stamp in master.exDates) return render(parts)
        val event = master.toIcsEvent(block.uid ?: master.uid.orEmpty()).copy(exDates = master.exDates + stamp)
        parts[at] = VEventPart(render(event, null, block, rewriteAlarms = false))
        return render(parts)
    }

    /**
     * [text] with the series ending before the occurrence at [from]: its rule
     * gets an `UNTIL` at the end of the day before, and the overrides and
     * exclusions from then on go. A series of several occurrences a day is
     * not one the editor makes, so a day is the step.
     * `null` when the master has no rule to end.
     */
    fun endSeriesBefore(text: String, from: Instant): String? {
        val parts = parseParts(text).toMutableList()
        val at = parts.indexOfFirst { it is VEventPart && !it.isOverride }
        val block = parts.getOrNull(at) as? VEventPart ?: return null
        val master = block.parsed() ?: return null
        val rule = master.recurrenceRule?.takeIf { it.isNotBlank() } ?: return null
        // UNTIL is inclusive: the end of the series' last day before the occurrence,
        // in its own zone, so a reader comparing by date or by instant agrees.
        val zone = zoneOrNull(master.zoneId) ?: TimeZone.UTC
        val lastLocalDay = from.toLocalDateTime(if (master.isAllDay) TimeZone.UTC else zone).date.minus(1, DateTimeUnit.DAY)
        val cutoff = LocalDateTime(lastLocalDay, LocalTime(23, 59, 59)).toInstant(zone).toEpochMilliseconds()
        val truncated = rruleTruncatedAt(rule, cutoff).let { written ->
            // UNTIL takes DTSTART's value type: a date for an all-day series.
            if (!master.isAllDay) {
                written
            } else {
                written.substringBeforeLast("UNTIL=") + "UNTIL=" + lastLocalDay.toBasic()
            }
        }
        val kept = master.exDates.filter { stamp -> stampMillis(stamp, master.isAllDay)?.let { it < from.toEpochMilliseconds() } ?: true }
        val event = master.toIcsEvent(block.uid ?: master.uid.orEmpty()).copy(recurrenceRule = truncated, exDates = kept)
        parts[at] = VEventPart(render(event, null, block, rewriteAlarms = false))
        parts.removeAll { it is VEventPart && it.recurrenceId?.let { id -> id >= from } == true }
        return render(parts)
    }

    /** The resource's UID: its master's, or the first event's. */
    fun uidOf(text: String): String? {
        val blocks = parseParts(text).filterIsInstance<VEventPart>()
        return (blocks.firstOrNull { !it.isOverride } ?: blocks.firstOrNull())?.uid
    }

    // --- rendering ---------------------------------------------------------------

    /**
     * [event]'s `VEVENT` body through [IcsWriter], [recurrenceIdLine] after its
     * UID, then whatever [previous] carried that the writer does not own.
     */
    private fun render(event: IcsEvent, recurrenceIdLine: String?, previous: VEventPart?, rewriteAlarms: Boolean): List<String> {
        val written = parseParts(IcsWriter(prodId).writeCalendar(listOf(event), now()))
            .filterIsInstance<VEventPart>().single().body
        val properties = written.withoutComponent("VALARM")
        val sequence = (previous?.property("SEQUENCE")?.trim()?.toIntOrNull() ?: -1) + 1
        val out = ArrayList<String>(written.size + 8)
        out += properties.first() // UID
        if (recurrenceIdLine != null) out += recurrenceIdLine
        out += properties.drop(1)
        out += "SEQUENCE:$sequence"
        out += "LAST-MODIFIED:${now().toUtcBasic()}"
        previous?.preserved(rewriteAlarms)?.let(out::addAll)
        // The writer's alarms last, after the properties, as RFC 5545 orders them.
        if (rewriteAlarms) out += written.alarmBlocks()
        return out
    }

    private fun withTimeZones(parts: MutableList<Part>): String {
        val defined = parts.filterIsInstance<RawPart>()
            .mapNotNull { parseContentLine(it.line) }
            .filter { it.name == "TZID" }
            .map { it.value.trim() }
            .toSet()
        val named = parts.filterIsInstance<VEventPart>()
            .flatMap { it.body }
            .mapNotNull { parseContentLine(it) }
            .mapNotNull { it.params["TZID"] }
            .toSet()
        val missing = (named - defined).filter { zoneOrNull(it) != null }.sorted()
        if (missing.isNotEmpty()) {
            val at = parts.indexOfFirst { it is VEventPart }.takeIf { it >= 0 } ?: parts.lastIndex
            parts.addAll(at, missing.flatMap { vTimeZone(it) }.map(::RawPart))
        }
        return render(parts)
    }
}

// --- the document --------------------------------------------------------------

private sealed interface Part

private class RawPart(val line: String) : Part

private class VEventPart(val body: List<String>) : Part {
    private val recurrenceIdAt = body.indexOfFirst { parseContentLine(it)?.name == "RECURRENCE-ID" }

    val isOverride: Boolean get() = recurrenceIdAt >= 0

    /** The occurrence this overrides; `null` for the master. */
    val recurrenceId: Instant? by lazy {
        if (recurrenceIdAt < 0) null else recurrenceIdOf(body[recurrenceIdAt])
    }

    val uid: String? get() = property("UID")?.trim()?.ifEmpty { null }

    /** Its `DTSTART` names a zone (`TZID`). */
    val isZoned: Boolean get() = body.asSequence().mapNotNull { parseContentLine(it) }.firstOrNull { it.name == "DTSTART" }?.params?.containsKey("TZID") == true

    fun property(name: String): String? = topLevel().firstOrNull { it.name == name }?.value

    private fun topLevel(): Sequence<IcsContentLine> = sequence {
        var depth = 0
        for (raw in body) {
            val line = parseContentLine(raw) ?: continue
            if (line.name == "BEGIN") depth++
            if (depth == 0) yield(line)
            if (line.name == "END") depth--
        }
    }

    /** The block as the parser reads it, `RECURRENCE-ID` aside. */
    fun parsed(): ParsedIcsEvent? = parseFragment(body.filterIndexed { i, _ -> i != recurrenceIdAt })

    /**
     * What the writer does not render: unknown properties and sub-components,
     * `VALARM`s too unless the alarms are rewritten.
     */
    fun preserved(rewriteAlarms: Boolean): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < body.size) {
            val line = parseContentLine(body[i])
            if (line != null && line.name == "BEGIN") {
                val component = line.value.trim().uppercase()
                val end = endOf(body, i + 1, component)
                if (!(rewriteAlarms && component == "VALARM")) out += body.subList(i, minOf(end + 1, body.size))
                i = end + 1
                continue
            }
            if (line == null || line.name !in OWNED) out += body[i]
            i++
        }
        return out
    }
}

/** What [IcsWriter] renders, plus what this editor sets itself. */
private val OWNED = setOf(
    "UID", "DTSTAMP", "SUMMARY", "DTSTART", "DTEND", "DURATION", "RRULE", "EXDATE", "RDATE",
    "LOCATION", "DESCRIPTION", "STATUS", "TRANSP", "RECURRENCE-ID", "SEQUENCE", "LAST-MODIFIED",
    "X-CALENDULA-CALENDAR", "X-CALENDULA-OVERRIDE-OF", "X-CALENDULA-OVERRIDE-AT",
)

private fun parseParts(text: String): List<Part> {
    val lines = unfoldLines(text)
    val parts = mutableListOf<Part>()
    var i = 0
    while (i < lines.size) {
        val line = parseContentLine(lines[i])
        if (line != null && line.name == "BEGIN" && line.value.trim().equals("VEVENT", true)) {
            val end = endOf(lines, i + 1, "VEVENT")
            parts += VEventPart(lines.subList(i + 1, minOf(end, lines.size)).toList())
            i = end + 1
        } else {
            parts += RawPart(lines[i])
            i++
        }
    }
    return parts
}

private fun render(parts: List<Part>): String = parts
    .flatMap { part ->
        when (part) {
            is RawPart -> listOf(part.line)
            is VEventPart -> listOf("BEGIN:VEVENT") + part.body + "END:VEVENT"
        }
    }
    .joinToString(ICS_CRLF, postfix = ICS_CRLF) { foldLine(it) }

private fun endOf(lines: List<String>, from: Int, component: String): Int {
    var depth = 0
    for (i in from until lines.size) {
        val line = parseContentLine(lines[i]) ?: continue
        if (line.name == "BEGIN" && line.value.trim().equals(component, true)) depth++
        if (line.name == "END" && line.value.trim().equals(component, true)) {
            if (depth == 0) return i
            depth--
        }
    }
    return lines.size
}

private fun List<String>.withoutComponent(component: String): List<String> {
    val out = mutableListOf<String>()
    var i = 0
    while (i < size) {
        val line = parseContentLine(this[i])
        if (line != null && line.name == "BEGIN" && line.value.trim().equals(component, true)) {
            i = endOf(this, i + 1, component) + 1
            continue
        }
        out += this[i]
        i++
    }
    return out
}

private fun List<String>.alarmBlocks(): List<String> {
    val out = mutableListOf<String>()
    var inside = false
    for (line in this) {
        if (line.startsWith("BEGIN:VALARM")) inside = true
        if (inside) out += line
        if (line.startsWith("END:VALARM")) inside = false
    }
    return out
}

private fun parseFragment(body: List<String>): ParsedIcsEvent? {
    val text = (listOf("BEGIN:VCALENDAR", "BEGIN:VEVENT") + body + listOf("END:VEVENT", "END:VCALENDAR")).joinToString(ICS_CRLF)
    return runCatching { IcsParser(TimeZone.UTC).parse(text).events.firstOrNull() }.getOrNull()
}

private fun recurrenceIdOf(line: String): Instant? {
    val cut = line.indexOfFirst { it == ';' || it == ':' }
    if (cut <= 0) return null
    return parseFragment(listOf("DTSTART" + line.substring(cut)))?.start
}

/** `RECURRENCE-ID` in the master's `DTSTART` form, as RFC 5545 asks. */
private fun recurrenceIdLine(at: Instant, allDay: Boolean, zoneId: String, zoned: Boolean): String {
    val zone = zoneOrNull(zoneId)
    return when {
        allDay -> "RECURRENCE-ID;VALUE=DATE:${at.toLocalDateTime(TimeZone.UTC).date.toBasic()}"
        zoned && zone != null -> "RECURRENCE-ID;TZID=$zoneId:${at.toLocalDateTime(zone).toBasic()}"
        else -> "RECURRENCE-ID:${at.toUtcBasic()}"
    }
}

private fun stampMillis(stamp: String, allDay: Boolean): Long? = when {
    allDay || stamp.length == 8 -> parseBasicDate(stamp)?.atStartOfDayIn(TimeZone.UTC)
    else -> parseBasicDateTime(stamp)?.toInstant(TimeZone.UTC)
}?.toEpochMilliseconds()

private fun EventFields.toIcsEvent(uid: String, exDates: List<String>, rDates: List<String>) = IcsEvent(
    uid = uid,
    summary = summary,
    start = start,
    end = end,
    isAllDay = isAllDay,
    zoneId = zoneId,
    recurrenceRule = recurrenceRule?.takeIf { it.isNotBlank() },
    exDates = exDates,
    recurrenceDates = rDates,
    location = location?.takeIf { it.isNotBlank() },
    description = description?.takeIf { it.isNotBlank() },
    reminderMinutes = reminderMinutes.orEmpty(),
    status = status,
    availability = availability,
)

private fun ParsedIcsEvent.toIcsEvent(uid: String) = IcsEvent(
    uid = uid,
    summary = summary,
    start = start,
    end = end,
    isAllDay = isAllDay,
    zoneId = zoneId,
    recurrenceRule = recurrenceRule,
    exDates = exDates,
    recurrenceDates = recurrenceDates,
    location = location,
    description = description,
    status = status,
    availability = availability,
)
