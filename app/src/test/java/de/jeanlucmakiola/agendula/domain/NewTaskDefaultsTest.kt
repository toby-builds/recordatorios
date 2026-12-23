package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import de.jeanlucmakiola.floret.time.DayWindow
import java.time.ZoneId
import kotlin.time.Instant

class NewTaskDefaultsTest {

    private val today = LocalDate.of(2026, 1, 31)
    private val now = Instant.fromEpochMilliseconds(1_769_860_800_000)
    private val zone = ZoneId.systemDefault()

    /** Today where the view tests run, as the smart lists read the device zone. */
    private val localToday = now.calendarDate(allDay = false, zone = zone)

    @Test
    fun `due defaults count from today`() {
        assertThat(DefaultDueDate.NONE.dateFrom(today)).isNull()
        assertThat(DefaultDueDate.TODAY.dateFrom(today)).isEqualTo(today)
        assertThat(DefaultDueDate.TOMORROW.dateFrom(today)).isEqualTo(LocalDate.of(2026, 2, 1))
        assertThat(DefaultDueDate.DAY_AFTER_TOMORROW.dateFrom(today)).isEqualTo(LocalDate.of(2026, 2, 2))
        assertThat(DefaultDueDate.NEXT_WEEK.dateFrom(today)).isEqualTo(LocalDate.of(2026, 2, 7))
        assertThat(DefaultDueDate.NEXT_MONTH.dateFrom(today)).isEqualTo(LocalDate.of(2026, 2, 28))
    }

    @Test
    fun `a start relative to the due date is all-day`() {
        val due = today.plusWeeks(2)
        val dates = datesForDue(due, DefaultStartDate.WEEK_BEFORE_DUE, today, now)
        assertThat(dates).isEqualTo(NewTaskDates(allDayInstantOf(today.plusWeeks(1)), allDayInstantOf(due), true))
        assertThat(datesForDue(due, DefaultStartDate.DUE_DATE, today, now).start).isEqualTo(allDayInstantOf(due))
        assertThat(datesForDue(due, DefaultStartDate.DAY_BEFORE_DUE, today, now).start)
            .isEqualTo(allDayInstantOf(due.minusDays(1)))
    }

    @Test
    fun `a start counted back from the due date never lands before today`() {
        val tomorrow = today.plusDays(1)
        assertThat(datesForDue(tomorrow, DefaultStartDate.WEEK_BEFORE_DUE, today, now).start)
            .isEqualTo(allDayInstantOf(today))
    }

    @Test
    fun `a start today never lands after the due date`() {
        val pastDue = today.minusDays(3)
        assertThat(datesForDue(pastDue, DefaultStartDate.TODAY, today, now).start).isEqualTo(allDayInstantOf(pastDue))
    }

    @Test
    fun `without a due date only a start today applies`() {
        assertThat(datesForDue(null, DefaultStartDate.TODAY, today, now)).isEqualTo(NewTaskDates(now, null, false))
        DefaultStartDate.entries.filter { it.needsDue }.forEach {
            assertThat(datesForDue(null, it, today, now)).isEqualTo(NewTaskDates(null, null, false))
        }
    }

    @Test
    fun `a default due past a limited Upcoming gives way to the preset (#128)`() {
        val (start, end) = DayWindow.today(now, zone)
        val upcomingEnd = UpcomingRange.WEEK.end(now, zone)
        val preset = SmartList.UPCOMING.dueWindows.presetDue(localToday)
        val dates = newTaskDates(DefaultDueDate.NEXT_MONTH, DefaultStartDate.NONE, preset, localToday, now) {
            it.showsIn(SmartList.UPCOMING, null, start, end, upcomingEnd)
        }
        assertThat(dates.due).isEqualTo(allDayInstantOf(localToday.plusDays(1)))
        val unlimited = newTaskDates(DefaultDueDate.NEXT_MONTH, DefaultStartDate.NONE, preset, localToday, now) {
            it.showsIn(SmartList.UPCOMING, null, start, end)
        }
        assertThat(unlimited.due).isEqualTo(allDayInstantOf(localToday.plusMonths(1)))
    }

    @Test
    fun `the default due applies where the view still shows the task, else its preset`() {
        val (start, end) = DayWindow.today(now, zone)
        val upcoming = SmartList.UPCOMING.dueWindows.presetDue(localToday)
        fun inUpcoming(due: DefaultDueDate) = newTaskDates(due, DefaultStartDate.NONE, upcoming, localToday, now) {
            it.showsIn(SmartList.UPCOMING, null, start, end)
        }.due
        assertThat(inUpcoming(DefaultDueDate.NEXT_WEEK)).isEqualTo(allDayInstantOf(localToday.plusWeeks(1)))
        assertThat(inUpcoming(DefaultDueDate.TODAY)).isEqualTo(allDayInstantOf(localToday.plusDays(1)))
        assertThat(inUpcoming(DefaultDueDate.NONE)).isEqualTo(allDayInstantOf(localToday.plusDays(1)))
        val noDate = newTaskDates(DefaultDueDate.TOMORROW, DefaultStartDate.NONE, null, localToday, now) {
            it.showsIn(SmartList.NO_DATE, null, start, end)
        }
        assertThat(noDate.due).isNull()
    }

    @Test
    fun `a task starting today keeps its default due in Today`() {
        val (start, end) = DayWindow.today(now, zone)
        fun inToday(startDefault: DefaultStartDate) =
            newTaskDates(DefaultDueDate.NEXT_WEEK, startDefault, localToday, localToday, now) {
                it.showsIn(SmartList.TODAY, null, start, end)
            }.due
        assertThat(inToday(DefaultStartDate.TODAY)).isEqualTo(allDayInstantOf(localToday.plusWeeks(1)))
        assertThat(inToday(DefaultStartDate.NONE)).isEqualTo(allDayInstantOf(localToday))
    }

    @Test
    fun `a saved filter checks only its due windows`() {
        val (start, end) = DayWindow.today(now, zone)
        val clock = RuleClock(start, end, zone, DayOfWeek.MONDAY)
        val filter = SavedFilter(id = 1L, name = "Soon", criteria = FilterCriteria(due = setOf(DueWindow.TODAY), listIds = setOf(9L)))
        val dates = newTaskDates(DefaultDueDate.TODAY, DefaultStartDate.NONE, localToday, localToday, now)
        assertThat(dates.showsIn(null, filter, start, end, ruleClock = clock)).isTrue()
        val later = newTaskDates(DefaultDueDate.TOMORROW, DefaultStartDate.NONE, localToday, localToday, now)
        assertThat(later.showsIn(null, filter, start, end, ruleClock = clock)).isFalse()
    }

    @Test
    fun `a view no new task shows in keeps the default due`() {
        val (start, end) = DayWindow.today(now, zone)
        val dates = newTaskDates(DefaultDueDate.TOMORROW, DefaultStartDate.NONE, null, localToday, now) {
            it.showsIn(SmartList.OVERDUE, null, start, end)
        }
        assertThat(dates.due).isEqualTo(allDayInstantOf(localToday.plusDays(1)))
    }
}
