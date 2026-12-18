package de.jeanlucmakiola.agendula.ui.lists

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskSearch
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.rows
import de.jeanlucmakiola.agendula.domain.taskFilter
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.quickadd.NewTaskSeed
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddBar
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddReceipt
import de.jeanlucmakiola.agendula.ui.quickadd.QuickAddViewModel
import de.jeanlucmakiola.agendula.ui.common.SearchPill
import de.jeanlucmakiola.agendula.ui.common.SyncPullBox
import de.jeanlucmakiola.agendula.ui.tasklist.ClearCompletedDialog
import de.jeanlucmakiola.agendula.ui.tasklist.EmptyState
import de.jeanlucmakiola.agendula.ui.tasklist.TaskListUiState
import de.jeanlucmakiola.agendula.ui.tasklist.TaskListViewModel
import de.jeanlucmakiola.agendula.ui.tasklist.UndoReceipt
import de.jeanlucmakiola.agendula.ui.tasklist.clearableCompleted
import de.jeanlucmakiola.agendula.ui.tasklist.rememberTaskRows
import de.jeanlucmakiola.agendula.ui.tasklist.taskRows
import de.jeanlucmakiola.agendula.ui.views.ScopeChipRow
import de.jeanlucmakiola.agendula.ui.views.ViewSwitcher
import de.jeanlucmakiola.agendula.ui.views.swipeBetweenViews
import de.jeanlucmakiola.agendula.ui.views.viewName
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.floret.components.FloretMenu
import de.jeanlucmakiola.floret.components.FloretMenuItem
import de.jeanlucmakiola.floret.components.SnackChip
import de.jeanlucmakiola.floret.components.SnackChipHeight
import de.jeanlucmakiola.floret.components.SnackChipMargin
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.rememberReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Home, laid out by the blocks of the active view, each read through the view's
 * scope. The view's name in the top bar switches views and opens the lists and
 * filters; a tile opens its list within the scope, a preview row its task, and
 * the FAB starts a new task. The search action slides open into a field that
 * searches the tasks in the view, with a chip to search every task instead.
 *
 * *Edit layout* in the ⋮ menu, or a long press on a block, turns the blocks into
 * a grid to rearrange, resize, remove, add to and open the settings of.
 */
