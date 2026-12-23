package de.jeanlucmakiola.agendula.ui.filters

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.FilterCriteria
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.TagMatch
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.matches
import de.jeanlucmakiola.agendula.domain.startOfDay
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class SimpleRuleTest {

    private val today = window(DueWindow.TODAY)
    private val overdue = window(DueWindow.OVERDUE)
    private val noDate = window(DueWindow.NO_DATE)

    private val forms = listOf(
        SimpleRule(listIds = setOf(1L)),
        SimpleRule(match = Match.ANY, listIds = setOf(1L), tags = setOf("nextAction")),
        SimpleRule(due = setOf(overdue, DueSpec.ThisWeek), dueNegated = true),
        SimpleRule(due = setOf(DueSpec.NextDays(7), noDate, today)),
        SimpleRule(listIds = setOf(1L, 2L), listsElsewhere = setOf("EXTERNAL:3"), listsNegated = true),
        SimpleRule(listsElsewhere = setOf("EXTERNAL:3")),
        SimpleRule(tags = setOf("a", "b"), tagMatch = TagMatch.ALL, tagsNegated = true),
        SimpleRule(tags = setOf("a"), tagMatch = TagMatch.ALL),
        SimpleRule(tags = setOf("a")),
        SimpleRule(minPriority = Priority.MEDIUM),
        SimpleRule(start = setOf(DueSpec.Dated)),
        SimpleRule(start = setOf(overdue, today, DueSpec.NextDays(3)), startNegated = true),
        SimpleRule(due = setOf(noDate), start = setOf(DueSpec.ThisWeek), listIds = setOf(2L)),
        SimpleRule(
            match = Match.ANY,
            due = setOf(DueSpec.ThisMonth),
            listIds = setOf(4L),
            tags = setOf("x", "y"),
            tagsNegated = true,
            minPriority = Priority.HIGH,
        ),
    )

    @Test
    fun `every form that narrows reads back from its rule unchanged`() {
        for (form in forms) assertThat(SimpleRule.of(form.toRule())).isEqualTo(form)
    }

    @Test
    fun `every rule the form writes is written again unchanged`() {
        for (rule in forms.map { it.toRule() }) assertThat(SimpleRule.of(rule)!!.toRule()).isEqualTo(rule)
    }

    @Test
    fun `a form that narrows by nothing is every task, whatever its match`() {
        assertThat(SimpleRule().toRule()).isEqualTo(Rule.Everything)
        assertThat(SimpleRule(match = Match.ANY).toRule()).isEqualTo(Rule.Everything)
        assertThat(SimpleRule.of(Rule.Everything)).isEqualTo(SimpleRule())
    }

    @Test
    fun `filters made by the flat editor keep their rule`() {
        val criteria = listOf(
            FilterCriteria(),
            FilterCriteria(due = setOf(DueWindow.TODAY, DueWindow.OVERDUE)),
            FilterCriteria(listIds = setOf(1L), listsElsewhere = setOf("EXTERNAL:2"), minPriority = Priority.LOW),
            FilterCriteria(tags = setOf("b", "a"), tagMatch = TagMatch.ALL),
            FilterCriteria(due = setOf(DueWindow.NO_DATE), tags = setOf("x"), minPriority = Priority.HIGH, listIds = setOf(5L)),
        )
        for (flat in criteria) {
            val rule = flat.toRule()
            assertThat(SimpleRule.of(rule)!!.toRule()).isEqualTo(rule)
        }
    }

    @Test
    fun `the GTD case is any of list Next and tag nextAction, also as built in the advanced editor`() {
        val form = SimpleRule(match = Match.ANY, listIds = setOf(7L), tags = setOf("nextAction"))
        assertThat(form.toRule()).isEqualTo(
            Rule.AnyOf(listOf(Rule.InList(setOf(7L)), Rule.AnyOf(listOf(Rule.HasTag("nextAction"))))),
        )
        assertThat(SimpleRule.of(Rule.AnyOf(listOf(Rule.HasTag("nextAction"), Rule.InList(setOf(7L)))))).isEqualTo(form)
    }

    @Test
    fun `a lone criterion reads as all rules`() {
        assertThat(SimpleRule.of(Rule.InList(setOf(3L)))).isEqualTo(SimpleRule(listIds = setOf(3L)))
        assertThat(SimpleRule.of(Rule.Not(Rule.HasTag("someday"))))
            .isEqualTo(SimpleRule(tags = setOf("someday"), tagsNegated = true))
        assertThat(SimpleRule.of(Rule.Due(DueSpec.ThisWeek))).isEqualTo(SimpleRule(due = setOf(DueSpec.ThisWeek)))
    }

    @Test
    fun `bare tags take the top group's all or any, bare due conditions only an any`() {
        val tags = listOf(Rule.HasTag("a"), Rule.InList(setOf(1L)), Rule.HasTag("b"))
        assertThat(SimpleRule.of(Rule.AllOf(tags)))
            .isEqualTo(SimpleRule(listIds = setOf(1L), tags = setOf("a", "b"), tagMatch = TagMatch.ALL))
        assertThat(SimpleRule.of(Rule.AnyOf(tags)))
            .isEqualTo(SimpleRule(match = Match.ANY, listIds = setOf(1L), tags = setOf("a", "b"), tagMatch = TagMatch.ANY))
        val dues = listOf(Rule.Due(today), Rule.Due(DueSpec.ThisMonth))
        assertThat(SimpleRule.of(Rule.AnyOf(dues))).isEqualTo(SimpleRule(match = Match.ANY, due = setOf(today, DueSpec.ThisMonth)))
        assertThat(SimpleRule.of(Rule.AllOf(dues))).isNull()
    }

    @Test
    fun `shapes read differently from how they are written mean the same`() {
        val zone = ZoneId.of("Europe/Berlin")
        val day = LocalDate.of(2026, 11, 26)
        val clock = RuleClock(startOfDay(day, zone), startOfDay(day.plusDays(1), zone), zone, DayOfWeek.MONDAY)
        val tasks = listOf(
            testTask(listId = 1, tags = listOf("a")),
            testTask(listId = 2, tags = listOf("a", "b")),
            testTask(listId = 1, due = allDayInstantOf(day), isAllDay = true),
            testTask(listId = 3, tags = listOf("b"), due = allDayInstantOf(day.plusDays(9)), isAllDay = true),
            testTask(listId = 3, priority = Priority.HIGH),
        )
        val rules = listOf(
            Rule.AllOf(listOf(Rule.HasTag("a"), Rule.InList(setOf(1L)), Rule.HasTag("b"))),
            Rule.AnyOf(listOf(Rule.HasTag("b"), Rule.Due(today), Rule.MinPriority(Priority.HIGH), Rule.Due(DueSpec.NextDays(3)))),
            Rule.AllOf(listOf(Rule.Not(Rule.InList(setOf(3L))), Rule.HasTag("a"))),
            Rule.Not(Rule.AnyOf(listOf(Rule.Due(today)))),
        )
        for (rule in rules) {
            val written = SimpleRule.of(rule)!!.toRule()
            for (task in tasks) assertThat(written.matches(task, clock)).isEqualTo(rule.matches(task, clock))
        }
    }

    @Test
    fun `shapes the form can't show need the advanced editor`() {
        val notSimple = listOf(
            Rule.AnyOf(emptyList()),
            Rule.Not(Rule.Not(Rule.HasTag("a"))),
            Rule.Not(Rule.MinPriority(Priority.HIGH)),
            Rule.MinPriority(Priority.NONE),
            Rule.InList(emptySet()),
            Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.InList(setOf(2L)))),
            Rule.AllOf(listOf(Rule.HasTag("a"), Rule.AnyOf(listOf(Rule.HasTag("b"))))),
            Rule.AllOf(listOf(Rule.Not(Rule.HasTag("a")), Rule.HasTag("b"))),
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(today), Rule.HasTag("a"))))),
            Rule.AllOf(listOf(Rule.AllOf(listOf(Rule.Due(today))))),
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(DueSpec.NextDays(3)), Rule.Due(DueSpec.NextDays(7)))))),
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.HasTag("a"), Rule.HasTag("a"))))),
            Rule.AllOf(listOf(Rule.AllOf(emptyList()))),
            Rule.Not(Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("a")))),
        )
        for (rule in notSimple) assertThat(SimpleRule.of(rule)).isNull()
    }

    @Test
    fun `a second next N days replaces the first`() {
        val form = SimpleRule().toggleDue(DueSpec.NextDays(3)).toggleDue(today).toggleDue(DueSpec.NextDays(7))
        assertThat(form.due).containsExactly(today, DueSpec.NextDays(7))
        assertThat(form.withNextDays(null).due).containsExactly(today)
        assertThat(form.toggleDue(today).due).containsExactly(DueSpec.NextDays(7))
    }

    private fun window(window: DueWindow) = DueSpec.Window(window)

    @Test
    fun `start conditions read as their own section, beside due ones`() {
        val bare = Rule.AnyOf(listOf(Rule.Start(DueSpec.Dated), Rule.Start(today)))
        assertThat(SimpleRule.of(bare)).isEqualTo(SimpleRule(match = Match.ANY, start = setOf(DueSpec.Dated, today)))
        assertThat(SimpleRule.of(Rule.Start(DueSpec.Dated))).isEqualTo(SimpleRule(start = setOf(DueSpec.Dated)))
        // Due and start mixed in one group has no simple form.
        assertThat(SimpleRule.of(Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Start(today), Rule.Due(today))))))).isNull()
        assertThat(SimpleRule().toggleStart(DueSpec.NextDays(3)).toggleStart(DueSpec.NextDays(7)).start).containsExactly(DueSpec.NextDays(7))
        assertThat(SimpleRule(start = setOf(today), startNegated = true).toggleStart(today).tidy().startNegated).isFalse()
    }
}
