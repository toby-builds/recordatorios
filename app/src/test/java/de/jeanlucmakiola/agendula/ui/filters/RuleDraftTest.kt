package de.jeanlucmakiola.agendula.ui.filters

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import org.junit.jupiter.api.Test

class RuleDraftTest {

    private val work = Rule.InList(setOf(1L))
    private val focus = Rule.HasTag("focus")
    private val high = Rule.MinPriority(Priority.HIGH)
    private val nested = Rule.AllOf(listOf(work, Rule.AnyOf(listOf(focus, high)), Rule.Not(Rule.HasTag("someday"))))

    @Test
    fun `a rule the simple form can show opens there, any other in the advanced editor`() {
        assertThat(RuleDraft.of(work).simple).isEqualTo(SimpleRule(listIds = setOf(1L)))
        val advanced = RuleDraft.of(nested)
        assertThat(advanced.advanced).isTrue()
        assertThat(advanced.rule).isEqualTo(nested)
    }

    @Test
    fun `the advanced editor gets a group at the root and no double negation`() {
        assertThat(Rule.Not(Rule.Not(work)).forAdvanced()).isEqualTo(Rule.AllOf(listOf(work)))
        assertThat(Rule.Not(Rule.AnyOf(listOf(Rule.Not(Rule.Not(focus))))).forAdvanced())
            .isEqualTo(Rule.Not(Rule.AnyOf(listOf(focus))))
        assertThat(nested.forAdvanced()).isEqualTo(nested)
    }

    @Test
    fun `simple to advanced always, back only while the simple form can show the rule`() {
        val simple = RuleDraft.of(SimpleRule(match = Match.ANY, listIds = setOf(1L), tags = setOf("focus")))
        val advanced = simple.toAdvanced()
        assertThat(advanced.advanced).isTrue()
        assertThat(advanced.rule).isEqualTo(simple.rule)
        assertThat(advanced.toSimple()).isEqualTo(simple)

        val grown = advanced.editAdvanced { it.addTo(emptyList(), Rule.AllOf(listOf(high, focus))) }
        assertThat(grown.canSimplify).isFalse()
        assertThat(grown.toSimple()).isEqualTo(grown)
        assertThat(grown.editAdvanced { it.removeAt(listOf(2)) }.toSimple().simple).isEqualTo(simple.simple)
    }

    @Test
    fun `each editor's changes only apply in it`() {
        val simple = RuleDraft.of(SimpleRule())
        assertThat(simple.editAdvanced { Rule.Everything.toggleNot() }).isEqualTo(simple)
        val advanced = simple.toAdvanced()
        assertThat(advanced.editSimple { it.copy(minPriority = Priority.LOW) }).isEqualTo(advanced)
    }

    @Test
    fun `a look at the advanced editor brings the simple form back as it was left`() {
        val any = RuleDraft.of(SimpleRule()).editSimple { it.copy(match = Match.ANY) }
        assertThat(any.toAdvanced().toSimple().simple!!.match).isEqualTo(Match.ANY)
        val changed = any.toAdvanced().editAdvanced { it.addTo(emptyList(), work) }
        assertThat(changed.toSimple().simple).isEqualTo(SimpleRule(listIds = setOf(1L)))
    }

