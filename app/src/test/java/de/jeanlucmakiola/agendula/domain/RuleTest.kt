package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant

class RuleTest {

    private val zone = ZoneId.of("Europe/Berlin")

    private fun clockOn(day: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY, zone: ZoneId = this.zone) =
        RuleClock(startOfDay(day, zone), startOfDay(day.plusDays(1), zone), zone, weekStart)

    private fun dueOn(day: LocalDate) = testTask(due = allDayInstantOf(day), isAllDay = true)

    private fun dueAt(day: LocalDate, time: LocalTime, zone: ZoneId = this.zone) =
        testTask(due = Instant.fromEpochMilliseconds(day.atTime(time).atZone(zone).toInstant().toEpochMilli()))

    private fun Rule.matches(task: Task, day: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY) =
        matches(task, clockOn(day, weekStart))

    private fun DueSpec.Range.daysIn(today: LocalDate, weekStart: DayOfWeek = DayOfWeek.MONDAY): List<LocalDate> =
        (-40L..40L).map { today.plusDays(it) }.filter { Rule.Due(this).matches(dueOn(it), today, weekStart) }

    @Test
    fun `groups combine their children`() {
        val work = Rule.HasTag("work")
        val high = Rule.MinPriority(Priority.HIGH)
        val task = testTask(tags = listOf("work"), priority = Priority.LOW)
        val day = LocalDate.of(2026, 11, 26)
        assertThat(Rule.AllOf(listOf(work, high)).matches(task, day)).isFalse()
        assertThat(Rule.AnyOf(listOf(work, high)).matches(task, day)).isTrue()
        assertThat(Rule.Not(work).matches(task, day)).isFalse()
        assertThat(Rule.Not(high).matches(task, day)).isTrue()
        assertThat(Rule.AllOf(emptyList()).matches(task, day)).isTrue()
        assertThat(Rule.AnyOf(emptyList()).matches(task, day)).isFalse()
    }

    @Test
    fun `next actions are a list or a tag`() {
        val day = LocalDate.of(2026, 11, 26)
        val rule = Rule.AllOf(
            listOf(
                Rule.AnyOf(listOf(Rule.InList(setOf(7L)), Rule.HasTag("next"))),
                Rule.Not(Rule.AnyOf(listOf(Rule.HasTag("someday"), Rule.InList(setOf(9L))))),
            ),
        )
        assertThat(rule.matches(testTask(listId = 7), day)).isTrue()
        assertThat(rule.matches(testTask(listId = 1, tags = listOf("next")), day)).isTrue()
        assertThat(rule.matches(testTask(listId = 1), day)).isFalse()
        assertThat(rule.matches(testTask(listId = 7, tags = listOf("someday")), day)).isFalse()
        assertThat(rule.matches(testTask(listId = 9, tags = listOf("next")), day)).isFalse()
        assertThat(Rule.Not(Rule.Not(Rule.InList(setOf(7L)))).matches(testTask(listId = 7), day)).isTrue()
    }

    @Test
    fun `tags compare exactly and other stores' lists never match here`() {
        val day = LocalDate.of(2026, 11, 26)
        assertThat(Rule.HasTag("work").matches(testTask(tags = listOf("Work")), day)).isFalse()
        assertThat(Rule.InList(emptySet(), setOf("EXTERNAL:1")).matches(testTask(listId = 1), day)).isFalse()
    }

    @Test
    fun `a rule doesn't look at status, a saved filter keeps to open tasks`() {
        val day = LocalDate.of(2026, 11, 26)
        val done = testTask(status = TaskStatus.COMPLETED)
        assertThat(Rule.Everything.matches(done, day)).isTrue()
        assertThat(SavedFilter(1, "f").matches(done, clockOn(day))).isFalse()
        assertThat(SavedFilter(1, "f", Rule.Not(Rule.Everything)).matches(testTask(), clockOn(day))).isFalse()
    }

