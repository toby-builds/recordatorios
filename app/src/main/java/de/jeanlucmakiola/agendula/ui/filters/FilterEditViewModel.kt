package de.jeanlucmakiola.agendula.ui.filters

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.tagsInUse
import de.jeanlucmakiola.agendula.widget.TaskWidgetUpdater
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

/** Holds the filter being created or edited until it's saved. Call [bind] first. */
@HiltViewModel
class FilterEditViewModel @Inject constructor(
    private val settingsPrefs: SettingsPrefs,
    private val widgetUpdater: TaskWidgetUpdater,
    private val repository: TasksRepository,
) : ViewModel() {

    /**
     * The filter being edited, by name; its rule is [rules]' and goes into it on
     * save. A new filter starts [choosingTemplate].
     */
    data class Draft(val filter: SavedFilter, val rules: RuleDraft, val choosingTemplate: Boolean = false)

    private val _draft = MutableStateFlow<Draft?>(null)

    /** `null` until [bind] has loaded the filter. An id of 0 is a new one. */
    val draft: StateFlow<Draft?> = _draft.asStateFlow()

    val lists: StateFlow<List<TaskList>> = repository.taskLists()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Every tag on an open task. */
    val tags: StateFlow<List<String>> = repository.tasks(TaskFilter.Smart(SmartList.ALL))
        .map { tagsInUse(it) }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var bound = false
    private var saving = false

    fun bind(filterId: Long?) {
        if (bound) return
        bound = true
        if (filterId == null) {
            _draft.value = Draft(SavedFilter(id = 0, name = ""), RuleDraft.of(Rule.Everything), choosingTemplate = true)
            return
        }
        viewModelScope.launch {
            val saved = settingsPrefs.savedFilter(filterId).first()
            // Show it as it matches: lists deleted since drop out, as they do in the repository.
            val existing = runCatching { repository.taskLists().first().mapTo(HashSet()) { it.id } }.getOrNull()
            load(saved?.let { if (existing == null) it else it.withListsIn(existing) } ?: SavedFilter(id = 0, name = ""))
        }
    }

    fun rename(name: String) {
        _draft.update { it?.copy(filter = it.filter.copy(name = name)) }
    }

    /** Changes the rules being edited. */
    fun updateRules(transform: (RuleDraft) -> RuleDraft) {
        _draft.update { it?.copy(rules = transform(it.rules)) }
    }

    /**
     * Starts the new filter from [template]'s rules, or from none; *Next actions*
     * with [nextList]. An unnamed filter takes the template's [name].
     */
    fun startFrom(template: FilterTemplate?, nextList: Long? = null, name: String? = null) {
        // The first pick wins; the picker stays up, and the editor untouched, until its rules are read.
        if (_draft.value?.choosingTemplate != true || starting) return
        starting = true
        viewModelScope.launch {
            val form = template?.let { repository.templateForm(it, nextList) }
            _draft.update { draft ->
                draft?.copy(
                    filter = if (name != null && draft.filter.name.isBlank()) draft.filter.copy(name = name) else draft.filter,
                    rules = form?.let(RuleDraft::of) ?: draft.rules,
                    choosingTemplate = false,
                )
            }
        }
    }

    private var starting = false

    private fun load(filter: SavedFilter) {
        _draft.value = Draft(filter, RuleDraft.of(filter.rule))
    }

    fun save(onSaved: (Long) -> Unit) {
        val filter = _draft.value?.let { it.filter.copy(rule = it.rules.rule) } ?: return
        if (filter.name.isBlank() || saving) return
        saving = true
        viewModelScope.launch {
            // Lists deleted while this was open don't come back with it.
            val existing = runCatching { repository.taskLists().first().mapTo(HashSet()) { it.id } }.getOrNull()
            val current = if (existing == null) filter else filter.withListsIn(existing)
            val id = settingsPrefs.saveFilter(current.copy(name = filter.name.trim()))
            // A widget showing this filter doesn't watch the prefs.
            widgetUpdater.requestRefresh()
            onSaved(id)
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = _draft.value?.filter?.id?.takeIf { it > 0 } ?: return
        viewModelScope.launch {
            settingsPrefs.deleteFilter(id)
            widgetUpdater.requestRefresh()
            onDeleted()
        }
    }
}
