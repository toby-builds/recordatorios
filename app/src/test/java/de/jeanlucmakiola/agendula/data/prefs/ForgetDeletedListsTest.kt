package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.domain.FilterCriteria
import de.jeanlucmakiola.agendula.domain.SavedFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class ForgetDeletedListsTest {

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

    private val dataStore = MemoryDataStore()
    private val prefs = SettingsPrefs(dataStore, ProviderResolver(NoProviders))

    @Test
    fun `forgets each deleted list and nothing else`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        listOf(1L, 2L, 3L).forEach { prefs.setHiddenFromSmartLists(it, true) }
        prefs.setListPersistence(1, ListPersistence.ALWAYS)
        prefs.setListPersistence(3, ListPersistence.NEVER)

        prefs.forgetDeletedLists(listOf(1L, 2L), StorageMode.OWN)

        val settings = prefs.settings.first()
        assertThat(settings.hiddenFromSmartLists).containsExactly(3L)
        assertThat(settings.perListPersistentReminders).containsExactly(3L, ListPersistence.NEVER)
    }

    @Test
    fun `writes no setting the lists never had`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        val before = dataStore.data.value.asMap().keys
        prefs.forgetDeletedLists(listOf(1L, 2L), StorageMode.OWN)
        assertThat(dataStore.data.value.asMap().keys).isEqualTo(before)
    }

    @Test
    fun `a saved filter drops a deleted list, so a list given its id later is not in it`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        prefs.saveFilter(SavedFilter(id = 0, name = "Both", criteria = FilterCriteria(listIds = setOf(1L, 2L))))
        prefs.saveFilter(SavedFilter(id = 0, name = "Gone", criteria = FilterCriteria(listIds = setOf(1L))))

        prefs.forgetDeletedLists(listOf(1L), StorageMode.OWN)

        val filters = prefs.savedFilters.first().associate { it.name to it.criteria!!.listIds }
        assertThat(filters).containsExactly("Both", setOf(2L), "Gone", emptySet<Long>())
    }

    @Test
    fun `a read of the lists drops the gone ones from the saved filters`() = runBlocking<Unit> {
        prefs.setStorageMode(StorageMode.OWN)
        prefs.saveFilter(SavedFilter(id = 0, name = "Both", criteria = FilterCriteria(listIds = setOf(1L, 2L))))

        prefs.forgetListsExcept(StorageMode.OWN, null, setOf(2L, 3L))

        assertThat(prefs.savedFilters.first().single().criteria!!.listIds).containsExactly(2L)
    }
}
