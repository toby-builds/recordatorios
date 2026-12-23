package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSortOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class TaskSortPrefsTest {

    @Test
    fun `a sort round-trips with its direction`() {
        for (order in TaskSortOrder.entries) {
            for (reversed in listOf(false, true)) {
                val sort = TaskSort(order, reversed)
                assertThat(decodeSort(encodeSort(sort))).isEqualTo(sort)
            }
        }
        assertThat(encodeSort(TaskSort(TaskSortOrder.TITLE))).isEqualTo("TITLE")
        assertThat(encodeSort(TaskSort(TaskSortOrder.TITLE, reversed = true))).isEqualTo("TITLE:R")
        assertThat(decodeSort("BOGUS")).isNull()
        assertThat(decodeSort("TITLE:X")).isNull()
    }

    @Test
    fun `sorts decode per view and keep only the current store's lists`() {
        val decoded = decodeSorts(
            setOf("TITLE:R|smart:TODAY", "START|list:OWN:5", "DUE|list:PROVIDER:5", "PRIORITY|saved:3", "BOGUS|tag:x", "TITLE|"),
            mode = "OWN",
        )
        assertThat(decoded).containsExactly(
            "smart:TODAY", TaskSort(TaskSortOrder.TITLE, reversed = true),
            "list:5", TaskSort(TaskSortOrder.START),
            "saved:3", TaskSort(TaskSortOrder.PRIORITY),
        )
    }

    @Test
    fun `a view without a sort of its own follows the default`() {
        val default = TaskSort(TaskSortOrder.PRIORITY, reversed = true)
        val settings = Settings(defaultSort = default, sorts = mapOf("list:5" to TaskSort(TaskSortOrder.TITLE)))
        assertThat(settings.sortFor(TaskFilter.OfList(5))).isEqualTo(TaskSort(TaskSortOrder.TITLE))
        assertThat(settings.ownSortFor(TaskFilter.OfList(6))).isNull()
        assertThat(settings.sortFor(TaskFilter.OfList(6))).isEqualTo(default)
        assertThat(settings.sortFor(TaskFilter.Saved(3))).isEqualTo(default)
        assertThat(settings.sortFor(TaskFilter.OfLists(setOf(5L)))).isEqualTo(default)
    }

    @Test
    fun `an upgrade keeps the sort users had, everywhere`() {
        val settings = Settings()
        assertThat(settings.defaultSort).isEqualTo(TaskSort(TaskSortOrder.DUE))
        assertThat(settings.sortFor(TaskFilter.Smart(SmartList.TODAY))).isEqualTo(TaskSort(TaskSortOrder.DUE))
    }

    @Test
    fun `sort entries name lists as grouping entries do, so deleted lists are pruned alike`() {
        val kept = withoutGoneLists(setOf("TITLE:R|list:OWN:5", "DUE|list:OWN:6", "DUE|smart:ALL"), ListEntry.GROUPING, "OWN", present = setOf(6L))
        assertThat(kept).containsExactly("DUE|list:OWN:6", "DUE|smart:ALL")
    }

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

    @Test
    fun `each view keeps its own sort until set back to the default`() = runBlocking<Unit> {
        val prefs = SettingsPrefs(MemoryDataStore(), ProviderResolver(NoProviders))
        prefs.setStorageMode(StorageMode.OWN)
        prefs.setDefaultSort(TaskSort(TaskSortOrder.START, reversed = true))
        prefs.setSort(TaskFilter.OfList(5), TaskSort(TaskSortOrder.TITLE, reversed = true))
        prefs.setSort(TaskFilter.Smart(SmartList.TODAY), TaskSort(TaskSortOrder.PRIORITY))
        prefs.setSort(TaskFilter.Saved(3), TaskSort(TaskSortOrder.START))

        var settings = prefs.settings.first()
        assertThat(settings.defaultSort).isEqualTo(TaskSort(TaskSortOrder.START, reversed = true))
        assertThat(settings.sortFor(TaskFilter.OfList(5))).isEqualTo(TaskSort(TaskSortOrder.TITLE, reversed = true))
        assertThat(settings.sortFor(TaskFilter.Smart(SmartList.TODAY))).isEqualTo(TaskSort(TaskSortOrder.PRIORITY))
        assertThat(settings.sortFor(TaskFilter.OfList(6))).isEqualTo(settings.defaultSort)

        prefs.setSort(TaskFilter.Smart(SmartList.TODAY), null)
        prefs.forgetDeletedLists(listOf(5L), StorageMode.OWN)
        prefs.deleteFilter(3)
        settings = prefs.settings.first()
        assertThat(settings.sorts).isEmpty()
    }
}
