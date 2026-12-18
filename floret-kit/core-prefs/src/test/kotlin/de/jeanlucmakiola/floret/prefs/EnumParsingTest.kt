package de.jeanlucmakiola.floret.prefs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * `toEnum` is the read path for every enum-valued preference: whatever is on disk,
 * it has to produce an entry rather than throw.
 */
class EnumParsingTest {

    @Test
    fun `toEnum returns the entry whose name matches exactly`() {
        val stored = "DARK"

        val parsed = stored.toEnum(ThemeMode.SYSTEM)

        assertThat(parsed).isEqualTo(ThemeMode.DARK)
    }

    @Test
    fun `toEnum falls back to the default when nothing is stored`() {
        val stored: String? = null

        val parsed = stored.toEnum(ThemeMode.SYSTEM)

        assertThat(parsed).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `toEnum falls back to the default for an unknown value`() {
        val stored = "FUNDAY"

        val parsed = stored.toEnum(ThemeMode.SYSTEM)

        assertThat(parsed).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `toEnum falls back to the default for the empty string`() {
        val stored = ""

        val parsed = stored.toEnum(ThemeMode.SYSTEM)

        assertThat(parsed).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `toEnum matching is case sensitive`() {
        val stored = "dark"

        val parsed = stored.toEnum(ThemeMode.SYSTEM)

        assertThat(parsed).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `toEnum round-trips every entry name`() {
        val entries = ThemeMode.entries

        val parsed = entries.map { it.name.toEnum(ThemeMode.SYSTEM) }

        assertThat(parsed).containsExactlyElementsIn(entries).inOrder()
    }
}
