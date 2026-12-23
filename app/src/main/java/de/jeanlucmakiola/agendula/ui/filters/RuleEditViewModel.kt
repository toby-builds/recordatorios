package de.jeanlucmakiola.agendula.ui.filters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.tagsInUse
import de.jeanlucmakiola.agendula.domain.withoutListIds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Holds a bare rule being edited, a view's scope or a block's custom rules, until
 * it's saved to its [Target]. Call [bind] first.
 */
@HiltViewModel
class RuleEditViewModel @Inject constructor(
    private val settingsPrefs: SettingsPrefs,
    private val repository: TasksRepository,
) : ViewModel() {

    /** Where the rule goes on save. */
    sealed interface Target {
        /** The source of the stored block [blockId] of view [viewId]. */
        data class Block(val viewId: Long, val blockId: Long) : Target

        /** Back to the screen that opened the editor, as a [RuleEditResult]. */
        data class Result(val initial: Rule?) : Target
    }

    /**
     * The rule being edited. [saveAsFilter] stores it as a filter named
     * [filterName] too, and hands back that filter; only for a block's source.
     */
    data class State(
        val rules: RuleDraft,
        val choosingTemplate: Boolean = false,
        val saveAsFilter: Boolean = false,
        val filterName: String = "",
    ) {
        val canSave: Boolean get() = !saveAsFilter || filterName.isNotBlank()
    }

    private val _state = MutableStateFlow<State?>(null)

    /** `null` until [bind] has loaded the rule. */
    val state: StateFlow<State?> = _state.asStateFlow()

    private val _saveFailed = MutableStateFlow(false)

    /** Set when the block couldn't be written: the views are another version's. */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    private val _blockGone = MutableStateFlow(false)

    /** Set when the block was removed while its rules were edited; there is nothing to save them to. */
    val blockGone: StateFlow<Boolean> = _blockGone.asStateFlow()

    val lists: StateFlow<List<TaskList>> = repository.taskLists()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every tag on an open task. */
    val tags: StateFlow<List<String>> = repository.tasks(TaskFilter.Smart(SmartList.ALL))
        .map { tagsInUse(it) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var target: Target? = null
    private var saving = false

    /**
     * Loads the rule [target] holds. New custom rules ([RulePurpose.SOURCE]
     * without any yet) start from the templates. Lists deleted since drop out,
     * so a condition left without lists shows as matching nothing, as it does.
     */
    fun bind(target: Target, purpose: RulePurpose) {
        if (this.target != null) return
        this.target = target
        viewModelScope.launch {
            val stored = when (target) {
                is Target.Result -> target.initial
                is Target.Block -> settingsPrefs.views.first().firstOrNull { it.id == target.viewId }
                    ?.blocks?.firstOrNull { it.id == target.blockId }
                    ?.let { (it.source as? BlockSource.Rules)?.rule }
            }
            val existing = runCatching { repository.taskLists().first().mapTo(HashSet()) { it.id } }.getOrNull().orEmpty()
            val rule = stored?.let { if (existing.isEmpty()) it else it.withoutListIds { id -> id !in existing } }
            _state.value = State(
                rules = RuleDraft.of(rule ?: Rule.Everything),
                choosingTemplate = rule == null && purpose == RulePurpose.SOURCE,
            )
        }
    }

    fun updateRules(transform: (RuleDraft) -> RuleDraft) {
        _state.update { it?.copy(rules = transform(it.rules)) }
    }

    /**
     * Starts from [template]'s rules, or from none; *Next actions* with
     * [nextList]. [name] goes to an unnamed *Save as filter*.
     */
    fun startFrom(template: FilterTemplate?, nextList: Long? = null, name: String? = null) {
        // The first pick wins; the picker stays up, and the editor untouched, until its rules are read.
        if (_state.value?.choosingTemplate != true || starting) return
        starting = true
        viewModelScope.launch {
            val form = template?.let { repository.templateForm(it, nextList) }
            _state.update { state ->
                state?.copy(
                    rules = form?.let(RuleDraft::of) ?: state.rules,
                    filterName = if (name != null && state.filterName.isBlank()) name else state.filterName,
                    choosingTemplate = false,
                )
            }
        }
    }

    private var starting = false

    fun setSaveAsFilter(on: Boolean) = _state.update { it?.copy(saveAsFilter = on) }

    fun renameFilter(name: String) = _state.update { it?.copy(filterName = name) }

    /**
     * Saves the rule, as a filter too when asked: into the block, or handed to
     * [onDone] as a result. [onDone] gets `null` for a block, which is written
     * here; a block that can't be written gets no filter either.
     */
    fun save(onDone: (RuleEditResult?) -> Unit) {
        val state = _state.value ?: return
        val target = target ?: return
        if (saving || !state.canSave) return
        saving = true
        viewModelScope.launch {
            // Lists deleted while this was open don't come back with it.
            val existing = runCatching { repository.taskLists().first().mapTo(HashSet()) { it.id } }.getOrNull().orEmpty()
            val rule = state.rules.rule.let { if (existing.isEmpty()) it else it.withoutListIds { id -> id !in existing } }
            val rules = RuleEditResult.Rules(rule)
            // A retry after a failed block write updates the filter made by the first try.
            suspend fun asFilter() = RuleEditResult.Filter(
                settingsPrefs.saveFilter(SavedFilter(savedFilterId ?: 0, state.filterName.trim(), rule)).also { savedFilterId = it },
            )
            when (target) {
                is Target.Result -> onDone(if (state.saveAsFilter) asFilter() else rules)
                is Target.Block -> {
                    var written = writeSource(target, rules.source)
                    if (written == WriteOutcome.WRITTEN && state.saveAsFilter) written = writeSource(target, asFilter().source)
                    when (written) {
                        WriteOutcome.WRITTEN -> onDone(null)
                        WriteOutcome.GONE -> {
                            saving = false
                            _blockGone.value = true
                        }
                        WriteOutcome.REFUSED -> {
                            saving = false
                            _saveFailed.value = true
                        }
                    }
                }
            }
        }
    }

    private var savedFilterId: Long? = null

    private enum class WriteOutcome { WRITTEN, GONE, REFUSED }

    /** Points the block at [source]: written, the block (or its view) is gone, or the views can't be written. */
    private suspend fun writeSource(target: Target.Block, source: BlockSource): WriteOutcome {
        var found = false
        val written = settingsPrefs.updateView(target.viewId) { view ->
            found = view.blocks.any { it.id == target.blockId }
            view.copy(blocks = view.blocks.map { if (it.id == target.blockId) it.copy(source = source) else it })
        }
        return when {
            written && found -> WriteOutcome.WRITTEN
            // updateView refuses a view it can't find as it does a store it can't write.
            !written && !settingsPrefs.writableViews() -> WriteOutcome.REFUSED
            else -> WriteOutcome.GONE
        }
    }
}
