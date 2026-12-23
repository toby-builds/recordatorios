package de.jeanlucmakiola.agendula.ui.tasklist

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import de.jeanlucmakiola.floret.components.FloretMenu
import de.jeanlucmakiola.floret.components.FloretMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.ripple
import androidx.compose.ui.res.pluralStringResource
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.ui.common.SortSections
import de.jeanlucmakiola.agendula.domain.UpcomingRange
import de.jeanlucmakiola.agendula.ui.common.upcomingRangeLabel
import de.jeanlucmakiola.floret.components.revealOnFocus
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedHint
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.SelectedCheck
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.ui.quickadd.NewTaskSeed
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddBar
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddReceipt
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddReceiptChip
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddViewModel
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskSection
import de.jeanlucmakiola.agendula.domain.TaskSearch
import de.jeanlucmakiola.agendula.domain.TaskGroup
import de.jeanlucmakiola.agendula.domain.TaskGroupKey
import de.jeanlucmakiola.agendula.domain.TaskGrouping
import de.jeanlucmakiola.agendula.domain.TaskGroups
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import de.jeanlucmakiola.agendula.ui.common.SyncPullBox
import de.jeanlucmakiola.agendula.ui.common.rememberDayFormat
import de.jeanlucmakiola.agendula.ui.common.ignoringEdgeSwipes
import de.jeanlucmakiola.agendula.ui.common.priorityAccent
import de.jeanlucmakiola.agendula.ui.lists.ListEditorSheet
import de.jeanlucmakiola.agendula.ui.lists.listWriteFailureMessage
import de.jeanlucmakiola.agendula.ui.views.ScopeChipRow
import de.jeanlucmakiola.agendula.ui.lists.smartListLabel
import de.jeanlucmakiola.agendula.ui.views.viewName
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.SnackChip
import de.jeanlucmakiola.floret.components.SnackChipHeight
import de.jeanlucmakiola.floret.components.SnackChipMargin
import de.jeanlucmakiola.floret.time.formatDateTimeCompact
import de.jeanlucmakiola.agendula.ui.common.listAccent
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.reducibleSpec
import de.jeanlucmakiola.floret.identity.rememberReduceMotion
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import java.time.LocalDate
import java.time.ZoneId

