package de.jeanlucmakiola.agendula.ui.tasklist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.DEFAULT_COLLAPSED_GROUPS
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.sync.RemoteLists
import de.jeanlucmakiola.agendula.data.tasks.FilteredTasks
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.data.tasks.recoveringFromProviderFailure
import de.jeanlucmakiola.agendula.domain.AppliedScope
import de.jeanlucmakiola.agendula.domain.ListSearchResult
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.appliedScope
import de.jeanlucmakiola.agendula.ui.views.ViewSession
import de.jeanlucmakiola.agendula.domain.pinnedViewOf
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.tagsInUse
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskSearch
import de.jeanlucmakiola.agendula.domain.TaskSection
import de.jeanlucmakiola.agendula.domain.TaskGrouping
import de.jeanlucmakiola.agendula.domain.TaskGroups
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.UpcomingRange
import de.jeanlucmakiola.agendula.widget.TaskWidgetUpdater
import de.jeanlucmakiola.agendula.domain.comparator
import de.jeanlucmakiola.agendula.ui.lists.ListWriteFailure
import de.jeanlucmakiola.agendula.ui.lists.asFailure
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.sync.ManualSync
import de.jeanlucmakiola.agendula.domain.recurrence.RecurringScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import de.jeanlucmakiola.floret.time.DayWindow
import java.time.ZoneId
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.Instant

sealed interface TaskListUiState {
    data object Loading : TaskListUiState
    data object Failure : TaskListUiState

    /**
     * [list] is the real list when the filter is a [TaskFilter.OfList] — it
     * titles the bar and backs the edit action — and `null` for smart lists,
     * where the screen falls back to the smart label.
     */
    data class Content(
        val tasks: List<Task>,
        val list: TaskList? = null,
        /** Whether the inline "add a subtask" row shows on expanded groups (M5 setting). */
        val showAddSubtaskRow: Boolean = true,
        /** Whether a real list uses the bottom quick-add bar instead of the FAB. */
        val bottomAddBar: Boolean = false,
        /** This view's own sort; `null` when it follows [defaultSort]. */
        val ownSort: TaskSort? = null,
        val defaultSort: TaskSort = TaskSort(),
        /** A block fixes the sort, so the view options leave it alone. */
        val sortFixed: Boolean = false,
        val upcomingRange: UpcomingRange = UpcomingRange.ALL,
        /** Upcoming's time frame is hiding tasks due further ahead. */
        val hiddenByRange: Boolean = false,
        /** How this view groups its rows. */
        val grouping: TaskGrouping = TaskGrouping.DUE,
        /** The groupings the view options offer here. */
        val groupings: List<TaskGrouping> = emptyList(),
        /** List ids in the Lists screen's order, which list groups follow. */
        val listOrder: List<Long> = emptyList(),
        /** Today's bounds the rows are grouped against. */
        val todayStart: Instant = Instant.DISTANT_PAST,
        val todayEnd: Instant = Instant.DISTANT_PAST,
        /** Ids of the groups whose rows are folded under their header. */
        val collapsedGroups: Set<String> = DEFAULT_COLLAPSED_GROUPS,
        /** This real list is kept out of the smart lists. */
        val hiddenFromSmartLists: Boolean = false,
        /** Tags the unnarrowed view carries, offered as filter chips. */
        val availableTags: List<String> = emptyList(),
        /** The tags [tasks] is narrowed to; a task must carry all of them. */
        val selectedTags: Set<String> = emptySet(),
        /** The definition behind a [TaskFilter.Saved]; `null` once it's deleted. */
        val savedFilter: SavedFilter? = null,
        /** The filter this content was built for; a reused screen briefly holds the previous one's. */
        val filter: TaskFilter? = null,
        /** A real list's tasks before the tag filter narrows them, which its search looks through; empty elsewhere. */
        val searchable: List<Task> = emptyList(),
        /** The view whose scope narrows these tasks, shown as a chip that drops it; `null` when none does. */
        val scope: ScopeChip? = null,
        /** The lists a task in [scope] can be in; `null` when any. */
        val scopeLists: Set<Long>? = null,
        /** [scope]'s rule as it applies, which the rows are read through. */
        val appliedScope: AppliedScope? = null,
        /** The day [appliedScope] is read against. */
        val ruleClock: RuleClock? = null,
    ) : TaskListUiState {
        /** Upcoming, narrowed to a time frame the user picked. */
        val upcomingLimited: Boolean
            get() = filter == TaskFilter.Smart(SmartList.UPCOMING) && upcomingRange != UpcomingRange.ALL
    }
}