    @Test
    fun `due windows read as before`() {
        val day = LocalDate.of(2026, 11, 26)
        fun window(w: DueWindow) = Rule.Due(DueSpec.Window(w))
        assertThat(window(DueWindow.TODAY).matches(dueAt(day, LocalTime.of(23, 59)), day)).isTrue()
        assertThat(window(DueWindow.OVERDUE).matches(dueOn(day.minusDays(1)), day)).isTrue()
        assertThat(window(DueWindow.UPCOMING).matches(dueOn(day.plusDays(1)), day)).isTrue()
        assertThat(window(DueWindow.NO_DATE).matches(testTask(), day)).isTrue()
        assertThat(window(DueWindow.NO_DATE).matches(dueOn(day), day)).isFalse()
    }

    @Test
    fun `the next zero days are today, timed or not`() {
        val day = LocalDate.of(2026, 11, 26)
        val today = Rule.Due(DueSpec.NextDays(0))
        assertThat(DueSpec.NextDays(0).daysIn(day)).containsExactly(day)
        assertThat(today.matches(dueAt(day, LocalTime.MIDNIGHT), day)).isTrue()
        assertThat(today.matches(dueAt(day, LocalTime.of(23, 59)), day)).isTrue()
        assertThat(today.matches(dueAt(day.plusDays(1), LocalTime.MIDNIGHT), day)).isFalse()
        assertThat(today.matches(testTask(), day)).isFalse()
    }

    @Test
    fun `this week starts on the week start`() {
        // A Thursday.
        val thursday = LocalDate.of(2026, 11, 26)
        val monday = LocalDate.of(2026, 11, 23)
        val sunday = LocalDate.of(2026, 11, 22)
        val saturday = LocalDate.of(2026, 11, 21)
        assertThat(DueSpec.ThisWeek.daysIn(thursday, DayOfWeek.MONDAY)).isEqualTo((0L..6L).map { monday.plusDays(it) })
        assertThat(DueSpec.ThisWeek.daysIn(thursday, DayOfWeek.SUNDAY)).isEqualTo((0L..6L).map { sunday.plusDays(it) })
        assertThat(DueSpec.ThisWeek.daysIn(thursday, DayOfWeek.SATURDAY)).isEqualTo((0L..6L).map { saturday.plusDays(it) })
        // On the week start itself, and on the last day of the week.
        assertThat(DueSpec.ThisWeek.daysIn(monday, DayOfWeek.MONDAY).first()).isEqualTo(monday)
        assertThat(DueSpec.ThisWeek.daysIn(sunday, DayOfWeek.MONDAY).first()).isEqualTo(LocalDate.of(2026, 11, 16))
        assertThat(DueSpec.ThisWeek.daysIn(sunday, DayOfWeek.SUNDAY).first()).isEqualTo(sunday)
    }

    @Test
    fun `this week crosses the year`() {
        val newYear = LocalDate.of(2027, 1, 1)
        assertThat(DueSpec.ThisWeek.daysIn(newYear, DayOfWeek.MONDAY))
            .isEqualTo((0L..6L).map { LocalDate.of(2026, 12, 28).plusDays(it) })
    }

    @Test
    fun `this month is the calendar month`() {
        assertThat(DueSpec.ThisMonth.daysIn(LocalDate.of(2026, 12, 31)))
            .isEqualTo((1..31).map { LocalDate.of(2026, 12, it) })
        assertThat(DueSpec.ThisMonth.daysIn(LocalDate.of(2027, 1, 1)))
            .isEqualTo((1..31).map { LocalDate.of(2027, 1, it) })
        assertThat(DueSpec.ThisMonth.daysIn(LocalDate.of(2028, 2, 29)))
            .isEqualTo((1..29).map { LocalDate.of(2028, 2, it) })
        assertThat(DueSpec.ThisMonth.daysIn(LocalDate.of(2027, 2, 15)))
            .isEqualTo((1..28).map { LocalDate.of(2027, 2, it) })
    }

    @Test
    fun `next days run from today and reach as far as upcoming does`() {
        val day = LocalDate.of(2026, 12, 29)
        assertThat(DueSpec.NextDays(0).daysIn(day)).containsExactly(day)
        assertThat(DueSpec.NextDays(7).daysIn(day)).isEqualTo((0L..7L).map { day.plusDays(it) })
        val now = Instant.fromEpochMilliseconds(day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli())
        assertThat(DueSpec.NextDays(7).days(day, DayOfWeek.MONDAY).second)
            .isEqualTo(UpcomingRange.WEEK.lastDay(day)!!.plusDays(1))
        assertThat(startOfDay(DueSpec.NextDays(7).days(day, DayOfWeek.MONDAY).second, zone))
            .isEqualTo(UpcomingRange.WEEK.end(now, zone))
    }

