package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.domain.DefaultStartDestination
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.StartDestination
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.newView
import de.jeanlucmakiola.agendula.domain.pinnedView
import de.jeanlucmakiola.agendula.domain.ViewIcon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class ViewPrefsTest {

    private class MemoryDataStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            transform(data.value).also { data.value = it }
    }

    private object NoProviders : ProviderEnvironment {
        override fun packageDeclaring(authority: String): String? = null
        override fun isGranted(permission: String) = false
        override fun appLabel(packageName: String): String? = null
    }

    private val prefs = SettingsPrefs(MemoryDataStore(), ProviderResolver(NoProviders))

    @Test
    fun `a new view gets an id never handed out before`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        val first = prefs.saveView(newView(0, "A"))
        val second = prefs.saveView(pinnedView(0, "B", ViewIcon.LIST, Rule.InList(setOf(3L))))
        assertThat(first).isEqualTo(2L)
        assertThat(second).isEqualTo(3L)
        prefs.deleteView(second!!)
        assertThat(prefs.saveView(newView(0, "C"))).isEqualTo(4L)
        assertThat(prefs.views.first().map { it.name }).containsExactly("", "A", "C").inOrder()
        assertThat(prefs.views.first()[1]).isEqualTo(newView(2, "A"))
    }

    @Test
    fun `saving a view replaces it in place`() = runBlocking<Unit> {
        val id = prefs.saveView(newView(0, "A"))
        prefs.saveView(newView(0, "B"))
        prefs.saveView(newView(id!!, "Renamed"))
        assertThat(prefs.views.first().map { it.name }).containsExactly("", "Renamed", "B").inOrder()
    }

    @Test
    fun `Home stays first and can't be deleted`() = runBlocking<Unit> {
        val a = prefs.saveView(newView(0, "A"))!!
        val b = prefs.saveView(newView(0, "B"))!!
        prefs.reorderViews(listOf(b, a, View.HOME_ID))
        assertThat(prefs.views.first().map { it.id }).containsExactly(View.HOME_ID, b, a).inOrder()
        prefs.deleteView(View.HOME_ID)
        assertThat(prefs.views.first().first().id).isEqualTo(View.HOME_ID)
        prefs.saveView(View.home().copy(name = "Mine"))
        assertThat(prefs.views.first().first().name).isEqualTo("Mine")
    }

    @Test
    fun `deleting the last used or start view falls back to Home`() = runBlocking<Unit> {
        val id = prefs.saveView(newView(0, "A"))!!
        prefs.setActiveView(id)
        prefs.setStartDestination(StartDestination.View(id))
        assertThat(prefs.activeViewId.first()).isEqualTo(id)
        prefs.deleteView(id)
        assertThat(prefs.activeViewId.first()).isEqualTo(View.HOME_ID)
        assertThat(prefs.startDestination.first()).isEqualTo(DefaultStartDestination)
    }

    @Test
    fun `the start destination round-trips, a list only in its own store`() = runBlocking<Unit> {
        assertThat(prefs.startDestination.first()).isEqualTo(StartDestination.View(View.HOME_ID))
        prefs.setStorageMode(StorageMode.OWN)
        listOf(StartDestination.LastUsed, StartDestination.View(3), StartDestination.Filter(4), StartDestination.List(5))
            .forEach { destination ->
                prefs.setStartDestination(destination)
                assertThat(prefs.startDestination.first()).isEqualTo(destination)
            }
        prefs.setStorageMode(StorageMode.EXTERNAL)
        assertThat(prefs.startDestination.first()).isEqualTo(DefaultStartDestination)
    }

    @Test
    fun `a stored start destination that doesn't read is the default`() {
        assertThat(decodeStart(null, "OWN")).isEqualTo(DefaultStartDestination)
        assertThat(decodeStart("view:x", "OWN")).isEqualTo(DefaultStartDestination)
        assertThat(decodeStart("nope", "OWN")).isEqualTo(DefaultStartDestination)
        assertThat(decodeStart(encodeStart(StartDestination.List(5), "OWN"), "OWN")).isEqualTo(StartDestination.List(5))
        assertThat(encodeStart(StartDestination.List(5), "OWN")).isEqualTo("list:OWN:5")
    }

    @Test
    fun `a new id passes a stored view that doesn't read, and another version's views aren't written`() = runBlocking<Unit> {
        val store = MemoryDataStore()
        val prefs = SettingsPrefs(store, ProviderResolver(NoProviders))
        store.data.value = androidx.datastore.preferences.core.preferencesOf(
            ViewsMigration.KEY to "v1\nview|1|Home|HOME|1|\nview|7|broken",
        )
        assertThat(prefs.saveView(newView(0, "A"))).isEqualTo(8L)

        store.data.value = androidx.datastore.preferences.core.preferencesOf(ViewsMigration.KEY to "v3\nview|1|x|HOME|1|")
        assertThat(prefs.saveView(newView(0, "B"))).isNull()
        assertThat(store.data.value[ViewsMigration.KEY]).isEqualTo("v3\nview|1|x|HOME|1|")
    }

    @Test
    fun `views change in one edit, and not at all when another version's`() = runBlocking<Unit> {
        val id = prefs.saveView(newView(0, "A"))!!
        assertThat(prefs.updateView(id) { it.copy(name = "B") }).isTrue()
        assertThat(prefs.views.first()[1].name).isEqualTo("B")
        assertThat(prefs.updateView(99) { it }).isFalse()
        assertThat(prefs.storedViewIds.first()).containsExactly(View.HOME_ID, id)

        val store = MemoryDataStore()
        val other = SettingsPrefs(store, ProviderResolver(NoProviders))
        store.data.value = androidx.datastore.preferences.core.preferencesOf(ViewsMigration.KEY to "v3\nview|5|x|HOME|1|")
        assertThat(other.deleteView(5)).isFalse()
        assertThat(other.reorderViews(listOf(5L))).isFalse()
        assertThat(other.updateView(View.HOME_ID) { it }).isFalse()
        assertThat(other.storedViewIds.first()).isNull()
    }
}
