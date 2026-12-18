package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/**
 * The typed read/write vocabulary over a real DataStore, one temp file per test.
 * The store runs on the test scheduler so every write and the emission it causes
 * are ordered against the assertions.
 */
class PrefStoreTest {

    private fun TestScope.newStore(tempDir: Path): PrefStore = PrefStore(
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job()),
            produceFile = { tempDir.resolve("test.preferences_pb").toFile() },
        ),
    )

    @Test
    fun `an unwritten boolean reads back as its default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = booleanPref("b", true)

        val value = store.get(pref)

        assertThat(value).isTrue()
    }

    @Test
    fun `a boolean round-trips`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = booleanPref("b", true)

        store.set(pref, false)

        assertThat(store.get(pref)).isFalse()
    }

    @Test
    fun `an int reads its default then a written negative value`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = intPref("i", 7)
        assertThat(store.get(pref)).isEqualTo(7)

        store.set(pref, -3)

        assertThat(store.get(pref)).isEqualTo(-3)
    }

    @Test
    fun `a long round-trips its maximum value`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = longPref("l", 0L)

        store.set(pref, Long.MAX_VALUE)

        assertThat(store.get(pref)).isEqualTo(Long.MAX_VALUE)
    }

    @Test
    fun `a float round-trips`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = floatPref("f", 1f)

        store.set(pref, 63.5f)

        assertThat(store.get(pref)).isEqualTo(63.5f)
    }

    @Test
    fun `an empty string is a stored value, not an absent one`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = stringPref("s", "fallback")
        assertThat(store.get(pref)).isEqualTo("fallback")

        store.set(pref, "")

        assertThat(store.get(pref)).isEmpty()
    }

    @Test
    fun `a string set reads its default then exactly what was written`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = stringSetPref("set", setOf("a"))
        assertThat(store.get(pref)).containsExactly("a")

        store.set(pref, setOf("x", "y"))

        assertThat(store.get(pref)).containsExactly("x", "y")
    }

    @Test
    fun `an explicitly stored empty set is distinct from the default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = stringSetPref("set", setOf("a"))

        store.set(pref, emptySet())

        assertThat(store.get(pref)).isEmpty()
    }

    @Test
    fun `an enum round-trips`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = enumPref("mode", ThemeMode.SYSTEM)

        store.set(pref, ThemeMode.LIGHT)

        assertThat(store.get(pref)).isEqualTo(ThemeMode.LIGHT)
    }

    @Test
    fun `an unknown stored enum name degrades to the default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = enumPref("mode", ThemeMode.SYSTEM)

        store.edit { it[stringPreferencesKey("mode")] = "NOPE" }

        assertThat(store.get(pref)).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `an empty stored enum name degrades to the default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = enumPref("mode", ThemeMode.SYSTEM)

        store.edit { it[stringPreferencesKey("mode")] = "" }

        assertThat(store.get(pref)).isEqualTo(ThemeMode.SYSTEM)
    }

    @Test
    fun `a nullable string reads null when unset and the value once written`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = nullableStringPref("opt")
        assertThat(store.get(pref)).isNull()

        store.set(pref, "v")

        assertThat(store.get(pref)).isEqualTo("v")
    }

    @Test
    fun `writing null to a nullable string removes the key`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = nullableStringPref("opt")
        store.set(pref, "v")

        store.set(pref, null)

        assertThat(store.data.first().contains(stringPreferencesKey("opt"))).isFalse()
    }

    @Test
    fun `writing null to a nullable long removes the key`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = nullableLongPref("id")
        store.set(pref, 5L)

        store.set(pref, null)

        assertThat(store.data.first().contains(longPreferencesKey("id"))).isFalse()
    }

    @Test
    fun `clear restores a single pref to its default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = intPref("i", 7)
        store.set(pref, 42)

        store.clear(pref)

        assertThat(store.get(pref)).isEqualTo(7)
    }

    @Test
    fun `clearAll restores every pref to its default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val flag = booleanPref("b", true)
        val count = intPref("i", 7)
        val label = stringPref("s", "fallback")
        store.set(flag, false)
        store.set(count, 42)
        store.set(label, "written")

        store.clearAll()

        assertThat(listOf(store.get(flag), store.get(count), store.get(label)))
            .containsExactly(true, 7, "fallback").inOrder()
    }

    @Test
    fun `update transforms the stored value`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = intPref("n", 0)
        store.set(pref, 5)

        val returned = store.update(pref) { it + 1 }

        assertThat(listOf(returned, store.get(pref))).containsExactly(6, 6)
    }

    @Test
    fun `update of an unset pref transforms its default`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = intPref("n", 10)

        val returned = store.update(pref) { it * 2 }

        assertThat(returned).isEqualTo(20)
    }

    @Test
    fun `a flow does not re-emit when an unrelated key is written`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val watched = booleanPref("watched", false)
        val other = intPref("other", 0)

        store.flow(watched).test {
            assertThat(awaitItem()).isFalse()

            store.set(other, 99)

            expectNoEvents()
            cancel()
        }
    }

    @Test
    fun `a flow does not re-emit when the same value is written again`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val watched = booleanPref("watched", false)
        store.set(watched, true)

        store.flow(watched).test {
            assertThat(awaitItem()).isTrue()

            store.set(watched, true)

            expectNoEvents()
            cancel()
        }
    }

    @Test
    fun `a flow emits exactly one item carrying a changed value`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val watched = booleanPref("watched", false)

        store.flow(watched).test {
            awaitItem()

            store.set(watched, true)

            assertThat(awaitItem()).isTrue()
            expectNoEvents()
            cancel()
        }
    }

    @Test
    fun `one edit writes several typed prefs through their own encoding`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val clamped = intPref("i", 5).map(decode = { it }, encode = { it.coerceIn(0..10) })
        val nullable = nullableStringPref("s")
        store.set(nullable, "old")

        store.edit { prefs ->
            prefs[clamped] = 99
            prefs[nullable] = null
            prefs[enumPref("mode", ThemeMode.SYSTEM)] = ThemeMode.DARK
        }

        assertThat(listOf(store.get(clamped), store.get(nullable), store.get(enumPref("mode", ThemeMode.SYSTEM))))
            .containsExactly(10, null, ThemeMode.DARK).inOrder()
    }

    @Test
    fun `a typed pref and its raw key name are the same storage slot`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = booleanPref("b", true)

        store.edit { it[booleanPreferencesKey("b")] = false }

        assertThat(store.get(pref)).isFalse()
    }

    @Test
    fun `a nullable boolean keeps false apart from unset`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val pref = nullableBooleanPref("b")
        assertThat(store.get(pref)).isNull()

        store.set(pref, false)
        assertThat(store.get(pref)).isFalse()

        store.set(pref, null)
        assertThat(store.get(pref)).isNull()
    }

    @Test
    fun `several prefs read from one snapshot`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val count = intPref("count", 1)
        val mode = enumPref("mode", ThemeMode.SYSTEM)
        store.set(mode, ThemeMode.DARK)

        val snapshot = store.data.first()

        assertThat(snapshot[count] to snapshot[mode]).isEqualTo(1 to ThemeMode.DARK)
    }

    @Test
    fun `a multi-key edit writes typed prefs with their codecs`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)
        val mode = enumPref("mode", ThemeMode.SYSTEM)
        val folder = nullableStringPref("folder")
        store.set(folder, "content://x")

        store.edit {
            it[mode] = ThemeMode.BLACK
            it[folder] = null
        }

        assertThat(store.data.first()[stringPreferencesKey("mode")]).isEqualTo("BLACK")
        assertThat(store.get(folder)).isNull()
    }
}
