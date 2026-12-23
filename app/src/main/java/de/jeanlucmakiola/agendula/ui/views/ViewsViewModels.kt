package de.jeanlucmakiola.agendula.ui.views

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.data.tasks.recoveringFromProviderFailure
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.floret.quickadd.QuickAddParse
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.isGone
import de.jeanlucmakiola.agendula.domain.taskFilter
import de.jeanlucmakiola.agendula.ui.quickadd.newTaskOrigin
import de.jeanlucmakiola.agendula.domain.appliedScope
import de.jeanlucmakiola.agendula.domain.newView
import de.jeanlucmakiola.floret.time.DayWindow
import java.time.ZoneId
import kotlin.time.Clock
import de.jeanlucmakiola.agendula.ui.filters.admitsEverything
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The names of the lists by id, for scope summaries; empty while they can't be read. */
private fun TasksRepository.listNames() = taskLists()
    .map { lists -> lists.associate { it.id to it.name } }
    .catch { emit(emptyMap()) }

/** The views in order, to reorder them and open one. */
@HiltViewModel
class ManageViewsViewModel @Inject constructor(
    private val settingsPrefs: SettingsPrefs,
    repository: TasksRepository,
) : ViewModel() {

    val views: StateFlow<List<View>> = settingsPrefs.views
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val listNames: StateFlow<Map<Long, String>> = repository.listNames()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Puts the views in the order of [ids]; Home stays first. */
    fun reorder(ids: List<Long>) = viewModelScope.launch {
        if (!settingsPrefs.reorderViews(ids)) _reorderFailed.value = true
    }

    private val _reorderFailed = MutableStateFlow(false)

    /** Set once a reorder couldn't be stored: the views are another version's. */
    val reorderFailed: StateFlow<Boolean> = _reorderFailed.asStateFlow()
}

/**
 * One view's name, icon and quick-add switch until saved; [bind] with an id of 0
 * starts a new view. Its scope shows read-only here for now.
 */
@HiltViewModel
class EditViewViewModel @Inject constructor(
    private val settingsPrefs: SettingsPrefs,
    private val session: ViewSession,
    repository: TasksRepository,
) : ViewModel() {

    private val _draft = MutableStateFlow<View?>(null)

    /** `null` until [bind] has loaded the view. An id of 0 is a new one. */
    val draft: StateFlow<View?> = _draft.asStateFlow()

    val listNames: StateFlow<Map<Long, String>> = repository.listNames()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The name of the list the quick-add bar puts a task in, as the scope stands; `null` with no list to put it in. */
    val quickAddTarget: StateFlow<String?> = combine(
        _draft,
        repository.taskLists().recoveringFromProviderFailure { emptyList() },
        settingsPrefs.settings,
        settingsPrefs.firstDayOfWeek,
        settingsPrefs.savedFilters,
    ) { draft, lists, settings, weekStart, savedFilters ->
        if (draft == null) return@combine null
        val writable = lists.filter { it.acceptsWrites }
        val now = Clock.System.now()
        val zone = ZoneId.systemDefault()
        val (todayStart, todayEnd) = DayWindow.today(now, zone)
        val clock = RuleClock(todayStart, todayEnd, zone, weekStart)
        // Worked out as the bar does: the view's task list presets the task, and keeps to the scope unless it ignores it.
        val listIds = lists.mapTo(HashSet()) { it.id }
        val filterIds = savedFilters.mapTo(HashSet()) { it.id }
        val taskBlock = draft.blocks.lastOrNull { block ->
            block.type == BlockType.TASK_LIST && block.source?.isGone(listIds, filterIds) != true
        }
        val scope = draft.appliedScope(listIds).rule?.takeUnless { taskBlock?.ignoreScope == true }
        val origin = settingsPrefs.newTaskOrigin(taskBlock?.source?.taskFilter)
        val id = settings.quickAddTask(QuickAddParse("-"), scope, writable, clock, now, origin)?.listId
        writable.firstOrNull { it.id == id }?.name
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var bound = false
    private var saving = false
    private var homeLabel: String? = null

    private val _saveFailed = MutableStateFlow(false)

    /** Set when the views are stored in a form this version can't write; the screen says so. */
    val saveFailed: StateFlow<Boolean> = _saveFailed.asStateFlow()

    fun bind(viewId: Long) {
        if (bound) return
        bound = true
        if (viewId <= 0) {
            _draft.value = newView(0, "")
            return
        }
        viewModelScope.launch {
            _draft.value = settingsPrefs.views.first().firstOrNull { it.id == viewId } ?: newView(0, "")
        }
    }

    fun rename(name: String) = _draft.update { it?.copy(name = name) }

    /**
     * Shows Home's translated [label] as its name while it has none of its own;
     * saved unchanged, it stays unnamed so it keeps following the app's language.
     */
    fun fillHomeName(label: String) {
        if (homeLabel != null) return
        val draft = _draft.value ?: return
        if (draft.id != View.HOME_ID) return
        homeLabel = label
        if (draft.name.isBlank()) rename(label)
    }

    fun setIcon(icon: ViewIcon) = _draft.update { it?.copy(icon = icon) }

    fun setQuickAdd(on: Boolean) = _draft.update { it?.copy(quickAdd = on) }

    /** Sets the scope; one that admits every task, however it is written, is none. */
    fun setScope(scope: Rule?) = _draft.update { it?.copy(scope = scope?.takeUnless { s -> s.admitsEverything }) }

    /**
     * Stores the name, icon, scope and quick-add switch over the view as it is
     * stored now, so a block changed meanwhile stays changed. A new view is shown next.
     */
    fun save(onSaved: () -> Unit) {
        val draft = _draft.value ?: return
        if (saving || (draft.id != View.HOME_ID && draft.name.isBlank())) return
        saving = true
        viewModelScope.launch {
            val stored = settingsPrefs.views.first().firstOrNull { it.id == draft.id }
            // A view deleted while it was open stays deleted.
            if (stored == null && draft.id != 0L) {
                onSaved()
                return@launch
            }
            val name = draft.name.trim().takeUnless { draft.id == View.HOME_ID && it == homeLabel }.orEmpty()
            val view = stored?.copy(name = name, icon = draft.icon, scope = draft.scope, quickAdd = draft.quickAdd)
                ?: draft.copy(name = name)
            val id = settingsPrefs.saveView(view)
            if (id == null) {
                saving = false
                _saveFailed.value = true
                return@launch
            }
            // Stays saving: the screen is leaving, and a second tap mustn't add the view again.
            if (stored == null) session.switchTo(id)
            onSaved()
        }
    }

    /** Saves the view as [save] does, then shows it with its layout open for editing. */
    fun saveAndEditLayout(onDone: () -> Unit) {
        val id = _draft.value?.id?.takeIf { it > 0 } ?: return
        save {
            viewModelScope.launch {
                // A view deleted while this was open stays deleted; there is no layout to open.
                if (settingsPrefs.views.first().any { it.id == id }) session.editLayout(id)
                onDone()
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = _draft.value?.id?.takeIf { it > 0 && it != View.HOME_ID } ?: return
        viewModelScope.launch {
            if (settingsPrefs.deleteView(id)) onDeleted() else _saveFailed.value = true
        }
    }
}