/**
 * The tasks for one [TaskFilter]: collapsible group headers, grouped tonal rows
 * with a leading checkbox, swipe-to-complete (start→end) / swipe-to-delete
 * (end→start), and — for a real list — an inline add field. Renders against the
 * M1 [TaskListViewModel]; actions are fire-and-forget and flow back live.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskListScreen(
    filter: TaskFilter,
    onOpenTask: (Task) -> Unit,
    onNewTask: (NewTaskSeed) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onEditFilter: (Long) -> Unit = {},
    onOpenList: (Long) -> Unit = {},
    onPinned: () -> Unit = {},
    backClosesSearch: Boolean = true,
    newTaskSaved: Boolean = false,
    onNewTaskSavedTaken: () -> Unit = {},
    viewModel: TaskListViewModel = hiltViewModel(),
    quickAdd: QuickAddViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val quickAddLists by quickAdd.lists.collectAsStateWithLifecycle()
    val quickAddDateSets by quickAdd.dateSets.collectAsStateWithLifecycle()
    val quickAddReceipt by quickAdd.receipt.collectAsStateWithLifecycle()
    // What the bar opened the editor with is a task now.
    LaunchedEffect(newTaskSaved) {
        if (newTaskSaved) {
            quickAdd.onTextChange("")
            onNewTaskSavedTaken()
        }
    }
    val syncAvailable by viewModel.syncAvailable.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val content = state as? TaskListUiState.Content
    val list = content?.list
    val listName = list?.name
    val listId = (filter as? TaskFilter.OfList)?.listId
    // Editing is offered for any writable list, device or synced — renaming and
    // recolouring a synced collection is a server write the same sheet already
    // handles. A read-only share keeps the icon but disables it: tapping it
    // explains why rather than the button silently not being there.
    var editingList by rememberSaveable { mutableStateOf(false) }
    var readOnlyHint by rememberSaveable { mutableStateOf(false) }
    val listWriteFailure by viewModel.listWriteFailure.collectAsStateWithLifecycle()
    val listDeleted by viewModel.listDeleted.collectAsStateWithLifecycle()
    // The list this screen is about is gone; there is nothing left to show.
    LaunchedEffect(listDeleted) { if (listDeleted) onBack() }
    val savedFilter = content?.savedFilter
    val filterGone = filter is TaskFilter.Saved && content?.filter == filter && savedFilter == null
    LaunchedEffect(filterGone) { if (filterGone) onBack() }
    LaunchedEffect(listWriteFailure) {
        if (listWriteFailure != null) {
            delay(4_000)
            viewModel.clearListWriteFailure()
        }
    }
    LaunchedEffect(readOnlyHint) {
        if (readOnlyHint) {
            delay(4_000)
            readOnlyHint = false
        }
    }
    // One add affordance, never two: a real list with the setting on gets a pinned
    // bottom quick-add bar; everything else (incl. smart lists, which have no single
    // target list) gets the floating "New task" button.
    // A read-only share takes no tasks: it keeps the FAB, whose editor picks a list that does.
    val showBottomAddBar = content?.bottomAddBar == true && listId != null && content.list?.acceptsWrites == true

    // Swipe-delete and completing a task both leave a floating undo chip; the
    // view model owns the window, so leaving the screen commits instead of losing it.
    val undo by viewModel.undo.collectAsStateWithLifecycle()
    val pinFailed by viewModel.pinFailed.collectAsStateWithLifecycle()
    val onRequestDelete: (Task) -> Unit = viewModel::requestDelete
    var showSort by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }

    // Held by the view model, so a search survives the switch between one and two panes.
    val searchActive by viewModel.searchActive.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf(viewModel.searchQuery) }
    LaunchedEffect(query) { viewModel.setSearchQuery(query) }
    LaunchedEffect(searchActive) { if (!searchActive) query = "" }
    val searching = searchActive && listId != null
    BackHandler(enabled = searching && backClosesSearch, onBack = viewModel::closeSearch)
    val canCreate = listId != null && list != null && !list.isReadOnly
    val keyboard = LocalSoftwareKeyboardController.current
    val searchResult by viewModel.search.collectAsStateWithLifecycle()
    val searchReceipt by viewModel.searchReceipt.collectAsStateWithLifecycle()
    LaunchedEffect(searchReceipt) {
        val done = when (val r = searchReceipt) {
            is SearchReceipt.Added -> r.title
            is SearchReceipt.Reopened -> r.title
            is SearchReceipt.AlreadyOpen, is SearchReceipt.Failed, null -> null
        }
        if (done != null && TaskSearch.titleKey(query) == TaskSearch.titleKey(done)) query = ""
    }

    Scaffold(
        // The search bar replaces the collapsing one, so it must not take the scroll.
        modifier = if (searching) modifier else modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            if (searching) {
                TaskSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    onSubmit = { if (!viewModel.submitSearch(query, listId, canCreate)) keyboard?.hide() },
                    onClose = viewModel::closeSearch,
                )
            } else {
                MediumTopAppBar(
                    title = { Text(titleFor(filter, listName ?: savedFilter?.name)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    },
                    actions = {
                        if (listId != null) {
                            ActionButton(
                                shape = ActionShapes.Search,
                                icon = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.task_search_action),
                                onClick = viewModel::openSearch,
                                enabled = content != null,
                            )
                        }
                        ActionButton(
                            shape = ActionShapes.ViewOptions,
                            icon = Icons.Rounded.Tune,
                            contentDescription = stringResource(R.string.view_options_title),
                            onClick = { showSort = true },
                            enabled = content != null,
                            badge = content?.selectedTags?.isNotEmpty() == true || content?.upcomingLimited == true,
                        )
                        if (savedFilter != null) {
                            ActionButton(
                                shape = ActionShapes.Edit,
                                icon = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.filter_edit_title),
                                onClick = { onEditFilter(savedFilter.id) },
                            )
                        }
                        if (list != null) {
                            ActionButton(
                                shape = ActionShapes.Edit,
                                icon = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.list_edit_title),
                                onClick = { if (list.isReadOnly) readOnlyHint = true else editingList = true },
                                dimmed = list.isReadOnly,
                            )
                        }
                        // A list or a saved filter can become a view of its own (#59).
                        if (list != null || savedFilter != null) {
                            Box {
                                ActionButton(
                                    shape = ActionShapes.More,
                                    icon = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.more_options),
                                    onClick = { menuOpen = true },
                                )
                                FloretMenu(
                                    expanded = menuOpen,
                                    onDismissRequest = { menuOpen = false },
                                    FloretMenuItem(stringResource(R.string.view_pin), Icons.Rounded.PushPin, onClick = { viewModel.pinAsView(onPinned) }),
                                )
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                )
            }
        },
        floatingActionButton = {
            if (!showBottomAddBar && !searching) {
                ExtendedFloatingActionButton(
                    onClick = { onNewTask(NewTaskSeed(scopeViewId = content?.scope?.viewId, tags = content?.selectedTags.orEmpty().sorted())) },
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text(stringResource(R.string.new_task)) },
                )
            }
        },
        bottomBar = {
            if (showBottomAddBar && !searching) {
                // The list, the view's scope and the tags it is narrowed to, all of which a new task should stay in.
                val scope = Rule.AllOf(
                    listOfNotNull(Rule.InList(setOf(listId)), content?.appliedScope?.rule) +
                        content?.selectedTags.orEmpty().sorted().map(Rule::HasTag),
                )
                QuickAddBar(
                    text = quickAdd.text,
                    onTextChange = quickAdd::onTextChange,
                    lists = quickAddLists.orEmpty(),
                    dateSets = quickAddDateSets,
                    onAdd = { parse -> quickAdd.add(quickAdd.text, parse, scope, shows = filter) },
                    onExpand = { parse ->
                        onNewTask(
                            NewTaskSeed(
                                scopeViewId = content?.scope?.viewId,
                                title = parse.title,
                                listId = parse.list?.id,
                                due = parse.due,
                                tags = content?.selectedTags.orEmpty().sorted(),
                                fromQuickAdd = true,
                            ),
                        )
                    },
                )
            }
        },
    ) { inner ->
        Box(modifier = Modifier.fillMaxSize()) {
            SyncPullBox(
                available = syncAvailable,
                syncing = syncing,
                onSync = viewModel::syncAll,
                modifier = Modifier.fillMaxSize(),
                topPadding = inner.calculateTopPadding(),
            ) {
                when (val s = state) {
                    TaskListUiState.Loading -> Unit // brief; avoids a flash before first emission
                    TaskListUiState.Failure -> CenteredMessage(stringResource(R.string.task_list_failure), inner)
                    is TaskListUiState.Content -> TaskListBody(
                        s, filter, inner, onOpenTask, onRequestDelete, viewModel,
                        onClearCompleted = if (s.clearableCompleted().isNotEmpty()) ({ confirmClear = true }) else null,
                    )
                }
            }
            // Laid over the list rather than swapped in, so the list keeps its scroll and expanded groups.
            if (searching && content != null) {
                TaskSearchResults(
                    query = query,
                    result = searchResult,
                    canCreate = canCreate,
                    inner = inner,
                    onCreate = { title -> viewModel.addFromSearch(title, listId) },
                    onToggle = viewModel::toggleComplete,
                    onOpenTask = onOpenTask,
                )
            }
            // A FAB-height band anchored at the bottom-start with the FAB's own
            // margin; centring the chip in it lines the chip up beside the bottom-end
            // FAB at exactly its height, rather than sitting a touch above it.
            // While searching the keyboard is up, so the chip rides on it instead.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .then(
                        if (searching) {
                            Modifier
                                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                                .padding(start = SnackChipMargin, bottom = SnackChipMargin)
                        } else {
                            Modifier.padding(
                                start = SnackChipMargin,
                                bottom = inner.calculateBottomPadding() + SnackChipMargin,
                            )
                        },
                    )
                    .height(SnackChipHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                // One chip, in priority order: undo, a refused list write, a quick add, a search outcome, the read-only hint.
                val failure = listWriteFailure
                // The list shows what was added within it, so only the rest is told of.
                val added = quickAddReceipt?.takeUnless { it is QuickAddReceipt.Added }
                when {
                    undo != null -> SnackChip(
                        visible = true,
                        message = stringResource(
                            if (undo is UndoReceipt.Completed) R.string.task_completed else R.string.task_deleted,
                        ),
                        actionLabel = stringResource(R.string.undo),
                        onAction = viewModel::undo,
                    )
                    failure != null -> SnackChip(
                        visible = true,
                        message = stringResource(listWriteFailureMessage(failure)),
                    )
                    // This list already: what keeps the task out of sight is the view's scope, so that goes.
                    added != null -> QuickAddReceiptChip(added, onOpenList = { id ->
                        quickAdd.dismissReceipt()
                        if (id == listId) viewModel.dropScope() else onOpenList(id)
                    })
                    searchReceipt != null -> SnackChip(
                        visible = true,
                        message = when (val r = searchReceipt) {
                            is SearchReceipt.Added -> stringResource(R.string.task_search_added, r.title)
                            is SearchReceipt.Reopened -> stringResource(R.string.task_search_reopened, r.title)
                            is SearchReceipt.AlreadyOpen -> stringResource(R.string.task_search_already_open, r.title)
                            is SearchReceipt.Failed, null -> stringResource(R.string.edit_save_failed)
                        },
                    )
                    pinFailed -> SnackChip(visible = true, message = stringResource(R.string.view_save_failed))
                    else -> SnackChip(
                        visible = readOnlyHint,
                        message = stringResource(R.string.list_read_only),
                    )
                }
            }
        }
    }

    if (showSort && content != null) {
        ViewOptionsPicker(
            sort = content.ownSort,
            defaultSort = content.defaultSort,
            upcomingRange = content.upcomingRange.takeIf { filter == TaskFilter.Smart(SmartList.UPCOMING) },
            onUpcomingRange = viewModel::setUpcomingRange,
            grouping = content.grouping,
            groupings = content.groupings,
            tags = content.availableTags,
            selectedTags = content.selectedTags,
            onSort = viewModel::setSort.takeUnless { content.sortFixed },
            onGrouping = viewModel::setGrouping,
            onToggleTag = viewModel::toggleTagFilter,
            onClearTags = viewModel::clearTagFilter,
            onDismiss = { showSort = false },
        )
    }

    if (confirmClear && content != null) {
        ClearCompletedDialog(
            count = content.clearableCompleted().size,
            onConfirm = viewModel::clearCompleted,
            onDismiss = { confirmClear = false },
            singleList = filter is TaskFilter.OfList,
        )
    }

    if (editingList && list != null) {
        ListEditorSheet(
            initial = list,
            onSave = { name, color, _ -> viewModel.updateList(list.id, name, color, list.accountId) },
            onDismiss = { editingList = false },
            hiddenFromSmartLists = content?.hiddenFromSmartLists ?: false,
            onHiddenFromSmartListsChange = { viewModel.setHiddenFromSmartLists(list.id, it) },
            // ⚠️ Absent for a read-only share, whose removal belongs to whoever
            // owns it — and which the server would refuse anyway. Present for
            // the account's own collections, where it now deletes on the server
            // as well as here; the sheet itself withholds it from the account's
            // home set (#180).
            onDelete = if (list.isReadOnly) {
                null
            } else {
                { viewModel.deleteList(list.id, list.accountId) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskListBody(
    state: TaskListUiState.Content,
    filter: TaskFilter,
    inner: PaddingValues,
    onOpenTask: (Task) -> Unit,
    onRequestDelete: (Task) -> Unit,
    viewModel: TaskListViewModel,
    onClearCompleted: (() -> Unit)? = null,
) {
    val rows = rememberTaskRows(state, filter, viewModel, onClearCompleted)
    val listId = (filter as? TaskFilter.OfList)?.listId
    // When the bottom quick-add bar is shown it already lives in the scaffold's
    // bottomBar (so `inner` covers it); otherwise reserve room to clear the FAB.
    val bottomBarShown = state.bottomAddBar && listId != null && state.list?.acceptsWrites == true
    // While typing, the viewport ends at the keyboard (or at the quick-add bar
    // riding on it), so a focused add-subtask row can scroll fully above it.
    val imeVisible = WindowInsets.isImeVisible
    val viewport = when {
        !imeVisible -> Modifier
        bottomBarShown -> Modifier.padding(bottom = inner.calculateBottomPadding())
        else -> Modifier.imePadding()
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().then(viewport),
        contentPadding = PaddingValues(
            top = inner.calculateTopPadding() + 8.dp,
            // While typing the viewport already ends above the bar or keyboard.
            bottom = (if (imeVisible) 0.dp else inner.calculateBottomPadding()) +
                if (bottomBarShown) 16.dp else 96.dp,
        ),
    ) {
        state.scope?.let { scope ->
            item(key = "scope") {
                ScopeChipRow(viewName(scope.name, scope.viewId), scope.icon, onDrop = viewModel::dropScope)
                // A scope list since deleted matches nothing here either; say so rather than show less quietly.
                if (scope.listsGone) {
                    Text(
                        stringResource(R.string.view_scope_list_gone),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
                    )
                }
            }
        }
        if (state.tasks.isEmpty()) {
            val empty = if (state.hiddenByRange && state.selectedTags.isEmpty()) {
                R.string.upcoming_range_empty
            } else {
                R.string.task_list_empty
            }
            item(key = "empty") { EmptyState(stringResource(empty)) }
        }
        taskRows(rows, onOpenTask, onRequestDelete, viewModel)
    }
}

/**
 * A task screen's rows as grouped and folded: what [taskRows] lays out. Holds
 * which parents are expanded, and reports the ones whose subtasks it has to
 * fetch to [viewModel].
 */
