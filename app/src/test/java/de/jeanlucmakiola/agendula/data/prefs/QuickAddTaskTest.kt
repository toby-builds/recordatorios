package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.DefaultDueDate
import de.jeanlucmakiola.agendula.domain.DefaultStartDate
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.FilterCriteria
import de.jeanlucmakiola.agendula.domain.LocalAccount
import de.jeanlucmakiola.agendula.domain.NewTaskOrigin
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TagMatch
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.floret.quickadd.QuickAddParse
import de.jeanlucmakiola.floret.quickadd.QuickDue
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.QuickAddDateSets
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.asReminderLead
import de.jeanlucmakiola.agendula.data.reminders.ReminderPlanner
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.asOpenTask
import de.jeanlucmakiola.agendula.domain.matches
import de.jeanlucmakiola.agendula.domain.startOfDay
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant

class QuickAddTaskTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 27)
    private val clock = RuleClock(startOfDay(today, zone), startOfDay(today.plusDays(1), zone), zone, DayOfWeek.MONDAY)
    private val now = at(today, LocalTime.of(10, 0))

    private fun at(date: LocalDate, time: LocalTime) =
        Instant.fromEpochSeconds(LocalDateTime.of(date, time).atZone(zone).toEpochSecond())

    private fun list(id: Long, name: String, local: Boolean = false, readOnly: Boolean = false) = TaskList(
        id, name, 0, if (local) "Local" else "me",
        if (local) LocalAccount.TYPE else "bitfire.at.davdroid",
        isSynced = !local, isVisible = true, owner = null, isReadOnly = readOnly,
    )

    private val work = list(1, "Work")
    private val errands = list(2, "Errands")
    private val inbox = list(3, "Inbox", local = true)
    private val writable = listOf(work, errands, inbox)
    private val settings = Settings(defaultListId = 2)

    private fun add(
        parse: QuickAddParse<TaskList>,
        scope: Rule? = null,
        settings: Settings = this.settings,
        lists: List<de.jeanlucmakiola.agendula.domain.TaskList> = writable,
        origin: NewTaskOrigin = NewTaskOrigin(),
    ) = settings.quickAddTask(parse, scope, lists, clock, now, origin)

    @Test
    fun `without a list or scope the task goes to the default list`() {
        val form = add(QuickAddParse("Buy milk"))!!
        assertThat(form.title).isEqualTo("Buy milk")
        assertThat(form.listId).isEqualTo(2L)
        assertThat(form.due).isNull()
        assertThat(form.tags).isEmpty()
    }

    @Test
    fun `a default list gone or read-only falls back to the first synced list`() {
        assertThat(add(QuickAddParse("x"), settings = Settings(defaultListId = 9))!!.listId).isEqualTo(1L)
        assertThat(add(QuickAddParse("x"), lists = listOf(inbox, work))!!.listId).isEqualTo(1L)
        assertThat(add(QuickAddParse("x"), lists = listOf(inbox))!!.listId).isEqualTo(3L)
        assertThat(add(QuickAddParse("x"), lists = emptyList())).isNull()
    }

    @Test
    fun `a named list wins over the scope's and the default`() {
        val form = add(QuickAddParse("x", list = inbox), scope = Rule.InList(setOf(1L)))!!
        assertThat(form.listId).isEqualTo(3L)
    }

    @Test
    fun `the scope's one list comes before the default`() {
        assertThat(add(QuickAddParse("x"), scope = Rule.InList(setOf(1L)))!!.listId).isEqualTo(1L)
        assertThat(add(QuickAddParse("x"), scope = Rule.InList(setOf(1L, 3L)))!!.listId).isEqualTo(1L)
        assertThat(add(QuickAddParse("x"), scope = Rule.InList(setOf(2L, 3L)))!!.listId).isEqualTo(2L)
        // A scope list the task can't go to isn't one.
        assertThat(add(QuickAddParse("x"), scope = Rule.InList(setOf(9L)))!!.listId).isEqualTo(2L)
    }

    @Test
    fun `scopes with any-of or not fall back to the default list`() {
        val gtd = Rule.AnyOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("next")))
        val form = add(QuickAddParse("x"), scope = gtd)!!
        assertThat(form.listId).isEqualTo(2L)
        assertThat(form.tags).isEmpty()
        assertThat(gtd.matches(form.asOpenTask(), clock)).isFalse()
    }

    @Test
    fun `the scope's tags and priority come along`() {
        val scope = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("x"), Rule.MinPriority(Priority.MEDIUM)))
        val form = add(QuickAddParse("x"), scope = scope)!!
        assertThat(form.listId).isEqualTo(1L)
        assertThat(form.tags).containsExactly("x")
        assertThat(form.priority).isEqualTo(Priority.MEDIUM)
        assertThat(scope.matches(form.asOpenTask(), clock)).isTrue()
    }

    @Test
    fun `a scope on due dates presets one, unless the default due date already fits`() {
        val upcoming = Rule.Due(DueSpec.Window(DueWindow.UPCOMING))
        val form = add(QuickAddParse("x"), scope = upcoming)!!
        assertThat(form.due).isEqualTo(allDayInstantOf(today.plusDays(1)))
        assertThat(form.isAllDay).isTrue()
        assertThat(upcoming.matches(form.asOpenTask(), clock)).isTrue()

        val nextWeek = Settings(defaultListId = 2, defaultDueDate = DefaultDueDate.NEXT_WEEK)
        assertThat(add(QuickAddParse("x"), scope = upcoming, settings = nextWeek)!!.due).isEqualTo(allDayInstantOf(today.plusWeeks(1)))
        val todayOnly = Rule.Due(DueSpec.Window(DueWindow.TODAY))
        assertThat(add(QuickAddParse("x"), scope = todayOnly, settings = nextWeek)!!.due).isEqualTo(allDayInstantOf(today))
    }

    @Test
    fun `without a scope the default due date applies`() {
        val tomorrow = Settings(defaultListId = 2, defaultDueDate = DefaultDueDate.TOMORROW)
        assertThat(add(QuickAddParse("x"), settings = tomorrow)!!.due).isEqualTo(allDayInstantOf(today.plusDays(1)))
    }

    @Test
    fun `a typed date is all day, and wins over the scope's and the default`() {
        val tomorrow = Settings(defaultListId = 2, defaultDueDate = DefaultDueDate.TOMORROW)
        val form = add(QuickAddParse("x", due = QuickDue(today.plusDays(5))), scope = Rule.Due(DueSpec.Window(DueWindow.TODAY)), settings = tomorrow)!!
        assertThat(form.due).isEqualTo(allDayInstantOf(today.plusDays(5)))
        assertThat(form.isAllDay).isTrue()
    }

    @Test
    fun `a typed time makes the due timed, with the default start at that time`() {
        val due = QuickDue(today.plusDays(2), LocalTime.of(14, 30))
        val plain = add(QuickAddParse("x", due = due))!!
        assertThat(plain.due).isEqualTo(at(today.plusDays(2), LocalTime.of(14, 30)))
        assertThat(plain.isAllDay).isFalse()
        assertThat(plain.start).isNull()

        val dayBefore = Settings(defaultListId = 2, defaultStartDate = DefaultStartDate.DAY_BEFORE_DUE)
        assertThat(add(QuickAddParse("x", due = due), settings = dayBefore)!!.start).isEqualTo(at(today.plusDays(1), LocalTime.of(14, 30)))

        val startToday = Settings(defaultListId = 2, defaultStartDate = DefaultStartDate.TODAY)
        val form = add(QuickAddParse("x", due = due), settings = startToday)!!
        assertThat(form.start).isEqualTo(now)
        assertThat(form.startsNow).isTrue()
    }

    @Test
    fun `a typed range is the task's start and due, whatever the default start`() {
        val due = QuickDue(today.plusDays(1), LocalTime.of(14, 0), endTime = LocalTime.of(15, 0))
        for (start in DefaultStartDate.entries) {
            val form = add(QuickAddParse("x", due = due), settings = Settings(defaultListId = 2, defaultStartDate = start))!!
            assertThat(form.start).isEqualTo(at(today.plusDays(1), LocalTime.of(14, 0)))
            assertThat(form.due).isEqualTo(at(today.plusDays(1), LocalTime.of(15, 0)))
            assertThat(form.isAllDay).isFalse()
            assertThat(form.startsNow).isFalse()
            assertThat(form.validate()).isEmpty()
        }
    }

    @Test
    fun `a range's default reminders ring from its start and its due`() {
        val defaults = listOf(TaskReminder(0, fromStart = true), TaskReminder(0)).map { it.asReminderLead() }
        val settings = Settings(defaultListId = 2, defaultReminders = defaults)
        val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(14, 0), endTime = LocalTime.of(15, 0))), settings = settings)!!
        val task = form.asOpenTask().copy(taskId = 1, created = now)
        val plan = ReminderPlanner.plan(listOf(task), emptyMap(), settings, now.toEpochMilliseconds(), zone)
        assertThat(plan.map { it.triggerAt }).containsExactly(
            at(today, LocalTime.of(14, 0)).toEpochMilliseconds(),
            at(today, LocalTime.of(15, 0)).toEpochMilliseconds(),
        )
    }

    @Test
    fun `a typed date is the due by default`() {
        assertThat(Settings().quickAddDateSets).isEqualTo(QuickAddDateSets.DUE)
        val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(14, 0))))!!
        assertThat(form.due).isEqualTo(at(today, LocalTime.of(14, 0)))
        assertThat(form.start).isNull()
    }

    @Test
    fun `set to start, a typed date and time is the start, with no due`() {
        val startSets = Settings(defaultListId = 2, quickAddDateSets = QuickAddDateSets.START, defaultStartDate = DefaultStartDate.DAY_BEFORE_DUE)
        val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(14, 0))), settings = startSets)!!
        assertThat(form.start).isEqualTo(at(today, LocalTime.of(14, 0)))
        assertThat(form.due).isNull()
        assertThat(form.isAllDay).isFalse()
        assertThat(form.startsNow).isFalse()
    }

    @Test
    fun `set to start, a typed day alone is an all-day start`() {
        val startSets = Settings(defaultListId = 2, quickAddDateSets = QuickAddDateSets.START)
        val friday = today.plusDays(1)
        val form = add(QuickAddParse("x", due = QuickDue(friday)), settings = startSets)!!
        assertThat(form.start).isEqualTo(allDayInstantOf(friday))
        assertThat(form.due).isNull()
        assertThat(form.isAllDay).isTrue()
        assertThat(form.validate()).isEmpty()
    }

    @Test
    fun `set to start, a range still sets the start and the due`() {
        val startSets = Settings(defaultListId = 2, quickAddDateSets = QuickAddDateSets.START)
        val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(14, 0), endTime = LocalTime.of(15, 0))), settings = startSets)!!
        assertThat(form.start).isEqualTo(at(today, LocalTime.of(14, 0)))
        assertThat(form.due).isEqualTo(at(today, LocalTime.of(15, 0)))
    }

    @Test
    fun `a range ending at or before its start is due the next day`() {
        for (end in listOf(LocalTime.of(1, 0), LocalTime.of(22, 0))) {
            val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(22, 0), endTime = end)))!!
            assertThat(form.start).isEqualTo(at(today, LocalTime.of(22, 0)))
            assertThat(form.due).isEqualTo(at(today.plusDays(1), end))
        }
    }

    @Test
    fun `a time already past today never puts the start after the due`() {
        val startToday = Settings(defaultListId = 2, defaultStartDate = DefaultStartDate.TODAY)
        val form = add(QuickAddParse("x", due = QuickDue(today, LocalTime.of(8, 0))), settings = startToday)!!
        assertThat(form.start).isEqualTo(form.due)
        assertThat(form.validate()).isEmpty()
    }

    @Test
    fun `a start counted back to today at a time already past starts now`() {
        val weekBefore = Settings(defaultListId = 2, defaultStartDate = DefaultStartDate.WEEK_BEFORE_DUE)
        val form = add(QuickAddParse("x", due = QuickDue(today.plusDays(3), LocalTime.of(9, 0))), settings = weekBefore)!!
        assertThat(form.start).isEqualTo(now)
    }

    @Test
    fun `the list a screen shows comes before the scope's`() {
        val form = add(QuickAddParse("x"), scope = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.InList(setOf(3L)))), origin = NewTaskOrigin(listId = 3))!!
        assertThat(form.listId).isEqualTo(3L)
        assertThat(add(QuickAddParse("x", list = errands), origin = NewTaskOrigin(listId = 3))!!.listId).isEqualTo(2L)
        // A read-only one isn't.
        assertThat(add(QuickAddParse("x"), origin = NewTaskOrigin(listId = 9))!!.listId).isEqualTo(2L)
    }

    @Test
    fun `a saved filter shown presets as the editor does, any-of tags included`() {
        val filter = SavedFilter(5, "Shop", FilterCriteria(listIds = setOf(1L, 3L), tags = setOf("shopping", "errands"), tagMatch = TagMatch.ANY))
        val form = add(QuickAddParse("x"), origin = NewTaskOrigin(filter = filter))!!
        assertThat(form.listId).isEqualTo(1L)
        assertThat(form.tags).containsExactly("errands")
        assertThat(filter.matches(form.asOpenTask(), clock)).isTrue()
    }

    @Test
    fun `a tag or smart list shown presets the tag or due`() {
        assertThat(add(QuickAddParse("x"), origin = NewTaskOrigin(tag = "home"))!!.tags).containsExactly("home")
        assertThat(add(QuickAddParse("x"), origin = NewTaskOrigin(smartList = SmartList.TODAY))!!.due).isEqualTo(allDayInstantOf(today))
    }

    @Test
    fun `a task the scope won't show is told apart`() {
        val scope = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.Due(DueSpec.Window(DueWindow.TODAY))))
        val shown = add(QuickAddParse("x"), scope = scope)!!
        assertThat(scope.matches(shown.asOpenTask(), clock)).isTrue()
        val elsewhere = add(QuickAddParse("x", list = errands), scope = scope)!!
        assertThat(scope.matches(elsewhere.asOpenTask(), clock)).isFalse()
        val later = add(QuickAddParse("x", due = QuickDue(today.plusDays(3))), scope = scope)!!
        assertThat(scope.matches(later.asOpenTask(), clock)).isFalse()
    }
}
