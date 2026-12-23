package de.jeanlucmakiola.agendula.ui.views

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.ui.filters.minPriorityLabel

/**
 * A view's scope in a line: "Everything" without one, else its conditions, as in
 * "List Work and tag next". [lists] names the lists by id; one missing from it
 * reads as deleted.
 */
@Composable
fun scopeSummary(scope: Rule?, lists: Map<Long, String>): String =
    if (scope == null || scope == Rule.Everything) stringResource(R.string.view_scope_everything) else ruleSummary(scope, lists)

@Composable
private fun ruleSummary(rule: Rule, lists: Map<Long, String>): String = when (rule) {
    is Rule.AllOf -> joined(rule.children, lists, R.string.view_scope_and, R.string.view_scope_everything)
    is Rule.AnyOf -> joined(rule.children, lists, R.string.view_scope_or, R.string.view_scope_nothing)
    is Rule.Not -> stringResource(R.string.view_scope_not, ruleSummary(rule.child, lists))
    is Rule.InList -> {
        val deleted = stringResource(R.string.view_scope_list_deleted)
        val names = rule.listIds.map { lists[it] ?: deleted }.sorted() +
            List(rule.elsewhere.size) { stringResource(R.string.view_scope_list_elsewhere) }
        if (names.isEmpty()) stringResource(R.string.view_scope_nothing) else stringResource(R.string.view_scope_list, names.joinToString(", "))
    }
    is Rule.HasTag -> stringResource(R.string.view_scope_tag, rule.tag)
    is Rule.MinPriority -> minPriorityLabel(rule.priority)
    is Rule.Due -> when (val spec = rule.spec) {
        is DueSpec.Window -> stringResource(
            when (spec.window) {
                DueWindow.OVERDUE -> R.string.view_scope_due_overdue
                DueWindow.TODAY -> R.string.view_scope_due_today
                DueWindow.UPCOMING -> R.string.view_scope_due_upcoming
                DueWindow.NO_DATE -> R.string.view_scope_due_none
            },
        )
        DueSpec.Dated -> stringResource(R.string.view_scope_due_dated)
        DueSpec.ThisWeek -> stringResource(R.string.view_scope_due_week)
        DueSpec.ThisMonth -> stringResource(R.string.view_scope_due_month)
        is DueSpec.NextDays -> pluralStringResource(R.plurals.view_scope_due_next_days, spec.days, spec.days)
    }
    is Rule.Start -> when (val spec = rule.spec) {
        is DueSpec.Window -> stringResource(
            when (spec.window) {
                DueWindow.OVERDUE -> R.string.view_scope_start_past
                DueWindow.TODAY -> R.string.view_scope_start_today
                DueWindow.UPCOMING -> R.string.view_scope_start_upcoming
                DueWindow.NO_DATE -> R.string.view_scope_start_none
            },
        )
        DueSpec.Dated -> stringResource(R.string.view_scope_start_dated)
        DueSpec.ThisWeek -> stringResource(R.string.view_scope_start_week)
        DueSpec.ThisMonth -> stringResource(R.string.view_scope_start_month)
        is DueSpec.NextDays -> pluralStringResource(R.plurals.view_scope_start_next_days, spec.days, spec.days)
    }
}

@Composable
private fun joined(children: List<Rule>, lists: Map<Long, String>, join: Int, empty: Int): String {
    if (children.isEmpty()) return stringResource(empty)
    var text = ruleSummary(children.first(), lists)
    children.drop(1).forEach { text = stringResource(join, text, ruleSummary(it, lists)) }
    return text
}