internal class TaskRows(
    val state: TaskListUiState.Content,
    val groups: List<TaskGroup>,
    val showHeaders: Boolean,
    val sharedListNames: Set<String>,
    val mixedView: Boolean,
    val expandedParents: Set<Long>,
    val toggleExpanded: (Long) -> Unit,
    /** Parents picked "Add subtask" on: expanded into their add row, whatever the setting (#218). */
    val addingTo: Set<Long> = emptySet(),
    val startAddSubtask: (Long) -> Unit = {},
    val endAddSubtask: (Long) -> Unit = {},
    /** The parent whose add row takes focus once it shows. */
    val focusAddFor: Long? = null,
    val consumeAddFocus: () -> Unit = {},
    val childrenOf: (Task) -> List<Task>,
    val onClearCompleted: (() -> Unit)?,
    /** Whether a row's checkbox shows; off, a task is completed by swiping or from its detail. */
    val inlineDone: Boolean = true,
)

@Composable
internal fun rememberTaskRows(
    state: TaskListUiState.Content,
    filter: TaskFilter,
    viewModel: TaskListViewModel,
    onClearCompleted: (() -> Unit)? = null,
    expansionKey: Any = viewModel,
    inlineDone: Boolean = true,
): TaskRows {
    val todayStart = state.todayStart
    val todayEnd = state.todayEnd
    // A parent represents its children via a progress chip (counts come from the
    // repository, over the full set), so drop children from the flat list — unless
    // their parent isn't in this view (can happen in smart lists), where we keep
    // them standalone so nothing silently vanishes.
    val displayTasks = remember(state.tasks) {
        val present = state.tasks.mapTo(HashSet()) { it.taskId }
        state.tasks.filter { (it.parentId ?: 0L) <= 0L || it.parentId !in present }
    }
    val groups = remember(displayTasks, todayStart, state.grouping, state.listOrder, state.upcomingRange) {
        TaskGroups.of(
            displayTasks,
            state.grouping,
            todayStart,
            todayEnd,
            todayList = filter == TaskFilter.Smart(SmartList.TODAY),
            listOrder = state.listOrder,
            upcomingEnd = state.upcomingRange.end(todayStart),
        )
    }
    // A picked grouping keeps its header for a single group, unless that is Done.
    val showHeaders = groups.size > 1 ||
        (state.grouping != TaskGrouping.DUE && groups.singleOrNull()?.key.let { it != null && it != TaskGroupKey.COMPLETED })
    // Lists sharing a name (one per account) are told apart by their account.
    val sharedListNames = remember(groups) {
        groups.mapNotNull { (it.key as? TaskGroupKey.OfList)?.name }.groupingBy { it }.eachCount()
            .filterValues { it > 1 }.keys
    }
    // In a mixed view (a smart list) the list colour bar + name disambiguate
    // rows; inside a single real list, or a scope of one, both are redundant.
    val mixedView = state.scopeLists?.size != 1 && (
        filter is TaskFilter.Smart || filter is TaskFilter.Tagged || filter is TaskFilter.DueOn || filter is TaskFilter.Matching ||
            (filter is TaskFilter.Saved && state.savedFilter?.criteria?.listIds?.size != 1)
        )
    // Parents the user expanded to reveal their subtasks inline. Children are
    // grouped from the same flat task set the list already holds.
    // Per [expansionKey]: home rebinds one model from view to view.
    var expandedParents by rememberSaveable(expansionKey) { mutableStateOf(emptySet<Long>()) }
    var addingTo by rememberSaveable(expansionKey) { mutableStateOf(emptySet<Long>()) }
    var focusAddFor by remember(expansionKey) { mutableStateOf<Long?>(null) }
    // A request whose add row never showed (its parent filtered or folded away) lapses.
    LaunchedEffect(focusAddFor) {
        if (focusAddFor != null) {
            delay(1_000)
            focusAddFor = null
        }
    }
    val childrenByParent = remember(state.tasks) {
        state.tasks.filter { it.isSubtask }.groupBy { it.parentId!! }
    }
    // In a smart list a parent's subtasks are usually filtered out (they're undated
    // or due other days), so we pull them on demand. Report only expanded parents
    // whose full child set isn't already in this view; the VM then observes those
    // children live. In a real list that set is empty, so no extra queries run.
    val tasksById = remember(state.tasks) { state.tasks.associateBy { it.taskId } }
    val parentsNeedingChildren = expandedParents.filter { id ->
        val parent = tasksById[id]
        parent != null && (childrenByParent[id]?.size ?: 0) != parent.subtaskTotal
    }.toSet()
    LaunchedEffect(viewModel, parentsNeedingChildren) { viewModel.setLazyChildParents(parentsNeedingChildren) }
    val lazyChildren by viewModel.lazyChildren.collectAsStateWithLifecycle()
    return TaskRows(
        state = state,
        groups = groups,
        showHeaders = showHeaders,
        sharedListNames = sharedListNames,
        mixedView = mixedView,
        expandedParents = expandedParents,
        toggleExpanded = { id ->
            if (id in expandedParents) {
                expandedParents = expandedParents - id
                addingTo = addingTo - id
            } else {
                expandedParents = expandedParents + id
            }
        },
        addingTo = addingTo,
        startAddSubtask = { id ->
            addingTo = addingTo + id
            expandedParents = expandedParents + id
            focusAddFor = id
        },
        endAddSubtask = { id ->
            addingTo = addingTo - id
            // Left empty on a task that still has no subtasks: fold it back.
            if ((tasksById[id]?.subtaskTotal ?: 0) == 0) expandedParents = expandedParents - id
        },
        focusAddFor = focusAddFor,
        consumeAddFocus = { focusAddFor = null },
        // A parent's full child set: the rows already in this view when we hold them
        // all, otherwise the lazily-loaded set fetched for smart lists.
        childrenOf = { task ->
            val inList = childrenByParent[task.taskId].orEmpty()
            if (inList.size == task.subtaskTotal) inList else lazyChildren[task.taskId].orEmpty()
        },
        onClearCompleted = onClearCompleted,
        inlineDone = inlineDone,
    )
}

