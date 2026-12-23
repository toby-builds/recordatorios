package de.jeanlucmakiola.agendula.ui.common

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.floret.components.PresetColors
import org.junit.jupiter.api.Test

/** The shared presets as list colours (#193). */
class ListColorsTest {

    @Test
    fun `a new list starts on the shared mauve`() {
        assertThat(DefaultListColor).isEqualTo(PresetColors.Mauve)
    }

    @Test
    fun `every preset has its own name`() {
        val names = PresetColors.all.map(::presetColorName)
        assertThat(names).doesNotContain(null)
        assertThat(names.toSet()).hasSize(PresetColors.all.size)
        assertThat(presetColorName(PresetColors.Teal)).isEqualTo(R.string.list_color_teal)
    }

    @Test
    fun `a preset matches whatever alpha a server stored it with`() {
        val translucentRed = PresetColors.Red and 0x00FFFFFF or (0x80 shl 24)
        assertThat(PresetColors.presetOf(translucentRed)).isEqualTo(PresetColors.Red)
        assertThat(presetColorName(translucentRed)).isEqualTo(R.string.list_color_red)
    }

    @Test
    fun `a colour from the old palette is custom, not snapped to a preset`() {
        // Agendula 1.5's mauve and teal.
        for (old in listOf(0xFF7A5C6B.toInt(), 0xFF19938C.toInt())) {
            assertThat(PresetColors.presetOf(old)).isNull()
            assertThat(presetColorName(old)).isNull()
        }
    }
}
