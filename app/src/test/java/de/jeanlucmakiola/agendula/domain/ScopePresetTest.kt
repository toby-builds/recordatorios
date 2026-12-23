package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class ScopePresetTest {

    private val zone = ZoneId.of("Europe/Berlin")

    // A Thursday.
    private val today = LocalDate.of(2026, 11, 26)
    private fun clockOn(day: LocalDate) = RuleClock(startOfDay(day, zone), startOfDay(day.plusDays(1), zone), zone, DayOfWeek.MONDAY)
    private val clock = clockOn(today)

    private fun all(vararg rules: Rule) = Rule.AllOf(rules.toList())
    private fun any(vararg rules: Rule) = Rule.AnyOf(rules.toList())
    private fun due(window: DueWindow) = Rule.Due(DueSpec.Window(window))

    @Test
    fun `no scope presets nothing`() {
        assertThat((null as Rule?).scopePreset(clock)).isEqualTo(ScopePreset())
        assertThat(Rule.Everything.scopePreset(clock)).isEqualTo(ScopePreset())
    }

    @Test
    fun `one list the scope keeps tasks to is the list`() {
        assertThat(Rule.InList(setOf(1L)).scopePreset(clock).listId).isEqualTo(1L)
        assertThat(Rule.InList(setOf(1L, 2L)).scopePreset(clock).listId).isNull()
        assertThat(all(Rule.InList(setOf(1L, 2L)), Rule.InList(setOf(2L, 3L))).scopePreset(clock).listId).isEqualTo(2L)
        assertThat(all(Rule.InList(setOf(1L)), Rule.InList(setOf(2L))).scopePreset(clock).listId).isNull()
    }

    @Test
    fun `the conditions at the top give list, tags and priority`() {
        val scope = all(
            Rule.InList(setOf(1L)),
            Rule.HasTag("x"),
            all(Rule.HasTag("y"), Rule.HasTag("x")),
            Rule.MinPriority(Priority.LOW),
            Rule.MinPriority(Priority.MEDIUM),
        )
        assertThat(scope.scopePreset(clock)).isEqualTo(
            ScopePreset(listId = 1L, tags = listOf("x", "y"), priority = Priority.MEDIUM),
        )
    }

    @Test
    fun `nothing under any-of or not is solved for`() {
        assertThat(any(Rule.InList(setOf(1L)), Rule.HasTag("x")).scopePreset(clock)).isEqualTo(ScopePreset())
        assertThat(Rule.Not(Rule.InList(setOf(1L))).scopePreset(clock)).isEqualTo(ScopePreset())
        assertThat(any(Rule.InList(setOf(1L)), Rule.InList(setOf(2L))).scopePreset(clock)).isEqualTo(ScopePreset())
        val mixed = all(Rule.InList(setOf(1L)), any(Rule.HasTag("a"), Rule.HasTag("b")), Rule.Not(Rule.HasTag("c")))
        assertThat(mixed.scopePreset(clock)).isEqualTo(ScopePreset(listId = 1L))
    }

    @Test
    fun `the list is the one every task in the scope is in, whatever joins the conditions`() {
        val either = any(all(Rule.InList(setOf(1L)), Rule.HasTag("x")), all(Rule.InList(setOf(1L)), Rule.MinPriority(Priority.HIGH)))
        assertThat(either.scopePreset(clock)).isEqualTo(ScopePreset(listId = 1L))
        assertThat(all(Rule.InList(setOf(1L)), Rule.Not(Rule.InList(setOf(2L)))).scopePreset(clock).listId).isEqualTo(1L)
    }

    @Test
    fun `the due date is the first of none, today and tomorrow the scope admits`() {
        assertThat(due(DueWindow.TODAY).scopePreset(clock).dueDate).isEqualTo(today)
        assertThat(due(DueWindow.UPCOMING).scopePreset(clock).dueDate).isEqualTo(today.plusDays(1))
        assertThat(due(DueWindow.NO_DATE).scopePreset(clock).dueDate).isNull()
        assertThat(due(DueWindow.OVERDUE).scopePreset(clock).dueDate).isNull()
        assertThat(Rule.Due(DueSpec.ThisWeek).scopePreset(clock).dueDate).isEqualTo(today)
        assertThat(Rule.Due(DueSpec.NextDays(3)).scopePreset(clock).dueDate).isEqualTo(today)
        assertThat(Rule.HasTag("x").scopePreset(clock).dueDate).isNull()
    }

    @Test
    fun `due conditions together all have to admit the day`() {
        val upcomingThisWeek = all(due(DueWindow.UPCOMING), Rule.Due(DueSpec.ThisWeek))
        assertThat(upcomingThisWeek.scopePreset(clock).dueDate).isEqualTo(today.plusDays(1))
        // On the week's last day, tomorrow is next week's.
        assertThat(upcomingThisWeek.scopePreset(clockOn(LocalDate.of(2026, 11, 29))).dueDate).isNull()
        assertThat(any(due(DueWindow.TODAY), due(DueWindow.UPCOMING)).scopePreset(clock).dueDate).isNull()
    }

    @Test
    fun `a form reads as the open task it makes`() {
        val form = TaskForm(title = "t", listId = 3, tags = listOf("x"), priority = Priority.HIGH, due = allDayInstantOf(today), isAllDay = true)
        val task = form.asOpenTask()
        assertThat(task.listId).isEqualTo(3L)
        assertThat(task.tags).containsExactly("x")
        assertThat(task.priority).isEqualTo(Priority.HIGH)
        assertThat(task.isClosed).isFalse()
        assertThat(due(DueWindow.TODAY).matches(task, clock)).isTrue()
    }
}