/**
 * The grouped task rows of [rows]: collapsible group headers, then each group's
 * tasks with their expanded subtasks. [keyPrefix] keeps the keys apart from the
 * other items of a list they share.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun LazyListScope.taskRows(
    rows: TaskRows,
    onOpenTask: (Task) -> Unit,
    onRequestDelete: (Task) -> Unit,
    viewModel: TaskListViewModel,
    keyPrefix: String = "",
) {
    val state = rows.state
    rows.groups.forEach { group ->
        // Every header folds its section away (#91); Done starts folded.
        val groupId = group.key.id
        // Under a list's or a priority's own header the row needn't repeat it; Done mixes them all.
        val inDone = group.key == TaskGroupKey.COMPLETED
        val showListName = rows.mixedView && (state.grouping != TaskGrouping.LIST || inDone)
        val showPriority = state.grouping != TaskGrouping.PRIORITY || inDone
        val expanded = !rows.showHeaders || groupId !in state.collapsedGroups
        if (rows.showHeaders) {
            stickyHeader(key = "${keyPrefix}hdr-$groupId") {
                CollapsibleSectionHeader(
                    label = groupLabel(group.key, state.todayStart, rows.sharedListNames),
                    count = group.tasks.size,
                    expanded = expanded,
                    onToggle = { viewModel.setGroupCollapsed(groupId, expanded) },
                    onClear = rows.onClearCompleted.takeIf { group.key == TaskGroupKey.COMPLETED },
                )
            }
        }
        if (expanded) {
            // Flatten the section into one grouped run: each parent, followed
            // by its subtasks when expanded. Each row's corners then come from
            // its place in the whole run (positionOf below) — so the children
            // read as a grouped list nested in the list's grouped list:
            // full-width, connecting to the parent above (small top corners),
            // and the run rounds off (full corners) only at its genuine ends.
            val run = buildList {
                val topLevel = group.tasks
                topLevel.forEachIndexed { p, task ->
                    // The full child set — already in this view for a real list,
                    // or fetched on demand for a smart list (childrenOf). A parent
                    // is expandable whenever it has children; until a smart list's
                    // set has loaded the group simply shows nothing extra.
                    val children = rows.childrenOf(task)
                    val (canExpand, showAdd) = parentFold(task, state.showAddSubtaskRow, task.taskId in rows.addingTo)
                    val isExpanded = canExpand && task.taskId in rows.expandedParents
                    val hasExpansionContent = children.isNotEmpty() || showAdd
                    // Top-level tasks keep their own connected run — full top
                    // only on the first, full bottom only on the last — so the
                    // task after an expanded one stays mid-run (small top). An
                    // expanded parent's bottom opens (small) to meet its subtasks.
                    val parentPosition = cornerPosition(
                        topFull = p == 0,
                        bottomFull = if (isExpanded && hasExpansionContent) false else p == topLevel.lastIndex,
                    )
                    add(RenderRow(ListRow.Parent(task, canExpand, isExpanded), parentPosition))
                    if (isExpanded) {
                        // When the add row is hidden (M5 setting), the last subtask
                        // instead rounds the group off (full bottom).
                        val sorted = children.sortedBy { it.isCompleted }
                        sorted.forEachIndexed { c, sub ->
                            // Subtasks connect up to the parent (small top); with the
                            // add row present every subtask is mid-run, otherwise the
                            // last one closes the group (full bottom).
                            val closesGroup = !showAdd && c == sorted.lastIndex
                            add(RenderRow(ListRow.Sub(sub), cornerPosition(topFull = false, bottomFull = closesGroup)))
                        }
                        // The add row rounds the group off (full bottom),
                        // independent of whatever top-level task follows.
                        if (showAdd) {
                            add(RenderRow(ListRow.AddSub(task), cornerPosition(topFull = false, bottomFull = true)))
                        }
                    }
                }
            }
            itemsIndexed(run, key = { _, r -> keyPrefix + r.row.key }) { index, r ->
                val lastInRun = index == run.lastIndex
                // animateItem so an (un)expanding group fades its subtasks in/out
                // and slides the rows below — clean whether the children were
                // already loaded (real list) or arrive a frame later (smart list).
                // Under reduced motion they only fade; nothing slides.
                val rowModifier = if (rememberReduceMotion()) Modifier.animateItem(placementSpec = null) else Modifier.animateItem()
                when (val row = r.row) {
                    is ListRow.Parent -> TaskRow(
                        modifier = rowModifier,
                        task = row.task,
                        position = r.position,
                        lastInRun = lastInRun,
                        showListName = showListName,
                        showPriority = showPriority,
                        subtaskDone = row.task.subtaskDone,
                        subtaskTotal = row.task.subtaskTotal,
                        expanded = row.expanded,
                        onToggleExpand = if (row.expandable) {
                            { rows.toggleExpanded(row.task.taskId) }
                        } else {
                            null
                        },
                        onToggle = { viewModel.toggleComplete(row.task) },
                        onDelete = { onRequestDelete(row.task) },
                        onClick = { onOpenTask(row.task) },
                        showCheckbox = rows.inlineDone,
                        onAddSubtask = if (canAddSubtask(row.task)) {
                            { rows.startAddSubtask(row.task.taskId) }
                        } else {
                            null
                        },
                    )
                    is ListRow.Sub -> SubtaskRow(
                        modifier = rowModifier,
                        task = row.task,
                        position = r.position,
                        lastInRun = lastInRun,
                        onToggle = { viewModel.toggleComplete(row.task) },
                        onDelete = { onRequestDelete(row.task) },
                        onClick = { onOpenTask(row.task) },
                    )
                    is ListRow.AddSub -> AddSubtaskRow(
                        modifier = rowModifier,
                        position = r.position,
                        lastInRun = lastInRun,
                        onAdd = { viewModel.quickAddSubtask(row.parent, it) },
                        focus = rows.focusAddFor == row.parent.taskId,
                        onFocused = rows.consumeAddFocus,
                        onLeftEmpty = if (row.parent.taskId in rows.addingTo) {
                            { rows.endAddSubtask(row.parent.taskId) }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/**
 * One task row: a tonal grouped-card surface (corners from [position], morphing
 * rounder on press — the app's shape family) wrapped in a swipe box. Swiping
 * right toggles complete (snaps back); swiping left deletes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskRow(
    task: Task,
    position: Position,
    lastInRun: Boolean,
    showListName: Boolean,
    showPriority: Boolean,
    subtaskDone: Int,
    subtaskTotal: Int,
    expanded: Boolean,
    onToggleExpand: (() -> Unit)?,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showCheckbox: Boolean = true,
    onAddSubtask: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                // Both snap back: complete toggles status; delete hands off to the
                // undo flow, which removes the row from the data. Never *confirm*
                // the dismiss — a terminal dismissed state strands a stale
                // background bar and won't re-arm when the row is restored.
                SwipeToDismissBoxValue.StartToEnd -> { onToggle(); false }
                SwipeToDismissBoxValue.EndToStart -> { onDelete(); false }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )
    // A small gap below every row but the run's last — including a group-ending
    // Bottom that's followed by a fresh card, so the two groups read apart.
    val gap = if (lastInRun) Modifier else Modifier.padding(bottom = 2.dp)

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.ignoringEdgeSwipes().fillMaxWidth().padding(horizontal = 16.dp).then(gap),
        // dismissDirection (not targetValue) tracks the live drag, so the colour +
        // icon reveal as you swipe rather than only once the threshold is crossed.
        backgroundContent = { SwipeBackground(dismissState.dismissDirection, task.isCompleted) },
        // A read-only share takes neither swipe: both are writes the server refuses.
        gesturesEnabled = !task.isReadOnly,
    ) {
        Box {
            TaskRowContent(
                task, position, showListName, subtaskDone, subtaskTotal, expanded, onToggleExpand, onToggle, onClick,
                showPriority = showPriority,
                showCheckbox = showCheckbox,
                onLongClick = onAddSubtask?.let { { menu = true } },
                onLongClickLabel = stringResource(R.string.task_add_subtask),
            )
            if (onAddSubtask != null) {
                FloretMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                    FloretMenuItem(stringResource(R.string.task_add_subtask), Icons.Rounded.Add, onClick = onAddSubtask),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TaskRowContent(
    task: Task,
    position: Position,
    showListName: Boolean,
    subtaskDone: Int,
    subtaskTotal: Int,
    expanded: Boolean,
    onToggleExpand: (() -> Unit)?,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    showPriority: Boolean = true,
    showCheckbox: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val pressed by interaction.collectIsPressedAsState()
    val full by animateDpAsState(if (pressed) 36.dp else 22.dp, reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold)), label = "fullCorner")
    val small by animateDpAsState(if (pressed) 36.dp else 6.dp, reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold)), label = "smallCorner")
    val dark = isSystemInDarkTheme()
    val due = task.shownValue(TaskEnd.DUE)?.formatDateTimeCompact(!task.hasTime(TaskEnd.DUE), LocalUse24HourFormat.current)
    val listName = task.listName?.takeIf { showListName && it.isNotBlank() }
    // Everything secondary collapses into one quiet supporting line below the title.
    // Under a priority header the row's own priority would only repeat it.
    val priority = if (showPriority) task.priority else Priority.NONE
    val hasMeta = priority != Priority.NONE || due != null || subtaskTotal > 0 ||
        listName != null || task.isOccurrence || task.tags.isNotEmpty()

    val shape = cardShape(position, full, small)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clip(shape).combinedClickable(
            interactionSource = interaction,
            indication = ripple(),
            role = Role.Button,
            onClick = onClick,
            onLongClickLabel = onLongClickLabel.takeIf { onLongClick != null },
            onLongClick = onLongClick?.let {
                {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    it()
                }
            },
        ),
    ) {
        // Hand-laid row (not ListItem) so a one- vs two-line body never trips
        // ListItem's three-line heuristic and leaves dead space at the bottom.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FloretDensity.cardRowHeight)
                .padding(start = 12.dp, end = 16.dp, top = FloretDensity.cardRowInset, bottom = FloretDensity.cardRowInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Calendula's signature accent: a slim pastelised colour bar for the
            // list, paired here with the task's completion checkbox.
            Box(
                modifier = Modifier
                    .size(width = 5.dp, height = 32.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(listAccent(task.effectiveColor, dark)),
            )
            if (showCheckbox) {
                Checkbox(
                    checked = task.isCompleted,
                    onCheckedChange = { onToggle() },
                    enabled = !task.isReadOnly,
                )
                Spacer(Modifier.width(4.dp))
            } else {
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title.ifBlank { stringResource(R.string.task_untitled) },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (task.isCompleted) TextDecoration.LineThrough else null,
                    color = if (task.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                if (hasMeta) {
                    Spacer(Modifier.height(3.dp))
                    TaskMetaLine(
                        priority = priority,
                        due = due,
                        recurring = task.isOccurrence,
                        subtaskDone = subtaskDone,
                        subtaskTotal = subtaskTotal,
                        listName = listName,
                        listColor = task.effectiveColor,
                        tags = task.tags,
                        dark = dark,
                    )
                }
            }
            // Trailing area is only ever the expand control, so the row's right
            // edge stays put whether or not the task has children (priority now
            // rides in the supporting chip row instead of a shifting trailing flag).
            if (onToggleExpand != null) {
                SubtaskExpandButton(expanded = expanded, onToggle = onToggleExpand)
            }
        }
    }
}

/**
 * The single low-emphasis supporting line under a task title: priority, due date,
 * subtask progress and (in mixed views) the list name, joined by middots. The text
 * is quiet `onSurfaceVariant` throughout; the only colour is the priority flag and
 * the list name (tinted to its list) — so even a fully-populated row stays calm and
 * one line instead of a stack of filled pills.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskMetaLine(
    priority: Priority,
    due: String?,
    recurring: Boolean,
    subtaskDone: Int,
    subtaskTotal: Int,
    listName: String?,
    listColor: Int,
    tags: List<String>,
    dark: Boolean,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.bodySmall
    val segments = buildList<@Composable () -> Unit> {
        if (priority != Priority.NONE) {
            add {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Rounded.Flag,
                        contentDescription = null,
                        tint = priorityAccent(priority, dark),
                        modifier = Modifier.size(13.dp),
                    )
                    Text(priorityLabel(priority), style = style, color = muted)
                }
            }
        }
        if (due != null || recurring) {
            add {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (recurring) {
                        Icon(
                            Icons.Rounded.Repeat,
                            contentDescription = stringResource(R.string.cd_repeats),
                            tint = muted,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    if (due != null) Text(due, style = style, color = muted)
                }
            }
        }
        if (subtaskTotal > 0) {
            add {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ListAlt,
                        contentDescription = null,
                        tint = muted,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(stringResource(R.string.subtask_progress, subtaskDone, subtaskTotal), style = style, color = muted)
                }
            }
        }
        if (tags.isNotEmpty()) {
            add {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Rounded.Sell,
                        contentDescription = stringResource(R.string.edit_tags_label),
                        tint = muted,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        tags.joinToString(", "),
                        style = style,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (listName != null) {
            add {
                Text(
                    listName,
                    style = style,
                    color = listAccent(listColor, dark),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    FlowRow(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        segments.forEachIndexed { i, segment ->
            // A middot between segments — its own flow item, so the line can still
            // wrap gracefully when truly everything is set on a narrow screen.
            if (i > 0) {
                Text("·", style = style, color = muted, modifier = Modifier.padding(horizontal = 6.dp))
            }
            segment()
        }
    }
}

/**
 * The inline "add a subtask" row that closes an expanded group — a [BasicTextField]
 * aligned with the subtask titles (leading + where the checkbox sits), submitting
 * on the tick or the IME action. Same grouped-card segment as the rows around it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddSubtaskRow(
    position: Position,
    lastInRun: Boolean,
    onAdd: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    onFocused: () -> Unit = {},
    onLeftEmpty: (() -> Unit)? = null,
) {
    var text by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(focus) {
        if (focus) {
            focusRequester.requestFocus()
            onFocused()
        }
    }
    fun submit() {
        if (text.isNotBlank()) {
            onAdd(text.trim())
            text = ""
        }
    }
    val gap = if (lastInRun) Modifier else Modifier.padding(bottom = 2.dp)
    Surface(
        shape = cardShape(position, 22.dp, 6.dp),
        // Same tone as the subtask rows it closes, so the group reads as one unit.
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).then(gap).revealOnFocus(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = FloretDensity.nestedRowHeight).padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(5.dp)) // the parents' colour-bar slot, kept for alignment
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(4.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
                modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged {
                    if (it.isFocused) {
                        hadFocus = true
                    } else if (hadFocus) {
                        hadFocus = false
                        if (text.isBlank()) onLeftEmpty?.invoke()
                    }
                },
                decorationBox = { inner ->
                    if (text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.add_subtask_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    inner()
                },
            )
            if (text.isNotBlank()) {
                IconButton(onClick = ::submit) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.cd_add_task),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** The trailing expand/collapse control for a parent row — a rotating chevron. */
