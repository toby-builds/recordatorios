package de.jeanlucmakiola.agendula.ui.lists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.sync.ManualSync
import de.jeanlucmakiola.agendula.data.sync.RemoteLists
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.data.tasks.recoveringFromProviderFailure
import de.jeanlucmakiola.floret.time.DayWindow
import de.jeanlucmakiola.agendula.domain.AppliedScope
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.dueCounts
import de.jeanlucmakiola.agendula.domain.progress
import de.jeanlucmakiola.agendula.domain.recentlyCompleted
import de.jeanlucmakiola.agendula.domain.reordered
import de.jeanlucmakiola.agendula.domain.replaced
import de.jeanlucmakiola.agendula.domain.resized
import de.jeanlucmakiola.agendula.domain.restored
import de.jeanlucmakiola.agendula.domain.weekDays
import de.jeanlucmakiola.agendula.domain.withBlock
import de.jeanlucmakiola.agendula.domain.without
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.SourceContext
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.appliedScope
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSorting
import de.jeanlucmakiola.agendula.domain.UpcomingRange
import de.jeanlucmakiola.agendula.domain.comparator
import de.jeanlucmakiola.agendula.domain.taskFilter
import de.jeanlucmakiola.agendula.domain.contains
import de.jeanlucmakiola.agendula.domain.counts
import de.jeanlucmakiola.agendula.domain.forBlock
import de.jeanlucmakiola.agendula.domain.isGone
import de.jeanlucmakiola.agendula.domain.tagsInUse
import de.jeanlucmakiola.agendula.ui.views.ViewSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * What a list write failed at. The screens turn this into wording; the view
 * models stay free of resources.
 *
 * ⚠️ The four server-side entries are not decoration. A list that lives on a
 * server can fail in ways a device-only one cannot — the server refuses, the
 * network is gone, the share is read-only, the account has no MKCALENDAR — and
 * every one of them has a different thing for the user to do next. Collapsing
 * them into SAVE tells someone on a train that their server said no.
 */
enum class ListWriteFailure {
    SAVE,
    DELETE,

    /** The server understood and refused. Retrying changes nothing. */
    SERVER_REFUSED,

    /** The server could not be reached. Worth trying again later. */
    OFFLINE,

    /** A read-only share: the write belongs to whoever owns it. */
    READ_ONLY,

    /** This account cannot make collections at all — iCloud, Posteo, Google. */
    UNSUPPORTED,

    /** The list is the account's calendar home itself (#180). */
    ACCOUNT_HOME,
}

/** Maps a remote outcome onto the wording the screens already know how to show. */
internal fun RemoteLists.Outcome.asFailure(local: ListWriteFailure): ListWriteFailure? =
    when (this) {
        RemoteLists.Outcome.Done -> null
        is RemoteLists.Outcome.Refused -> ListWriteFailure.SERVER_REFUSED
        RemoteLists.Outcome.Unreachable -> ListWriteFailure.OFFLINE
        RemoteLists.Outcome.Unsupported -> ListWriteFailure.UNSUPPORTED
        RemoteLists.Outcome.ReadOnly -> ListWriteFailure.READ_ONLY
        RemoteLists.Outcome.AccountHome -> ListWriteFailure.ACCOUNT_HOME
        // The account is gone, stopped or undecryptable, or the server said
        // something this call cannot place. Nothing specific to say beyond
        // "that did not save", which is what [local] is — and specifically not
        // "you are offline", which neither of them is a claim about.
        RemoteLists.Outcome.NoAccount,
        RemoteLists.Outcome.Unexpected,
        -> local
    }

data class ListOverview(val list: TaskList, val openCount: Int)
data class AccountGroup(val accountName: String, val lists: List<ListOverview>)
data class TagOverview(val tag: String, val openCount: Int)
data class FilterOverview(val filter: SavedFilter, val openCount: Int)

/** Done of total for a progress block. */
data class BlockProgress(val done: Int, val total: Int)

/** A week strip's [days], which of them is [today], and how many open tasks are [due] on each. */
data class WeekStripDays(val days: List<LocalDate>, val today: LocalDate, val due: Map<LocalDate, Int>)

/** A block just removed from view [viewId], from [index], until its undo lapses. */
data class RemovedBlock(val viewId: Long, val block: Block, val index: Int)

