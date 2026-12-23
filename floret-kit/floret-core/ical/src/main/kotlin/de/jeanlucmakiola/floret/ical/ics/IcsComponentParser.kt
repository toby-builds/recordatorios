package de.jeanlucmakiola.floret.ical.ics

/**
 * Parses RFC 5545 text into an [IcsComponent] tree, losslessly.
 *
 * Lexical only: it splits content lines into name, parameters and value and
 * nests `BEGIN`/`END` blocks, and does not interpret a single value. That is
 * what lets a property the caller does not understand survive a
 * read-modify-write cycle untouched. [IcsParser] is the typed, event-only
 * reader for imports.
 *
 * Tolerant, because servers and other clients are not careful: unknown
 * components nest like any other, a stray `END` without its `BEGIN` is ignored,
 * and a line with no colon is skipped. Only a missing outer component is fatal.
 */
object IcsComponentParser {

    /** Written as an escape: a literal BOM past byte 0 fails Android Lint's `ByteOrderMark` check. */
    private const val BOM = "﻿"

    fun parse(text: String): IcsComponent =
        parseAll(text).firstOrNull() ?: throw IcsParseException("no component found")

    /** Every top-level component in [text]. Normally one `VCALENDAR`. */
    fun parseAll(text: String): List<IcsComponent> {
        val roots = mutableListOf<IcsComponent>()
        val stack = ArrayDeque<Builder>()

        for (line in unfoldLines(text.removePrefix(BOM))) {
            val property = parseLine(line) ?: continue
            when {
                property.name.equals("BEGIN", ignoreCase = true) ->
                    stack.addLast(Builder(property.value.trim().uppercase()))

                property.name.equals("END", ignoreCase = true) -> {
                    // Closed by name, not position: a missing END:VTODO must not
                    // let END:VCALENDAR close the VTODO and lose the whole body.
                    val name = property.value.trim().uppercase()
                    val depth = stack.indexOfLast { it.name == name }
                    if (depth < 0) continue
                    repeat(stack.size - depth) { close(stack, roots) }
                }

                // A property before any BEGIN has nothing to hang on.
                else -> stack.lastOrNull()?.properties?.add(property)
            }
        }
        // Anything still open is missing its END; keeping it beats dropping it.
        while (stack.isNotEmpty()) close(stack, roots)
        return roots
    }

    private fun close(stack: ArrayDeque<Builder>, roots: MutableList<IcsComponent>) {
        val component = stack.removeLast().build()
        val parent = stack.lastOrNull()
        if (parent == null) roots += component else parent.components += component
    }

    /**
     * Splits one unfolded line into name, parameters and value. The value
     * starts after the first colon **outside a quoted parameter value**:
     * `ATTENDEE;CN="Smith, J:r":mailto:x` has three colons and only the third
     * ends the parameters.
     */
    internal fun parseLine(line: String): IcsProperty? {
        var quoted = false
        var colon = -1
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') {
                quoted = !quoted
            } else if (c == ':' && !quoted) {
                colon = i
                break
            }
        }
        // An unbalanced quote never closes; the first colon keeps the line.
        if (colon < 0) colon = line.indexOf(':')
        if (colon < 0) return null

        val segments = splitUnquoted(line.substring(0, colon), ';')
        val name = segments.firstOrNull()?.trim().orEmpty()
        if (name.isEmpty()) return null

        val params = segments.drop(1).mapNotNull { segment ->
            val eq = segment.indexOf('=')
            // Non-conformant, but still someone's data: kept without a value.
            if (eq < 0) return@mapNotNull IcsParam(segment.trim(), emptyList())
            val paramName = segment.substring(0, eq).trim()
            if (paramName.isEmpty()) return@mapNotNull null
            IcsParam(paramName, splitUnquoted(segment.substring(eq + 1), ',').map { it.unquote() })
        }

        return IcsProperty(name, params, line.substring(colon + 1))
    }

    private fun splitUnquoted(text: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        for (c in text) {
            when {
                c == '"' -> {
                    quoted = !quoted
                    current.append(c)
                }
                c == delimiter && !quoted -> {
                    out += current.toString()
                    current.clear()
                }
                else -> current.append(c)
            }
        }
        out += current.toString()
        return out
    }

    private fun String.unquote(): String =
        if (length >= 2 && startsWith('"') && endsWith('"')) substring(1, length - 1) else this

    private class Builder(val name: String) {
        val properties = mutableListOf<IcsProperty>()
        val components = mutableListOf<IcsComponent>()
        fun build() = IcsComponent(name, properties.toList(), components.toList())
    }
}