@Composable
private fun SubtaskExpandButton(expanded: Boolean, onToggle: () -> Unit) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, reducibleSpec(spring()), label = "subtaskExpand")
    IconButton(onClick = onToggle) {
        Icon(
            imageVector = Icons.Rounded.ExpandMore,
            contentDescription = stringResource(
                if (expanded) R.string.cd_collapse_subtasks else R.string.cd_expand_subtasks,
            ),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.rotate(rotation),
        )
    }
}

/** A visual row in a flattened section run: a top-level task, or one of its subtasks. */
private sealed interface ListRow {
    val key: String

    data class Parent(val task: Task, val expandable: Boolean, val expanded: Boolean) : ListRow {
        override val key: String get() = task.occurrenceKey
    }

    data class Sub(val task: Task) : ListRow {
        override val key: String get() = task.occurrenceKey
    }

    /** The inline "add a subtask" row that closes an expanded group. */
    data class AddSub(val parent: Task) : ListRow {
        // Prefixed so it never collides with the task row it belongs to.
        override val key: String get() = "add-${parent.occurrenceKey}"
    }
}

/** Whether [task] can take a subtask from its row: one level deep, and only where it can be written. */
internal fun canAddSubtask(task: Task): Boolean = !task.isReadOnly && !task.isSubtask