/**
 * The tasks for one [TaskFilter]. Call [bind] with the filter the screen shows;
 * the list re-emits live as the provider changes. Actions are fire-and-forget —
 * the resulting provider change flows back through the list automatically.
 */
/** What the undo chip can take back. */
sealed interface UndoReceipt {
    val task: Task
    data class Deleted(override val task: Task) : UndoReceipt
    data class Completed(override val task: Task, val subtasks: List<Task> = emptyList()) : UndoReceipt
}

/** How an action from the list search went. Not data classes: a repeat must still re-emit. */
sealed interface SearchReceipt {
    class Added(val title: String) : SearchReceipt
    class Reopened(val title: String) : SearchReceipt
    class AlreadyOpen(val title: String) : SearchReceipt
    class Failed : SearchReceipt
}

/** The view a task screen is narrowed to, by its scope. [listsGone]: the scope names a list since deleted. */
data class ScopeChip(val viewId: Long, val name: String, val icon: ViewIcon, val listsGone: Boolean)

/**
 * What a task screen shows: [filter]'s tasks, within the scope of view
 * [scopeViewId] when set. [withCompleted] false leaves the completed tasks out;
 * otherwise they close the list in their own section, All's included (#140).
 * [sort] replaces the view's sort when set.
 */
data class TaskListBinding(
    val filter: TaskFilter,
    val scopeViewId: Long? = null,
    val withCompleted: Boolean? = null,
    val sort: TaskSort? = null,
)

private const val PENDING_ADD_TIMEOUT_MS = 30_000L
private const val KEY_SEARCH_ACTIVE = "task_search_active"
private const val KEY_SEARCH_QUERY = "task_search_query"

