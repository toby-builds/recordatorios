package de.jeanlucmakiola.floret.identity

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * The pure-black (AMOLED) take on a dark [ColorScheme]: the ground — `background`,
 * `surface`, `surfaceDim`, `surfaceContainerLowest` — goes to #000, and the
 * container ladder is pulled down towards black rather than flattened onto it.
 * Apps draw grids as container tiles over a `surface` ground, so the tiles keep
 * a small lift and the gaps between them still read as lines; sheets and menus
 * on the upper containers still separate from the page.
 *
 * Each container keeps a fixed share of its own sRGB channels, so the scheme's
 * hue tint — a dynamic wallpaper colour or an app's seed — carries
 * over. Accent, outline and `on*` roles are untouched. Meant for a dark scheme
 * only; on a light one it would just darken the surfaces.
 */
fun ColorScheme.toPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = surfaceContainerLow.dimmed(PURE_BLACK_LOW),
    surfaceContainer = surfaceContainer.dimmed(PURE_BLACK_CONTAINER),
    surfaceContainerHigh = surfaceContainerHigh.dimmed(PURE_BLACK_HIGH),
    surfaceContainerHighest = surfaceContainerHighest.dimmed(PURE_BLACK_HIGHEST),
)

/**
 * This colour with each sRGB channel scaled by [share], keeping its hue. Plain
 * channel scaling rather than `lerp`, which blends in Oklab and lands darker.
 */
private fun Color.dimmed(share: Float): Color =
    Color(red = red * share, green = green * share, blue = blue * share, alpha = alpha)

// Shares of each container's own sRGB channels kept in pure black. Against the
// stock dark tones (#1D1B20 / #211F26 / #2B2930 / #36343B) they land near
// #131215 / #1A191E / #252329 / #302F35.
private const val PURE_BLACK_LOW = 0.65f
private const val PURE_BLACK_CONTAINER = 0.80f
private const val PURE_BLACK_HIGH = 0.85f
private const val PURE_BLACK_HIGHEST = 0.90f
