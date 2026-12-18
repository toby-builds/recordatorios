package de.jeanlucmakiola.agendula.ui.navigation

import android.annotation.SuppressLint
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.ui.avisos.AvisosHome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.domain.smartListNamed
import de.jeanlucmakiola.agendula.domain.Task
import kotlin.time.Instant
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.ui.detail.TaskDetailScreen
import de.jeanlucmakiola.agendula.ui.detail.TaskDetailViewModel
import de.jeanlucmakiola.agendula.ui.edit.TaskEditScreen
import de.jeanlucmakiola.agendula.ui.edit.TaskEditViewModel
import de.jeanlucmakiola.agendula.ui.filters.FilterEditScreen
import de.jeanlucmakiola.agendula.ui.filters.FilterEditViewModel
import de.jeanlucmakiola.agendula.ui.filters.RuleEditResult
import de.jeanlucmakiola.agendula.ui.filters.RuleEditScreen
import de.jeanlucmakiola.agendula.ui.filters.RuleEditViewModel
import de.jeanlucmakiola.agendula.ui.filters.RulePurpose
import de.jeanlucmakiola.agendula.ui.lists.ListsScreen
import de.jeanlucmakiola.agendula.ui.quickadd.NEW_TASK_SAVED
import de.jeanlucmakiola.agendula.ui.quickadd.NewTaskSeed
import de.jeanlucmakiola.agendula.ui.settings.SettingsScreen
import de.jeanlucmakiola.agendula.ui.tasklist.TaskListScreen
import de.jeanlucmakiola.agendula.ui.tasklist.TaskListViewModel
import de.jeanlucmakiola.agendula.ui.views.EditViewScreen
import de.jeanlucmakiola.agendula.ui.views.EditViewViewModel
import de.jeanlucmakiola.agendula.ui.views.ManageViewsScreen
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.floret.identity.predictiveBackExit