/** A parent row's chevron ([canExpand]) and whether its expansion ends in the add row ([showAdd]). */
internal data class ParentFold(val canExpand: Boolean, val showAdd: Boolean)

/**
 * How [task]'s row folds: expandable when it has subtasks, with the add row when
 * [showAddRow] is on. One picked "Add subtask" on ([adding]) gets both regardless.
 * No quick-add into a read-only share: it would never upload.
 */
internal fun parentFold(task: Task, showAddRow: Boolean, adding: Boolean): ParentFold {
    val forced = adding && canAddSubtask(task)
    return ParentFold(
        canExpand = task.subtaskTotal > 0 || forced,
        showAdd = (showAddRow && !task.isReadOnly) || forced,
    )
}

/** A flattened row paired with the grouped-card corners it should render with. */
private data class RenderRow(val row: ListRow, val position: Position)

/**
 * Map independent top/bottom corner choices to a [Position]. `full` = the big
 * outer corner radius (a run's start/end); otherwise the small connecting radius.
 * Letting each edge be chosen on its own lets a subtask group round off (full
 * bottom) while the next top-level task keeps a small top and stays mid-run.
 */
private fun cornerPosition(topFull: Boolean, bottomFull: Boolean): Position = when {
    topFull && bottomFull -> Position.Alone
    topFull -> Position.Top
    bottomFull -> Position.Bottom
    else -> Position.Middle
}

