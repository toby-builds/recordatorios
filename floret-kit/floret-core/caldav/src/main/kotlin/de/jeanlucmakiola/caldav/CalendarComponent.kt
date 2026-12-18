package de.jeanlucmakiola.caldav

import at.bitfire.dav4jvm.property.SupportedCalendarComponentSet

/**
 * An iCalendar component type a CalDAV collection can hold (RFC 4791 §5.2.3).
 *
 * Every component-shaped decision in this module — which collections discovery
 * keeps, which resources a listing returns, what a new collection is created
 * for — takes a set of these, so an events app, a tasks app and a suite that
 * does both run through the same code.
 */
enum class CalendarComponent(
    /** The iCalendar name, as it appears in `comp` and `comp-filter` elements. */
    val icalName: String,
) {
    EVENT("VEVENT"),
    TODO("VTODO"),
    JOURNAL("VJOURNAL"),
    ;

    companion object {

        /**
         * The components an iCalendar body holds, read off its `BEGIN:` lines.
         * Empty when it names none of them, which is for the parser to judge,
         * not for this.
         */
        fun foundIn(iCalendar: String): Set<CalendarComponent> = iCalendar.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("BEGIN:", ignoreCase = true) }
            .mapNotNull { line -> entries.firstOrNull { it.icalName.equals(line.substring(6).trim(), ignoreCase = true) } }
            .toSet()

        val EVENTS: Set<CalendarComponent> = setOf(EVENT)
        val TASKS: Set<CalendarComponent> = setOf(TODO)
        val EVENTS_AND_TASKS: Set<CalendarComponent> = setOf(EVENT, TODO)
        val ALL: Set<CalendarComponent> = entries.toSet()

        /**
         * What a `supported-calendar-component-set` admits.
         *
         * ⚠️ **Absent means "everything", not "nothing".** RFC 4791 §5.2.3 says
         * the property SHOULD NOT be returned from an allprop request, and plenty
         * of servers omit it even when asked by name. An empty element is
         * non-conformant (the grammar is `(comp+)`), and dav4jvm's parser starts
         * all-`false`, so it arrives indistinguishable from "supports nothing" —
         * treat that as everything too. The cost of being wrong is a collection
         * the app cannot use; the cost of the other error is one the user cannot
         * reach.
         *
         * A set naming only components outside this enum (VFREEBUSY,
         * VAVAILABILITY) is not empty, though: it admits none of these.
         */
        fun supportedBy(set: SupportedCalendarComponentSet?): Set<CalendarComponent> {
            if (set == null) return ALL
            val advertised = buildSet {
                if (set.supportsEvents) add(EVENT)
                if (set.supportsTasks) add(TODO)
                if (set.supportsJournal) add(JOURNAL)
            }
            if (advertised.isEmpty() && set.supportsOther) return emptySet()
            return advertised.ifEmpty { ALL }
        }
    }
}
