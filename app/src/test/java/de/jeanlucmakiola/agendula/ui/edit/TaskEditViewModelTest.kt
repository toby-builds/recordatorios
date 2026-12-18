package de.jeanlucmakiola.agendula.ui.edit

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderEnvironment
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.DefaultDueDate
import de.jeanlucmakiola.agendula.domain.DefaultStartDate
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskDetail
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import de.jeanlucmakiola.agendula.ui.common.localToInstant
import de.jeanlucmakiola.agendula.domain.recurrence.RecurringScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** Reminders on a task that loses or regains its dates in the editor (#159). */
@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditViewModelTest {

    private val due = Clock.System.now() + 3.days
    private val reminder = TaskReminder(30)
    private val repository = FakeRepository()

    @BeforeEach fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach fun tearDown() = Dispatchers.resetMain()

    private fun editing(
        start: Instant? = null,
        due: Instant? = this.due,
        reminders: List<TaskReminder> = listOf(reminder),
    ): TaskEditViewModel {
        repository.task = task(start, due)
        repository.reminders = reminders
        return TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }
    }

    @Test
    fun `a new task opens with the default due and start dates`() = runTest {
        val prefs = settingsPrefs().apply {
            setDefaultDueDate(DefaultDueDate.TOMORROW)
            setDefaultStartDate(DefaultStartDate.DAY_BEFORE_DUE)
        }
        val vm = TaskEditViewModel(repository, prefs)
        val today = aroundToday { vm.bindNew() }

        val state = vm.state.value
        assertThat(state.due).isIn(today.map { allDayInstantOf(it.plusDays(1)) })
        assertThat(state.start).isIn(today.map { allDayInstantOf(it) })
        assertThat(state.isAllDay).isTrue()
        assertThat(state.isDirty).isFalse()
    }

    @Test
    fun `the Today list's due wins over the default due`() = runTest {
        val prefs = settingsPrefs().apply { setDefaultDueDate(DefaultDueDate.NEXT_WEEK) }
        val vm = TaskEditViewModel(repository, prefs)
        val today = aroundToday { vm.bindNew(presetSmartList = SmartList.TODAY) }

        assertThat(vm.state.value.due).isIn(today.map { allDayInstantOf(it) })
    }

    @Test
    fun `no default due for a task added where it would not show`() = runTest {
        val prefs = settingsPrefs().apply { setDefaultDueDate(DefaultDueDate.TOMORROW) }
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew(presetSmartList = SmartList.NO_DATE) }

        assertThat(vm.state.value.due).isNull()
    }

    @Test
    fun `a default start counted from the due moves with it until picked`() = runTest {
        val prefs = settingsPrefs().apply {
            setDefaultDueDate(DefaultDueDate.NEXT_MONTH)
            setDefaultStartDate(DefaultStartDate.WEEK_BEFORE_DUE)
        }
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew() }
        val day = LocalDate.now()

        vm.onWhenChange(TaskEnd.DUE, day.plusDays(10), null)
        assertThat(vm.state.value.start).isEqualTo(allDayInstantOf(day.plusDays(3)))

        vm.onWhenChange(TaskEnd.START, day.plusDays(1), null)
        vm.onWhenChange(TaskEnd.DUE, day.plusDays(20), null)
        assertThat(vm.state.value.start).isEqualTo(allDayInstantOf(day.plusDays(1)))
    }

    @Test
    fun `a new task in a scoped view takes the scope's list, tags and due`() = runTest {
        repository.lists = listOf(list(1, "Work"), list(2, "Home"))
        val prefs = settingsPrefs().apply { setDefaultListId(2) }
        val scope = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("x"), Rule.Due(DueSpec.Window(DueWindow.TODAY))))
        val viewId = checkNotNull(prefs.saveView(View(0, "Work", ViewIcon.WORK, scope, emptyList())))
        val vm = TaskEditViewModel(repository, prefs)
        val today = aroundToday { vm.bindNew(presetTags = listOf("y"), scopeViewId = viewId) }

        // The views are read off the main thread.
        val state = vm.state.first { !it.loading }
        assertThat(state.listId).isEqualTo(1L)
        assertThat(state.tags).containsExactly("y", "x").inOrder()
        assertThat(state.due).isIn(today.map { allDayInstantOf(it) })
    }

    @Test
    fun `a list picked for the task wins over the scope's`() = runTest {
        repository.lists = listOf(list(1, "Work"), list(2, "Home"))
        val prefs = settingsPrefs()
        val viewId = checkNotNull(prefs.saveView(View(0, "Work", ViewIcon.WORK, Rule.InList(setOf(1L)), emptyList())))
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew(presetListId = 2, scopeViewId = viewId) }

        assertThat(vm.state.first { !it.loading }.listId).isEqualTo(2L)
    }

    @Test
    fun `a due time from quick-add makes the task timed`() = runTest {
        val vm = TaskEditViewModel(repository, settingsPrefs())
        val day = LocalDate.now().plusDays(2)
        vm.bindNew(presetDueDate = day, presetDueTime = LocalTime.of(14, 30))

        assertThat(vm.state.value.due).isEqualTo(localToInstant(day, LocalTime.of(14, 30)))
        assertThat(vm.state.value.isAllDay).isFalse()
    }

    @Test
    fun `a new subtask takes no default due`() = runTest {
        val prefs = settingsPrefs().apply { setDefaultDueDate(DefaultDueDate.TOMORROW) }
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew(parentId = TASK_ID) }

        assertThat(vm.state.value.due).isNull()
    }

    @Test
    fun `the old start-today switch carries over as a timed start`() {
        val prefs = settingsPrefs(preferencesOf(booleanPreferencesKey("default_start_today") to true))
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew() }

        assertThat(vm.state.value.start).isNotNull()
        assertThat(vm.state.value.due).isNull()
        assertThat(vm.state.value.isAllDay).isFalse()
    }

    @Test
    fun `a start of now takes no default, a start picked later does (#178)`() {
        val prefs = settingsPrefs(preferencesOf(booleanPreferencesKey("default_start_today") to true))
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew() }
        assertThat(vm.state.value.reminders).isEmpty()

        vm.onWhenChange(TaskEnd.START, LocalDate.now().plusDays(1), LocalTime.of(15, 0))
        assertThat(vm.state.value.reminders).containsExactly(TaskReminder(0, fromStart = true))
    }

    @Test
    fun `clearing the last date drops the reminders and the task saves`() {
        val vm = editing()
        vm.onDueChange(null)
        vm.save()

        assertThat(vm.state.value.errors).isEmpty()
        assertThat(repository.saved?.reminders).isEmpty()
        // Empty but not chosen: no reminders of its own, without turning the default off for good.
        assertThat(repository.saved?.remindersChosen).isFalse()
    }

    @Test
    fun `untouched reminders survive the task coming back all-day`() {
        val vm = editing(reminders = listOf(TaskReminder(0)))
        vm.onDueChange(null)
        vm.onWhenChange(TaskEnd.DUE, LocalDate.now().plusDays(3), null)

        assertThat(vm.state.value.reminders).isNotEmpty()
        assertThat(vm.state.value.reminders.all { it.allDay.minuteOfDay != null || it.minutesBefore % (24 * 60) == 0 })
            .isTrue()
    }

    @Test
    fun `a reminder added without a date stays, and the set-aside ones come back with it`() {
        val vm = editing()
        val picked = TaskReminder(120)
        val added = TaskReminder(240)
        vm.addReminder(picked)
        vm.onDueChange(null)
        vm.addReminder(added)
        vm.onListChange(LIST_ID + 1)

        assertThat(vm.state.value.reminders).containsExactly(added)

        vm.onDueChange(due)
        assertThat(vm.state.value.reminders).containsExactly(reminder, picked, added)
    }

    @Test
    fun `reminders stored on a task without dates do not come back with a date`() {
        val vm = editing(due = null)
        vm.onDueChange(due)

        assertThat(vm.state.value.reminders).doesNotContain(reminder)
    }

    @Test
    fun `another list does not bring them back`() {
        val vm = editing()
        vm.onDueChange(null)
        vm.onListChange(LIST_ID + 1)

        assertThat(vm.state.value.reminders).isEmpty()
    }

    @Test
    fun `untouched reminders come back with a new date`() {
        val vm = editing()
        vm.onDueChange(null)
        vm.onDueChange(due + 1.days)

        assertThat(vm.state.value.reminders).contains(reminder)
    }

    @Test
    fun `picked reminders come back with a new date`() {
        val vm = editing()
        val picked = TaskReminder(120)
        vm.addReminder(picked)
        vm.onDueChange(null)
        vm.onDueChange(due + 1.days)

        assertThat(vm.state.value.reminders).containsExactly(reminder, picked)
    }

    @Test
    fun `clearing one of two dates keeps the reminders`() {
        val vm = editing(start = due - 1.days)
        vm.onDueChange(null)

        assertThat(vm.state.value.reminders).containsExactly(reminder)
    }

    @Test
    fun `no time on the due of a timed task leaves the start's time alone (#101)`() {
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)

        val state = vm.state.value
        assertThat(state.isAllDay).isFalse()
        assertThat(state.untimed).isEqualTo(TaskEnd.DUE)
        assertThat(state.start).isEqualTo(due - 1.days)
        assertThat(state.due).isEqualTo(untimedInstantOf(TaskEnd.DUE, day))
        assertThat(state.reminders).containsExactly(reminder)
        vm.save()
        assertThat(repository.saved?.untimed).isEqualTo(TaskEnd.DUE)
        assertThat(repository.saved?.isAllDay).isFalse()
    }

    @Test
    fun `no time on both ends makes the task all-day`() {
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)
        vm.onWhenChange(TaskEnd.START, day.minusDays(1), null)

        val state = vm.state.value
        assertThat(state.isAllDay).isTrue()
        assertThat(state.untimed).isNull()
        assertThat(state.start).isEqualTo(allDayInstantOf(day.minusDays(1)))
        assertThat(state.due).isEqualTo(allDayInstantOf(day))
    }

    @Test
    fun `a time on one end of an all-day task leaves the other end without one`() {
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)
        vm.onWhenChange(TaskEnd.START, day.minusDays(1), null)
        vm.onWhenChange(TaskEnd.START, day.minusDays(1), LocalTime.of(9, 0))

        val state = vm.state.value
        assertThat(state.isAllDay).isFalse()
        assertThat(state.untimed).isEqualTo(TaskEnd.DUE)
        assertThat(state.due).isEqualTo(untimedInstantOf(TaskEnd.DUE, day))
        assertThat(state.hasTime(TaskEnd.START)).isTrue()
    }

    @Test
    fun `a time on the untimed end gives the task both times back`() {
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)
        vm.onWhenChange(TaskEnd.DUE, day, LocalTime.of(17, 0))

        assertThat(vm.state.value.untimed).isNull()
        assertThat(vm.state.value.isAllDay).isFalse()
    }

    @Test
    fun `a store without untimed ends drops both times together`() {
        repository.untimedEnds = false
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)

        assertThat(vm.state.value.isAllDay).isTrue()
        assertThat(vm.state.value.untimed).isNull()
    }

    @Test
    fun `a store without untimed ends gives both ends the time picked for one`() {
        repository.untimedEnds = false
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)
        vm.onWhenChange(TaskEnd.START, day.minusDays(1), null)
        vm.onWhenChange(TaskEnd.DUE, day, LocalTime.of(17, 0))

        val state = vm.state.value
        assertThat(state.isAllDay).isFalse()
        assertThat(state.untimed).isNull()
        assertThat(state.due).isEqualTo(localToInstant(day, LocalTime.of(17, 0)))
        assertThat(state.start).isEqualTo(localToInstant(day.minusDays(1), LocalTime.of(17, 0)))
    }

    @Test
    fun `clearing the timed end leaves the other one all-day`() {
        val vm = editing(start = due - 1.days)
        val day = LocalDate.now().plusDays(3)
        vm.onWhenChange(TaskEnd.DUE, day, null)
        vm.onStartChange(null)

        val state = vm.state.value
        assertThat(state.isAllDay).isTrue()
        assertThat(state.untimed).isNull()
        assertThat(state.due).isEqualTo(allDayInstantOf(day))
    }

    @Test
    fun `a new task's untouched start goes all-day with a due picked without a time`() {
        val prefs = settingsPrefs().apply { runBlocking { setDefaultStartDate(DefaultStartDate.TODAY) } }
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew() }
        val day = LocalDate.now().plusDays(2)
        vm.onWhenChange(TaskEnd.DUE, day, null)

        assertThat(vm.state.value.isAllDay).isTrue()
        assertThat(vm.state.value.start).isEqualTo(allDayInstantOf(LocalDate.now()))
    }

    @Test
    fun `a start the user picked keeps its time beside a due without one`() {
        val prefs = settingsPrefs().apply { runBlocking { setDefaultStartDate(DefaultStartDate.TODAY) } }
        val vm = TaskEditViewModel(repository, prefs).apply { bindNew() }
        vm.onWhenChange(TaskEnd.START, LocalDate.now(), LocalTime.of(9, 0))
        vm.onWhenChange(TaskEnd.DUE, LocalDate.now().plusDays(2), null)

        assertThat(vm.state.value.untimed).isEqualTo(TaskEnd.DUE)
    }

    @Test
    fun `an untimed end from another zone opens on its own date`() {
        val berlinDue = untimedInstantOf(TaskEnd.DUE, LocalDate.of(2026, 11, 20), java.time.ZoneId.of("Pacific/Kiritimati"))
        repository.task = task(due - 1.days, berlinDue).copy(untimed = TaskEnd.DUE, timeZone = "Pacific/Kiritimati")
        repository.reminders = emptyList()
        val vm = TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }

        assertThat(vm.state.value.due).isEqualTo(untimedInstantOf(TaskEnd.DUE, LocalDate.of(2026, 11, 20)))
        assertThat(vm.state.value.isDirty).isFalse()
    }

    @Test
    fun `clearing the untimed end drops its mark`() {
        val vm = editing(start = due - 1.days)
        vm.onWhenChange(TaskEnd.DUE, LocalDate.now().plusDays(3), null)
        vm.onDueChange(null)

        assertThat(vm.state.value.untimed).isNull()
    }

    @Test
    fun `a task stored without dates opens without its reminders`() {
        val vm = editing(due = null)

        assertThat(vm.state.value.reminders).isEmpty()
        assertThat(vm.state.value.isDirty).isFalse()
    }

    @Test
    fun `repeating from completion reaches the form and asks for the whole series`() {
        repository.task = task(null, due).copy(
            isRecurring = true,
            seriesId = TASK_ID,
            occurrenceStart = due,
            recurrenceRule = "FREQ=DAILY",
        )
        val vm = TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }
        assertThat(vm.state.value.repeatFromAvailable).isTrue()

        vm.onRepeatFromCompletionChange(true)
        assertThat(vm.state.value.recurrenceChanged).isTrue()
        assertThat(vm.state.value.isDirty).isTrue()

        vm.save(scope = RecurringScope.AllOccurrences)
        assertThat(repository.saved?.repeatFromCompletion).isTrue()
    }

    @Test
    fun `does not repeat forgets repeating from completion`() {
        repository.task = task(null, due).copy(isRecurring = true, recurrenceRule = "FREQ=DAILY", repeatFromCompletion = true)
        val vm = TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }

        vm.onRecurrenceChange(null)
        vm.onRecurrenceChange("FREQ=WEEKLY")

        assertThat(vm.state.value.savesFromCompletion).isFalse()
    }

    @Test
    fun `a sub-task or a series with RDATEs is not offered repeating from completion`() {
        repository.task = task(null, due).copy(isRecurring = true, recurrenceRule = "FREQ=DAILY", hasRecurrenceDates = true)
        val vm = TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }
        vm.onRepeatFromCompletionChange(true)

        assertThat(vm.state.value.repeatFromOffered).isFalse()
        assertThat(vm.state.value.savesFromCompletion).isFalse()

        repository.task = task(null, due).copy(isRecurring = true, recurrenceRule = "FREQ=DAILY", parentId = 3)
        val sub = TaskEditViewModel(repository, settingsPrefs()).apply { bindEdit(TASK_ID) }
        assertThat(sub.state.value.repeatFromOffered).isFalse()
    }

    private fun list(id: Long, name: String) =
        TaskList(id, name, 0, "me", "bitfire.at.davdroid", isSynced = true, isVisible = true, owner = null)

    private fun task(start: Instant?, due: Instant?) = Task(
        taskId = TASK_ID,
        listId = LIST_ID,
        title = "Task",
        description = null,
        location = null,
        url = null,
        priority = Priority.NONE,
        status = TaskStatus.NEEDS_ACTION,
        percentComplete = null,
        start = start,
        due = due,
        isAllDay = false,
        timeZone = null,
        completedAt = null,
        listColor = 0,
        taskColor = null,
        listName = null,
        accountName = null,
        parentId = null,
        isRecurring = false,
        distanceFromCurrent = null,
        created = null,
        lastModified = null,
    )

    private class FakeRepository : TasksRepository by unsupported() {
        var task: Task? = null
        var reminders: List<TaskReminder> = emptyList()
        var saved: TaskForm? = null
        var untimedEnds = true
        var lists: List<TaskList> = emptyList()

        override fun supportsUntimedEnds() = untimedEnds

        override fun supportsRepeatFromCompletion() = true
        override fun taskLists() = flowOf(lists)
        override fun tasks(filter: TaskFilter): Flow<List<Task>> = flowOf(emptyList())
        override fun taskDetail(taskId: Long, occurrenceStart: Instant?) =
            flowOf(task?.let { TaskDetail(it, emptyList()) })
        override suspend fun remindersFor(taskId: Long) = reminders
        override suspend fun updateTask(
            taskId: Long,
            form: TaskForm,
            expectedLastModified: Instant?,
            occurrenceStart: Instant?,
            scope: RecurringScope,
        ) {
            saved = form
        }
    }

    private class MemoryDataStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            transform(data.value).also { data.value = it }
    }

    private object NoProviders : ProviderEnvironment {
        override fun packageDeclaring(authority: String): String? = null
        override fun isGranted(permission: String) = false
        override fun appLabel(packageName: String): String? = null
    }

    /** The day before and after [block], which differ only when it runs across midnight. */
    private inline fun aroundToday(block: () -> Unit): Set<LocalDate> {
        val before = LocalDate.now()
        block()
        return setOf(before, LocalDate.now())
    }

    private fun settingsPrefs(initial: Preferences = emptyPreferences()) =
        SettingsPrefs(MemoryDataStore(initial), ProviderResolver(NoProviders))

    private companion object {
        const val TASK_ID = 1L
        const val LIST_ID = 7L

        /** Fails any call the test does not expect. */
        inline fun <reified T> unsupported(): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
                throw UnsupportedOperationException("Unexpected call: ${method.name}")
            } as T
    }
}