/** The blocks of view [viewId] when its layout editing began, which a discard restores. */
data class LayoutAtStart(val viewId: Long, val blocks: List<Block>)

/** What custom rules coming back from their editor are for. */
sealed interface RulesRequest {
    /** A new [type] block of view [viewId]. */
    data class Add(val viewId: Long, val type: BlockType) : RulesRequest

    /** The source of the block whose settings are open. */
    data object Draft : RulesRequest
}

/** Block [block] of view [viewId] as its settings screen changes it, until saved. */
data class BlockDraft(val viewId: Long, val block: Block)

/** What the lists, tags and filters blocks show, read through one scope. */
data class HomeSections(
    val groups: List<AccountGroup>,
    /** Each tag on an open task, alphabetically. */
    val tags: List<TagOverview>,
    /** The saved filters, oldest first. */
    val filters: List<FilterOverview>,
)

sealed interface ListsUiState {
    data object Loading : ListsUiState
    data object Failure : ListsUiState
    data class Content(
        /** The view these are laid out by. */
        val view: View,
        /** Every view, for the switcher, Home first. */
        val views: List<View> = listOf(view),
        /** Each progress block's done of total, by block id; missing for a source it can't show. */
        val progress: Map<Long, BlockProgress> = emptyMap(),
        /** Each count tile's count, by block id. */
        val counts: Map<Long, Int> = emptyMap(),
        /** What each preview block shows, by block id. */
        val previews: Map<Long, List<Task>> = emptyMap(),
        /** What each recently completed block shows, latest first, by block id. */
        val recent: Map<Long, List<Task>> = emptyMap(),
        /** Each week strip's days, by block id. */
        val weeks: Map<Long, WeekStripDays> = emptyMap(),
        /** The blocks whose list or saved filter was deleted. */
        val goneSources: Set<Long> = emptySet(),
        /** The view's scope names a list since deleted, so that part of it matches nothing. */
        val scopeListsGone: Boolean = false,
        /**
         * The lists, tags and filters blocks within the view's scope, worked out
         * only once a block shows them.
         */
        private val scopedSections: Lazy<HomeSections> = lazyOf(HomeSections(emptyList(), emptyList(), emptyList())),
        /** The same for every task, for a block that ignores the scope and the pickers; also only once read. */
        private val everySection: Lazy<HomeSections> = scopedSections,
        /** The saved filters' names by id, which a filter source goes by. */
        val filterNames: Map<Long, String> = emptyMap(),
        /** Every list, whatever the scope: whether there are any, and the names sources show. */
        val lists: List<TaskList> = emptyList(),
        /** Every task (open and completed) — the corpus the home search filters. */
        val allTasks: List<Task> = emptyList(),
        /** [allTasks] within the view's scope, where a search in a scoped view starts; filtered once searched. */
        private val scopedCorpus: Lazy<List<Task>> = lazyOf(allTasks),
        /** The view's scope as it applies, lists since deleted matching nothing; `null` for none. */
        val scopeRule: Rule? = null,
    ) : ListsUiState {
        val sections: HomeSections get() = scopedSections.value
        val unscopedSections: HomeSections get() = everySection.value
        val scopedTasks: List<Task> get() = scopedCorpus.value

        fun sectionsFor(block: Block): HomeSections = if (block.ignoreScope) unscopedSections else sections
    }
}

/**
 * Home laid out by [view] over these tasks: each block reads its source through
 * the view's scope, unless it ignores it. A block whose list or filter is gone
 * shows nothing but says so; a scope list since deleted matches nothing.
 */
