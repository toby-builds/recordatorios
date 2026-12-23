package de.jeanlucmakiola.agendula.ui.views

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.newView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

/** The scope edited in the rule editor is stored with the view (#59, #172). */
@OptIn(ExperimentalCoroutinesApi::class)
class EditViewScopeTest {

    private val prefs = SettingsPrefs(MemoryDataStore(), ProviderResolver(NoProviders))
    private val repository = FakeRepository()

    @BeforeEach fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private fun editing(viewId: Long) = EditViewViewModel(prefs, ViewSession(prefs, repository, CoroutineScope(Dispatchers.Unconfined)), repository)
        .apply {
            bind(viewId)
            runBlocking { draft.first { it != null } }
        }

    /** Saves, and waits for the write, which reads the views off the main thread. */
    private fun EditViewViewModel.saveNow() = runBlocking {
        val saved = CompletableDeferred<Unit>()
        save { saved.complete(Unit) }
        withTimeout(5_000) { saved.await() }
    }

    private fun stored(id: Long) = runBlocking { prefs.views.first().first { it.id == id } }

    @Test
    fun `a scope set here is saved with the view`() {
        val id = runBlocking {
            prefs.setStorageMode(StorageMode.OWN)
            prefs.saveView(newView(0, "Work"))!!
        }
        val scope = Rule.AnyOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("next")))
        val vm = editing(id)
        vm.setScope(scope)
        vm.saveNow()
        assertThat(stored(id).scope).isEqualTo(scope)
    }

    @Test
    fun `a scope that admits every task is none`() {
        val id = runBlocking {
            prefs.setStorageMode(StorageMode.OWN)
            prefs.saveView(newView(0, "Work").copy(scope = Rule.HasTag("x")))!!
        }
        val vm = editing(id)
        vm.setScope(Rule.AllOf(listOf(Rule.AllOf(emptyList()))))
        assertThat(vm.draft.value!!.scope).isNull()
        vm.setScope(Rule.Everything)
        assertThat(vm.draft.value!!.scope).isNull()
        vm.saveNow()
        assertThat(stored(id).scope).isNull()
    }

    private class FakeRepository : TasksRepository by unsupported() {
        override fun taskLists() = flowOf(emptyList<TaskList>())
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

    private companion object {
        inline fun <reified T> unsupported(): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                throw UnsupportedOperationException("Unexpected call: ${method.name}")
            } as T
    }
}
