package de.jeanlucmakiola.floret.ical.ics

/**
 * A CalDAV resource of tasks: the `VCALENDAR` around the `VTODO`s that share a
 * `UID`. A resource is not a task: RFC 4791 §4.1 makes a recurring task and all
 * its `RECURRENCE-ID` overrides one resource, and two unrelated tasks in one
 * resource unuploadable.
 */
object VTodoResource {

    /** [vtodos] in a `VCALENDAR`, after the `VTIMEZONE`s their `TZID` parameters reference. */
    fun build(prodId: String, vtodos: List<IcsComponent>): IcsComponent {
        val zones = vtodos
            .flatMap { VTimeZones.forComponent(it) }
            .distinctBy { it.property("TZID")?.value }
        return IcsComponent(
            name = "VCALENDAR",
            properties = listOf(
                IcsProperty("VERSION", value = "2.0"),
                IcsProperty("PRODID", value = prodId),
            ),
            // Zones first, so a server parsing as it streams has the definition before the reference.
            components = zones + vtodos,
        )
    }

    fun write(prodId: String, vtodos: List<IcsComponent>): String =
        IcsComponentWriter.write(build(prodId, vtodos))

    /** The `VCALENDAR`s in [text]. More than one is malformed but happens; what to do about it is the caller's call. */
    fun parse(text: String): List<IcsComponent> =
        IcsComponentParser.parseAll(text).filter { it.name.equals("VCALENDAR", ignoreCase = true) }

    /** Every `VTODO` across [calendars], in document order. */
    fun todosIn(calendars: List<IcsComponent>): List<IcsComponent> =
        calendars.flatMap { it.components("VTODO") }

    /**
     * Why [calendar] cannot be uploaded, naming the offending part, or null
     * when it can. Each rule is one a server (sabre/Nextcloud) answers with a
     * 415 that names nothing, and that retrying cannot fix.
     */
    fun rejection(calendar: IcsComponent): String? {
        // A METHOD makes it an iTIP message, which RFC 4791 §4.1 forbids in a resource.
        calendar.property("METHOD")?.let { return "carries METHOD:${it.value}, which makes it a scheduling message" }

        val todos = calendar.components("VTODO")
        if (todos.isEmpty()) return "contains no VTODO"

        // RFC 4791 §4.1 allows one component type per resource.
        val foreign = calendar.components
            .map { it.name.uppercase() }
            .filterNot { it == "VTODO" || it == "VTIMEZONE" }
            .distinct()
        if (foreign.isNotEmpty()) return "mixes VTODO with ${foreign.joinToString(", ")}"

        // Overrides of a series that is not in the resource.
        if (todos.all { it.property("RECURRENCE-ID") != null }) {
            return "holds overridden instances but not the task they override"
        }

        val uids = todos.map { it.property("UID")?.value.orEmpty() }.distinct()
        if (uids.size > 1) return "holds ${uids.size} different UIDs"
        if (uids.singleOrNull().isNullOrBlank()) return "has no UID"

        // §3.2.19: a TZID without a leading solidus needs a VTIMEZONE here. The
        // solidus form (Thunderbird's `/mozilla.org/…/Europe/Berlin`) is global
        // and exempt; a Windows zone name [VTimeZones] cannot define is not.
        val defined = calendar.components("VTIMEZONE").mapNotNull { it.property("TZID")?.value }.toSet()
        val undefined = todos.flatMap(::tzidsIn)
            .filterNot { it.startsWith('/') }
            .filterNot { it in defined }
            .distinct()
        if (undefined.isNotEmpty()) return "references the unknown time zone ${undefined.first()}"

        return todos.firstNotNullOfOrNull { todo ->
            if (todo.property("DUE") != null && todo.property("DURATION") != null) {
                "has both DUE and DURATION" // RFC 5545 §3.6.2
            } else {
                problems(todo).firstOrNull()
            }
        }
    }

    /**
     * What is wrong with [vtodo] on its own, for the rules a server enforces:
     * `DUE` before `DTSTART`, the two disagreeing on value type, a
     * `TRIGGER;RELATED=END` with neither `DUE` nor `DTSTART` plus `DURATION`
     * (§3.8.6.3), and `METHOD`.
     */
    fun problems(vtodo: IcsComponent): List<String> {
        val problems = mutableListOf<String>()
        val due = vtodo.property("DUE")
        val dtstart = vtodo.property("DTSTART")
        val duration = vtodo.property("DURATION")

        if (due != null && dtstart != null) {
            val start = IcsValues.readInstant(IcsValues.parseTime(dtstart))
            val end = IcsValues.readInstant(IcsValues.parseTime(due))
            if (start != null && end != null && end < start) problems += "DUE precedes DTSTART"
            if (isDate(dtstart) != isDate(due)) problems += "DTSTART and DUE disagree on value type"
        }

        if (due == null && (dtstart == null || duration == null)) {
            val endRelative = vtodo.components("VALARM").any { alarm ->
                alarm.property("TRIGGER")?.param("RELATED").equals("END", ignoreCase = true)
            }
            if (endRelative) problems += "TRIGGER;RELATED=END with neither DUE nor DTSTART+DURATION"
        }

        if (vtodo.property("METHOD") != null) problems += "METHOD is not allowed on a stored resource"
        return problems
    }

    /** The DATE test [IcsValues.parseTime] applies, so the two cannot disagree. */
    private fun isDate(property: IcsProperty): Boolean =
        IcsValues.parseTime(property) is IcsValues.TimeValue.Date

    private fun tzidsIn(component: IcsComponent): List<String> =
        component.properties.mapNotNull { it.param("TZID")?.takeIf(String::isNotBlank) } +
            component.components.flatMap(::tzidsIn)
}