private const val UNDO_WINDOW_MS = 4_000L

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class TaskListViewModel @Inject constructor(
    private val repository: TasksRepository,
    private val settingsPrefs: SettingsPrefs,
    private val remoteLists: RemoteLists,
    private val manualSync: ManualSync,
    private val widgetUpdater: TaskWidgetUpdater,
    @ApplicationScope private val appScope: CoroutineScope,
    private val savedState: SavedStateHandle,
    private val viewSession: ViewSession,
) : ViewModel() {

    /** Pull to sync (#73); off without an account. */
    val syncAvailable: StateFlow<Boolean> =
        manualSync.available.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val syncing: StateFlow<Boolean> = manualSync.syncing

    fun syncAll() = manualSync.syncAll()

    private val binding = MutableStateFlow<TaskListBinding?>(null)

    /** The binding last asked for; a repeat of it keeps a scope the user dropped dropped. */
    private var requested: TaskListBinding? = null

    private val filter: TaskFilter? get() = binding.value?.filter

    /**
     * The view whose scope narrows the rows, apart from [binding]: dropping or
     * switching it reads the rows already loaded through another scope, rather
     * than querying the tasks again.
     */
    private val scopeViewId = MutableStateFlow<Long?>(null)

    /** That view; a view since deleted, or left without a scope, narrows nothing. */
    private val scopeView: Flow<View?> = scopeViewId.flatMapLatest { id ->
        if (id == null) flowOf(null) else settingsPrefs.views.map { views -> views.firstOrNull { it.id == id && it.scope != null } }
    }

    private val tagFilter = MutableStateFlow<Set<String>>(emptySet())

    /** Occurrences swiped to delete but not yet committed — hidden until the undo lapses. */
    private val pendingDeletes = MutableStateFlow<Map<String, Task>>(emptyMap())

    private val _undo = MutableStateFlow<UndoReceipt?>(null)

    /** The action the floating undo chip is offering to take back, if any. */
    val undo: StateFlow<UndoReceipt?> = _undo.asStateFlow()
    private var undoTimer: Job? = null

    /**
     * Today's bounds. Checked every minute rather than slept on until midnight, so a
     * time-zone or clock change moves them too; the rows re-read whenever they move.
     */
    private val dayWindow: Flow<Pair<Instant, Instant>> =
        flow {
            while (true) {
                val window = DayWindow.today(Clock.System.now(), ZoneId.systemDefault())
                emit(window)
                delay((window.second - Clock.System.now()).inWholeMilliseconds.coerceIn(0, 60_000) + 1)
            }
        }.distinctUntilChanged()

    val state: StateFlow<TaskListUiState> =
        binding.filterNotNull()
            .map { it.copy(scopeViewId = null) }
            .distinctUntilChanged()
            .flatMapLatest { b ->
                val f = b.filter
                val source: Flow<FilteredTasks> = when (f) {
                    is TaskFilter.Saved, is TaskFilter.Matching -> repository.filteredTasks(f)
                    is TaskFilter.Smart -> if (b.withCompleted != false && f.list == SmartList.ALL) {
                        combine(repository.tasks(f), repository.tasks(TaskFilter.Smart(SmartList.COMPLETED))) { open, done ->
                            FilteredTasks(open + done)
                        }
                    } else {
                        repository.tasks(f).map { FilteredTasks(it) }
                    }
                    is TaskFilter.OfList, is TaskFilter.Tagged, is TaskFilter.DueOn -> repository.tasks(f).map { FilteredTasks(it) }
                    // Several lists at once only exists for the widget, which never routes here.
                    is TaskFilter.OfLists -> error("OfLists has no task-list screen")
                }
                // Each read carries the day it was made for, so rows and groups always agree.
                val rows = dayWindow.flatMapLatest { window -> source.map { window to it } }
                val content: Flow<TaskListUiState> = combine(rows, repository.taskLists(), scopeView) { (window, found), lists, view ->
                    val applied = view?.appliedScope(lists.mapTo(HashSet()) { it.id })
                    TaskListUiState.Content(
                        tasks = found.tasks,
                        list = (f as? TaskFilter.OfList)?.let { of -> lists.firstOrNull { it.id == of.listId } },
                        savedFilter = found.savedFilter,
                        listOrder = lists.map { it.id },
                        todayStart = window.first,
                        todayEnd = window.second,
                        scope = view?.let { ScopeChip(it.id, it.name, it.icon, applied?.narrowedByGone == true) },
                        scopeLists = applied?.lists,
                        appliedScope = applied,
                    )
                }
                // Drop rows pending an undoable delete so the row vanishes on swipe
                // while the actual provider delete waits for the snackbar to commit,
                // and fold in the live UI settings (add-subtask row, bottom add bar).
                combine(content, pendingDeletes, settingsPrefs.settings, tagFilter) { st, pending, settings, tags ->
                    if (st is TaskListUiState.Content) {
                        val now = Clock.System.now()
                        val scope = st.appliedScope
                        // A scope that names a list shows it even where the smart lists leave it out.
                        val shownBy = scope?.let { settings.copy(hiddenFromSmartLists = it.hiddenFromSmart(settings.hiddenFromSmartLists)) }
                            ?: settings
                        val (inView, hiddenByRange) = shownBy.viewOf(f, st.tasks, now)
                        val clock = RuleClock(st.todayStart, st.todayEnd, ZoneId.systemDefault(), settings.effectiveWeekStart)
                        val present = inView.filter { it.occurrenceKey !in pending }
                        val visible = present.filter {
                            (scope == null || scope.admits(it, clock)) && (b.withCompleted != false || !it.isCompleted)
                        }
                        val available = tagsInUse(visible) - setOfNotNull((f as? TaskFilter.Tagged)?.tag)
                        // A tag that vanished can no longer be unticked, so it is dropped
                        // for good rather than narrowing again when it comes back.
                        val selected = tags.filterTo(LinkedHashSet()) { it in available }
                        if (selected.size != tags.size) tagFilter.value = selected
                        val groupings = TaskGroups.offeredFor(f, st.savedFilter)
                        st.copy(
                            filter = f,
                            tasks = visible
                                .filter { TaskFiltering.hasAllTags(it, selected) }
                                .sortedWith((b.sort ?: settings.sortFor(f)).comparator()),
                            availableTags = available,
                            selectedTags = selected,
                            // The whole list, not just its scoped rows: search mustn't offer to add a task it already has.
                            searchable = if (f is TaskFilter.OfList) present else emptyList(),
                            showAddSubtaskRow = settings.showAddSubtaskRow,
                            bottomAddBar = settings.bottomAddBar,
                            ownSort = settings.ownSortFor(f),
                            defaultSort = settings.defaultSort,
                            sortFixed = b.sort != null,
                            ruleClock = clock,
                            upcomingRange = settings.upcomingRange,
                            hiddenByRange = hiddenByRange,
                            grouping = settings.groupingFor(f).takeIf { it in groupings } ?: TaskGrouping.DUE,
                            groupings = groupings,
                            collapsedGroups = settings.collapsedGroups,
                            hiddenFromSmartLists = st.list?.id?.let { it in settings.hiddenFromSmartLists } ?: false,
                        )
                    } else {
                        st
                    }
                }
                    .onStart { emit(TaskListUiState.Loading) }
                    // Recover rather than terminate: a provider hiccup (mid-update,
                    // permission not yet granted) shows Failure but keeps retrying,
                    // so the screen heals itself instead of staying stuck.
                    .recoveringFromProviderFailure { TaskListUiState.Failure }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TaskListUiState.Loading)

    /**
     * Parents the screen has expanded whose children it can't pull from the list
     * itself — i.e. smart lists, where the date filter drops a parent's subtasks.
     * For each we observe the full child set live (below), so the group can expand.
     */
    private val lazyChildParents = MutableStateFlow<Set<Long>>(emptySet())

    /**
     * The on-demand child sets, keyed by parent id, kept live. Empty for real
     * lists (the screen reports no parents there, since it already holds every
     * child) so no redundant queries run.
     */
    val lazyChildren: StateFlow<Map<Long, List<Task>>> =
        lazyChildParents
            .flatMapLatest { ids ->
                if (ids.isEmpty()) {
                    flowOf(emptyMap())
                } else {
                    combine(ids.map { id -> repository.subtasks(id).map { id to it } }) { it.toMap() }
                }
            }
            // Subtasks outside the view's scope stay out, as they do from the rows.
            .combine(state) { children, st ->
                val content = st as? TaskListUiState.Content
                val scope = content?.appliedScope
                val clock = content?.ruleClock
                if (scope == null || clock == null) children else children.mapValues { (_, tasks) -> tasks.filter { scope.admits(it, clock) } }
            }
            // Without this an exception here escapes stateIn's coroutine, past
            // viewModelScope's SupervisorJob, and crashes the process.
            .recoveringFromProviderFailure { emptyMap() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The screen reports which expanded parents need their children fetched. */
    fun setLazyChildParents(ids: Set<Long>) { lazyChildParents.value = ids }

    /**
     * Shows [taskFilter]'s tasks, within the scope of view [scopeViewId] when set
     * (see [TaskListBinding]). Binding again what is already bound changes
     * nothing, so a scope dropped with [dropScope] stays dropped.
     */
    fun bind(
        taskFilter: TaskFilter,
        scopeViewId: Long? = null,
        withCompleted: Boolean? = null,
        sort: TaskSort? = null,
    ) {
        val next = TaskListBinding(taskFilter, scopeViewId, withCompleted, sort)
        if (next == requested) return
        if (filter != null && filter != taskFilter) {
            closeSearch()
            pendingAdds.clear()
        }
        requested = next
        this.scopeViewId.value = scopeViewId
        binding.value = next
    }

    /**
     * Makes this list or saved filter a view of its own (#59) and switches to it,
     * then calls [onPinned]. Nothing happens on a screen that is neither.
     */
    fun pinAsView(onPinned: () -> Unit) {
        val content = state.value as? TaskListUiState.Content ?: return
        val view = pinnedViewOf(content.list, content.savedFilter) ?: return
        viewModelScope.launch {
            val id = settingsPrefs.saveView(view)
            if (id == null) {
                _pinFailed.value = true
                delay(UNDO_WINDOW_MS)
                _pinFailed.value = false
                return@launch
            }
            viewSession.switchTo(id)
            onPinned()
        }
    }

    private val _pinFailed = MutableStateFlow(false)

    /** Set for a moment when a pin couldn't be stored: the views are another version's. */
    val pinFailed: StateFlow<Boolean> = _pinFailed.asStateFlow()

    /** Drops the view's scope, the chip's ✕: the screen shows all of its tasks. */
    fun dropScope() {
        scopeViewId.value = null
    }

    fun toggleTagFilter(tag: String) {
        tagFilter.value = if (tag in tagFilter.value) tagFilter.value - tag else tagFilter.value + tag
    }

    fun clearTagFilter() { tagFilter.value = emptySet() }

    fun toggleComplete(task: Task) {
        if (task.isCompleted) {
            viewModelScope.launch { reopenNow(task) }
            return
        }
        viewModelScope.launch {
            // Completing a parent completes its open subtasks; undo has to know which.
            val openSubtasks = if (task.occurrenceStart == null) {
                runCatching { repository.subtasks(task.taskId).first() }.getOrDefault(emptyList()).filter { !it.isClosed }
            } else {
                emptyList()
            }
            runCatching { repository.setCompleted(task.taskId, task.occurrenceStart, true) }
            offerUndo(UndoReceipt.Completed(task, openSubtasks))
        }
    }

    /**
     * Swipe-delete: the row hides at once and the delete commits once the undo
     * window lapses — or when this screen goes away, whichever comes first. A
     * swiped occurrence of a series takes only that occurrence with it.
     */
    fun requestDelete(task: Task) {
        commitDeletes()
        pendingDeletes.value = pendingDeletes.value + (task.occurrenceKey to task)
        offerUndo(UndoReceipt.Deleted(task))
    }

    fun undo() {
        when (val receipt = _undo.value) {
            is UndoReceipt.Deleted -> pendingDeletes.value = pendingDeletes.value - receipt.task.occurrenceKey
            is UndoReceipt.Completed -> viewModelScope.launch {
                runCatching {
                    repository.setCompleted(receipt.task.taskId, receipt.task.occurrenceStart, false)
                    receipt.subtasks.forEach { repository.setCompleted(it.taskId, it.occurrenceStart, false) }
                }
            }
            null -> Unit
        }
        undoTimer?.cancel()
        _undo.value = null
    }

    /** Shows [receipt]; a delete already waiting is committed once its chip is replaced. */
    private fun offerUndo(receipt: UndoReceipt) {
        if (receipt !is UndoReceipt.Deleted) commitDeletes()
        undoTimer?.cancel()
        _undo.value = receipt
        undoTimer = viewModelScope.launch {
            delay(UNDO_WINDOW_MS)
            commitDeletes()
            _undo.value = null
        }
    }

    /**
     * Commits every pending delete. The rows stay hidden: they are gone from the
     * store, and un-hiding them could flash them back before the change lands.
     * Runs in the application scope so leaving the screen cannot cancel it.
     */
    private fun commitDeletes() {
        val due = pendingDeletes.value.values.filter { it.occurrenceKey !in committed }
        if (due.isEmpty()) return
        committed += due.map { it.occurrenceKey }
        appScope.launch {
            due.forEach { task ->
                runCatching { repository.deleteTask(task.taskId, task.occurrenceStart, RecurringScope.ThisOccurrence) }
            }
        }
    }

    private val committed = mutableSetOf<String>()

    override fun onCleared() {
        commitDeletes()
    }

    fun setHiddenFromSmartLists(listId: Long, hidden: Boolean) =
        viewModelScope.launch { settingsPrefs.setHiddenFromSmartLists(listId, hidden) }

    fun setGroupCollapsed(id: String, collapsed: Boolean) =
        viewModelScope.launch { settingsPrefs.setGroupCollapsed(id, collapsed) }

    fun setGrouping(grouping: TaskGrouping) {
        val f = filter ?: return
        viewModelScope.launch { settingsPrefs.setGrouping(f, grouping) }
    }

    /** Remembers [sort] for this view; `null` follows the default sort again. */
    fun setSort(sort: TaskSort?) {
        val f = filter ?: return
        viewModelScope.launch {
            settingsPrefs.setSort(f, sort)
            widgetUpdater.requestRefresh()
        }
    }

    fun setUpcomingRange(range: UpcomingRange) = viewModelScope.launch {
        settingsPrefs.setUpcomingRange(range)
        widgetUpdater.requestRefresh()
    }

    /**
     * Deletes the completed tasks this screen shows that [clearableCompleted] lets
     * go. A completed occurrence goes on its own, a series that is closed as a
     * whole goes whole, and a parent that still has open subtasks stays.
     */
    fun clearCompleted() {
        val done = (state.value as? TaskListUiState.Content)?.clearableCompleted().orEmpty()
        appScope.launch {
            done.forEach { task ->
                val wholeSeries = task.isOccurrence && task.taskId == task.seriesId
                val scope = if (wholeSeries) RecurringScope.AllOccurrences else RecurringScope.ThisOccurrence
                runCatching { repository.deleteTask(task.taskId, task.occurrenceStart, scope) }
            }
        }
    }

    private suspend fun reopenNow(task: Task): Boolean =
        runCatching { repository.setCompleted(task.taskId, task.occurrenceStart, false) }.isSuccess

    /** Whether the list search is open; kept here so it outlives the screen's own composition. */
    val searchActive: StateFlow<Boolean> = savedState.getStateFlow(KEY_SEARCH_ACTIVE, false)

    /** The last query the screen set, to seed its field when it is composed afresh. */
    val searchQuery: String get() = savedState[KEY_SEARCH_QUERY] ?: ""

    private val query = savedState.getStateFlow(KEY_SEARCH_QUERY, "")

    /** Titles added from search whose task has not reached [state] yet. */
    private val pendingAdds = PendingAdds()

    private val _searchReceipt = MutableStateFlow<SearchReceipt?>(null)

    /** The outcome of the last action from search, shown for a few seconds. */
    val searchReceipt: StateFlow<SearchReceipt?> = _searchReceipt.asStateFlow()
    private var searchReceiptTimer: Job? = null

    /** The searchable tasks, but only once [state] is for the filter now bound. */
    private fun searchable(): List<Task> = searchableIn(state.value)

    private fun searchableIn(state: TaskListUiState): List<Task> =
        (state as? TaskListUiState.Content)?.takeIf { it.filter == filter }?.searchable.orEmpty()

    /** The list search for the current query (#95); idle while the query is blank. */
    val search: StateFlow<ListSearchResult> =
        query
            .map { it.trim() }
            .distinctUntilChanged()
            .flatMapLatest { q ->
                if (q.isEmpty()) {
                    flowOf(ListSearchResult.Empty)
                } else {
                    val tasks = state
                        .map(::searchableIn)
                        .distinctUntilChanged { a, b -> a === b }
                    combine(tasks, pendingAdds.titlesFlow) { list, pending -> TaskSearch.inList(list, q, pending) }
                }
            }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListSearchResult.Empty)

    fun openSearch() { savedState[KEY_SEARCH_ACTIVE] = true }

    fun closeSearch() {
        savedState[KEY_SEARCH_ACTIVE] = false
        savedState[KEY_SEARCH_QUERY] = ""
        showSearchReceipt(null)
    }

    fun setSearchQuery(query: String) { savedState[KEY_SEARCH_QUERY] = query }

    private fun showSearchReceipt(receipt: SearchReceipt?) {
        searchReceiptTimer?.cancel()
        _searchReceipt.value = receipt
        if (receipt != null) {
            searchReceiptTimer = viewModelScope.launch {
                delay(UNDO_WINDOW_MS)
                _searchReceipt.value = null
            }
        }
    }

    /**
     * Enter in the search field: reopens the completed task titled [query], or
     * adds it to [listId] when nothing carries that title. Searches afresh, so a
     * result the screen has not caught up with yet cannot pick the wrong action.
     * Returns false when there was nothing to do.
     */
    fun submitSearch(query: String, listId: Long, canCreate: Boolean): Boolean {
        val result = TaskSearch.inList(searchable(), query, pendingAdds.titles)
        when (val action = result.submitAction(canCreate)) {
            is SearchSubmit.Reopen -> reopenFromSearch(action.task)
            is SearchSubmit.Create -> add(action.title, listId)
            null -> {
                val open = result.exactMatch?.takeIf { !it.isClosed } ?: return false
                showSearchReceipt(SearchReceipt.AlreadyOpen(open.title.trim()))
            }
        }
        return true
    }

    /** The "Add …" row: adds [title] to [listId] unless a task with that title turned up meanwhile. */
    fun addFromSearch(title: String, listId: Long) {
        val result = TaskSearch.inList(searchable(), title, pendingAdds.titles)
        if (result.offerCreate) add(result.query, listId)
    }

    /**
     * The write runs in the application scope so leaving the screen right after
     * cannot cancel it; the wait for the new task to show, which keeps the title
     * pending, in this ViewModel's, so it ends with the screen.
     */
    private fun add(title: String, listId: Long) {
        if (listId <= 0L) return
        val pending = pendingAdds.start(title)
        val write = appScope.async {
            runCatching { repository.createTask(settingsPrefs.settings.first().quickTask(title, listId)) }.getOrNull()
        }
        viewModelScope.launch {
            try {
                val id = write.await()
                showSearchReceipt(if (id != null) SearchReceipt.Added(title) else SearchReceipt.Failed())
                if (id != null) {
                    withTimeoutOrNull(PENDING_ADD_TIMEOUT_MS) {
                        state.first { st -> (st as? TaskListUiState.Content)?.searchable.orEmpty().any { it.taskId == id } }
                    }
                }
            } finally {
                pendingAdds.finish(pending)
            }
        }
    }

    private fun reopenFromSearch(task: Task) = appScope.launch {
        val receipt = if (reopenNow(task)) SearchReceipt.Reopened(task.title.trim()) else SearchReceipt.Failed()
        withContext(Dispatchers.Main) { showSearchReceipt(receipt) }
    }

    private val _listWriteFailure = MutableStateFlow<ListWriteFailure?>(null)

    /** Set when a list write is refused; the screen shows it and clears it. */
    val listWriteFailure: StateFlow<ListWriteFailure?> = _listWriteFailure.asStateFlow()

    private val _listDeleted = MutableStateFlow(false)

    /** Flips once the list this screen shows is really gone, so it can leave. */
    val listDeleted: StateFlow<Boolean> = _listDeleted.asStateFlow()

    fun clearListWriteFailure() { _listWriteFailure.value = null }

    /**
     * Rename / recolour the list this screen is showing.
     *
     * ⚠️ A synced list goes to the server **first**. Writing the row and setting
     * `is_dirty` is what used to happen, and nothing ever read that flag — so a
     * rename looked like it worked, never left the phone, and was silently
     * reverted by whichever sync next re-read the collection's display name.
     */
    fun updateList(listId: Long, name: String, color: Int, accountId: Long?) =
        viewModelScope.launch {
            if (name.isBlank()) return@launch
            if (accountId == null) {
                runCatching { repository.updateList(listId, name.trim(), color) }
                    .onFailure { _listWriteFailure.value = ListWriteFailure.SAVE }
                return@launch
            }
            val outcome = runCatching { remoteLists.rename(listId, name.trim(), color) }
                .getOrElse { RemoteLists.Outcome.Unreachable }
            _listWriteFailure.value = outcome.asFailure(ListWriteFailure.SAVE)
        }

    /**
     * Delete the list **and its tasks**. The screen navigates away on
     * [listDeleted], not on the call — leaving first would strand a refusal on a
     * screen that no longer exists.
     */
    fun deleteList(listId: Long, accountId: Long?) = viewModelScope.launch {
        if (accountId == null) {
            runCatching { repository.deleteList(listId) }
                .onSuccess { _listDeleted.value = true }
                .onFailure { _listWriteFailure.value = ListWriteFailure.DELETE }
            return@launch
        }
        // ⚠️ The server first here too, and this one is destructive on both
        // sides. Deleting only the row left the collection on the server with
        // nothing pointing at it — the list vanished from the phone, kept
        // existing for every other client, and could only be got back by
        // re-adding the whole account.
        val outcome = runCatching { remoteLists.delete(listId) }
            .getOrElse { RemoteLists.Outcome.Unreachable }
        val failure = outcome.asFailure(ListWriteFailure.DELETE)
        if (failure == null) {
            _listDeleted.value = true
            forgetAccountList(listId)
        } else {
            _listWriteFailure.value = failure
        }
    }

    /** In the app scope: the screen leaves as soon as the list is gone. An account's lists are our own store's. */
    private fun forgetAccountList(listId: Long) {
        appScope.launch { runCatching { settingsPrefs.forgetDeletedLists(listOf(listId), StorageMode.OWN) } }
    }

    /** Inline "add subtask" from an expanded list group — files it under [parent]. */
    fun quickAddSubtask(parent: Task, title: String) = viewModelScope.launch {
        if (title.isBlank() || parent.listId <= 0L) return@launch
        runCatching {
            repository.createTask(settingsPrefs.settings.first().quickTask(title.trim(), parent.listId, parent.taskId))
        }
    }
}

/**
 * The completed tasks a Clear in the Completed section deletes: those shown that
 * can be written and have no open subtask left.
 */
fun TaskListUiState.Content.clearableCompleted(): List<Task> =
    tasks.filter { it.isCompleted && !it.isReadOnly && it.subtaskDone == it.subtaskTotal }