/**
 * One subtask row inside an expanded parent: a full-width grouped-card segment
 * (same tonal surface, corners-from-[position], press-morph as the task rows), so
 * it's part of the same grouped run. The only difference is a leading indent
 * before the checkbox to convey nesting — the card width is preserved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubtaskRow(
    task: Task,
    position: Position,
    lastInRun: Boolean,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> { onToggle(); false }
                SwipeToDismissBoxValue.EndToStart -> { onDelete(); false }
                SwipeToDismissBoxValue.Settled -> false
            }
        },
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val full by animateDpAsState(if (pressed) 36.dp else 22.dp, reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold)), label = "subFullCorner")
    val small by animateDpAsState(if (pressed) 36.dp else 6.dp, reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold)), label = "subSmallCorner")
    val gap = if (lastInRun) Modifier else Modifier.padding(bottom = 2.dp)
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.ignoringEdgeSwipes().fillMaxWidth().padding(horizontal = 16.dp).then(gap),
        backgroundContent = { SwipeBackground(dismissState.dismissDirection, task.isCompleted) },
    ) {
    Surface(
        onClick = onClick,
        shape = cardShape(position, full, small),
        // A step below the parents' surfaceContainerHigh so the subtask group
        // reads as a distinct, recessive tone — the nesting cue alongside shape.
        color = MaterialTheme.colorScheme.surfaceContainer,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = FloretDensity.nestedRowHeight)
                .padding(start = 12.dp, end = 16.dp, top = FloretDensity.nestedRowInset, bottom = FloretDensity.nestedRowInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // No colour bar — that absence (with the grouped nesting) marks the row
            // as a subtask. Reserve the bar's 5dp so the checkbox still lines up
            // with the parent rows' checkboxes rather than indenting.
            Spacer(Modifier.width(5.dp))
            Checkbox(
                checked = task.isCompleted,
                onCheckedChange = { onToggle() },
                enabled = !task.isReadOnly,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = task.title.ifBlank { stringResource(R.string.task_untitled) },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else null,
                color = if (task.isCompleted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
    }
}

/** The colored reveal behind a swiping row: complete on the left, delete on the right. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeBackground(target: SwipeToDismissBoxValue, isCompleted: Boolean) {
    val (color, icon, desc, alignment) = when (target) {
        SwipeToDismissBoxValue.StartToEnd -> SwipeStyle(
            MaterialTheme.colorScheme.primaryContainer,
            Icons.Rounded.Check,
            if (isCompleted) R.string.cd_reopen else R.string.cd_complete,
            Alignment.CenterStart,
        )
        SwipeToDismissBoxValue.EndToStart -> SwipeStyle(
            MaterialTheme.colorScheme.errorContainer,
            Icons.Rounded.Delete,
            R.string.delete,
            Alignment.CenterEnd,
        )
        SwipeToDismissBoxValue.Settled -> SwipeStyle(
            Color.Transparent, Icons.Rounded.Check, R.string.cd_complete, Alignment.CenterStart,
        )
    }
    Surface(color = color, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = alignment) {
            Icon(icon, contentDescription = stringResource(desc))
        }
    }
}

private data class SwipeStyle(
    val color: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val descRes: Int,
    val alignment: Alignment,
)

private fun cardShape(position: Position, full: androidx.compose.ui.unit.Dp, small: androidx.compose.ui.unit.Dp): Shape =
    when (position) {
        Position.Alone -> RoundedCornerShape(full)
        Position.Top -> RoundedCornerShape(topStart = full, topEnd = full, bottomStart = small, bottomEnd = small)
        Position.Middle -> RoundedCornerShape(small)
        Position.Bottom -> RoundedCornerShape(topStart = small, topEnd = small, bottomStart = full, bottomEnd = full)
    }

/** A tappable section header with a count and a chevron that rotates on expand. */
@Composable
private fun CollapsibleSectionHeader(
    label: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, reducibleSpec(spring()), label = "chevron")
    Surface(
        onClick = onToggle,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Clear's 48dp touch target would otherwise push the rows 24dp further down
        // than under a header without it; it takes that room from the padding (#140).
        Row(
            modifier = if (onClear == null) {
                Modifier.padding(start = 28.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
            } else {
                Modifier.padding(start = 28.dp, end = 20.dp, top = 4.dp)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onClear != null) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.clear_completed_action)) }
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(rotation),
            )
        }
    }
}

/**
 * Asks before Clear deletes the [count] completed tasks of a Completed section;
 * [singleList] says they are a list's, else the ones shown.
 */