internal fun homeContent(
    view: View,
    views: List<View>,
    lists: List<TaskList>,
    openTasks: List<Task>,
    completedTasks: List<Task>,
    hidden: Set<Long>,
    savedFilters: List<SavedFilter>,
    clock: RuleClock,
    upcomingEnd: Instant?,
    sortFor: (TaskFilter) -> TaskSort = { TaskSort() },
): ListsUiState.Content {
    val listIds = lists.mapTo(HashSet()) { it.id }
    // Lists deleted since drop out, as they do when the filter is opened.
    val filters = savedFilters.map { it.withListsIn(listIds) }
    val context = SourceContext(clock, upcomingEnd, filters.associateBy { it.id })
    val scope = view.appliedScope(listIds)
    // Count only top-level tasks: a subtask is represented by its parent (and
    // its progress chip), and an open subtask under a *completed* parent must
    // not read as an open item here. Mirrors the task list collapsing subtasks.
    val topLevel = openTasks.filter { !it.isSubtask } + completedTasks.filter { !it.isSubtask }
    val filterIds = filters.mapTo(HashSet()) { it.id }
    val allOpenAndDone = openTasks + completedTasks

    val progress = HashMap<Long, BlockProgress>()
    val counts = HashMap<Long, Int>()
    val previews = HashMap<Long, List<Task>>()
    val recent = HashMap<Long, List<Task>>()
    val weeks = HashMap<Long, WeekStripDays>()
    val gone = HashSet<Long>()
    view.blocks.forEach { block ->
        val within = scope.forBlock(block)
        // The smart lists leave out the hidden lists, but not one the scope names.
        val smartHidden = within.hiddenFromSmart(hidden)
        fun inView(task: Task) = task.listId !in smartHidden && within.admits(task, clock)
        when (block.type) {
            BlockType.RECENTLY_COMPLETED -> {
                val count = (block.options as BlockOptions.RecentlyCompleted).count
                recent[block.id] = recentlyCompleted(completedTasks.filter(::inView), count)
                return@forEach
            }
            BlockType.WEEK_STRIP -> {
                val days = weekDays(clock.today, clock.weekStart)
                weeks[block.id] = WeekStripDays(days, clock.today, dueCounts(openTasks.filter(::inView), days, clock.zone))
                return@forEach
            }
            else -> Unit
        }
        val source = block.source ?: return@forEach
        if (source.isGone(listIds, filterIds)) {
            gone += block.id
            return@forEach
        }
        fun shows(task: Task) = source.counts(task, context, smartHidden) && within.admits(task, clock)
        when (block.type) {
            BlockType.PROGRESS -> source.progress(topLevel, context, smartHidden) { within.admits(it, clock) }
                .let { (done, total) -> progress[block.id] = BlockProgress(done, total) }
            BlockType.COUNT_TILE -> counts[block.id] = if (source is BlockSource.Smart) {
                topLevel.count(::shows)
            } else {
                // As the tags and filters count them: a subtask counts unless its parent does.
                val shown = allOpenAndDone.filter(::shows)
                val ids = shown.mapTo(HashSet()) { it.taskId }
                shown.count { !it.isSubtask || it.parentId !in ids }
            }
            BlockType.PREVIEW -> {
                val count = (block.options as BlockOptions.Preview).count
                // In the order its own screen shows them.
                val sort = source.taskFilter?.let(sortFor) ?: TaskSort()
                previews[block.id] = topLevel.filter(::shows).sortedWith(sort.comparator(clock.zone)).take(count)
            }
            else -> Unit
        }
    }

    val allTasks = openTasks + completedTasks
    val every = lazy(LazyThreadSafetyMode.PUBLICATION) { homeSections(lists, openTasks, allTasks, filters, AppliedScope.None, clock) }
    return ListsUiState.Content(
        view = view,
        views = views,
        progress = progress,
        counts = counts,
        previews = previews,
        recent = recent,
        weeks = weeks,
        goneSources = gone,
        scopeListsGone = scope.narrowedByGone,
        scopedSections = if (scope == AppliedScope.None) {
            every
        } else {
            lazy(LazyThreadSafetyMode.PUBLICATION) { homeSections(lists, openTasks, allTasks, filters, scope, clock) }
        },
        everySection = every,
        filterNames = filters.associate { it.id to it.name },
        lists = lists,
        allTasks = allTasks,
        scopedCorpus = if (scope == AppliedScope.None) {
            lazyOf(allTasks)
        } else {
            lazy(LazyThreadSafetyMode.PUBLICATION) { allTasks.filter { scope.admits(it, clock) } }
        },
        scopeRule = scope.rule,
    )
}

/** The settings home is laid out with; [sorts] holds only the sorts. */
private data class HomeSettings(val hidden: Set<Long>, val upcomingRange: UpcomingRange, val sorts: Settings)

