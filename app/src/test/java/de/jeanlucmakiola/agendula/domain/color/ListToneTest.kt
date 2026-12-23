package de.jeanlucmakiola.agendula.domain.color

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.components.PresetColors
import de.jeanlucmakiola.floret.ical.color.Oklch
import de.jeanlucmakiola.floret.ical.color.oklchOf
import de.jeanlucmakiola.floret.ical.color.toArgb
import org.junit.jupiter.api.Test

class ListToneTest {

    /** Hues at full chroma, standing in for the provider colours in the wild. */
    private val hues = (0 until 360 step 15).map { Oklch(0.65f, 0.2f, it.toFloat()).toArgb() }

    private fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    private fun contrast(a: Int, b: Int): Double {
        val hi = maxOf(relativeLuminance(a), relativeLuminance(b))
        val lo = minOf(relativeLuminance(a), relativeLuminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    /** The other ink, for asserting the chosen one is the better of the two. */
    private fun flip(ink: Int) =
        if (ink == 0xFFFFFFFF.toInt()) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()

    /** [ink] over [fill] at [alpha], the way a title actually renders. */
    private fun composite(ink: Int, fill: Int, alpha: Double): Int {
        fun mix(shift: Int): Int {
            val i = (ink shr shift) and 0xFF
            val f = (fill shr shift) and 0xFF
            return (alpha * i + (1 - alpha) * f).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    @Test
    fun `hues of one lightness all get the same ink`() {
        // The bug this replaced: at a pinned HSV value the hues straddled the ink
        // crossover, so red took white while orange beside it took black. Ink may
        // still differ by *pole*, but never by hue within a pole.
        for (dark in listOf(false, true)) {
            val inks = hues.map { listTone(it, dark).onContainer }.toSet()
            assertThat(inks).containsExactly(0xFFFFFFFF.toInt())
        }
    }

    @Test
    fun `naturally light colours keep their character instead of turning muddy`() {
        // Forcing every hue deep made a yellow into olive and a cream into brown.
        // Pale sources stay pale — and then take dark ink.
        for (pale in listOf(0xFFF6BF26, 0xFFFFF8DC, 0xFFF0E68C, 0xFFFFFFFF)) {
            val tone = listTone(pale.toInt(), dark = false)
            assertThat(oklchOf(tone.container).lightness).isGreaterThan(0.8f)
            assertThat(tone.onContainer).isEqualTo(0xFF000000.toInt())
        }
    }

    @Test
    fun `warm mid colours still go deep, so orange reads as orange and not as cream`() {
        // The threshold has to sit above orange: a burnt orange still says
        // "orange", which is why it belongs on the deep pole with white ink.
        // Note the ceiling this implies: a *bright* orange (#FF8C00, #FFA500) is
        // genuinely a light colour and takes the light pole instead — forcing it
        // deep is exactly what produced brown.
        for (warm in listOf(0xFFF4511E, 0xFFE67C73, 0xFFD50000, 0xFFE65100)) {
            val tone = listTone(warm.toInt(), dark = false)
            assertThat(oklchOf(tone.container).lightness).isLessThan(0.6f)
            assertThat(tone.onContainer).isEqualTo(0xFFFFFFFF.toInt())
        }
    }

    @Test
    fun `title ink clears WCAG AA on every hue`() {
        for (dark in listOf(false, true)) {
            for (hue in hues) {
                val tone = listTone(hue, dark)
                val ink = composite(tone.onContainer, tone.container, 0.85)
                assertThat(contrast(tone.container, ink)).isGreaterThan(4.5)
                assertThat(contrast(tone.container, ink))
                    .isGreaterThan(contrast(tone.container, composite(flip(tone.onContainer), tone.container, 0.85)))
            }
        }
    }

    @Test
    fun `the secondary line also clears WCAG AA on every hue`() {
        for (dark in listOf(false, true)) {
            for (hue in hues) {
                val tone = listTone(hue, dark)
                val ink = composite(tone.onContainer, tone.container, 0.8)
                assertThat(contrast(tone.container, ink)).isGreaterThan(4.5)
            }
        }
    }

    @Test
    fun `an accent stays visible against its own theme's surface`() {
        // Accents carry no text, so the bar is WCAG's 3:1 for non-text contrast.
        val lightSurface = 0xFFFEF7FF.toInt()
        val darkSurface = 0xFF141218.toInt()
        for ((dark, surface) in listOf(false to lightSurface, true to darkSurface)) {
            for (hue in hues) {
                val accent = listTone(hue, dark).accent
                assertThat(contrast(accent, surface)).isGreaterThan(3.0)
            }
        }
    }

    @Test
    fun `container and accent keep the same hue, so one list reads as one colour`() {
        for (hue in hues) {
            val tone = listTone(hue, dark = false)
            assertThat(oklchOf(tone.accent).hue).isWithin(2f).of(oklchOf(tone.container).hue)
        }
    }

    @Test
    fun `orange no longer gets dark ink`() {
        // The reported case: a plain orange calendar in Calendula used to fall just above the
        // crossover and take black text while its neighbours took white.
        val tone = listTone(0xFFF4511E.toInt(), dark = false)
        assertThat(tone.onContainer).isEqualTo(0xFFFFFFFF.toInt())
    }

    @Test
    fun `different hues stay distinguishable`() {
        val containers = hues.map { listTone(it, dark = false).container }
        assertThat(containers.toSet()).hasSize(hues.size)
    }

    @Test
    fun `a grey source stays grey rather than gaining an invented hue`() {
        for (grey in listOf(0xFF000000, 0xFF808080, 0xFFFFFFFF, 0xFF9E9E9E)) {
            val tone = listTone(grey.toInt(), dark = false)
            assertThat(oklchOf(tone.container).chroma).isLessThan(0.01f)
        }
    }

    @Test
    fun `the shared presets stay apart in both themes`() {
        // Mauve and Pink share a hue; only the two poles keep them distinct.
        for (dark in listOf(false, true)) {
            val tones = PresetColors.all.map { oklchOf(listTone(it, dark).container) }
            for ((i, a) in tones.withIndex()) {
                for (b in tones.drop(i + 1)) assertThat(a.distanceTo(b)).isGreaterThan(0.05f)
            }
        }
    }
}
