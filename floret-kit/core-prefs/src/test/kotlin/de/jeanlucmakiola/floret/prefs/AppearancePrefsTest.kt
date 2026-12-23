package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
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
 * The family's shared appearance preferences. The key names are the on-disk
 * contract with Calendula and Agendula, so they are asserted literally.
 */
class AppearancePrefsTest {

    private fun TestScope.newStore(tempDir: Path): PrefStore = PrefStore(
        PreferenceDataStoreFactory.create(
            scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job()),
            produceFile = { tempDir.resolve("test.preferences_pb").toFile() },
        ),
    )

    @Test
    fun `the theme mode pref is stored under theme_mode and follows the system by default`() {
        val pref = AppearancePrefs.themeMode

        assertThat(pref.name to pref.default).isEqualTo("theme_mode" to ThemeMode.SYSTEM)
    }

    @Test
    fun `the dynamic colour pref is stored under dynamic_color and defaults to on`() {
        val pref = AppearancePrefs.dynamicColor

        assertThat(pref.name to pref.default).isEqualTo("dynamic_color" to true)
    }

    @Test
    fun `the density pref is stored under layout_density and defaults to comfortable`() {
        val pref = AppearancePrefs.density

        assertThat(pref.name to pref.default).isEqualTo("layout_density" to LayoutDensity.COMFORTABLE)
    }

    @Test
    fun `the action style pref is stored under action_style and defaults to plain icons`() {
        val pref = AppearancePrefs.actionStyle

        assertThat(pref.name to pref.default).isEqualTo("action_style" to ActionStyle.ICONS)
    }

    @Test
    fun `the reduce motion pref is stored under reduce_motion and defaults to off`() {
        val pref = AppearancePrefs.reduceMotion

        assertThat(pref.name to pref.default).isEqualTo("reduce_motion" to false)
    }

    @Test
    fun `a fresh store reports the family's default appearance`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        val appearance = store.appearance().first()

        assertThat(appearance).isEqualTo(
            Appearance(
                themeMode = ThemeMode.SYSTEM,
                dynamicColor = true,
                density = LayoutDensity.COMFORTABLE,
                actionStyle = ActionStyle.ICONS,
                reduceMotion = false,
            ),
        )
    }

    @Test
    fun `a store written before the action style existed reads plain icons`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.edit {
            it[stringPreferencesKey("theme_mode")] = "DARK"
            it[booleanPreferencesKey("dynamic_color")] = false
        }

        assertThat(store.appearance().first().actionStyle).isEqualTo(ActionStyle.ICONS)
    }

    @Test
    fun `a stored density, action style and reduce motion show up in the appearance`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.set(AppearancePrefs.density, LayoutDensity.COMPACT)
        store.set(AppearancePrefs.actionStyle, ActionStyle.SHAPES)
        store.set(AppearancePrefs.reduceMotion, true)

        val appearance = store.appearance().first()
        assertThat(Triple(appearance.density, appearance.actionStyle, appearance.reduceMotion))
            .isEqualTo(Triple(LayoutDensity.COMPACT, ActionStyle.SHAPES, true))
    }

    @Test
    fun `an unknown stored density falls back to comfortable`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.edit { it[stringPreferencesKey("layout_density")] = "COZY" }

        assertThat(store.appearance().first().density).isEqualTo(LayoutDensity.COMFORTABLE)
    }

    @Test
    fun `a stored theme mode shows up in the appearance`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.set(AppearancePrefs.themeMode, ThemeMode.DARK)

        assertThat(store.appearance().first())
            .isEqualTo(Appearance(ThemeMode.DARK, dynamicColor = true))
    }

    @Test
    fun `a stored dynamic colour choice shows up in the appearance`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.set(AppearancePrefs.dynamicColor, false)

        assertThat(store.appearance().first())
            .isEqualTo(Appearance(ThemeMode.SYSTEM, dynamicColor = false))
    }

    @Test
    fun `an appearance a sibling app wrote is read back`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.edit { it[stringPreferencesKey("theme_mode")] = "LIGHT" }

        assertThat(store.appearance().first().themeMode).isEqualTo(ThemeMode.LIGHT)
    }

    @Test
    fun `the appearance stream does not re-emit for an unrelated key`(@TempDir tempDir: Path) = runTest {
        val store = newStore(tempDir)

        store.appearance().test {
            awaitItem()

            store.edit { it[intPreferencesKey("unrelated")] = 1 }

            expectNoEvents()
            cancel()
        }
    }
}