    @Test
    fun `an all-day due is read as its date west of utc`() {
        val west = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 11, 30)
        val clock = clockOn(day, zone = west)
        assertThat(Rule.Due(DueSpec.NextDays(0)).matches(dueOn(day), clock)).isTrue()
        assertThat(Rule.Due(DueSpec.ThisMonth).matches(dueOn(LocalDate.of(2026, 12, 1)), clock)).isFalse()
        assertThat(Rule.Due(DueSpec.ThisMonth).matches(dueAt(day, LocalTime.of(23, 30), west), clock)).isTrue()
    }

    @Test
    fun `a top-level list condition losing its lists drops out`() {
        val gone: (Long) -> Boolean = { it == 1L }
        assertThat(Rule.InList(setOf(1L, 2L)).withoutLists(gone)).isEqualTo(Rule.InList(setOf(2L)))
        assertThat(Rule.InList(setOf(1L)).withoutLists(gone)).isEqualTo(Rule.Everything)
        assertThat(Rule.InList(setOf(1L), setOf("EXTERNAL:1")).withoutLists(gone))
            .isEqualTo(Rule.InList(emptySet(), setOf("EXTERNAL:1")))
        assertThat(Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("a"))).withoutLists(gone))
            .isEqualTo(Rule.AllOf(listOf(Rule.HasTag("a"))))
        assertThat(Rule.Everything.withoutLists(gone)).isEqualTo(Rule.Everything)
    }

    @Test
    fun `a nested list condition losing its lists still matches the same tasks`() {
        val gone: (Long) -> Boolean = { it == 1L }
        val day = LocalDate.of(2026, 11, 26)
        val rules = listOf(
            Rule.Not(Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("x")))),
            Rule.AnyOf(listOf(Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("a"))), Rule.HasTag("b"))),
            Rule.AnyOf(listOf(Rule.Not(Rule.InList(setOf(1L))), Rule.HasTag("x"))),
            Rule.AllOf(listOf(Rule.HasTag("a"), Rule.Not(Rule.InList(setOf(1L, 2L))))),
        )
        val tasks = listOf(2L, 3L).flatMap { list ->
            listOf(emptyList(), listOf("a"), listOf("b"), listOf("x")).map { testTask(listId = list, tags = it) }
        }
        for (rule in rules) {
            val pruned = rule.withoutLists(gone)
            assertThat(pruned).isNotEqualTo(rule)
            for (task in tasks) assertThat(pruned.matches(task, day)).isEqualTo(rule.matches(task, day))
        }
        assertThat(rules[0].withoutLists(gone))
            .isEqualTo(Rule.Not(Rule.AllOf(listOf(Rule.InList(emptySet()), Rule.HasTag("x")))))
        assertThat(rules[0].withoutLists { false }).isEqualTo(rules[0])
    }

    @Test
    fun `only a week range reads the week start`() {
        assertThat(Rule.AllOf(listOf(Rule.Not(Rule.Due(DueSpec.ThisWeek)))).readsWeekStart).isTrue()
        assertThat(Rule.AllOf(listOf(Rule.Due(DueSpec.ThisMonth), Rule.Due(DueSpec.NextDays(7)))).readsWeekStart).isFalse()
    }

    @Test
    fun `a saved filter is read with its clock`() {
        val day = LocalDate.of(2026, 11, 26)
        val filter = SavedFilter(1, "f", Rule.Due(DueSpec.ThisWeek))
        val clock = clockOn(day)
        fun matches(task: Task, ruleClock: RuleClock?) =
            TaskFiltering.matches(task, TaskFilter.Saved(1), clock.todayStart, clock.todayEnd, filter, ruleClock = ruleClock)
        assertThat(matches(dueOn(day), clock)).isTrue()
        assertThat(matches(dueOn(day.plusDays(7)), clock)).isFalse()
        assertThat(matches(dueOn(day), null)).isFalse()
    }

    @Test
    fun `the due date settles a rule only where nothing else decides`() {
        val day = LocalDate.of(2026, 11, 26)
        val clock = clockOn(day)
        val thisWeek = Rule.Due(DueSpec.ThisWeek)
        val inWeek = dueOn(day)
        val later = dueOn(day.plusDays(30))
        val rule = Rule.AllOf(listOf(thisWeek, Rule.Not(Rule.MinPriority(Priority.HIGH))))
        assertThat(rule.dueVerdict(inWeek, clock)).isNull()
        assertThat(rule.dueVerdict(later, clock)).isFalse()
        assertThat(Rule.AnyOf(listOf(thisWeek, Rule.HasTag("a"))).dueVerdict(inWeek, clock)).isTrue()
        assertThat(Rule.AnyOf(listOf(thisWeek, Rule.HasTag("a"))).dueVerdict(later, clock)).isNull()
        assertThat(Rule.Not(thisWeek).dueVerdict(later, clock)).isTrue()
        assertThat(Rule.Everything.dueVerdict(later, clock)).isTrue()
        val filter = SavedFilter(1, "f", rule)
        assertThat(filter.admitsDueOf(inWeek, clock)).isTrue()
        assertThat(filter.admitsDueOf(later, clock)).isFalse()
    }

    @Test
    fun `flat criteria round-trip through a rule`() {
        val all = FilterCriteria(
            due = setOf(DueWindow.TODAY, DueWindow.NO_DATE),
            listIds = setOf(1L),
            listsElsewhere = setOf("EXTERNAL:2"),
            tags = setOf("x"),
            tagMatch = TagMatch.ALL,
            minPriority = Priority.LOW,
        )
        val samples = listOf(
            FilterCriteria(),
            all,
            all.copy(tagMatch = TagMatch.ANY),
            all.copy(tags = setOf("a", "b")),
            all.copy(listIds = emptySet()),
            all.copy(listsElsewhere = emptySet(), due = setOf(DueWindow.OVERDUE)),
        )
        for (criteria in samples) assertThat(FilterCriteria.of(criteria.toRule())).isEqualTo(criteria)
    }

    @Test
    fun `a single criterion reads as flat too`() {
        assertThat(FilterCriteria.of(Rule.InList(setOf(1L)))).isEqualTo(FilterCriteria(listIds = setOf(1L)))
        assertThat(FilterCriteria.of(Rule.Due(DueSpec.Window(DueWindow.TODAY)))).isEqualTo(FilterCriteria(due = setOf(DueWindow.TODAY)))
        assertThat(FilterCriteria.of(Rule.AnyOf(listOf(Rule.HasTag("a"), Rule.HasTag("b")))))
            .isEqualTo(FilterCriteria(tags = setOf("a", "b")))
        assertThat(FilterCriteria.of(Rule.AllOf(listOf(Rule.HasTag("a"), Rule.InList(setOf(1L)), Rule.HasTag("b")))))
            .isEqualTo(FilterCriteria(listIds = setOf(1L), tags = setOf("a", "b"), tagMatch = TagMatch.ALL))
    }

    @Test
    fun `rules beyond the flat form have none`() {
        val notFlat = listOf(
            Rule.Not(Rule.HasTag("a")),
            Rule.Due(DueSpec.ThisWeek),
            Rule.AnyOf(listOf(Rule.HasTag("a"), Rule.InList(setOf(1L)))),
            Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.InList(setOf(2L)))),
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.HasTag("a"))), Rule.AllOf(listOf(Rule.HasTag("b"))))),
            Rule.AllOf(listOf(Rule.AnyOf(emptyList()))),
            Rule.InList(emptySet()),
            Rule.AllOf(listOf(Rule.AllOf(listOf(Rule.Due(DueSpec.Window(DueWindow.TODAY)))))),
            Rule.AllOf(listOf(Rule.HasTag("a"), Rule.AnyOf(listOf(Rule.HasTag("b"))))),
        )
        for (rule in notFlat) assertThat(FilterCriteria.of(rule)).isNull()
    }

    @Test
    fun `a filter without a flat form presets nothing`() {
        val filter = SavedFilter(1, "f", Rule.Not(Rule.InList(setOf(1L))))
        assertThat(filter.newTaskPreset(LocalDate.of(2026, 11, 26))).isEqualTo(NewTaskPreset())
        assertThat(filter.withListsIn(setOf(2L)).rule).isEqualTo(Rule.Not(Rule.InList(emptySet())))
    }

    private fun startsOn(day: LocalDate) = testTask(start = allDayInstantOf(day), isAllDay = true)

    @Test
    fun `start conditions read the start date as due conditions read the due date`() {
        val day = LocalDate.of(2026, 11, 26)
        fun start(spec: DueSpec) = Rule.Start(spec)
        val started = startsOn(day.minusDays(3))
        val startsToday = testTask(start = Instant.fromEpochMilliseconds(day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()))
        val startsLater = startsOn(day.plusDays(2)).copy(due = allDayInstantOf(day.minusDays(1)))
        val unstarted = dueOn(day)

        assertThat(start(DueSpec.Window(DueWindow.OVERDUE)).matches(started, day)).isTrue()
        assertThat(start(DueSpec.Window(DueWindow.TODAY)).matches(startsToday, day)).isTrue()
        assertThat(start(DueSpec.Window(DueWindow.UPCOMING)).matches(startsLater, day)).isTrue()
        assertThat(start(DueSpec.Window(DueWindow.NO_DATE)).matches(unstarted, day)).isTrue()
        assertThat(start(DueSpec.Window(DueWindow.NO_DATE)).matches(started, day)).isFalse()
        // The due date says nothing about the start.
        assertThat(start(DueSpec.Window(DueWindow.OVERDUE)).matches(startsLater, day)).isFalse()
        assertThat(start(DueSpec.Window(DueWindow.TODAY)).matches(unstarted, day)).isFalse()
    }

    @Test
    fun `has a start date admits every started task, past or future, and no other`() {
        val day = LocalDate.of(2026, 11, 26)
        val dated = Rule.Start(DueSpec.Dated)
        assertThat(dated.matches(startsOn(day.minusYears(1)), day)).isTrue()
        assertThat(dated.matches(startsOn(day.plusYears(1)), day)).isTrue()
        assertThat(dated.matches(dueOn(day), day)).isFalse()
        assertThat(Rule.Due(DueSpec.Dated).matches(dueOn(day), day)).isTrue()
        assertThat(Rule.Due(DueSpec.Dated).matches(startsOn(day), day)).isFalse()
    }

    @Test
    fun `start ranges count days as due ranges do`() {
        val today = LocalDate.of(2026, 11, 26) // a Thursday
        val week = (-10L..10L).map { today.plusDays(it) }.filter { Rule.Start(DueSpec.ThisWeek).matches(startsOn(it), today) }
        assertThat(week).containsExactlyElementsIn((0L..6L).map { LocalDate.of(2026, 11, 23).plusDays(it) }).inOrder()
        assertThat(Rule.Start(DueSpec.NextDays(2)).matches(startsOn(today.plusDays(2)), today)).isTrue()
        assertThat(Rule.Start(DueSpec.NextDays(2)).matches(startsOn(today.plusDays(3)), today)).isFalse()
        assertThat(Rule.Start(DueSpec.ThisWeek).readsWeekStart).isTrue()
        assertThat(Rule.Start(DueSpec.ThisMonth).readsWeekStart).isFalse()
    }

    @Test
    fun `a start condition never settles a due verdict`() {
        val day = LocalDate.of(2026, 11, 26)
        val rule = Rule.AllOf(listOf(Rule.Start(DueSpec.Dated), Rule.Due(DueSpec.Window(DueWindow.TODAY))))
        assertThat(Rule.Start(DueSpec.Dated).dueVerdict(dueOn(day), clockOn(day))).isNull()
        assertThat(rule.dueVerdict(dueOn(day), clockOn(day))).isNull()
        assertThat(rule.dueVerdict(dueOn(day.plusDays(1)), clockOn(day))).isFalse()
    }
}
