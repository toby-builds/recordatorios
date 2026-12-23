package de.jeanlucmakiola.agendula.ui.views

import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.StartDestination
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.plan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which view home shows. A switch shows at once and is stored as the last used
 * view behind it; [start] picks the view a fresh launch opens on (#141).
 */
@Singleton
class ViewSession @Inject constructor(
    private val prefs: SettingsPrefs,
    private val repository: TasksRepository,
    @ApplicationScope private val appScope: CoroutineScope,
) {
    private val chosen = MutableStateFlow<Long?>(null)
    private val _starting = MutableStateFlow(false)

    /** Set while a launch works out its start destination; home waits rather than flash the last view. */
    val starting: StateFlow<Boolean> = _starting.asStateFlow()

    /** The view shown: the one just picked, else the last used one stored. It may since have been deleted. */
    val activeViewId: Flow<Long> =
        combine(prefs.activeViewId, chosen) { stored, picked -> picked ?: stored }.distinctUntilChanged()

    fun switchTo(viewId: Long) {
        chosen.value = viewId
        appScope.launch { prefs.setActiveView(viewId) }
    }

    private val _editingLayout = MutableStateFlow(false)

    /** Home shows its blocks to rearrange, until [stopEditingLayout]. Held here so a rotation keeps it. */
    val editingLayout: StateFlow<Boolean> = _editingLayout.asStateFlow()

    /** Shows view [viewId] with its layout open for editing. */
    fun editLayout(viewId: Long) {
        switchTo(viewId)
        _editingLayout.value = true
    }

    fun stopEditingLayout() {
        _editingLayout.value = false
    }

    private val _startPush = MutableStateFlow<TaskFilter?>(null)

    /**
     * The list or filter the start destination opens over home, until [takeStartPush].
     * Held here so an activity recreated meanwhile still opens it.
     */
    val startPush: StateFlow<TaskFilter?> = _startPush.asStateFlow()

    fun takeStartPush() {
        _startPush.value = null
    }

    /**
     * Opens the start destination on a fresh launch, before its first frame:
     * switches to its view, then sets [startPush] when it is a list or filter
     * that still exists. Runs in the app scope, so a rotation doesn't cut it short.
     */
    fun beginStart() {
        _starting.value = true
        appScope.launch { _startPush.value = start() }
    }

    private suspend fun start(): TaskFilter? {
        val picked = chosen.value
        try {
            val destination = prefs.startDestination.first()
            val views = prefs.views.first().mapTo(HashSet()) { it.id }
            val filters = prefs.savedFilters.first().mapTo(HashSet()) { it.id }
            val lastUsed = prefs.activeViewId.first()
            // Only a list needs the lists read; home waits for it, so the list can't land over a screen opened meanwhile.
            val lists = if (destination is StartDestination.List) {
                withTimeoutOrNull(LISTS_TIMEOUT_MS) {
                    runCatching { repository.taskLists().first().mapTo(HashSet()) { it.id } }.getOrNull()
                }
            } else {
                null
            }
            val plan = destination.plan(views, lastUsed, lists, filters)
            // A view picked while this ran, by a shortcut, wins.
            if (picked != chosen.value) return null
            if (plan.viewId != lastUsed || picked != null) switchTo(plan.viewId)
            return plan.push
        } finally {
            _starting.value = false
        }
    }

    private companion object {
        const val LISTS_TIMEOUT_MS = 2_000L
    }
}