@Composable
internal fun ClearCompletedDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit, singleList: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.clear_completed_title)) },
        text = { Text(pluralStringResource(if (singleList) R.plurals.clear_completed_body else R.plurals.clear_completed_shown_body, count, count)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onConfirm() }) {
                Text(stringResource(R.string.clear_completed_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/** Icon + message for an empty list — the Calendula agenda-empty pattern. */
@Composable
internal fun EmptyState(text: String, icon: ImageVector = Icons.Rounded.Checklist) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CenteredMessage(text: String, inner: PaddingValues) {
    Box(
        modifier = Modifier.fillMaxSize().padding(inner).padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Sort and tag filter in one place. Stays open while choosing, since several
 * tags can be ticked; back leaves. A task must carry every ticked tag.
 * [upcomingRange] is set only in Upcoming, which then offers how far it reaches.
 * [sort] is this view's own sort; without [onSort] the sort isn't offered.
 */
@Composable
private fun ViewOptionsPicker(
    sort: TaskSort?,
    defaultSort: TaskSort?,
    upcomingRange: UpcomingRange?,
    onUpcomingRange: (UpcomingRange) -> Unit,
    grouping: TaskGrouping,
    groupings: List<TaskGrouping>,
    tags: List<String>,
    selectedTags: Set<String>,
    onSort: ((TaskSort?) -> Unit)?,
    onGrouping: (TaskGrouping) -> Unit,
    onToggleTag: (String) -> Unit,
    onClearTags: () -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenPicker(
        title = stringResource(R.string.view_options_title),
        onDismiss = onDismiss,
        actions = {
            if (selectedTags.isNotEmpty()) {
                TextButton(onClick = onClearTags) { Text(stringResource(R.string.view_filter_clear)) }
            }
        },
    ) {
        if (onSort != null) SortSections(current = sort, default = defaultSort, onSelect = onSort)
        if (upcomingRange != null) {
            Spacer(Modifier.height(8.dp))
            GroupedSectionHeader(stringResource(R.string.upcoming_range_title))
            UpcomingRange.entries.forEachIndexed { index, range ->
                val isSelected = range == upcomingRange
                GroupedRow(
                    title = stringResource(upcomingRangeLabel(range)),
                    position = positionOf(index, UpcomingRange.entries.size),
                    selected = isSelected,
                    trailing = if (isSelected) ({ SelectedCheck() }) else null,
                    onClick = { onUpcomingRange(range) },
                )
            }
            GroupedHint(stringResource(R.string.upcoming_range_hint), style = MaterialTheme.typography.bodySmall)
        }
        if (groupings.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            GroupedSectionHeader(stringResource(R.string.group_title))
        }
        groupings.forEachIndexed { index, option ->
            val isSelected = option == grouping
            val (title, summary) = groupingLabels(option)
            GroupedRow(
                title = stringResource(title),
                summary = stringResource(summary),
                position = positionOf(index, groupings.size),
                selected = isSelected,
                trailing = if (isSelected) ({ SelectedCheck() }) else null,
                onClick = { onGrouping(option) },
            )
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            GroupedSectionHeader(stringResource(R.string.view_filter_tags))
            tags.forEachIndexed { index, tag ->
                val isSelected = tag in selectedTags
                GroupedRow(
                    title = tag,
                    position = positionOf(index, tags.size),
                    selected = isSelected,
                    leading = { Icon(Icons.Rounded.Sell, contentDescription = null) },
                    trailing = if (isSelected) ({ SelectedCheck() }) else null,
                    onClick = { onToggleTag(tag) },
                )
            }
        }
    }
}

@Composable
private fun titleFor(filter: TaskFilter, name: String?): String = when (filter) {
    is TaskFilter.OfList -> name ?: stringResource(R.string.tasks_title)
    is TaskFilter.Saved -> name.orEmpty()
    // Several lists at once only exists for the widget, which never routes here.
    is TaskFilter.OfLists -> error("OfLists has no task-list screen")
    is TaskFilter.Tagged -> filter.tag
    is TaskFilter.Smart -> stringResource(smartListLabel(filter.list))
    is TaskFilter.DueOn -> rememberDayFormat(long = true).format(filter.date, LocalDate.now())
    is TaskFilter.Matching -> filter.title ?: stringResource(R.string.block_source_rules)
}

@Composable
private fun sectionLabel(section: TaskSection): String = stringResource(
    when (section) {
        TaskSection.OVERDUE -> R.string.section_overdue
        TaskSection.TODAY -> R.string.section_today
        TaskSection.UPCOMING -> R.string.section_upcoming
        TaskSection.NO_DATE -> R.string.section_no_date
        TaskSection.LATER -> R.string.section_later
        TaskSection.COMPLETED -> R.string.section_completed
    },
)

@Composable
private fun groupLabel(key: TaskGroupKey, todayStart: kotlin.time.Instant, sharedListNames: Set<String>): String =
    when (key) {
        is TaskGroupKey.Section -> sectionLabel(key.section)
        is TaskGroupKey.Day -> dayLabel(key.date, todayStart)
        is TaskGroupKey.OfPriority -> stringResource(
            when (key.priority) {
                Priority.HIGH -> R.string.group_priority_high
                Priority.MEDIUM -> R.string.group_priority_medium
                Priority.LOW -> R.string.group_priority_low
                Priority.NONE -> R.string.group_priority_none
            },
        )
        is TaskGroupKey.OfList -> {
            val name = key.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.group_list_unnamed)
            val account = key.accountName?.takeIf { key.name in sharedListNames && it.isNotBlank() }
            if (account == null) name else stringResource(R.string.group_list_in_account, name, account)
        }
    }

/** "Tomorrow", else the date in the locale's own order, e.g. "Friday, 21 November"; the year only when it isn't this one. */
@Composable
private fun dayLabel(date: LocalDate, todayStart: kotlin.time.Instant): String {
    val today = remember(todayStart) {
        java.time.Instant.ofEpochMilli(todayStart.toEpochMilliseconds()).atZone(ZoneId.systemDefault()).toLocalDate()
    }
    val format = rememberDayFormat(long = true)
    if (date == today.plusDays(1)) return stringResource(R.string.group_tomorrow)
    return format.format(date, today)
}

private fun groupingLabels(grouping: TaskGrouping): Pair<Int, Int> = when (grouping) {
    TaskGrouping.DUE -> R.string.group_due to R.string.group_due_summary
    TaskGrouping.DAY -> R.string.group_day to R.string.group_day_summary
    TaskGrouping.PRIORITY -> R.string.group_priority to R.string.group_priority_summary
    TaskGrouping.LIST -> R.string.group_list to R.string.group_list_summary
}

@Composable
internal fun priorityLabel(priority: Priority): String = stringResource(
    when (priority) {
        Priority.NONE -> R.string.priority_none
        Priority.LOW -> R.string.priority_low
        Priority.MEDIUM -> R.string.priority_medium
        Priority.HIGH -> R.string.priority_high
    },
)
