package de.jeanlucmakiola.agendula.ui.filters

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.newView
import de.jeanlucmakiola.agendula.domain.testTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class RuleEditViewModelTest {

    private val prefs = SettingsPrefs(MemoryDataStore(), ProviderResolver(NoProviders))
    private val repository = FakeRepository(listOf(list(1), list(2)))

    @BeforeEach fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    /** A view holding a tile on [source] as block 2, as stored. */
    private fun storedView(source: BlockSource): Long = runBlocking {
        prefs.setStorageMode(StorageMode.OWN)
        val view = newView(0, "V").let { v ->
            v.copy(blocks = v.blocks.map { if (it.id == 2L) it.copy(source = source) else it })
        }
        prefs.saveView(view)!!
    }

    private fun block(viewId: Long): Block = runBlocking { prefs.views.first().first { it.id == viewId }.blocks.first { it.id == 2L } }

    /** An editor bound to [target], once it has loaded; the views are read off the main thread. */
    private fun editor(target: RuleEditViewModel.Target, purpose: RulePurpose) =
        RuleEditViewModel(prefs, repository).apply {
            bind(target, purpose)
            runBlocking { state.first { it != null } }
        }

    @Test
    fun `a scope comes back as rules and offers no templates`() {
        val scope = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("work")))
        val vm = editor(RuleEditViewModel.Target.Result(scope), RulePurpose.SCOPE)
        assertThat(vm.state.value!!.choosingTemplate).isFalse()
        assertThat(vm.state.value!!.rules.rule).isEqualTo(scope)

        vm.updateRules { draft -> draft.editSimple { it.copy(minPriority = Priority.HIGH) } }
        var result: RuleEditResult? = null
        vm.save { result = it }
        assertThat(result).isEqualTo(
            RuleEditResult.Rules(
                Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.MinPriority(Priority.HIGH), Rule.AnyOf(listOf(Rule.HasTag("work"))))),
            ),
        )
    }

    @Test
    fun `a list deleted since drops out, so its condition shows as matching nothing`() {
        val scope = Rule.InList(setOf(9L))
        val vm = editor(RuleEditViewModel.Target.Result(scope), RulePurpose.SCOPE)
        val draft = vm.state.value!!.rules
        assertThat(draft.advanced).isTrue()
        assertThat(draft.rule).isEqualTo(Rule.AllOf(listOf(Rule.InList(emptySet()))))
    }

    @Test
    fun `new custom rules start from a template and are written into the block`() {
        val viewId = storedView(BlockSource.Smart(SmartList.OVERDUE))
        val vm = editor(RuleEditViewModel.Target.Block(viewId, 2), RulePurpose.SOURCE)
        assertThat(vm.state.value!!.choosingTemplate).isTrue()

        vm.startFrom(FilterTemplate.HIGH_PRIORITY)
        assertThat(vm.state.value!!.choosingTemplate).isFalse()
        var done = false
        vm.save { done = it == null }
        assertThat(done).isTrue()
        assertThat(block(viewId).source).isEqualTo(BlockSource.Rules(Rule.AllOf(listOf(Rule.MinPriority(Priority.HIGH)))))
    }

    @Test
    fun `a block's custom rules open as stored`() {
        val rule = Rule.AnyOf(listOf(Rule.InList(setOf(2L)), Rule.HasTag("next")))
        val viewId = storedView(BlockSource.Rules(rule))
        val vm = editor(RuleEditViewModel.Target.Block(viewId, 2), RulePurpose.SOURCE)
        assertThat(vm.state.value!!.choosingTemplate).isFalse()
        assertThat(vm.state.value!!.rules.rule).isEqualTo(rule)
    }

    @Test
    fun `saved as a filter, the block shows the new filter`() {
        val viewId = storedView(BlockSource.Smart(SmartList.ALL))
        val vm = editor(RuleEditViewModel.Target.Block(viewId, 2), RulePurpose.SOURCE)
        vm.startFrom(null)
        vm.setSaveAsFilter(true)
        assertThat(vm.state.value!!.canSave).isFalse()
        vm.renameFilter("  Mine ")
        vm.save { }

        val filter = runBlocking { prefs.savedFilters.first().single() }
        assertThat(filter.name).isEqualTo("Mine")
        assertThat(filter.rule).isEqualTo(Rule.Everything)
        assertThat(block(viewId).source).isEqualTo(BlockSource.Filter(filter.id))
    }

    @Test
    fun `a block that is gone gets no filter and says so`() {
        runBlocking { prefs.setStorageMode(StorageMode.OWN) }
        val vm = editor(RuleEditViewModel.Target.Block(42, 2), RulePurpose.SOURCE)
        vm.startFrom(null)
        vm.setSaveAsFilter(true)
        vm.renameFilter("Mine")
        var done = false
        vm.save { done = true }
        assertThat(done).isFalse()
        assertThat(vm.blockGone.value).isTrue()
        assertThat(vm.saveFailed.value).isFalse()
        assertThat(runBlocking { prefs.savedFilters.first() }).isEmpty()
    }

    @Test
    fun `a block removed from its view meanwhile isn't reported saved`() {
        val viewId = storedView(BlockSource.Smart(SmartList.ALL))
        val vm = editor(RuleEditViewModel.Target.Block(viewId, 99), RulePurpose.SOURCE)
        vm.startFrom(null)
        var done = false
        vm.save { done = true }
        assertThat(done).isFalse()
        assertThat(vm.blockGone.value).isTrue()
        assertThat(vm.saveFailed.value).isFalse()
    }

    @Test
    fun `a second template tap while the first is read is ignored`() {
        val vm = editor(RuleEditViewModel.Target.Result(null), RulePurpose.SOURCE)
        vm.startFrom(null)
        vm.startFrom(FilterTemplate.HIGH_PRIORITY)
        assertThat(vm.state.value!!.rules.rule).isEqualTo(Rule.Everything)
    }

    @Test
    fun `custom rules opened for a result hand back the filter they were saved as`() {
        runBlocking { prefs.setStorageMode(StorageMode.OWN) }
        val vm = editor(RuleEditViewModel.Target.Result(null), RulePurpose.SOURCE)
        assertThat(vm.state.value!!.choosingTemplate).isTrue()
        vm.startFrom(FilterTemplate.NO_DATE)
        vm.setSaveAsFilter(true)
        vm.renameFilter("Undated")
        var result: RuleEditResult? = null
        vm.save { result = it }
        val filter = runBlocking { prefs.savedFilters.first().single() }
        assertThat(result).isEqualTo(RuleEditResult.Filter(filter.id))
    }

    @Test
    fun `lists deleted while the editor was open don't come back with the rules`() {
        val vm = editor(RuleEditViewModel.Target.Result(Rule.InList(setOf(1L, 2L))), RulePurpose.SCOPE)
        repository.lists = listOf(list(1))
        var result: RuleEditResult? = null
        vm.save { result = it }
        assertThat(result).isEqualTo(RuleEditResult.Rules(Rule.InList(setOf(1L))))
    }

    @Test
    fun `the GTD template takes the list picked for it, the tag as spelt in use, and names an unnamed filter`() {
        repository.tasks = listOf(testTask(tags = listOf("NEXTACTION")))
        val vm = editor(RuleEditViewModel.Target.Result(null), RulePurpose.SOURCE)
        vm.startFrom(FilterTemplate.NEXT_ACTIONS, nextList = 2L, name = "Next actions")
        assertThat(vm.state.value!!.rules.simple)
            .isEqualTo(SimpleRule(match = Match.ANY, listIds = setOf(2L), tags = setOf("NEXTACTION")))
        assertThat(vm.state.value!!.filterName).isEqualTo("Next actions")
    }

    @Test
    fun `a template's name doesn't replace one already typed`() {
        val vm = editor(RuleEditViewModel.Target.Result(null), RulePurpose.SOURCE)
        vm.renameFilter("Mine")
        vm.startFrom(FilterTemplate.NO_DATE, name = "No date")
        assertThat(vm.state.value!!.filterName).isEqualTo("Mine")
    }

    private class FakeRepository(var lists: List<TaskList>) : TasksRepository by unsupported() {
        var tasks: List<Task> = emptyList()
        override fun taskLists() = flowOf(lists)
        override fun tasks(filter: TaskFilter): Flow<List<Task>> = flowOf(tasks)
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
        fun list(id: Long) = TaskList(id, "L$id", 0, "Local", "local", isSynced = false, isVisible = true, owner = null)

        /** Fails any call the test does not expect. */
        inline fun <reified T> unsupported(): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                throw UnsupportedOperationException("Unexpected call: ${method.name}")
            } as T
    }
}
