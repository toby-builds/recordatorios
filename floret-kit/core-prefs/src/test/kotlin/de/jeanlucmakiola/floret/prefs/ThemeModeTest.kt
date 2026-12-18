package de.jeanlucmakiola.floret.prefs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The stored theme choice resolved against the device's light/dark setting. */
class ThemeModeTest {

    @Test
    fun `isDark follows a dark system when the mode is SYSTEM`() {
        val mode = ThemeMode.SYSTEM

        val dark = mode.isDark(systemDark = true)

        assertThat(dark).isTrue()
    }

    @Test
    fun `isDark follows a light system when the mode is SYSTEM`() {
        val mode = ThemeMode.SYSTEM

        val dark = mode.isDark(systemDark = false)

        assertThat(dark).isFalse()
    }

    @Test
    fun `isDark lets LIGHT override a dark system`() {
        val mode = ThemeMode.LIGHT

        val dark = mode.isDark(systemDark = true)

        assertThat(dark).isFalse()
    }

    @Test
    fun `isDark lets DARK override a light system`() {
        val mode = ThemeMode.DARK

        val dark = mode.isDark(systemDark = false)

        assertThat(dark).isTrue()
    }

    @Test
    fun `isDark lets BLACK override a light system`() {
        val mode = ThemeMode.BLACK

        val dark = mode.isDark(systemDark = false)

        assertThat(dark).isTrue()
    }

    @Test
    fun `isPureBlack is set only for BLACK`() {
        val modes = ThemeMode.entries

        val pureBlack = modes.filter { it.isPureBlack }

        assertThat(pureBlack).containsExactly(ThemeMode.BLACK)
    }

    @Test
    fun `Appearance defaults to following the system with dynamic colour on`() {
        val appearance = Appearance()

        assertThat(appearance).isEqualTo(Appearance(ThemeMode.SYSTEM, dynamicColor = true))
    }
}
