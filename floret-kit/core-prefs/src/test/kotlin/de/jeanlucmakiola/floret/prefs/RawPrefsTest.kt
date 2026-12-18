package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RawPrefsTest {

    private enum class Color { RED, BLUE }

    @Test
    fun `a mapped pref keeps the kind it is stored as`() {
        val pref = enumPref("color", Color.RED)

        assertThat(pref.kind).isEqualTo(PrefKind.STRING)
        assertThat(nullableLongPref("id").kind).isEqualTo(PrefKind.LONG)
    }

    @Test
    fun `the raw value is the stored form, not the decoded one`() {
        val pref = enumPref("color", Color.RED)
        val prefs = mutablePreferencesOf()
        prefs[pref] = Color.BLUE

        assertThat(prefs.rawValue(pref)).isEqualTo("BLUE")
    }

    @Test
    fun `an unset key has no raw value`() {
        assertThat(mutablePreferencesOf().rawValue(intPref("n", 3))).isNull()
    }

    @Test
    fun `a raw write reads back through the pref`() {
        val pref = intPref("n", 3)
        val prefs = mutablePreferencesOf()

        prefs.setRawValue(pref, 7)

        assertThat(prefs[pref]).isEqualTo(7)
    }

    @Test
    fun `a null raw write removes the key`() {
        val pref = stringPref("s", "a")
        val prefs = mutablePreferencesOf()
        prefs[pref] = "b"

        prefs.setRawValue(pref, null)

        assertThat(prefs.rawValue(pref)).isNull()
    }

    @Test
    fun `a value of another kind is refused`() {
        val prefs = mutablePreferencesOf()

        assertThrows<IllegalArgumentException> { prefs.setRawValue(longPref("l", 0L), 1) }
        assertThrows<IllegalArgumentException> { prefs.setRawValue(stringSetPref("set"), setOf(1)) }
    }
}
