package de.jeanlucmakiola.agendula.ui.quickadd

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.floret.quickadd.QuickAddParse
import de.jeanlucmakiola.floret.quickadd.QuickDue
import de.jeanlucmakiola.agendula.domain.QuickAddDateSets
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.NewTaskOrigin
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.asOpenTask
import de.jeanlucmakiola.agendula.domain.matches
import de.jeanlucmakiola.agendula.domain.namedListIds
import de.jeanlucmakiola.agendula.data.tasks.recoveringFromProviderFailure
import de.jeanlucmakiola.floret.time.DayWindow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.ZoneId
import javax.inject.Inject
import kotlin.time.Clock

/** What the full editor opens a new task with. */
data class NewTaskSeed(
    /** The view whose scope the task should stay in. */
    val scopeViewId: Long? = null,
    /** What the screen shows, which presets the task as its own new-task action does. */
    val preset: TaskFilter? = null,
    val title: String? = null,
    val listId: Long? = null,
    val due: QuickDue? = null,
    /** Tags the screen is narrowed to. */
    val tags: List<String> = emptyList(),
    /** Opened from the quick-add bar, which lets go of its text once the task is saved. */
    val fromQuickAdd: Boolean = false,
)

/** How a quick add went, when there is something to say. Not data classes: a repeat must still show. */
sealed interface QuickAddReceipt {
    /** The view the task was added in, if any. */
    val viewId: Long?

    /** Added to list [listId], [listName], which the view doesn't show. */
    class NotShown(val listId: Long, val listName: String, override val viewId: Long?) : QuickAddReceipt

    /** Added to [listName] within the view; [task] as it was added, to tell whether a block shows it. */
    class Added(val listName: String, val task: Task, override val viewId: Long?) : QuickAddReceipt

    class Failed(override val viewId: Long?) : QuickAddReceipt
}

/** Where a task added from a screen showing [filter] starts; nothing for none. */
suspend fun SettingsPrefs.newTaskOrigin(filter: TaskFilter?): NewTaskOrigin = when (filter) {
    is TaskFilter.OfList -> NewTaskOrigin(listId = filter.listId)
    is TaskFilter.Tagged -> NewTaskOrigin(tag = filter.tag)
    is TaskFilter.Saved -> NewTaskOrigin(filter = savedFilter(filter.id).first())
    is TaskFilter.Matching -> NewTaskOrigin(filter = SavedFilter(0, "", filter.rule))
    is TaskFilter.Smart -> NewTaskOrigin(smartList = filter.list)
    is TaskFilter.DueOn, is TaskFilter.OfLists, null -> NewTaskOrigin()
}

/** Set on the screen below the editor once it saved a new task, so a bar that was expanded into it lets go of its text. */
const val NEW_TASK_SAVED = "quick_add_new_task_saved"

private const val RECEIPT_MS = 4_000L
private const val KEY_TEXT = "quick_add_text"
private const val KEY_VIEW = "quick_add_view"

/** The quick-add bar of a view or list: the lists it can name, and the adding. */
@HiltViewModel
class QuickAddViewModel @Inject constructor(
    private val repository: TasksRepository,
    private val settingsPrefs: SettingsPrefs,
    @ApplicationScope private val appScope: CoroutineScope,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    /** The lists a task can be added to; `null` until read. */
    val lists: StateFlow<List<TaskList>?> = repository.taskLists()
        .map<List<TaskList>, List<TaskList>?> { lists -> lists.filter { it.acceptsWrites } }
        .recoveringFromProviderFailure { null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** What a single typed date sets, for the chips. */
    val dateSets: StateFlow<QuickAddDateSets> = settingsPrefs.settings
        .map { it.quickAddDateSets }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QuickAddDateSets.DUE)

    /** What is typed in the bar, kept here so a failed add can give it back. */
    var text by mutableStateOf(savedState.get<String>(KEY_TEXT).orEmpty())
        private set

    fun onTextChange(value: String) {
        text = value
        savedState[KEY_TEXT] = value
    }

    private val _receipt = MutableStateFlow<QuickAddReceipt?>(null)

    /** Shown for a moment after an add that went elsewhere or failed. */
    val receipt: StateFlow<QuickAddReceipt?> = _receipt.asStateFlow()
    private var receiptTimer: Job? = null

    /**
     * Adds what [parse], read from [typed], holds within [scope] (`null` for none),
     * from a screen showing [shows], as its new-task action would; says so when
     * the task falls outside the scope or what is shown, and otherwise hands the
     * screen the task to tell whether it shows it ([QuickAddReceipt.Added]). The write runs in the application scope,
     * so leaving the screen right after cannot cancel it; when it fails, an empty
     * bar gets [typed] back. [viewId] is the view it is added in, if any.
     */
    fun add(typed: String, parse: QuickAddParse<TaskList>, scope: Rule?, shows: TaskFilter? = null, viewId: Long? = null) {
        if (parse.title.isBlank()) return
        onTextChange("")
        val write = appScope.async {
            runCatching {
                val settings = settingsPrefs.settings.first()
                val writable = repository.taskLists().first().filter { it.acceptsWrites }
                val now = Clock.System.now()
                val zone = ZoneId.systemDefault()
                val (todayStart, todayEnd) = DayWindow.today(now, zone)
                val clock = RuleClock(todayStart, todayEnd, zone, settingsPrefs.firstDayOfWeek.first())
                val origin = settingsPrefs.newTaskOrigin(shows)
                val form = settings.quickAddTask(parse, scope, writable, clock, now, origin)
                    ?: return@runCatching QuickAddReceipt.Failed(viewId)
                val id = repository.createTask(form)
                val task = form.asOpenTask().copy(taskId = id, title = form.title, created = now)
                val inScope = scope == null || scope.matches(task, clock)
                // A smart list leaves out the lists kept from it, but not one the scope names.
                val hidden = settings.hiddenFromSmartLists - scope?.namedListIds().orEmpty()
                val inShown = shows == null || (shows !is TaskFilter.Smart || task.listId !in hidden) && TaskFiltering.matches(
                    task, shows, todayStart, todayEnd,
                    saved = origin.filter, upcomingEnd = settings.upcomingRange.end(now, zone), ruleClock = clock,
                )
                val listName = writable.firstOrNull { it.id == form.listId }?.name.orEmpty()
                if (inScope && inShown) {
                    QuickAddReceipt.Added(listName, task, viewId)
                } else {
                    QuickAddReceipt.NotShown(form.listId, listName, viewId)
                }
            }.getOrElse { QuickAddReceipt.Failed(viewId) }
        }
        viewModelScope.launch {
            val receipt = write.await() ?: return@launch
            // The bar has moved on to another view meanwhile; this one's receipt and text are no business of it.
            if (receipt.viewId != shownViewId) return@launch
            if (receipt is QuickAddReceipt.Failed && text.isEmpty()) onTextChange(typed)
            show(receipt)
        }
    }

    private var shownViewId: Long? = savedState[KEY_VIEW]

    /** The bar now shows in view [viewId]; another view's text and receipt go. */
    fun onViewShown(viewId: Long?) {
        if (viewId == shownViewId) return
        shownViewId = viewId
        savedState[KEY_VIEW] = viewId
        onTextChange("")
        dismissReceipt()
    }

    private fun show(receipt: QuickAddReceipt) {
        receiptTimer?.cancel()
        _receipt.value = receipt
        receiptTimer = viewModelScope.launch {
            delay(RECEIPT_MS)
            _receipt.value = null
        }
    }

    fun dismissReceipt() {
        receiptTimer?.cancel()
        _receipt.value = null
    }
}
