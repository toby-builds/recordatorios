package de.jeanlucmakiola.agendula.ui.common

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.color.ListTone
import de.jeanlucmakiola.agendula.domain.color.listTone
import java.util.concurrent.ConcurrentHashMap
import de.jeanlucmakiola.floret.components.PresetColors

/**
 * The colours offered for a task list are the family's shared
 * [PresetColors] (#193). A list can still carry any colour a server or the
 * custom picker gives it; every surface shapes it through [listFill],
 * [listAccent] and [listInk], the way Calendula shapes a calendar colour.
 */

/** A list colour behind text or as a swatch; pair it with [listInk]. */
fun listFill(raw: Int, dark: Boolean): Color = Color(tone(raw, dark).container)

/** A list colour as a mark on an ordinary surface: a dot, a bar, a tint, coloured text. */
fun listAccent(raw: Int, dark: Boolean): Color = Color(tone(raw, dark).accent)

/** Ink for text or an icon on [listFill]. */
fun listInk(raw: Int, dark: Boolean): Color = Color(tone(raw, dark).onContainer)

// Rows call these on every recomposition and a user has few list colours, so
// each tone is worked out once.
private val tones = ConcurrentHashMap<Long, ListTone>()

private fun tone(raw: Int, dark: Boolean): ListTone =
    tones.getOrPut((raw.toLong() shl 1) or (if (dark) 1L else 0L)) { listTone(raw, dark) }

/** What a new list gets before the user picks anything. */
val DefaultListColor: Int = PresetColors.Mauve

/** The screen-reader name of the preset [color] is, or null for a custom colour. */
@StringRes
fun presetColorName(color: Int): Int? = when (PresetColors.presetOf(color)) {
    PresetColors.Mauve -> R.string.list_color_mauve
    PresetColors.Red -> R.string.list_color_red
    PresetColors.Orange -> R.string.list_color_orange
    PresetColors.Amber -> R.string.list_color_amber
    PresetColors.Olive -> R.string.list_color_olive
    PresetColors.Green -> R.string.list_color_green
    PresetColors.Teal -> R.string.list_color_teal
    PresetColors.Cyan -> R.string.list_color_cyan
    PresetColors.Blue -> R.string.list_color_blue
    PresetColors.Indigo -> R.string.list_color_indigo
    PresetColors.Purple -> R.string.list_color_purple
    PresetColors.Pink -> R.string.list_color_pink
    else -> null
}