@Composable
fun ListsScreen(
    onOpenFilter: (TaskFilter, Long?) -> Unit,
    onOpenTask: (Task) -> Unit,
    onNewTask: (NewTaskSeed) -> Unit,
    onOpenSettings: () -> Unit,
    onManageViews: () -> Unit,
    onEditView: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onNewFilter: () -> Unit = {},
    onEditBlockRules: (viewId: Long, blockId: Long) -> Unit = { _, _ -> },
    onEditRules: (initial: Rule?) -> Unit = {},
    rulesResult: BlockSource? = null,
    onRulesResultTaken: () -> Unit = {},
    newTaskSaved: Boolean = false,
    onNewTaskSavedTaken: () -> Unit = {},
    viewModel: ListsViewModel = hiltViewModel(),
    quickAdd: QuickAddViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val quickAddLists by quickAdd.lists.collectAsStateWithLifecycle()
    val quickAddReceipt by quickAdd.receipt.collectAsStateWithLifecycle()
    val syncAvailable by viewModel.syncAvailable.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    // A search in a scoped view starts within the scope; the chip's ✕ widens it.
    var searchEverything by rememberSaveable { mutableStateOf(false) }
    var newList by rememberSaveable { mutableStateOf(false) }
    var listsAndFilters by rememberSaveable { mutableStateOf(false) }
    // The block whose deleted source is being replaced.
    var choosingSourceFor by rememberSaveable { mutableStateOf<Long?>(null) }
    // Adding a block: picking its kind, then its source for a kind that takes one.
    // Plain remember: edit mode and an open block's settings don't outlive the process either.
    var addingBlock by remember { mutableStateOf(false) }
    var addingType by remember { mutableStateOf<BlockType?>(null) }
    // The source picker over an open block's settings.
    var choosingDraftSource by remember { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val editing by viewModel.editingLayout.collectAsStateWithLifecycle()
    val removed by viewModel.removed.collectAsStateWithLifecycle()
    val draft by viewModel.blockDraft.collectAsStateWithLifecycle()
    val destinations by viewModel.destinations.collectAsStateWithLifecycle()
    // ⚠️ Asked when the sheet opens, not when the screen is built. The answer is
    // an OPTIONS against each account's home set, and an account added since —
    // or a server upgraded since — has to be able to appear without a restart.
    val deviceLabel = stringResource(R.string.list_where_device)
    LaunchedEffect(newList) { if (newList) viewModel.refreshDestinations(deviceLabel) }
    val closeSearch = {
        query = ""
        searchActive = false
        searchEverything = false
    }
    val content = state as? ListsUiState.Content
    // With no lists there is nowhere to put a task, so the primary action becomes
    // making one — otherwise a fresh install's FAB opens a form that cannot save.
    val noLists = content?.lists?.isEmpty() == true
    // The sheet closes on save, so a refused write has to report itself here.
    val writeFailure by viewModel.writeFailure.collectAsStateWithLifecycle()
    LaunchedEffect(writeFailure) {
        if (writeFailure != null) {
            delay(4_000)
            viewModel.clearWriteFailure()
        }
    }
    // What a discard of the layout editing would put back, and whether that changes anything.
    val layoutAtStart by viewModel.layoutAtStart.collectAsStateWithLifecycle()
    LaunchedEffect(editing, content?.view?.id) { if (editing) content?.view?.let(viewModel::beginEditing) }
    val layoutChanged = layoutAtStart?.let { start -> start.viewId == content?.view?.id && start.blocks != content.view.blocks } == true
    var confirmDiscard by remember { mutableStateOf(false) }
    // System back closes search, or leaves the layout editor keeping its edits as ✓ does, before leaving the screen.
    BackHandler(enabled = searchActive, onBack = closeSearch)
    BackHandler(enabled = editing, onBack = viewModel::stopEditingLayout)
    LaunchedEffect(editing) { if (editing) closeSearch() }

    // The view's task list block, when it has one: it runs on the task screen's own model.
    val taskBlock = content?.view?.blocks?.lastOrNull { it.type == BlockType.TASK_LIST && it.id !in content.goneSources }
    val taskFilter = taskBlock?.source?.taskFilter
    // Blocks open what they show within the view's scope, unless they ignore it.
    val scopeFor = { block: Block -> content?.view?.takeIf { it.scope != null && !block.ignoreScope }?.id }
    // One model, rebound as the view changes, rather than one kept per view visited. Held
    // whatever the view, so an undo offered in one view stays offered after switching away.
    // It also checks off the tasks of a preview or a recently completed block.
    val homeTaskModel: TaskListViewModel = hiltViewModel(key = "home-task-block")
    val blockModel: TaskListViewModel? = if (content != null && taskBlock != null && taskFilter != null) {
        val scopeViewId = scopeFor(taskBlock)
        val options = taskBlock.options as BlockOptions.TaskList
        LaunchedEffect(taskFilter, scopeViewId, options) {
            homeTaskModel.bind(taskFilter, scopeViewId, withCompleted = options.showCompleted, sort = options.sort)
        }
        homeTaskModel
    } else {
        null
    }
    val undo by homeTaskModel.undo.collectAsStateWithLifecycle()
    // The bar takes the FAB's place; with no list to add to, making one stays the FAB's.
    val quickAddShown = content?.view?.quickAdd == true && !noLists && quickAddLists?.isEmpty() != true && !searchActive && !editing
    // Worked out off the main thread: whether a block shows the task goes through the whole layout.
    val quickAddReceiptToTell by produceState<QuickAddReceipt?>(null, quickAddReceipt, content?.view?.id) {
        val r = quickAddReceipt?.takeIf { it.viewId == content?.view?.id }
        value = if (r is QuickAddReceipt.Added) {
            r.takeUnless { withContext(Dispatchers.Default) { viewModel.shows(r.viewId ?: View.HOME_ID, r.task) } }
        } else {
            r
        }
    }
    // What the bar opened the editor with is a task now.
    LaunchedEffect(newTaskSaved) {
        if (newTaskSaved) {
            quickAdd.onTextChange("")
            onNewTaskSavedTaken()
        }
    }
    // What was typed, and a receipt, are about the view they were made in.
    LaunchedEffect(content?.view?.id) { content?.view?.id?.let(quickAdd::onViewShown) }
    // A new task keeps to the scope the view's task list reads, the view's own when it has none.
    val scopedViewId = if (taskBlock != null) scopeFor(taskBlock) else content?.view?.takeIf { it.scope != null }?.id
    val quickAddScope = content?.scopeRule?.takeUnless { taskBlock?.ignoreScope == true }
    val viewSaveFailed by viewModel.viewSaveFailed.collectAsStateWithLifecycle()
    val actions = BlockActions(
        openFilter = onOpenFilter,
        openTask = onOpenTask,
        toggleDone = homeTaskModel::toggleComplete,
        chooseSource = { choosingSourceFor = it },
        newList = { newList = true },
        newFilter = onNewFilter,
        reorderLists = viewModel::reorderLists,
        scopeFor = scopeFor,
    )

    Scaffold(
        modifier = modifier,
        topBar = {
            if (editing) {
                EditLayoutTopBar(
                    onDiscard = { if (layoutChanged) confirmDiscard = true else viewModel.discardLayoutEdits() },
                    onAdd = { addingBlock = true },
                    onDone = viewModel::stopEditingLayout,
                )
            } else {
                HomeTopBar(
                    viewTitle = content?.view?.let { viewName(it.name, it.id) },
                    views = content?.views.orEmpty(),
                    activeViewId = content?.view?.id,
                    onSwitchView = viewModel::switchView,
                    onListsAndFilters = { listsAndFilters = true },
                    onManageViews = onManageViews,
                    onEditLayout = { content?.view?.id?.let(viewModel::editLayout) },
                    onEditView = { content?.view?.id?.let(onEditView) },
                    searchActive = searchActive,
                    query = query,
                    onQueryChange = { query = it },
                    onToggleSearch = { if (searchActive) closeSearch() else searchActive = true },
                    onOpenSettings = onOpenSettings,
                )
            }
        },
        bottomBar = {
            if (quickAddShown) {
                QuickAddBar(
                    text = quickAdd.text,
                    onTextChange = quickAdd::onTextChange,
                    lists = quickAddLists.orEmpty(),
                    onAdd = { parse -> quickAdd.add(quickAdd.text, parse, quickAddScope, taskFilter, content?.view?.id) },
                    onExpand = { parse ->
                        onNewTask(NewTaskSeed(scopedViewId, taskFilter, parse.title, parse.list?.id, parse.due, fromQuickAdd = true))
                    },
                )
            }
        },
    ) { inner ->
        SyncPullBox(
            available = syncAvailable && !searchActive && !editing,
            syncing = syncing,
            onSync = viewModel::syncAll,
            modifier = Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()),
        ) {
            when (val s = state) {
                ListsUiState.Loading -> Unit // brief; avoids a flash before first emission
                ListsUiState.Failure ->
                    CenteredMessage(stringResource(R.string.lists_failure))
                is ListsUiState.Content -> if (editing) {
                    EditLayoutContent(
                        state = s,
                        onMove = { ids -> viewModel.moveBlocks(s.view.id, ids) },
                        onResize = { block, width -> viewModel.resizeBlock(s.view.id, block.id, width) },
                        onRemove = { block -> viewModel.removeBlock(s.view.id, block) },
                        onOpenSettings = { block -> viewModel.editBlock(s.view.id, block) },
                        onAdd = { addingBlock = true },
                        bottomPadding = inner.calculateBottomPadding() + SnackChipHeight + SnackChipMargin * 2,
                    )
                } else {
                    ListsContent(
                        state = s,
                        actions = actions,
                        onEditScope = { onEditView(s.view.id) },
                        onEditLayout = viewModel::editShownLayout,
                        onClearCompleted = { confirmClear = true },
                        taskBlock = blockModel?.let { model ->
                            taskBlock?.let { block -> TaskBlock(block, taskFilter!!, scopeFor(block), model) }
                        },
                        bottomPadding = inner.calculateBottomPadding() + if (quickAddShown) 16.dp else 96.dp,
                    )
                    // While searching with a non-blank query, results cover the home
                    // content; an empty query leaves the home content visible behind
                    // the open field.
                    if (searchActive) {
                        val scoped = s.view.scope != null && !searchEverything
                        SearchResults(
                            query = query,
                            allTasks = if (scoped) s.scopedTasks else s.allTasks,
                            scope = if (scoped) s.view else null,
                            onDropScope = { searchEverything = true },
                            onOpenTask = { taskId ->
                                closeSearch()
                                onOpenTask(taskId)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (!searchActive && !editing && !quickAddShown && state !is ListsUiState.Loading) {
                IconButton(
                    onClick = {
                        if (noLists) newList = true else onNewTask(NewTaskSeed(scopedViewId, taskFilter))
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 8.dp, top = inner.calculateTopPadding() + 4.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = stringResource(if (noLists) R.string.list_add else R.string.new_task))
                }
            }
            // Anchored beside the add button, at its height — the same receipt placement
            // the task list uses.
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(
                        start = SnackChipMargin,
                        bottom = inner.calculateBottomPadding() + SnackChipMargin,
                    )
                    .height(SnackChipHeight),
                contentAlignment = Alignment.CenterStart,
            ) {
                // One chip: a refused write, else a removed block's undo, else the task block's undo, else a quick add.
                val failure = writeFailure
                val receipt = undo
                val gone = removed
                // An add within the view is only told of when no block shows the task.
                val added = quickAddReceiptToTell
                val quiet = failure == null && !viewSaveFailed && gone == null && receipt == null
                val notShown = (added as? QuickAddReceipt.NotShown)?.takeIf { quiet }
                val addedUnseen = (added as? QuickAddReceipt.Added)?.takeIf { quiet }
                val addFailed = added is QuickAddReceipt.Failed && quiet
                SnackChip(
                    visible = failure != null || viewSaveFailed || gone != null || added != null || receipt != null,
                    message = when {
                        failure != null -> stringResource(listWriteFailureMessage(failure))
                        viewSaveFailed -> stringResource(R.string.view_save_failed)
                        gone != null -> stringResource(R.string.block_removed)
                        notShown != null -> stringResource(R.string.quick_add_not_shown, notShown.listName)
                        addedUnseen != null -> stringResource(R.string.quick_add_added, addedUnseen.listName)
                        addFailed -> stringResource(R.string.edit_save_failed)
                        receipt is UndoReceipt.Completed -> stringResource(R.string.task_completed)
                        else -> stringResource(R.string.task_deleted)
                    },
                    actionLabel = when {
                        failure != null || viewSaveFailed || addFailed || addedUnseen != null -> null
                        notShown != null -> stringResource(R.string.quick_add_open)
                        gone != null || receipt != null -> stringResource(R.string.undo)
                        else -> null
                    },
                    onAction = when {
                        failure != null || viewSaveFailed || addFailed || addedUnseen != null -> null
                        gone != null -> ({ viewModel.undoRemove() })
                        notShown != null -> ({
                            quickAdd.dismissReceipt()
                            onOpenFilter(TaskFilter.OfList(notShown.listId), null)
                        })
                        receipt != null -> ({ homeTaskModel.undo() })
                        else -> null
                    },
                    // A quick add's receipt goes to the list the task landed in.
                    onClick = (notShown?.listId ?: addedUnseen?.task?.listId)?.let { listId ->
                        {
                            quickAdd.dismissReceipt()
                            onOpenFilter(TaskFilter.OfList(listId), null)
                        }
                    },
                )
            }
        }
    }

    if (newList) {
        ListEditorSheet(
            initial = null,
            onSave = viewModel::createList,
            onDismiss = { newList = false },
            destinations = destinations,
        )
    }

    if (listsAndFilters && content != null) {
        SourcePicker(
            title = stringResource(R.string.view_lists_and_filters),
            state = content,
            withSmartLists = false,
            onPick = { source -> source.taskFilter?.let { onOpenFilter(it, null) } },
            onDismiss = { listsAndFilters = false },
            onNewList = { newList = true },
            onNewFilter = onNewFilter,
        )
    }

    val choosingBlock = choosingSourceFor?.let { id -> content?.view?.blocks?.firstOrNull { it.id == id } }
    if (choosingBlock != null && content != null) {
        SourcePicker(
            title = stringResource(R.string.view_choose_source),
            state = content,
            withSmartLists = true,
            // Completed is all done; there is nothing for a progress ring to show.
            withCompletedList = choosingBlock.type != BlockType.PROGRESS,
            onPick = { source -> viewModel.chooseSource(content.view.id, choosingBlock.id, source) },
            onDismiss = { choosingSourceFor = null },
            // Every block that takes a source can show custom rules.
            onCustomRules = { onEditBlockRules(content.view.id, choosingBlock.id) },
        )
    }

    if (confirmClear) {
        val blockState = homeTaskModel.state.collectAsStateWithLifecycle().value as? TaskListUiState.Content
        ClearCompletedDialog(
            count = blockState?.clearableCompleted()?.size ?: 0,
            onConfirm = homeTaskModel::clearCompleted,
            onDismiss = { confirmClear = false },
        )
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text(stringResource(R.string.edit_layout_discard_title)) },
            text = { Text(stringResource(R.string.edit_layout_discard_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; viewModel.discardLayoutEdits() }) {
                    Text(stringResource(R.string.edit_layout_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }

    // Custom rules come back from their editor for the block being added, or the settings open;
    // taken also outside edit mode, which a process restarted meanwhile has left.
    LaunchedEffect(rulesResult) {
        val source = rulesResult ?: return@LaunchedEffect
        viewModel.takeRulesResult(source)
        onRulesResultTaken()
    }
    if (content == null || !editing) return
    if (addingBlock) {
        AddBlockPicker(
            blocks = content.view.blocks,
            onPick = { type ->
                if (type.takesSource) addingType = type else viewModel.addBlock(content.view.id, type, null)
            },
            onDismiss = { addingBlock = false },
        )
    }
    addingType?.let { type ->
        SourcePicker(
            title = stringResource(R.string.block_source_title),
            state = content,
            withSmartLists = true,
            withCompletedList = type != BlockType.PROGRESS,
            onPick = { source -> viewModel.addBlock(content.view.id, type, source) },
            onDismiss = { addingType = null },
            onCustomRules = {
                viewModel.awaitRulesFor(RulesRequest.Add(content.view.id, type))
                onEditRules(null)
            },
        )
    }
    val open = draft?.takeIf { it.viewId == content.view.id }
    if (open != null) {
        BlockSettings(
            block = open.block,
            state = content,
            onChange = viewModel::updateDraft,
            onChooseSource = { choosingDraftSource = true },
            onSave = viewModel::saveDraft,
            // Undo brings back the block as stored, not with these unsaved settings.
            onRemove = {
                val stored = content.view.blocks.firstOrNull { it.id == open.block.id } ?: open.block
                viewModel.removeBlock(content.view.id, stored)
            },
            onDismiss = viewModel::closeDraft,
        )
        if (choosingDraftSource) {
            SourcePicker(
                title = stringResource(R.string.block_source_title),
                state = content,
                withSmartLists = true,
                withCompletedList = open.block.type != BlockType.PROGRESS,
                onPick = { source -> viewModel.updateDraft { it.copy(source = source) } },
                onDismiss = { choosingDraftSource = false },
                onCustomRules = {
                    viewModel.awaitRulesFor(RulesRequest.Draft)
                    onEditRules((open.block.source as? BlockSource.Rules)?.rule)
                },
            )
        }
    }
}

/**
 * Wording for a refused list write.
 *
 * Shared with the task list, which offers the same edit from the other side —
 * one refusal should not read differently depending on where it was asked for.
 */
internal fun listWriteFailureMessage(failure: ListWriteFailure): Int = when (failure) {
    ListWriteFailure.SAVE -> R.string.list_save_failed
    ListWriteFailure.DELETE -> R.string.list_delete_failed
    ListWriteFailure.SERVER_REFUSED -> R.string.list_save_failed_server
    ListWriteFailure.OFFLINE -> R.string.list_save_failed_offline
    ListWriteFailure.READ_ONLY -> R.string.list_save_failed_read_only
    ListWriteFailure.UNSUPPORTED -> R.string.list_save_failed_unsupported
    ListWriteFailure.ACCOUNT_HOME -> R.string.list_delete_failed_account_home
}

/** A view's task list block and the task screen model behind it. */
private class TaskBlock(val block: Block, val filter: TaskFilter, val scopeViewId: Long?, val model: TaskListViewModel)

/** The view's blocks, row by row; a long press on one opens the layout editor. */
@Composable
private fun ListsContent(
    state: ListsUiState.Content,
    actions: BlockActions,
    onEditScope: () -> Unit,
    onEditLayout: () -> Unit,
    onClearCompleted: () -> Unit,
    taskBlock: TaskBlock?,
    bottomPadding: Dp,
) {
    // Lists get drag handles only while reordering, so the home screen stays calm.
    // Holds the id of the lists block being reordered.
    var reordering by rememberSaveable { mutableStateOf<Long?>(null) }
    val haptics = LocalHapticFeedback.current
    val longPress = Modifier.onLongPressOver(haptics, onEditLayout)
    val blocks = state.view.blocks
    val rows = remember(blocks) { blocks.rows() }
    // The shared model still holds the last view's rows until it is rebound: show none until then.
    val blockState = (taskBlock?.model?.state?.collectAsStateWithLifecycle()?.value as? TaskListUiState.Content)
        ?.takeIf { it.filter == taskBlock.filter && it.scope?.viewId == taskBlock.scopeViewId }
    val taskOptions = taskBlock?.block?.options as? BlockOptions.TaskList
    val taskRows = if (taskBlock != null && blockState != null) {
        rememberTaskRows(
            blockState,
            taskBlock.filter,
            taskBlock.model,
            onClearCompleted = onClearCompleted.takeIf { blockState.clearableCompleted().isNotEmpty() },
            expansionKey = state.view.id,
            inlineDone = taskOptions?.inlineDone != false,
        )
    } else {
        null
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottomPadding),
    ) {
        item(key = "dashboard") {
            HomeDashboard(
                groups = state.sections.groups,
                filters = state.sections.filters,
                actions = actions,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (state.scopeListsGone) {
            item(key = "scope-gone") {
                Notice(
                    text = stringResource(R.string.view_scope_list_gone),
                    action = stringResource(R.string.view_edit_scope),
                    onAction = onEditScope,
                )
            }
        }
        rows.forEachIndexed { rowIndex, row ->
            val block = row.first()
            if (block.type in TILES) {
                item(key = "row-${block.id}") {
                    // A full tile stands alone, as the Today hero always has; half ones share a row.
                    if (row.size == 1 && block.width == BlockWidth.FULL) {
                        // Only a hero heading the view sits flush under the top bar.
                        val gap = if (block.type == BlockType.PROGRESS && rowIndex == 0) 0.dp else FloretDensity.tileGap
                        Tile(block, state, actions, longPress.fillMaxWidth().padding(horizontal = 16.dp).padding(top = gap))
                    } else {
                        HalfRow(row, state, actions, longPress)
                    }
                }
                return@forEachIndexed
            }
            if (block.type == BlockType.TASK_LIST) {
                // Tiles bring their gap above, not below; the tasks under them need one of their own.
                if (rowIndex > 0 && rows[rowIndex - 1].first().type in TILES) {
                    item(key = "${block.id}-gap") { Spacer(Modifier.height(FloretDensity.tileGap)) }
                }
                if (block.id in state.goneSources) {
                    item(key = "${block.id}-gone") { BlockBody(block, state, actions, editing = false) }
                } else if (taskBlock?.block?.id == block.id && taskRows != null && blockState != null) {
                    if (blockState.tasks.isEmpty()) {
                        item(key = "${block.id}-empty") { EmptyState(stringResource(R.string.task_list_empty)) }
                    }
                    taskRows(
                        rows = taskRows,
                        onOpenTask = actions.openTask,
                        onRequestDelete = taskBlock.model::requestDelete,
                        viewModel = taskBlock.model,
                        keyPrefix = "${block.id}-",
                    )
                }
                return@forEachIndexed
            }
            if (block.type in BROWSE && block.id !in state.goneSources) {
                // A long press on a list being dragged into place is the drag's.
                val reorderingThis = reordering == block.id
                browseBlock(
                    block = block,
                    state = state,
                    actions = actions,
                    reorderingLists = reorderingThis,
                    onToggleReorderLists = { reordering = if (reorderingThis) null else block.id },
                    rowModifier = if (reorderingThis) Modifier else longPress,
                )
                return@forEachIndexed
            }
            item(key = "block-${block.id}") {
                androidx.compose.foundation.layout.Column(longPress) {
                    BlockBody(
                        block = block,
                        state = state,
                        actions = actions,
                        editing = false,
                        reorderingLists = reordering == block.id,
                        onToggleReorderLists = { reordering = if (reordering == block.id) null else block.id },
                    )
                }
            }
        }
    }
}

/** The blocks that browse the lists, tags and filters, a lazy row per item. */
private val BROWSE = setOf(BlockType.LISTS, BlockType.TAGS, BlockType.FILTERS)

/** A row of tiles: two half blocks side by side, or one with an empty half beside it. */
@Composable
private fun HalfRow(row: List<Block>, state: ListsUiState.Content, actions: BlockActions, longPress: Modifier) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = FloretDensity.tileGap),
        horizontalArrangement = Arrangement.spacedBy(FloretDensity.tileGap),
    ) {
        row.forEach { Tile(it, state, actions, longPress.weight(1f)) }
        if (row.size == 1 && row.single().width == BlockWidth.HALF) Spacer(Modifier.weight(1f))
    }
}

/**
 * The home top bar: the view switcher at the start, then search, settings and
 * the ⋮ menu (*Edit layout*, *Edit view*) at the end. Swiping the bar sideways
 * steps to the previous or next view. Tapping search unfurls a
 * pill to its left (the field grows out from the icon's side, over the
 * switcher) while the search icon stays put, so no action moves.
 */
@Composable
private fun HomeTopBar(
    viewTitle: String?,
    views: List<View>,
    activeViewId: Long?,
    onSwitchView: (Long) -> Unit,
    onListsAndFilters: () -> Unit,
    onManageViews: () -> Unit,
    onEditLayout: () -> Unit,
    onEditView: () -> Unit,
    searchActive: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val titleShift = remember { Animatable(0f) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .swipeBetweenViews(views, activeViewId, onSwitchView, titleShift, enabled = !searchActive && viewTitle != null)
                .height(72.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!searchActive && viewTitle != null) {
                // Takes its whole share, so what the switcher leaves over isn't left at the bar's end.
                Box(Modifier.weight(1f)) {
                    ViewSwitcher(
                        title = viewTitle,
                        views = views,
                        activeViewId = activeViewId,
                        onSwitchView = onSwitchView,
                        onListsAndFilters = onListsAndFilters,
                        onManageViews = onManageViews,
                        shift = { titleShift.value },
                    )
                }
            }
            // Search occupies the flexible space left of settings. Pulled into its
            // own composable so AnimatedVisibility resolves to the plain overload —
            // a RowScope receiver in here would make that call ambiguous.
            SearchSlot(
                searchActive = searchActive,
                query = query,
                onQueryChange = onQueryChange,
                onToggleSearch = onToggleSearch,
                modifier = Modifier.weight(1f),
            )
            ActionButton(
                shape = ActionShapes.Settings,
                icon = Icons.Rounded.Settings,
                contentDescription = stringResource(R.string.settings_title),
                onClick = onOpenSettings,
                modifier = Modifier.padding(start = 8.dp),
                size = 48.dp,
                iconSize = 26.dp,
                spinIcon = true,
            )
            Box {
                ActionButton(
                    shape = ActionShapes.More,
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(R.string.more_options),
                    onClick = { menuOpen = true },
                    size = 48.dp,
                )
                FloretMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    FloretMenuItem(stringResource(R.string.view_edit_layout), Icons.Rounded.Dashboard, onClick = onEditLayout),
                    FloretMenuItem(stringResource(R.string.view_edit_title), Icons.Rounded.Tune, onClick = onEditView),
                )
            }
        }
    }
}

/**
 * The search action and the field it unfurls. The magnifier is pinned to the end
 * (right) of this slot and never moves; tapping it toggles search. When active a
 * pill expands leftward from it ([expandHorizontally] anchored at the end) holding
 * the query field, so the icon reads as the bar's fixed trailing icon.
 */
@Composable
private fun SearchSlot(
    searchActive: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    onToggleSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Under reduced motion the pill fades in place instead of unfurling.
    val reduced = rememberReduceMotion()
    Box(modifier = modifier, contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(
            visible = searchActive,
            enter = if (reduced) {
                fadeIn(tween(280))
            } else {
                expandHorizontally(tween(300), expandFrom = Alignment.End) + fadeIn(tween(280))
            },
            exit = if (reduced) {
                fadeOut(tween(140))
            } else {
                shrinkHorizontally(tween(220), shrinkTowards = Alignment.End) + fadeOut(tween(140))
            },
        ) {
            SearchPill(
                query = query,
                onQueryChange = onQueryChange,
                placeholder = stringResource(R.string.home_search_hint),
                modifier = Modifier.fillMaxWidth(),
                capitalization = KeyboardCapitalization.None,
                trailingReserve = 48.dp,
            )
        }
        // Always on top, at the end — the bar's fixed search icon and toggle.
        ActionButton(
            shape = ActionShapes.Search,
            icon = Icons.Rounded.Search,
            contentDescription = stringResource(R.string.home_search_hint),
            onClick = onToggleSearch,
            size = 48.dp,
            iconSize = 26.dp,
        )
    }
}

/**
 * Search results overlaying the home content: tasks whose title matches the query,
 * across [allTasks] (completed included), open ones first. Within a view's
 * [scope] a chip says so, and its ✕ ([onDropScope]) searches every task. A blank
 * query renders nothing so the home content shows through behind the open field.
 */
@Composable
private fun SearchResults(
    query: String,
    allTasks: List<Task>,
    scope: View?,
    onDropScope: () -> Unit,
    onOpenTask: (Task) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (query.isBlank()) return
    val results = remember(query, allTasks) {
        val q = query.trim()
        TaskSearch.currentOccurrences(allTasks.filter { TaskSearch.matches(it, q) })
            .sortedWith(compareBy({ it.isCompleted }, { it.title.lowercase() }))
    }
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
        // The last result scrolls clear of the navigation bar and the keyboard.
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (scope != null) {
                item(key = "scope") {
                    ScopeChipRow(viewName(scope.name, scope.id), scope.icon, onDrop = onDropScope)
                }
            }
            if (results.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                        Text(
                            text = stringResource(R.string.home_search_empty, query.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(results, key = { it.occurrenceKey }) { task ->
                UpcomingRow(task = task, onClick = { onOpenTask(task) })
            }
            item(key = "bottom-inset") {
                Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.union(WindowInsets.ime)))
            }
        }
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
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