/** What home was last laid out from, to ask whether it would show a task. */
internal data class HomeInputs(
    val view: View,
    val lists: List<TaskList>,
    val openTasks: List<Task>,
    val completedTasks: List<Task>,
    val hidden: Set<Long>,
    val savedFilters: List<SavedFilter>,
    val clock: RuleClock,
    val upcomingEnd: Instant?,
    val sortFor: (TaskFilter) -> TaskSort = { TaskSort() },
) {
    /**
     * Whether a block of the view would show [task] as a row: the view's task
     * list, or a preview with it among the tasks it shows. A count or a ring
     * that only goes up doesn't show it. [task] counts once, whether these
     * tasks already hold it or not.
     */
    fun shows(task: Task): Boolean {
        val open = (openTasks.filterNot { it.taskId == task.taskId } + task).sortedWith(TaskSorting.default())
        val content = homeContent(view, listOf(view), lists, open, completedTasks, hidden, savedFilters, clock, upcomingEnd, sortFor)
        if (content.previews.values.any { tasks -> tasks.any { it.taskId == task.taskId } }) return true
        val block = view.blocks.lastOrNull { it.type == BlockType.TASK_LIST && it.id !in content.goneSources } ?: return false
        val source = block.source ?: return false
        val listIds = lists.mapTo(HashSet()) { it.id }
        val filters = savedFilters.map { it.withListsIn(listIds) }.associateBy { it.id }
        val within = view.appliedScope(listIds).forBlock(block)
        return within.admits(task, clock) &&
            source.counts(task, SourceContext(clock, upcomingEnd, filters), within.hiddenFromSmart(hidden))
    }
}

/**
 * The lists, tags and filters within [scope], each with its open count. A scope
 * that keeps tasks to some lists shows only those.
 */
private fun homeSections(
    lists: List<TaskList>,
    openTasks: List<Task>,
    allTasks: List<Task>,
    filters: List<SavedFilter>,
    scope: AppliedScope,
    clock: RuleClock,
): HomeSections {
    val open = if (scope == AppliedScope.None) openTasks else openTasks.filter { scope.admits(it, clock) }
    val openByList = open.filter { !it.isSubtask }.groupingBy { it.listId }.eachCount()
    val shown = scope.lists?.let { ids -> lists.filter { it.id in ids } } ?: lists
    val groups = shown
        .groupBy { it.accountName }
        .map { (account, accountLists) ->
            AccountGroup(account, accountLists.map { ListOverview(it, openByList[it.id] ?: 0) })
        }
        .sortedBy { it.accountName.lowercase() }
    // Counts the open rows the tag's own screen shows: a subtask folds under a
    // parent carrying the same tag, and stands on its own otherwise.
    val all = if (scope == AppliedScope.None) allTasks else allTasks.filter { scope.admits(it, clock) }
    val tags = tagsInUse(open).map { tag ->
        val tagged = all.filter { tag in it.tags }
        val ids = tagged.mapTo(HashSet()) { it.taskId }
        TagOverview(tag, tagged.count { !it.isClosed && (!it.isSubtask || it.parentId !in ids) })
    }
    // Same folding as the tags: a subtask counts only when its parent isn't in the filter too.
    val overviews = filters.map { filter ->
        val matching = open.filter { filter.matches(it, clock) }
        val ids = matching.mapTo(HashSet()) { it.taskId }
        FilterOverview(filter, matching.count { !it.isSubtask || it.parentId !in ids })
    }
    return HomeSections(groups, tags, overviews)
}

