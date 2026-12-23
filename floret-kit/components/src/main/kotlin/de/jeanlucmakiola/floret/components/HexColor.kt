package de.jeanlucmakiola.floret.components

/**
 * Parses a hex colour as typed by a person: `RRGGBB` or the `RGB` shorthand,
 * with or without a leading `#`, any case, surrounding blanks ignored. Returns
 * the opaque ARGB, or null when [text] is not one of those forms.
 */
fun parseHexColor(text: String): Int? {
    val digits = text.trim().removePrefix("#")
    if (digits.any { it !in HEX_DIGITS }) return null
    val full = when (digits.length) {
        3 -> digits.map { "$it$it" }.joinToString("")
        6 -> digits
        else -> return null
    }
    return OPAQUE or full.toInt(16)
}

/** `#RRGGBB` in upper case; alpha is dropped. */
fun formatHexColor(argb: Int): String = "#" + hexDigitsOf(argb)

/** The six upper-case hex digits of [argb]'s RGB, without the `#`. */
fun hexDigitsOf(argb: Int): String = (argb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/** Keeps only hex digits of [input], upper-cased and capped at six, for a hex field's filter. */
fun sanitizeHexInput(input: String): String =
    input.uppercase().filter { it in HEX_DIGITS }.take(6)

/**
 * A colour as hue (0–360), saturation and value (0–1): the axes a person
 * picks a colour along. Pure Kotlin so the conversion is testable off-device.
 */
data class Hsv(val hue: Float, val saturation: Float, val value: Float) {

    /** The opaque ARGB for this colour. */
    fun toArgb(): Int {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val c = value * saturation
        val x = c * (1f - kotlin.math.abs(h % 2f - 1f))
        val m = value - c
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return OPAQUE or (channel(r + m) shl 16) or (channel(g + m) shl 8) or channel(b + m)
    }

    companion object {
        /**
         * [argb] as HSV. Hue is undefined for a grey and saturation for black,
         * so those keep [fallbackHue] / [fallbackSaturation], which lets a
         * picker drag brightness to zero and back without losing its hue.
         */
        fun of(argb: Int, fallbackHue: Float = 0f, fallbackSaturation: Float = 0f): Hsv {
            val r = ((argb shr 16) and 0xFF) / 255f
            val g = ((argb shr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val delta = max - minOf(r, g, b)
            val hue = when {
                delta == 0f -> fallbackHue
                max == r -> 60f * (((g - b) / delta) % 6f)
                max == g -> 60f * ((b - r) / delta + 2f)
                else -> 60f * ((r - g) / delta + 4f)
            }.let { (it + 360f) % 360f }
            val saturation = if (max == 0f) fallbackSaturation else delta / max
            return Hsv(hue, saturation, max)
        }
    }
}

private fun channel(unit: Float): Int = kotlin.math.round(unit.coerceIn(0f, 1f) * 255f).toInt()

private const val OPAQUE = 0xFF shl 24
private const val HEX_DIGITS = "0123456789abcdefABCDEF"
