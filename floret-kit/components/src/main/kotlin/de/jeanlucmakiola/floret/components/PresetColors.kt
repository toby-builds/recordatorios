package de.jeanlucmakiola.floret.components

/**
 * The family's preset colours for calendars, task lists and their entries, as
 * opaque ARGB. One source so Calendula and Agendula offer the same swatches.
 *
 * Spread by hue first; the naturally light colours ([Amber], [Cyan], [Pink])
 * sit at a high lightness and the rest low, so the set also separates in
 * lightness once an app re-pins it to a light or a deep tone (calendula#198).
 * Stored colours are never rewritten to match: one from an earlier palette is
 * simply a custom colour ([presetOf]).
 */
object PresetColors {
    val Mauve = 0xFF614F54.toInt()
    val Red = 0xFFEC4851.toInt()
    val Orange = 0xFFE28139.toInt()
    val Amber = 0xFFF3CD66.toInt()
    val Olive = 0xFF666722.toInt()
    val Green = 0xFF00852E.toInt()
    val Teal = 0xFF009391.toInt()
    val Cyan = 0xFF58C3F5.toInt()
    val Blue = 0xFF2676C4.toInt()
    val Indigo = 0xFF625CC5.toInt()
    val Purple = 0xFF9352A5.toInt()
    val Pink = 0xFFFD9EBF.toInt()

    /** The full set, in swatch-grid order (two rows of six). */
    val all: List<Int> = listOf(
        Mauve, Red, Orange, Amber, Olive, Green,
        Teal, Cyan, Blue, Indigo, Purple, Pink,
    )

    /** The preset [argb] is, or null when it is a custom colour. Alpha is ignored. */
    fun presetOf(argb: Int?): Int? = argb?.let { all.firstOrNull { preset -> sameColor(preset, it) } }
}

/** Whether [a] and [b] are the same RGB colour, whatever their alpha. */
fun sameColor(a: Int?, b: Int?): Boolean =
    a != null && b != null && (a and 0xFFFFFF) == (b and 0xFFFFFF)
