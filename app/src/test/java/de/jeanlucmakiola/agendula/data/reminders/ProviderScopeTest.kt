package de.jeanlucmakiola.agendula.data.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/** Persistent reminders and reminder actions of one external provider never reach another's task with the same id. */
class ProviderScopeTest {

    private class MemoryDataStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            transform(data.value).also { data.value = it }
    }

    /** One provider installed at a time, its permissions held. */
    private class SwitchingEnvironment(authority: String) : ProviderEnvironment {
        private val listeners = mutableListOf<() -> Unit>()
        var authority = authority
            set(value) {
                field = value
                listeners.forEach { it() }
            }
        var lookups = 0
        override fun onPackagesChanged(listener: () -> Unit) {
            listeners += listener
        }
        override fun packageDeclaring(authority: String): String? {
            lookups++
            return authority.takeIf { it == this.authority }
        }
        override fun isGranted(permission: String) = true
        override fun appLabel(packageName: String): String? = packageName
    }

    private val environment = SwitchingEnvironment(OPEN_TASKS)
    private val dataStore = MemoryDataStore()
    private val prefs = SettingsPrefs(dataStore, ProviderResolver(environment).apply { storageMode = StorageMode.EXTERNAL })
    private val records = PersistentReminderStore(dataStore)

    @Test
    fun `another provider's reminder neither acts nor is restored`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.EXTERNAL)
        val first = prefs.claimStoreScope()
        assertThat(first).isEqualTo("external")
        records.put(PersistentRecord(first, taskId = 5, occurrence = 0, due = null, postedAt = 1))

        environment.authority = TASKS_ORG
        val second = prefs.storeScope()
        assertThat(second).isEqualTo("external@$TASKS_ORG")
        assertThat(ReminderActionReceiver.actsHere(first) { it == prefs.storeScope() }).isFalse()
        assertThat(ReminderActionReceiver.actsHere(second) { it == prefs.storeScope() }).isTrue()

        records.put(PersistentRecord(second, taskId = 5, occurrence = 0, due = null, postedAt = 2))
        val current = prefs.storeScope()
        records.removeIf { it.store != current }
        assertThat(records.all().map { it.store to it.postedAt }).containsExactly(second to 2L)
    }

    @Test
    fun `reminders recorded before providers were told apart belong to the one that owns the bare entries`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.EXTERNAL)
        records.put(PersistentRecord("external", taskId = 5, occurrence = 0, due = null, postedAt = 1))
        assertThat(prefs.claimStoreScope()).isEqualTo("external")

        environment.authority = TASKS_ORG
        assertThat(ReminderActionReceiver.actsHere("external") { it == prefs.storeScope() }).isFalse()

        environment.authority = OPEN_TASKS
        assertThat(ReminderActionReceiver.actsHere("external") { it == prefs.storeScope() }).isTrue()
        assertThat(records.find(prefs.storeScope(), 5, 0)).isNotNull()
    }

    @Test
    fun `the settings ask for the provider only once its entries are kept apart`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.EXTERNAL)
        environment.lookups = 0
        prefs.settings.first()
        assertThat(environment.lookups).isEqualTo(0)
        prefs.claimStoreScope()
        prefs.setSnoozeMinutes(5)
        environment.lookups = 0
        prefs.settings.first()
        prefs.storeScope()
        assertThat(environment.lookups).isEqualTo(0)
        // An install or removal asks once more.
        environment.authority = OPEN_TASKS
        prefs.storeScope()
        prefs.storeScope()
        assertThat(environment.lookups).isEqualTo(1)
    }

    @Test
    fun `our own store keeps its bare name`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        assertThat(prefs.claimStoreScope()).isEqualTo("own")
        assertThat(prefs.storeScope()).isEqualTo("own")
    }

    private companion object {
        const val OPEN_TASKS = "org.dmfs.tasks"
        const val TASKS_ORG = "org.tasks.opentasks"
    }
}
