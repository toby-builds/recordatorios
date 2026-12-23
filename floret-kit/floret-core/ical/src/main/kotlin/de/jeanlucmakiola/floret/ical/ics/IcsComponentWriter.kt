package de.jeanlucmakiola.floret.ical.ics

/**
 * Writes an [IcsComponent] tree as RFC 5545 text, the inverse of
 * [IcsComponentParser]: property order, parameter order and values come back
 * byte for byte. Fold positions and parameter quoting, which carry no meaning,
 * are the writer's own.
 */
object IcsComponentWriter {

    fun write(component: IcsComponent): String = buildString { block(component) }

    /** [components] one after another. */
    fun writeAll(components: List<IcsComponent>): String = buildString {
        components.forEach { block(it) }
    }

    /** Bare properties with no enclosing component. */
    fun writeProperties(properties: List<IcsProperty>): String = buildString {
        properties.forEach { line(render(it)) }
    }

    private fun StringBuilder.block(component: IcsComponent) {
        line("BEGIN:${component.name}")
        component.properties.forEach { line(render(it)) }
        component.components.forEach { block(it) }
        line("END:${component.name}")
    }

    private fun StringBuilder.line(content: String) {
        append(foldLine(content)).append(ICS_CRLF)
    }

    /** One unfolded content line. */
    fun render(property: IcsProperty): String = buildString {
        append(property.name)
        for (param in property.params) {
            append(';').append(param.name)
            if (param.values.isNotEmpty()) {
                append('=')
                append(param.values.joinToString(",") { quoteIfNeeded(it) })
            }
        }
        append(':').append(property.value)
    }

    /**
     * Quoted only where the grammar forces it: a colon, semicolon or comma.
     * An embedded double quote is dropped, as RFC 5545 gives it no escape.
     */
    private fun quoteIfNeeded(value: String): String {
        if (value.none { it == ':' || it == ';' || it == ',' }) return value
        return "\"" + value.replace("\"", "") + "\""
    }
}
