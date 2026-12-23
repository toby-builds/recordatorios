package de.jeanlucmakiola.agendula.ui.filters

import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.tagsInUse
import kotlinx.coroutines.flow.first

/**
 * A rule being edited: [rule] is what saves, and [simple] the simple editor's
 * form of it while that editor shows, `null` in the advanced one. The form is
 * kept apart so a choice the rule can't hold, like *any rule* with nothing
 * picked, survives while editing.
 */
data class RuleDraft(val rule: Rule, val simple: SimpleRule?, private val left: SimpleRule? = null) {

    val advanced: Boolean get() = simple == null

    /** Whether the simple editor can show the rule as it is now. */
    val canSimplify: Boolean get() = simple != null || SimpleRule.of(rule) != null

    /** Changes the simple form, and the rule with them; nothing in the advanced editor. */
    fun editSimple(transform: (SimpleRule) -> SimpleRule): RuleDraft {
        val form = simple?.let(transform)?.tidy() ?: return this
        return RuleDraft(form.toRule(), form)
    }

    /** Changes the rule in the advanced editor; nothing in the simple one. */
    fun editAdvanced(transform: (Rule) -> Rule): RuleDraft = if (simple != null) this else copy(rule = transform(rule))

    /** Over to the advanced editor, which can show any rule; the simple form is kept for the way back. */
    fun toAdvanced(): RuleDraft = RuleDraft(rule.forAdvanced(), null, simple)

    /**
     * Over to the simple editor, when it can show the rule; the rule stays as it
     * is. Unchanged since leaving it, the form comes back as it was left.
     */
    fun toSimple(): RuleDraft = when {
        simple != null -> this
        left != null && left.toRule() == rule -> RuleDraft(rule, left)
        else -> SimpleRule.of(rule)?.let { RuleDraft(rule, it) } ?: this
    }

    companion object {
        /** [rule] in the simple editor when it can show it, else in the advanced one. */
        fun of(rule: Rule): RuleDraft = SimpleRule.of(rule)?.let { RuleDraft(rule, it) } ?: RuleDraft(rule.forAdvanced(), null)

        fun of(form: SimpleRule): RuleDraft = RuleDraft(form.toRule(), form)
    }
}

/** [template]'s form against the tags in use as read now (none when they can't be), [nextList] for *Next actions*. */
internal suspend fun TasksRepository.templateForm(template: FilterTemplate, nextList: Long?): SimpleRule {
    val tags = runCatching { tagsInUse(tasks(TaskFilter.Smart(SmartList.ALL)).first()) }.getOrDefault(emptyList())
    return template.form(nextList, tags)
}

/** The rules a new filter can start from (#154); the user changes them as they like. */
enum class FilterTemplate {
    NEXT_ACTIONS,
    THIS_WEEK,
    THIS_MONTH,
    HIGH_PRIORITY,
    WAITING_FOR,
    NO_DATE,
    ;

    /**
     * The template's rules. *Next actions* is [nextList] or the next-action tag,
     * the tag alone without a list. Tags are matched by name, ignoring case, to
     * [tags] (the ones in use); one not in use yet is taken as written.
     */
    fun form(nextList: Long?, tags: List<String>): SimpleRule {
        fun tag(name: String) = tags.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
        return when (this) {
            NEXT_ACTIONS -> SimpleRule(
                match = Match.ANY,
                listIds = setOfNotNull(nextList),
                tags = setOf(tag(NEXT_ACTION_TAG)),
            )
            THIS_WEEK -> SimpleRule(due = setOf(DueSpec.Window(DueWindow.OVERDUE), DueSpec.ThisWeek))
            THIS_MONTH -> SimpleRule(due = setOf(DueSpec.ThisMonth))
            HIGH_PRIORITY -> SimpleRule(minPriority = Priority.HIGH)
            WAITING_FOR -> SimpleRule(tags = setOf(tag(WAITING_TAG)))
            NO_DATE -> SimpleRule(due = setOf(DueSpec.Window(DueWindow.NO_DATE)))
        }
    }

    private companion object {
        const val NEXT_ACTION_TAG = "nextAction"
        const val WAITING_TAG = "waiting"
    }
}
