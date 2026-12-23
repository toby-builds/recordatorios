package de.jeanlucmakiola.agendula.domain.color

import de.jeanlucmakiola.floret.ical.color.Oklch
import de.jeanlucmakiola.floret.ical.color.oklchOf
import de.jeanlucmakiola.floret.ical.color.toArgb

/**
 * The colours one list's identity resolves to in one theme, ported from
 * Calendula's event tone (calendula `domain/color/EventTone.kt`) so a list
 * colour renders the way a calendar colour does there (#193).
 *
 * A list colour is painted in two places that want opposite things:
 *
 *  - a **[container]** sits behind text or is a swatch (name chips, widget
 *    tiles and rows, the colour picker), so it has to contrast with its own ink;
 *  - an **[accent]** is a mark on an ordinary surface (list dots, the row bar,
 *    icon tints, the detail and editor accent), so it has to contrast with the
 *    surface instead.
 *
 * Hue and chroma, the parts that say which list this is, stay shared, so the
 * two roles read as the same colour. Containers take one of two lightness poles
 * by the source's own lightness; that keeps the shared presets apart (Mauve and
 * Pink share a hue and differ only in lightness).
 */
data class ListTone(
    val container: Int,
    val onContainer: Int,
    val accent: Int,
)

/**
 * Resolve [rawArgb] for the current theme: hue and chroma are kept and
 * lightness is re-pinned per role, so every container lands at the same
 * perceptual lightness and one ink serves every hue (Agendula always shapes
 * list colours; Calendula's verbatim mode has no counterpart here).
 */
fun listTone(rawArgb: Int, dark: Boolean): ListTone {
    val raw = oklchOf(rawArgb or 0xFF000000.toInt())
    // A near-grey source has no hue worth keeping, so it stays grey rather than
    // being pushed to an arbitrary one; everything else is held inside a band
    // that keeps lists apart without going neon.
    val chroma = if (raw.chroma < GREY_CHROMA) 0f else raw.chroma.coerceIn(MIN_CHROMA, MAX_CHROMA)
    // Two poles rather than one. Forcing every hue deep is what turned the warm,
    // naturally light ones muddy — a dark orange is brown and a dark yellow is
    // olive, which is a fact about those hues, not a tuning miss. So a colour is
    // sent to whichever pole it already sits nearer: most land deep and carry
    // white ink, while genuinely light sources (yellows, creams, pale tints)
    // stay light and carry dark ink, keeping the character that made them
    // recognisable. Either way the colour is pulled clear of the middle, where
    // neither ink reads well — which was the original fault.
    val staysLight = raw.lightness >= LIGHT_POLE_THRESHOLD
    val containerLightness = when {
        staysLight && dark -> LIGHT_CONTAINER_LIGHTNESS_DARK
        staysLight -> LIGHT_CONTAINER_LIGHTNESS_LIGHT
        dark -> CONTAINER_LIGHTNESS_DARK
        else -> CONTAINER_LIGHTNESS_LIGHT
    }
    // The accent takes no pole: it is a mark on the app's surface, so it has to
    // contrast with that surface whichever way its container went.
    val accentLightness = if (dark) ACCENT_LIGHTNESS_DARK else ACCENT_LIGHTNESS_LIGHT
    return ListTone(
        container = Oklch(containerLightness, chroma, raw.hue).toArgb(),
        onContainer = inkFor(containerLightness),
        accent = Oklch(accentLightness, chroma, raw.hue).toArgb(),
    )
}

/** White or black ink for a background of the given perceptual [lightness]. */
fun inkFor(lightness: Float): Int =
    if (lightness < INK_FLIP_LIGHTNESS) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()

/**
 * Lightness at which white ink overtakes black. Sits above the midpoint because
 * lightness is perceptual: a colour has to be distinctly light before black wins.
 */
const val INK_FLIP_LIGHTNESS = 0.62f

/**
 * Raw lightness at or above which a colour keeps its light character instead of
 * being pushed deep. Set high enough that oranges and warm reds still go deep —
 * a burnt orange reads as orange, where a dark yellow does not read as yellow —
 * so only the genuinely pale sources take the light pole.
 */
const val LIGHT_POLE_THRESHOLD = 0.72f

/** Container lightness: deep enough that white ink clears 5.5:1 on every hue. */
const val CONTAINER_LIGHTNESS_LIGHT = 0.45f

/** Same in dark mode, a shade lighter so a block separates from the surface. */
const val CONTAINER_LIGHTNESS_DARK = 0.48f

/** Light-pole container: pale enough that dark ink clears 11:1 on every hue. */
const val LIGHT_CONTAINER_LIGHTNESS_LIGHT = 0.88f

/** Same in dark mode, held down a little so a pale block doesn't glare. */
const val LIGHT_CONTAINER_LIGHTNESS_DARK = 0.84f

/** Accent lightness: dark enough to read as a mark on a pale surface. */
const val ACCENT_LIGHTNESS_LIGHT = 0.55f

/** Same against a dark surface, where the mark has to be the light one. */
const val ACCENT_LIGHTNESS_DARK = 0.78f

/** Below this chroma a colour counts as grey and keeps no hue. */
const val GREY_CHROMA = 0.02f

/** Chroma band for harmonised colours: distinct, but never electric. */
const val MIN_CHROMA = 0.07f
const val MAX_CHROMA = 0.16f