    @Test
    fun `is not drops out of a section once nothing in it is picked`() {
        val draft = RuleDraft.of(SimpleRule(tags = setOf("a"), tagsNegated = true))
            .editSimple { it.copy(tags = emptySet()) }
        assertThat(draft.simple!!.tagsNegated).isFalse()
        assertThat(draft.editSimple { it.copy(tags = setOf("b")) }.rule)
            .isEqualTo(Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.HasTag("b"))))))
    }

    @Test
    fun `the simple form keeps a choice its rule can't hold`() {
        val any = RuleDraft.of(SimpleRule()).editSimple { it.copy(match = Match.ANY) }
        assertThat(any.simple!!.match).isEqualTo(Match.ANY)
        assertThat(any.rule).isEqualTo(Rule.Everything)
        val picked = any.editSimple { it.copy(listIds = setOf(1L), tags = setOf("a")) }
        assertThat(picked.rule).isEqualTo(Rule.AnyOf(listOf(work, Rule.AnyOf(listOf(Rule.HasTag("a"))))))
    }

    @Test
    fun `conditions and groups are added, changed and removed by path`() {
        var rule: Rule = Rule.AllOf(emptyList())
        rule = rule.addTo(emptyList(), work)
        rule = rule.addTo(emptyList(), newGroupUnder(rule))
        assertThat(rule.at(listOf(1))).isEqualTo(Rule.AnyOf(emptyList()))
        rule = rule.addTo(listOf(1), focus).addTo(listOf(1), high)
        rule = rule.addTo(emptyList(), Rule.Not(Rule.HasTag("someday")))
        assertThat(rule).isEqualTo(nested)

        assertThat(rule.updateAt(listOf(1, 0), Rule::toggleNot).at(listOf(1, 0))).isEqualTo(Rule.Not(focus))
        assertThat(rule.updateAt(listOf(2), Rule::toggleNot).at(listOf(2))).isEqualTo(Rule.HasTag("someday"))
        assertThat(rule.updateAt(listOf(1)) { it.withGroupMatch(Match.ALL) }.at(listOf(1))).isEqualTo(Rule.AllOf(listOf(focus, high)))
        assertThat(rule.removeAt(listOf(1, 0)).at(listOf(1))).isEqualTo(Rule.AnyOf(listOf(high)))
        assertThat(rule.removeAt(emptyList())).isEqualTo(rule)
        assertThat(rule.removeAt(listOf(9))).isEqualTo(rule)
        assertThat(rule.updateAt(listOf(0, 3)) { Rule.Everything }).isEqualTo(rule)
    }

    @Test
    fun `a negated group keeps its negation through changes inside it`() {
        var rule: Rule = Rule.AllOf(listOf(Rule.Not(Rule.AnyOf(listOf(focus)))))
        rule = rule.addTo(listOf(0), high)
        assertThat(rule.at(listOf(0))).isEqualTo(Rule.Not(Rule.AnyOf(listOf(focus, high))))
        assertThat(rule.at(listOf(0, 1))).isEqualTo(high)
        rule = rule.updateAt(listOf(0)) { it.withGroupMatch(Match.ALL) }
        assertThat(rule.at(listOf(0))).isEqualTo(Rule.Not(Rule.AllOf(listOf(focus, high))))
        rule = rule.removeAt(listOf(0, 0))
        assertThat(rule.at(listOf(0))).isEqualTo(Rule.Not(Rule.AllOf(listOf(high))))
        assertThat(rule.at(listOf(0))!!.isGroup).isTrue()
        assertThat(rule.at(listOf(0, 0))!!.field).isEqualTo(RuleField.PRIORITY)
    }

    @Test
    fun `a new group is of the other kind than its parent`() {
        assertThat(newGroupUnder(Rule.AllOf(emptyList()))).isEqualTo(Rule.AnyOf(emptyList()))
        assertThat(newGroupUnder(Rule.Not(Rule.AnyOf(emptyList())))).isEqualTo(Rule.AllOf(emptyList()))
    }

    @Test
    fun `templates fill in the rules they name`() {
        val tags = listOf("Waiting", "nextaction")
        fun rule(template: FilterTemplate) = template.form(nextList = 2L, tags = tags).toRule()

        assertThat(rule(FilterTemplate.NEXT_ACTIONS)).isEqualTo(
            Rule.AnyOf(listOf(Rule.InList(setOf(2L)), Rule.AnyOf(listOf(Rule.HasTag("nextaction"))))),
        )
        assertThat(rule(FilterTemplate.THIS_WEEK)).isEqualTo(
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(DueSpec.Window(DueWindow.OVERDUE)), Rule.Due(DueSpec.ThisWeek))))),
        )
        assertThat(rule(FilterTemplate.THIS_MONTH)).isEqualTo(Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(DueSpec.ThisMonth))))))
        assertThat(rule(FilterTemplate.HIGH_PRIORITY)).isEqualTo(Rule.AllOf(listOf(high)))
        assertThat(rule(FilterTemplate.WAITING_FOR)).isEqualTo(Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.HasTag("Waiting"))))))
        assertThat(rule(FilterTemplate.NO_DATE))
            .isEqualTo(Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(DueSpec.Window(DueWindow.NO_DATE)))))))
        // Every template opens in the simple editor.
        for (template in FilterTemplate.entries) assertThat(RuleDraft.of(rule(template)).simple).isNotNull()
    }

    @Test
    fun `with the list skipped and no tags in use the GTD template still asks for the tag`() {
        assertThat(FilterTemplate.NEXT_ACTIONS.form(nextList = null, tags = emptyList()))
            .isEqualTo(SimpleRule(match = Match.ANY, tags = setOf("nextAction")))
    }

    @Test
    fun `a rule that admits every task by its shape is told apart from one that narrows`() {
        val empty = Rule.AllOf(emptyList())
        val nothing = Rule.AnyOf(emptyList())
        assertThat(Rule.AllOf(listOf(empty)).admitsEverything).isTrue()
        assertThat(Rule.AllOf(listOf(Rule.Not(nothing))).admitsEverything).isTrue()
        assertThat(Rule.Not(Rule.InList(emptySet())).admitsEverything).isTrue()
        assertThat(Rule.MinPriority(Priority.NONE).admitsEverything).isTrue()
        assertThat(Rule.AnyOf(listOf(work, empty)).admitsEverything).isTrue()
        assertThat(Rule.AllOf(listOf(work, empty)).admitsEverything).isFalse()
        assertThat(Rule.Not(Rule.InList(emptySet(), setOf("EXTERNAL:1"))).admitsEverything).isFalse()
        assertThat(nothing.admitsEverything).isFalse()
    }

    @Test
    fun `a result survives the trip between screens`() {
        val rule = Rule.AllOf(listOf(Rule.InList(setOf(3L), setOf("EXTERNAL:9")), Rule.Not(Rule.HasTag("a,b(c)")), Rule.Due(DueSpec.NextDays(5))))
        for (result in listOf(RuleEditResult.Rules(rule), RuleEditResult.Filter(12))) {
            assertThat(RuleEditResult.decode(result.encode())).isEqualTo(result)
        }
        assertThat(RuleEditResult.decode("rules:nope(")).isNull()
        assertThat(RuleEditResult.decode("other")).isNull()
    }

}