/**
 * The single in-app back stack: lists → task list → detail / edit.
 *
 * Each destination resolves its own Hilt [androidx.lifecycle.ViewModel] and
 * feeds it the route arguments through that VM's `bind(...)` method (the VMs
 * were built render-only in M1 and take their input this way rather than from a
 * `SavedStateHandle`). Screens receive plain navigation lambdas so they stay
 * unaware of the nav library.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AgendulaNavHost(
    modifier: Modifier = Modifier,
    navRequest: NavRequest? = null,
    onNavRequestConsumed: () -> Unit = {},
    onReturnHome: () -> Unit = {},
) {
    val nav = rememberNavController()
    // The entry a widget, tile, shortcut or share opened; closing it leaves the app (#93).
    var returnHomeEntry by rememberSaveable { mutableStateOf<String?>(null) }
    // No public API exposes the whole back stack, and visibleEntries drops an entry covered by another.
    @SuppressLint("RestrictedApi")
    val backStack by nav.currentBackStack.collectAsState()
    LaunchedEffect(backStack, returnHomeEntry) {
        val id = returnHomeEntry ?: return@LaunchedEffect
        if (backStack.none { it.id == id }) {
            returnHomeEntry = null
            onReturnHome()
        }
    }

    LaunchedEffect(navRequest) {
        val startOverOther = (navRequest as? NavRequest.OpenList)?.overHomeOnly == true ||
            (navRequest as? NavRequest.OpenFilter)?.overHomeOnly == true
        // The start screen opens over home only, never over a screen opened while it was worked out.
        if (startOverOther && nav.currentDestination?.route != Dest.LISTS) {
            onNavRequestConsumed()
            return@LaunchedEffect
        }
        when (navRequest) {
            null -> return@LaunchedEffect
            is NavRequest.OpenTask ->
                nav.navigate(Dest.TaskDetail.build(navRequest.taskId, navRequest.occurrenceStart))
            NavRequest.OpenAccounts ->
                nav.navigate(Dest.Settings.build(Dest.Settings.SECTION_ACCOUNTS)) { launchSingleTop = true }
            NavRequest.OpenBackup ->
                nav.navigate(Dest.Settings.build(Dest.Settings.SECTION_BACKUP)) { launchSingleTop = true }
            is NavRequest.OpenAccount ->
                nav.navigate(Dest.Settings.buildAccount(navRequest.accountId)) { launchSingleTop = true }
            is NavRequest.NewTask ->
                nav.navigate(
                    Dest.TaskEdit.buildNew(
                        presetListId = navRequest.listId,
                        title = navRequest.title,
                        filterId = navRequest.filterId,
                        smartList = navRequest.smartList,
                    ),
                )
            is NavRequest.OpenSmart -> nav.navigate(Dest.TaskList.build(TaskFilter.Smart(navRequest.list))) {
                launchSingleTop = true
            }
            is NavRequest.OpenList -> nav.navigate(Dest.TaskList.build(TaskFilter.OfList(navRequest.listId))) {
                launchSingleTop = true
            }
            is NavRequest.OpenFilter -> nav.navigate(Dest.TaskList.build(TaskFilter.Saved(navRequest.filterId))) {
                launchSingleTop = true
            }
            // The view was switched to as the request arrived. Home is uncovered unless
            // a form is open, whose draft that would throw away; then the view waits below it.
            is NavRequest.OpenView -> if (nav.currentDestination?.route !in FORMS) {
                nav.popBackStack(Dest.LISTS, inclusive = false)
            }
        }
        val returnHome = (navRequest as? NavRequest.NewTask)?.returnHome == true ||
            (navRequest as? NavRequest.OpenTask)?.returnHome == true
        returnHomeEntry = if (returnHome) nav.currentBackStackEntry?.id else null
        onNavRequestConsumed()
    }

    val slideSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val overlayExit = predictiveBackExit()

    val currentEntry by nav.currentBackStackEntryAsState()
    val currentRoute = currentEntry?.destination?.route
    val currentSmart = currentEntry?.arguments?.getString(Dest.TaskList.ARG_SMART)
    Box(modifier = modifier.fillMaxSize()) {
    NavHost(
        navController = nav,
        startDestination = Dest.LISTS,
        modifier = Modifier.fillMaxSize(),
        // Calendula's overlay motion. NavHost's own back handler seeks the exit
        // over the previous screen, so destinations don't add a preview of their own.
        enterTransition = { slideInHorizontally(slideSpec) { it } + fadeIn() },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { overlayExit },
    ) {
        composable(Dest.LISTS) { entry ->
            // Custom rules handed back by the rule editor, for a block being added or set up.
            val rulesResult by entry.savedStateHandle.getStateFlow<String?>(RuleEditResult.KEY, null).collectAsStateWithLifecycle()
            val newTaskSaved by entry.savedStateHandle.getStateFlow(NEW_TASK_SAVED, false).collectAsStateWithLifecycle()
            // El inicio es el de la app vieja (el del vídeo). El resto de pantallas siguen ahí.
            AvisosHome(
                onOpenSettings = { nav.navigate(Dest.SETTINGS) },
                onEditar = { taskId -> nav.navigate(Dest.TaskEdit.buildEdit(taskId)) },
            )
            if (false) ReadableWidth {
                ListsScreen(
                    onOpenFilter = { filter, scopeViewId -> nav.navigate(Dest.TaskList.build(filter, scopeViewId)) },
                    onOpenTask = { task -> nav.navigate(task.detailRoute()) },
                    // The view's scope presets the task; its task list block's source adds its own presets.
                    onNewTask = { seed -> nav.navigate(seed.route()) },
                    onNewFilter = { nav.navigate(Dest.FilterEdit.build()) },
                    onOpenSettings = { nav.navigate(Dest.SETTINGS) },
                    onManageViews = { nav.navigate(Dest.MANAGE_VIEWS) },
                    onEditView = { id -> nav.navigate(Dest.EditView.build(id)) },
                    onEditBlockRules = { viewId, blockId -> nav.navigate(Dest.RuleEdit.forBlock(viewId, blockId)) },
                    onEditRules = { initial -> nav.navigate(Dest.RuleEdit.forResult(RulePurpose.SOURCE, initial)) },
                    rulesResult = rulesResult?.let(RuleEditResult::decode)?.source,
                    onRulesResultTaken = { entry.savedStateHandle.remove<String>(RuleEditResult.KEY) },
                    newTaskSaved = newTaskSaved,
                    onNewTaskSavedTaken = { entry.savedStateHandle.remove<Boolean>(NEW_TASK_SAVED) },
                )
            }
            // Las variables del bloque de arriba quedan sin uso al cambiarse el inicio.
            @Suppress("UNUSED_VARIABLE", "UNUSED_EXPRESSION")
            val sinUso = rulesResult to newTaskSaved
        }

        composable(Dest.MANAGE_VIEWS) {
            ReadableWidth {
                ManageViewsScreen(
                    onBack = { nav.popBackStack() },
                    onEditView = { id -> nav.navigate(Dest.EditView.build(id)) },
                )
            }
        }

        composable(Dest.EditView.route, arguments = Dest.EditView.arguments) { entry ->
            val viewId = entry.arguments?.getLong(Dest.EditView.ARG_VIEW_ID) ?: View.HOME_ID
            val vm: EditViewViewModel = hiltViewModel()
            LaunchedEffect(viewId) { vm.bind(viewId) }
            // The scope edited in the rule editor, handed back once the view has loaded.
            val scopeResult by entry.savedStateHandle.getStateFlow<String?>(RuleEditResult.KEY, null).collectAsStateWithLifecycle()
            val loaded by vm.draft.collectAsStateWithLifecycle()
            LaunchedEffect(scopeResult, loaded != null) {
                val result = scopeResult ?: return@LaunchedEffect
                if (loaded == null) return@LaunchedEffect
                (RuleEditResult.decode(result) as? RuleEditResult.Rules)?.let { vm.setScope(it.rule) }
                entry.savedStateHandle.remove<String>(RuleEditResult.KEY)
            }
            ReadableWidth {
                EditViewScreen(
                    viewModel = vm,
                    onEditScope = { scope -> nav.navigate(Dest.RuleEdit.forResult(RulePurpose.SCOPE, scope)) },
                    onBack = { nav.popBackStack() },
                    // Home shows the view with its layout open, under whatever led here; not if
                    // another screen was opened from here while the view saved.
                    onEditLayout = { if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack(Dest.LISTS, inclusive = false) },
                )
            }
        }

        composable(Dest.RuleEdit.route, arguments = Dest.RuleEdit.arguments) { entry ->
            val args = entry.arguments
            val purpose = Dest.RuleEdit.purposeOf(args?.getString(Dest.RuleEdit.ARG_PURPOSE))
            val target = Dest.RuleEdit.targetOf(
                viewId = args?.getLong(Dest.RuleEdit.ARG_VIEW_ID) ?: Dest.NO_ID,
                blockId = args?.getLong(Dest.RuleEdit.ARG_BLOCK_ID) ?: Dest.NO_ID,
                rule = args?.getString(Dest.RuleEdit.ARG_RULE),
            )
            val vm: RuleEditViewModel = hiltViewModel()
            LaunchedEffect(target) { vm.bind(target, purpose) }
            ReadableWidth {
                RuleEditScreen(
                    viewModel = vm,
                    purpose = purpose,
                    onDone = { result ->
                        // Only while this editor is still the screen shown; the user may have left it.
                        if (nav.currentBackStackEntry?.id == entry.id) {
                            if (result != null) nav.previousBackStackEntry?.savedStateHandle?.set(RuleEditResult.KEY, result.encode())
                            nav.popBackStack()
                        }
                    },
                    onBack = { nav.popBackStack() },
                )
            }
        }

        composable(Dest.Settings.route, arguments = Dest.Settings.arguments) { entry ->
            ReadableWidth {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    initialSection = entry.arguments?.getString(Dest.Settings.ARG_SECTION),
                    initialAccountId = entry.arguments?.getLong(Dest.Settings.ARG_ACCOUNT)?.takeIf { it != Dest.NO_ID },
                )
            }
        }

        composable(Dest.TaskList.route, arguments = Dest.TaskList.arguments) { entry ->
            val args = entry.arguments
            val filter = Dest.TaskList.filterOf(
                smart = args?.getString(Dest.TaskList.ARG_SMART),
                listId = args?.getLong(Dest.TaskList.ARG_LIST_ID) ?: Dest.NO_ID,
                tag = args?.getString(Dest.TaskList.ARG_TAG),
                filterId = args?.getLong(Dest.TaskList.ARG_FILTER_ID) ?: Dest.NO_ID,
                day = args?.getString(Dest.TaskList.ARG_DAY),
                rule = args?.getString(Dest.TaskList.ARG_RULE),
                title = args?.getString(Dest.TaskList.ARG_TITLE),
            )
            val scopeViewId = args?.getLong(Dest.TaskList.ARG_VIEW)?.takeIf { it != Dest.NO_ID }
            val vm: TaskListViewModel = hiltViewModel()
            LaunchedEffect(filter, scopeViewId) { vm.bind(filter, scopeViewId) }
            val newTaskSaved by entry.savedStateHandle.getStateFlow(NEW_TASK_SAVED, false).collectAsStateWithLifecycle()

            val taskList: @Composable (onOpenTask: (Task) -> Unit, detailShown: Boolean) -> Unit = { onOpenTask, detailShown ->
                TaskListScreen(
                    filter = filter,
                    viewModel = vm,
                    onOpenTask = onOpenTask,
                    onNewTask = { seed -> nav.navigate(seed.copy(preset = filter).route()) },
                    onEditFilter = { id -> nav.navigate(Dest.FilterEdit.build(id)) },
                    onOpenList = { id -> nav.navigate(Dest.TaskList.build(TaskFilter.OfList(id))) },
                    // The new view shows on home, so the screen it was pinned from goes.
                    // Only while this screen is still the one shown; the user may have moved on.
                    onPinned = {
                        if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack(Dest.LISTS, inclusive = false)
                    },
                    onBack = { nav.popBackStack() },
                    backClosesSearch = !detailShown,
                    newTaskSaved = newTaskSaved,
                    onNewTaskSavedTaken = { entry.savedStateHandle.remove<Boolean>(NEW_TASK_SAVED) },
                )
            }
            BoxWithConstraints {
                if (maxWidth >= LIST_DETAIL_MIN_WIDTH) {
                    TaskListDetailPanes(list = taskList, onEdit = { task -> nav.navigate(task.editRoute()) })
                } else {
                    ReadableWidth { taskList({ task -> nav.navigate(task.detailRoute()) }, false) }
                }
            }
        }

        composable(Dest.FilterEdit.route, arguments = Dest.FilterEdit.arguments) { entry ->
            val filterId = entry.arguments?.getLong(Dest.FilterEdit.ARG_FILTER_ID)?.takeIf { it != Dest.NO_ID }
            val vm: FilterEditViewModel = hiltViewModel()
            LaunchedEffect(filterId) { vm.bind(filterId) }

            ReadableWidth {
                FilterEditScreen(
                    viewModel = vm,
                    isNew = filterId == null,
                    onSaved = { id ->
                        // A different id means the edited filter was gone and a new one was made.
                        if (id != filterId) {
                            // A new filter opens straight away, with the editor off the stack.
                            nav.navigate(Dest.TaskList.build(TaskFilter.Saved(id))) {
                                popUpTo(Dest.FilterEdit.route) { inclusive = true }
                            }
                        } else {
                            nav.popBackStack()
                        }
                    },
                    onDeleted = { nav.popBackStack(Dest.LISTS, inclusive = false) },
                    onBack = { nav.popBackStack() },
                )
            }
        }

        composable(Dest.TaskDetail.route, arguments = Dest.TaskDetail.arguments) { entry ->
            val taskId = entry.arguments?.getLong(Dest.TaskDetail.ARG_TASK_ID) ?: Dest.NO_ID
            val occurrence = entry.arguments?.getLong(Dest.TaskDetail.ARG_OCC)?.takeIf { it != Dest.NO_ID }
            val vm: TaskDetailViewModel = hiltViewModel()
            LaunchedEffect(taskId, occurrence) { vm.bind(taskId, occurrence?.let(Instant::fromEpochMilliseconds)) }

            ReadableWidth {
                TaskDetailScreen(
                    viewModel = vm,
                    onEdit = { task -> nav.navigate(task.editRoute()) },
                    onDeleted = { nav.popBackStack() },
                    onBack = { nav.popBackStack() },
                    // A subtask opens its own detail — another entry on the stack, with
                    // its own VM bound to that id (it may have children of its own).
                    onOpenTask = { subtask -> nav.navigate(subtask.detailRoute()) },
                    onDuplicated = { id -> nav.navigate(Dest.TaskDetail.build(id)) },
                )
            }
        }

        composable(Dest.TaskEdit.route, arguments = Dest.TaskEdit.arguments) { entry ->
            val args = entry.arguments
            val taskId = args?.getLong(Dest.TaskEdit.ARG_TASK_ID) ?: Dest.NO_ID
            val presetListId = args?.getLong(Dest.TaskEdit.ARG_PRESET_LIST_ID) ?: Dest.NO_ID
            val parentId = args?.getLong(Dest.TaskEdit.ARG_PARENT_ID) ?: Dest.NO_ID
            val occurrence = args?.getLong(Dest.TaskEdit.ARG_OCCURRENCE)?.takeIf { it != Dest.NO_ID }
            val title = args?.getString(Dest.TaskEdit.ARG_TITLE)
            val tags = Dest.TaskEdit.tagsOf(args?.getString(Dest.TaskEdit.ARG_TAG))
            val fromQuickAdd = args?.getBoolean(Dest.TaskEdit.ARG_FROM_QUICK_ADD) == true
            val filterId = args?.getLong(Dest.TaskEdit.ARG_FILTER_ID)?.takeIf { it != Dest.NO_ID }
            val smartList = smartListNamed(args?.getString(Dest.TaskEdit.ARG_SMART_LIST))
            val presetRule = args?.getString(Dest.TaskEdit.ARG_RULE)?.let { runCatching { Dest.TaskList.ruleOf(it) }.getOrNull() }
            val presetDue = args?.getString(Dest.TaskEdit.ARG_DUE)?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            val presetDueTime = args?.getString(Dest.TaskEdit.ARG_DUE_TIME)?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
            val scopeViewId = args?.getLong(Dest.TaskEdit.ARG_VIEW)?.takeIf { it != Dest.NO_ID }
            val vm: TaskEditViewModel = hiltViewModel()
            LaunchedEffect(taskId, presetListId, parentId) {
                if (taskId != Dest.NO_ID) {
                    vm.bindEdit(taskId, occurrence?.let(Instant::fromEpochMilliseconds))
                } else {
                    vm.bindNew(
                        presetListId = presetListId.takeIf { it != Dest.NO_ID },
                        parentId = parentId.takeIf { it != Dest.NO_ID },
                        initialTitle = title,
                        presetTags = tags,
                        presetFilterId = filterId,
                        presetSmartList = smartList,
                        presetDueDate = presetDue,
                        presetRule = presetRule,
                        scopeViewId = scopeViewId,
                        presetDueTime = presetDueTime,
                    )
                }
            }

            ReadableWidth {
                TaskEditScreen(
                    viewModel = vm,
                    onSaved = {
                        if (fromQuickAdd) nav.previousBackStackEntry?.savedStateHandle?.set(NEW_TASK_SAVED, true)
                        nav.popBackStack()
                    },
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
    }
}

/** The editor for a new task as [NewTaskSeed] has it; what it was typed into presets it too. */
private fun NewTaskSeed.route(): String = Dest.TaskEdit.buildNew(
    presetListId = listId ?: (preset as? TaskFilter.OfList)?.listId,
    title = title,
    tag = (preset as? TaskFilter.Tagged)?.tag,
    filterId = (preset as? TaskFilter.Saved)?.id,
    smartList = (preset as? TaskFilter.Smart)?.list,
    due = due?.date ?: (preset as? TaskFilter.DueOn)?.date,
    rule = (preset as? TaskFilter.Matching)?.rule,
    scopeViewId = scopeViewId,
    dueTime = due?.time,
    tags = tags,
    fromQuickAdd = fromQuickAdd,
)

/** Routes holding a draft that leaving would lose. */
private val FORMS = setOf(Dest.TaskEdit.route, Dest.FilterEdit.route, Dest.EditView.route, Dest.RuleEdit.route)

/** A task's detail route, pinned to its occurrence when it is one of a series. */
private fun Task.detailRoute(): String = Dest.TaskDetail.build(taskId, occurrenceStart?.toEpochMilliseconds())

private fun Task.editRoute(): String = Dest.TaskEdit.buildEdit(taskId, occurrenceStart?.toEpochMilliseconds())
