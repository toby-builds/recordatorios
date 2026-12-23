package de.jeanlucmakiola.floret.prefs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/**
 * The `Pref` factories, as metadata only — a name and a default, with no store
 * behind them.
 */
class PrefTest {

    @Test
    fun `booleanPref reports its name and default`() {
        val pref = booleanPref("flag", true)

        assertThat(pref.name to pref.default).isEqualTo("flag" to true)
    }

    @Test
    fun `the scalar factories each report their name and default`() {
        val prefs = listOf(
            intPref("i", 7),
            longPref("l", 9L),
            floatPref("f", 1.5f),
            stringPref("s", "fallback"),
            stringSetPref("set", setOf("a")),
        )

        val described = prefs.map { it.name to it.default }

        assertThat(described).containsExactly(
            "i" to 7,
            "l" to 9L,
            "f" to 1.5f,
            "s" to "fallback",
            "set" to setOf("a"),
        ).inOrder()
    }

    @Test
    fun `stringSetPref defaults to the empty set`() {
        val pref = stringSetPref("s")

        assertThat(pref.default).isEmpty()
    }

    @Test
    fun `the nullable factories default to null`() {
        val prefs = listOf(nullableStringPref("s"), nullableLongPref("l"), nullableBooleanPref("b"))

        val defaults = prefs.map { it.default }

        assertThat(defaults).containsExactly(null, null, null)
    }

    @Test
    fun `enumPref reports its name and default entry`() {
        val pref = enumPref("mode", ThemeMode.DARK)

        assertThat(pref.name to pref.default).isEqualTo("mode" to ThemeMode.DARK)
    }

    @Test
    fun `map keeps the name and derives the default through the decoder`() {
        val pref = intPref("n", 60)

        val mapped = pref.map({ it.toString() }, { it.toInt() })

        assertThat(mapped.name to mapped.default).isEqualTo("n" to "60")
    }
}
