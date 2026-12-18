package de.jeanlucmakiola.floret.ical.ics

/**
 * A parameter on a content line: `TZID=Europe/Berlin`, `MEMBER="a","b"`.
 *
 * Values are held **unquoted**. Quoting is optional in RFC 5545 and carries no
 * meaning, so it is normalised away on parse and reapplied on write only where
 * the grammar forces it.
 */
data class IcsParam(val name: String, val values: List<String>) {
    constructor(name: String, value: String) : this(name, listOf(value))
}

/**
 * One content line.
 *
 * [value] is kept **exactly as it arrived**, unfolded but still escaped, so a
 * property nobody models is written back from this string verbatim and cannot
 * be normalised or lost. Decoding is the caller's, for the properties it claims.
 */
data class IcsProperty(
    val name: String,
    val params: List<IcsParam> = emptyList(),
    val value: String,
) {
    /** First value of [name], unquoted, or `null`. */
    fun param(name: String): String? =
        params.firstOrNull { it.name.equals(name, ignoreCase = true) }?.values?.firstOrNull()
}

/**
 * A `BEGIN:`/`END:` block — `VCALENDAR`, `VTODO`, `VEVENT`, `VALARM`,
 * `VTIMEZONE`, or one nobody knows — with its properties and sub-components in
 * document order. [IcsComponentParser] reads it, [IcsComponentWriter] writes it.
 */
data class IcsComponent(
    val name: String,
    val properties: List<IcsProperty> = emptyList(),
    val components: List<IcsComponent> = emptyList(),
) {
    fun property(name: String): IcsProperty? =
        properties.firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun properties(name: String): List<IcsProperty> =
        properties.filter { it.name.equals(name, ignoreCase = true) }

    fun components(name: String): List<IcsComponent> =
        components.filter { it.name.equals(name, ignoreCase = true) }
}

/** Thrown when input is not recoverable as iCalendar at all. */
class IcsParseException(message: String) : Exception(message)
