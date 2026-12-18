package de.jeanlucmakiola.floret.components

import androidx.compose.ui.graphics.Color

/**
 * Soften a raw provider colour toward a pastel that fits the active theme —
 * keeps the hue (entries stay recognisable), caps saturation so harsh sync
 * colours stop screaming, and pins brightness to read on light and dark. Shared
 * so the family's colours behave identically. Each app wraps it in its own
 * identity chips (calendar dot, task glyph, …).
 */
fun pastelize(rawArgb: Int, dark: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(rawArgb, hsv)
    hsv[1] = (hsv[1] * 0.6f).coerceIn(0.25f, 0.65f)
    hsv[2] = if (dark) 0.82f else 0.72f
    return Color(android.graphics.Color.HSVToColor(hsv))
}
