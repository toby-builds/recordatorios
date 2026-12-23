package de.jeanlucmakiola.floret.components

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class HexColorTest {

    @Test
    fun `parses six digits with or without hash, any case`() {
        assertThat(parseHexColor("#1A2B3C")).isEqualTo(0xFF1A2B3C.toInt())
        assertThat(parseHexColor("1a2b3c")).isEqualTo(0xFF1A2B3C.toInt())
        assertThat(parseHexColor("  #ffffff ")).isEqualTo(0xFFFFFFFF.toInt())
    }

    @Test
    fun `expands the three-digit shorthand`() {
        assertThat(parseHexColor("#f0a")).isEqualTo(0xFFFF00AA.toInt())
    }

    @Test
    fun `rejects other lengths and non-hex characters`() {
        listOf("", "#", "12345", "1234567", "#12G456", "##123456", "0x123456").forEach {
            assertThat(parseHexColor(it)).isNull()
        }
    }

    @Test
    fun `formats upper case and drops alpha`() {
        assertThat(formatHexColor(0x801A2B3C.toInt())).isEqualTo("#1A2B3C")
        assertThat(formatHexColor(0xFF000000.toInt())).isEqualTo("#000000")
    }

    @Test
    fun `format and parse round-trip`() {
        listOf(0xFF000000, 0xFFFFFFFF, 0xFF35A06A, 0xFFE8743B).map { it.toInt() }.forEach {
            assertThat(parseHexColor(formatHexColor(it))).isEqualTo(it)
        }
    }

    @Test
    fun `input sanitising keeps six upper-case hex digits`() {
        assertThat(sanitizeHexInput("#ab-cd ef12")).isEqualTo("ABCDEF")
        assertThat(sanitizeHexInput("xyz")).isEmpty()
    }

    @Test
    fun `hsv round-trips every channel value`() {
        for (r in 0..255 step 17) for (g in 0..255 step 51) for (b in 0..255 step 15) {
            val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            assertThat(Hsv.of(argb).toArgb()).isEqualTo(argb)
        }
    }

    @Test
    fun `hsv of primaries`() {
        assertThat(Hsv.of(0xFFFF0000.toInt())).isEqualTo(Hsv(0f, 1f, 1f))
        assertThat(Hsv.of(0xFF00FF00.toInt()).hue).isEqualTo(120f)
        assertThat(Hsv.of(0xFF0000FF.toInt()).hue).isEqualTo(240f)
    }

    @Test
    fun `grey and black keep the fallback hue and saturation`() {
        assertThat(Hsv.of(0xFF808080.toInt(), fallbackHue = 200f).hue).isEqualTo(200f)
        val black = Hsv.of(0xFF000000.toInt(), fallbackHue = 30f, fallbackSaturation = 0.6f)
        assertThat(black).isEqualTo(Hsv(30f, 0.6f, 0f))
    }
}