/** The home overview: the active view's blocks with live counts. */
@HiltViewModel
class ListsViewModel @Inject constructor(
    private val repository: TasksRepository,
    private val remoteLists: RemoteLists,
    private val manualSync: ManualSync,
    private val settingsPrefs: SettingsPrefs,
    private val session: ViewSession,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    /** Pull to sync (#73); off without an account. */
    val syncAvailable: StateFlow<Boolean> =
        manualSync.available.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val syncing: StateFlow<Boolean> = manualSync.syncing

    fun syncAll() = manualSync.syncAll()

    /**
     * Where a new list may go: the device, then every account whose server said
     * it would take one.
     *
     * ⚠️ Refreshed when the sheet opens rather than held. The answer comes from
     * an OPTIONS, and an account added — or upgraded — since this screen was
     * built has to be able to appear without a restart.
     */
    private val _destinations = MutableStateFlow(emptyList<ListDestination>())
    val destinations: StateFlow<List<ListDestination>> = _destinations.asStateFlow()

    fun refreshDestinations(deviceLabel: String) = viewModelScope.launch {
        val accounts = runCatching { remoteLists.creatableAccounts() }.getOrDefault(emptyList())
        _destinations.value = listOf(ListDestination(null, deviceLabel)) +
            accounts.map { ListDestination(it.id, it.displayName) }
    }

    /** The views, and the one shown: the last used one, Home when it is gone. Nothing while a launch picks it. */
    private val shownView = combine(settingsPrefs.views, session.activeViewId, session.starting) { views, active, starting ->
        if (starting) null else (views.firstOrNull { it.id == active } ?: views.first()) to views
    }.distinctUntilChanged()

    /** The view shown, again at each midnight, so the blocks that count today move on to the new day. */
    private val shownToday = combine(
        shownView,
        flow {
            while (true) {
                val window = DayWindow.today(Clock.System.now(), ZoneId.systemDefault())
                emit(window)
                delay((window.second - Clock.System.now()).inWholeMilliseconds.coerceIn(0, 60_000) + 1)
            }
        }.distinctUntilChanged(),
    ) { shown, _ -> shown }

    val state: StateFlow<ListsUiState> =
        combine(
            repository.taskLists(),
            repository.tasks(TaskFilter.Smart(SmartList.ALL)),
            // Open smart lists drop completed tasks, but the Today ring needs the
            // ones already ticked off to show "x of y done", so read them too.
            repository.tasks(TaskFilter.Smart(SmartList.COMPLETED)),
            combine(
                settingsPrefs.settings.map { HomeSettings(it.hiddenFromSmartLists, it.upcomingRange, Settings(defaultSort = it.defaultSort, sorts = it.sorts)) }
                    .distinctUntilChanged(),
                settingsPrefs.firstDayOfWeek,
                settingsPrefs.savedFilters,
                ::Triple,
            ),
            shownToday,
        ) { lists, openTasks, completedTasks, (settings, weekStart, filters), shown ->
            val (view, views) = shown ?: return@combine ListsUiState.Loading
            val (hidden, upcomingRange, sorts) = settings
            val now = Clock.System.now()
            val zone = ZoneId.systemDefault()
            val (todayStart, todayEnd) = DayWindow.today(now, zone)
            val clock = RuleClock(todayStart, todayEnd, zone, weekStart)
            val upcomingEnd = upcomingRange.end(now, zone)
            inputs = HomeInputs(view, lists, openTasks, completedTasks, hidden, filters, clock, upcomingEnd, sorts::sortFor)
            homeContent(
                view = view,
                views = views,
                lists = lists,
                openTasks = openTasks,
                completedTasks = completedTasks,
                hidden = hidden,
                savedFilters = filters,
                clock = clock,
                upcomingEnd = upcomingEnd,
                sortFor = sorts::sortFor,
            )
        }.recoveringFromProviderFailure { ListsUiState.Failure }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ListsUiState.Loading)

    fun switchView(viewId: Long) = session.switchTo(viewId)

    @Volatile
    private var inputs: HomeInputs? = null

    /** Whether view [viewId], as last shown, shows [task] in one of its blocks (see [HomeInputs.shows]). */
    fun shows(viewId: Long, task: Task): Boolean = inputs?.takeIf { it.view.id == viewId }?.shows(task) == true

    private val _viewSaveFailed = MutableStateFlow(false)

    /** Set for a moment when a view couldn't be stored: the views are another version's. */
    val viewSaveFailed: StateFlow<Boolean> = _viewSaveFailed.asStateFlow()

    /** Points the block [blockId] of view [viewId], whose source is gone, at [source] instead. */
    fun chooseSource(viewId: Long, blockId: Long, source: BlockSource) =
        editBlocks(viewId) { blocks -> blocks.map { if (it.id == blockId) it.copy(source = source) else it } }

    /**
     * Changes the blocks of view [viewId] by [transform], read and written in one
     * go so nothing changed meanwhile is lost; says so when they can't be stored.
     */
    private fun editBlocks(viewId: Long, transform: (List<Block>) -> List<Block>) = viewModelScope.launch {
        if (!settingsPrefs.updateView(viewId) { it.copy(blocks = transform(it.blocks)) }) flagSaveFailed()
    }

    private suspend fun flagSaveFailed() {
        _viewSaveFailed.value = true
        delay(4_000)
        _viewSaveFailed.value = false
    }

    /** Whether home shows the active view's blocks to rearrange. */
    val editingLayout: StateFlow<Boolean> = session.editingLayout

    fun editLayout(viewId: Long) = session.editLayout(viewId)

    /** Opens the layout of the view shown now; for a gesture that may outlive a switch of view. */
    fun editShownLayout() {
        (state.value as? ListsUiState.Content)?.view?.id?.let(session::editLayout)
    }

    /** Leaves the layout editor keeping what was changed in it. */
    fun stopEditingLayout() {
        session.stopEditingLayout()
        dropDraftFilters()
        _blockDraft.value = null
        _layoutAtStart.value = null
        sessionFilters.clear()
    }

    // Filters the rule editor saved for this editing session, and for the open block settings:
    // a discard, or settings left without Save, takes them back.
    private val sessionFilters = mutableListOf<Long>()
    private val draftFilters = mutableListOf<Long>()

    private fun deleteFilters(ids: List<Long>) {
        if (ids.isEmpty()) return
        val gone = ids.toList()
        viewModelScope.launch { gone.forEach { runCatching { settingsPrefs.deleteFilter(it) } } }
    }

    private fun dropDraftFilters() {
        deleteFilters(draftFilters)
        draftFilters.clear()
    }

    private val _layoutAtStart = MutableStateFlow<LayoutAtStart?>(null)

    /** The blocks of the view being edited as they were when its editing began. */
    val layoutAtStart: StateFlow<LayoutAtStart?> = _layoutAtStart.asStateFlow()

    /**
     * Notes [view]'s blocks as the ones a discard goes back to, once per editing
     * session. Another view shown mid-session, by a shortcut, ends the session,
     * keeping its edits: a discard could no longer say which view it undoes.
     */
    fun beginEditing(view: View) {
        val start = _layoutAtStart.value
        when {
            start == null -> _layoutAtStart.value = LayoutAtStart(view.id, view.blocks)
            start.viewId != view.id -> stopEditingLayout()
        }
    }

    /** Leaves the layout editor and puts the blocks back as they were when it opened. */
    fun discardLayoutEdits() {
        val start = _layoutAtStart.value
        removedTimer?.cancel()
        _removed.value = null
        deleteFilters(sessionFilters)
        sessionFilters.clear()
        stopEditingLayout()
        if (start != null) editBlocks(start.viewId) { start.blocks }
    }

    /**
     * Adds a [type] block reading [source] to view [viewId], before its task list.
     * A section heading opens its settings straight away, to be given its text.
     */
    fun addBlock(viewId: Long, type: BlockType, source: BlockSource?) = viewModelScope.launch {
        var added: Block? = null
        val written = settingsPrefs.updateView(viewId) { view ->
            // The id of a block whose removal can still be undone stays its own.
            val reserved = setOfNotNull(_removed.value?.takeIf { it.viewId == viewId }?.block?.id)
            val blocks = view.blocks.withBlock(type, source, reserved)
            added = blocks.firstOrNull { block -> view.blocks.none { it.id == block.id } }
            view.copy(blocks = blocks)
        }
        if (!written) return@launch flagSaveFailed()
        val block = added
        if (block != null && type == BlockType.SECTION_HEADING) _blockDraft.value = BlockDraft(viewId, block)
    }

    /** Puts the blocks of view [viewId] in the order of [ids]. */
    fun moveBlocks(viewId: Long, ids: List<Long>) = editBlocks(viewId) { it.reordered(ids) }

    fun resizeBlock(viewId: Long, blockId: Long, width: BlockWidth) = editBlocks(viewId) { it.resized(blockId, width) }

    private val _removed = MutableStateFlow<RemovedBlock?>(null)

    /** The block just removed, while its removal can be undone. */
    val removed: StateFlow<RemovedBlock?> = _removed.asStateFlow()
    private var removedTimer: Job? = null

    /** Removes [block] from view [viewId], with a moment to undo it. */
    fun removeBlock(viewId: Long, block: Block) {
        val view = (state.value as? ListsUiState.Content)?.views?.firstOrNull { it.id == viewId } ?: return
        val index = view.blocks.indexOfFirst { it.id == block.id }.takeIf { it >= 0 } ?: return
        if (_blockDraft.value?.block?.id == block.id) _blockDraft.value = null
        editBlocks(viewId) { it.without(block.id) }
        _removed.value = RemovedBlock(viewId, block, index)
        removedTimer?.cancel()
        removedTimer = viewModelScope.launch {
            delay(4_000)
            _removed.value = null
        }
    }

    fun undoRemove() {
        val removed = _removed.value ?: return
        removedTimer?.cancel()
        _removed.value = null
        editBlocks(removed.viewId) { it.restored(removed.block, removed.index) }
    }

    private val _blockDraft = MutableStateFlow<BlockDraft?>(null)

    /** The block whose settings are open, as changed so far; `null` while none is. */
    val blockDraft: StateFlow<BlockDraft?> = _blockDraft.asStateFlow()

    fun editBlock(viewId: Long, block: Block) {
        _blockDraft.value = BlockDraft(viewId, block)
    }

    fun updateDraft(transform: (Block) -> Block) = _blockDraft.update { it?.copy(block = transform(it.block)) }

    /** Stores the open block's settings over the block as it is stored now, and closes them. */
    fun saveDraft() {
        val draft = _blockDraft.value ?: return
        _blockDraft.value = null
        sessionFilters += draftFilters
        draftFilters.clear()
        editBlocks(draft.viewId) { it.replaced(draft.block) }
    }

    fun closeDraft() {
        dropDraftFilters()
        _blockDraft.value = null
    }

    /**
     * What the custom rules the editor is opened for will go to. Kept in the saved
     * state, as the editor's result is, so a block being added survives the process.
     */
    private var rulesRequest: RulesRequest?
        get() = savedState.get<String>(KEY_RULES_REQUEST)?.let { text ->
            when {
                text == "draft" -> RulesRequest.Draft
                else -> text.removePrefix("add:").split(':').takeIf { it.size == 2 }?.let { (view, type) ->
                    val blockType = BlockType.entries.firstOrNull { it.name == type }
                    view.toLongOrNull()?.let { id -> blockType?.let { RulesRequest.Add(id, it) } }
                }
            }
        }
        set(value) {
            savedState[KEY_RULES_REQUEST] = when (value) {
                is RulesRequest.Add -> "add:${value.viewId}:${value.type.name}"
                RulesRequest.Draft -> "draft"
                null -> null
            }
        }

    /** Notes what the custom rules the editor is opened for will go to. */
    fun awaitRulesFor(request: RulesRequest) {
        rulesRequest = request
    }

    /**
     * Puts [source], back from the rule editor, where [awaitRulesFor] said. A
     * filter it was saved as goes with what it went to, if that is thrown away.
     */
    fun takeRulesResult(source: BlockSource) {
        val created = (source as? BlockSource.Filter)?.filterId
        when (val request = rulesRequest) {
            is RulesRequest.Add -> {
                addBlock(request.viewId, request.type, source)
                created?.let { sessionFilters += it }
            }
            RulesRequest.Draft -> if (_blockDraft.value != null) {
                updateDraft { it.copy(source = source) }
                created?.let { draftFilters += it }
            }
            null -> Unit
        }
        rulesRequest = null
    }

    private val _writeFailure = MutableStateFlow<ListWriteFailure?>(null)

    /** Set when a list write is refused; the screen shows it and clears it. */
    val writeFailure: StateFlow<ListWriteFailure?> = _writeFailure.asStateFlow()

    fun clearWriteFailure() { _writeFailure.value = null }

    fun reorderLists(listIds: List<Long>) = viewModelScope.launch {
        runCatching { repository.reorderLists(listIds) }
    }

    /**
     * Create a list, on the device or on a server.
     *
     * The lists flow picks it up on the store change; a refusal — External mode,
     * a provider that says no, a server that answers 403 — surfaces through
     * [writeFailure] rather than vanishing, because the sheet has already closed.
     */
    fun createList(name: String, color: Int, accountId: Long?) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        if (accountId == null) {
            runCatching { repository.createLocalList(name.trim(), color) }
                .onFailure { _writeFailure.value = ListWriteFailure.SAVE }
            return@launch
        }
        // ⚠️ Server first. A row written before the MKCALENDAR would be a list
        // that exists on the phone and nowhere else, with nothing to say so.
        val outcome = runCatching { remoteLists.create(accountId, name.trim(), color) }
            .getOrElse { RemoteLists.Outcome.Unreachable }
        _writeFailure.value = outcome.asFailure(ListWriteFailure.SAVE)
    }
}

private const val KEY_RULES_REQUEST = "rules_request"
