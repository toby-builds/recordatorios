package de.jeanlucmakiola.agendula.ui.filters

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.TagMatch
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.ui.common.ListColorChip
import de.jeanlucmakiola.floret.components.ConnectedChoiceRow
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf

/**
 * The rules of a filter, scope or block: the simple editor, or the advanced one
 * for a rule it can't show, with a row to switch between them. [onChange] gets
 * each change to apply to the draft.
 */
@Composable
internal fun RuleEditorSections(
    draft: RuleDraft,
    lists: List<TaskList>,
    tagsInUse: List<String>,
    onChange: ((RuleDraft) -> RuleDraft) -> Unit,
) {
    val simple = draft.simple
    if (simple != null) {
        SimpleSections(simple, lists, tagsInUse, onChange = { transform -> onChange { it.editSimple(transform) } })
        Spacer(Modifier.height(16.dp))
        GroupedRow(
            title = stringResource(R.string.filter_advanced),
            summary = stringResource(R.string.filter_advanced_hint),
            position = Position.Alone,
            leading = { Icon(Icons.Rounded.AccountTree, contentDescription = null) },
            trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
            onClick = { onChange { it.toAdvanced() } },
        )
    } else {
        AdvancedEditor(draft.rule, lists, tagsInUse, onChange = { transform -> onChange { it.editAdvanced(transform) } })
        Spacer(Modifier.height(16.dp))
        val canSimplify = draft.canSimplify
        GroupedRow(
            title = stringResource(R.string.filter_simple),
            summary = stringResource(if (canSimplify) R.string.filter_simple_hint else R.string.filter_simple_unavailable),
            position = Position.Alone,
            dimmed = !canSimplify,
            leading = { Icon(Icons.Rounded.Tune, contentDescription = null) },
            trailing = if (canSimplify) {
                { Icon(Icons.Rounded.ChevronRight, contentDescription = null) }
            } else {
                null
            },
            onClick = if (canSimplify) ({ onChange { it.toSimple() } }) else null,
        )
    }
}

/**
 * The simple editor: *all / any* on top, then lists, tags, due, start and priority,
 * each turned round by *is / is not* where that reads. Each multi-choice section
 * leads with an "any" row that is selected while nothing in it is, so an
 * untouched section visibly doesn't narrow.
 */
@Composable
private fun SimpleSections(
    form: SimpleRule,
    lists: List<TaskList>,
    tagsInUse: List<String>,
    onChange: ((SimpleRule) -> SimpleRule) -> Unit,
) {
    var choosingPriority by rememberSaveable { mutableStateOf(false) }
    var choosingDays by rememberSaveable { mutableStateOf<DateField?>(null) }

    GroupedSectionHeader(stringResource(R.string.filter_match_title))
    ConnectedChoiceRow(
        options = Match.entries,
        selected = form.match,
        label = { stringResource(if (it == Match.ALL) R.string.filter_match_all else R.string.filter_match_any) },
        onSelect = { match -> onChange { it.copy(match = match) } },
    )

    if (lists.isNotEmpty()) {
        NegatableHeader(stringResource(R.string.filter_section_lists), form.listsNegated, shown = !form.anyList) { negated ->
            onChange { it.copy(listsNegated = negated) }
        }
        val showAccount = lists.mapTo(HashSet()) { it.accountName }.size > 1
        ChoiceRow(
            title = stringResource(R.string.filter_any_list),
            position = positionOf(0, lists.size + 1),
            selected = form.anyList,
            leading = { Icon(Icons.AutoMirrored.Rounded.ListAlt, contentDescription = null) },
            onClick = { onChange { it.copy(listIds = emptySet(), listsElsewhere = emptySet(), listsNegated = false) } },
        )
        lists.forEachIndexed { index, list ->
            ChoiceRow(
                title = list.name,
                summary = list.accountName.takeIf { showAccount },
                position = positionOf(index + 1, lists.size + 1),
                selected = list.id in form.listIds,
                leading = { ListColorChip(list.color) },
                onClick = { onChange { it.copy(listIds = it.listIds.toggle(list.id)) } },
            )
        }
    }

    // A tag no open task carries any more stays listed while the form uses it, so it can still be unticked.
    val tags = remember(tagsInUse, form.tags) {
        (tagsInUse + form.tags).distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
    run {
        NegatableHeader(stringResource(R.string.filter_section_tags), form.tagsNegated, shown = form.tags.isNotEmpty()) { negated ->
            onChange { it.copy(tagsNegated = negated) }
        }
        ChoiceRow(
            title = stringResource(R.string.filter_any_tag),
            position = positionOf(0, tags.size + 2),
            selected = form.tags.isEmpty(),
            onClick = { onChange { it.copy(tags = emptySet(), tagsNegated = false) } },
        )
        tags.forEachIndexed { index, tag ->
            ChoiceRow(
                title = tag,
                position = positionOf(index + 1, tags.size + 2),
                selected = tag in form.tags,
                onClick = { onChange { it.copy(tags = it.tags.toggle(tag)) } },
            )
        }
        OtherTagRow(position = positionOf(tags.size + 1, tags.size + 2), known = tags, onAdd = { tag -> onChange { it.copy(tags = it.tags + tag) } })
        if (form.tags.size > 1) {
            Spacer(Modifier.height(8.dp))
            GroupedSwitchRow(
                title = stringResource(R.string.filter_match_all_tags),
                summary = stringResource(
                    if (form.tagMatch == TagMatch.ALL) R.string.filter_match_all_on else R.string.filter_match_all_off,
                ),
                checked = form.tagMatch == TagMatch.ALL,
                onCheckedChange = { all -> onChange { it.copy(tagMatch = if (all) TagMatch.ALL else TagMatch.ANY) } },
                position = Position.Alone,
            )
        }
    }

    DateSection(
        title = stringResource(R.string.filter_section_due),
        anyLabel = stringResource(R.string.filter_any_due),
        specs = form.due,
        negated = form.dueNegated,
        label = { dueLabel(it) },
        onNegate = { negated -> onChange { it.copy(dueNegated = negated) } },
        onAny = { onChange { it.copy(due = emptySet(), dueNegated = false) } },
        onToggle = { spec -> onChange { it.toggleDue(spec) } },
        onChooseDays = { choosingDays = DateField.DUE },
    )

    DateSection(
        title = stringResource(R.string.filter_section_start),
        anyLabel = stringResource(R.string.filter_any_start),
        specs = form.start,
        negated = form.startNegated,
        label = { startLabel(it) },
        onNegate = { negated -> onChange { it.copy(startNegated = negated) } },
        onAny = { onChange { it.copy(start = emptySet(), startNegated = false) } },
        onToggle = { spec -> onChange { it.toggleStart(spec) } },
        onChooseDays = { choosingDays = DateField.START },
        withDated = true,
    )

    GroupedSectionHeader(stringResource(R.string.filter_section_priority))
    GroupedRow(
        title = minPriorityLabel(form.minPriority),
        position = Position.Alone,
        trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
        onClick = { choosingPriority = true },
    )

    if (choosingPriority) {
        OptionPicker(
            title = stringResource(R.string.filter_section_priority),
            options = Priority.entries,
            selected = form.minPriority,
            label = { minPriorityLabel(it) },
            onSelect = { priority -> onChange { it.copy(minPriority = priority) } },
            onDismiss = { choosingPriority = false },
        )
    }
    choosingDays?.let { field ->
        NextDaysPicker(
            selected = (if (field == DateField.DUE) form.nextDays else form.startNextDays)?.days,
            withNone = true,
            onSelect = { days ->
                val spec = days?.let(DueSpec::NextDays)
                onChange { if (field == DateField.DUE) it.withNextDays(spec) else it.withStartNextDays(spec) }
            },
            onDismiss = { choosingDays = null },
        )
    }
}

/** Which date a simple-editor section narrows by. */
private enum class DateField { DUE, START }

/**
 * A due or start section: "any", the windows, this week and month, the next
 * days, [DueSpec.Dated] when [withDated], and no date.
 */
@Composable
private fun DateSection(
    title: String,
    anyLabel: String,
    specs: Set<DueSpec>,
    negated: Boolean,
    label: @Composable (DueSpec) -> String,
    onNegate: (Boolean) -> Unit,
    onAny: () -> Unit,
    onToggle: (DueSpec) -> Unit,
    onChooseDays: () -> Unit,
    withDated: Boolean = false,
) {
    NegatableHeader(title, negated, shown = specs.isNotEmpty(), onNegate = onNegate)
    val choices = listOf(DueSpec.Window(DueWindow.OVERDUE), DueSpec.Window(DueWindow.TODAY), DueSpec.Window(DueWindow.UPCOMING)) +
        listOfNotNull(DueSpec.Dated.takeIf { withDated }) + listOf(DueSpec.ThisWeek, DueSpec.ThisMonth)
    val rows = 1 + choices.size + 2
    ChoiceRow(title = anyLabel, position = positionOf(0, rows), selected = specs.isEmpty(), onClick = onAny)
    choices.forEachIndexed { index, spec ->
        ChoiceRow(
            title = label(spec),
            position = positionOf(index + 1, rows),
            selected = spec in specs,
            onClick = { onToggle(spec) },
        )
    }
    val nextDays = specs.firstNotNullOfOrNull { it as? DueSpec.NextDays }
    GroupedRow(
        title = nextDays?.let { label(it) } ?: stringResource(R.string.filter_due_next_days_any),
        position = positionOf(rows - 2, rows),
        selected = nextDays != null,
        trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
        onClick = onChooseDays,
    )
    val noDate = DueSpec.Window(DueWindow.NO_DATE)
    ChoiceRow(
        title = label(noDate),
        position = positionOf(rows - 1, rows),
        selected = noDate in specs,
        onClick = { onToggle(noDate) },
    )
}

/**
 * A section header with an *is / is not* switch at its end, [shown] while the
 * section picks something; "any" can't be turned round.
 */
@Composable
private fun NegatableHeader(title: String, negated: Boolean, shown: Boolean, onNegate: (Boolean) -> Unit) {
    if (!shown) {
        GroupedSectionHeader(title)
        return
    }
    Row(verticalAlignment = Alignment.Bottom) {
        GroupedSectionHeader(title, Modifier.weight(1f))
        ConnectedChoiceRow(
            options = listOf(false, true),
            selected = negated,
            label = { stringResource(if (it) R.string.filter_op_is_not else R.string.filter_op_is) },
            onSelect = onNegate,
            modifier = Modifier.width(NEGATE_WIDTH).padding(bottom = 4.dp),
        )
    }
}

/** Room for the *is / is not* pair, its inset included. */
private val NEGATE_WIDTH = 240.dp

@Composable
internal fun ChoiceRow(
    title: String,
    position: Position,
    selected: Boolean,
    onClick: () -> Unit,
    summary: String? = null,
    leading: @Composable (() -> Unit)? = null,
) {
    GroupedRow(
        title = title,
        summary = summary,
        position = position,
        checked = selected,
        leading = leading,
        onClick = onClick,
    )
}

internal fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

/** A due condition's value, as in "Overdue" or "Next 7 days". */
@Composable
internal fun dueLabel(spec: DueSpec): String = when (spec) {
    is DueSpec.Window -> stringResource(
        when (spec.window) {
            DueWindow.OVERDUE -> R.string.smart_overdue
            DueWindow.TODAY -> R.string.smart_today
            DueWindow.UPCOMING -> R.string.smart_upcoming
            DueWindow.NO_DATE -> R.string.smart_no_date
        },
    )
    DueSpec.Dated -> stringResource(R.string.filter_due_dated)
    DueSpec.ThisWeek -> stringResource(R.string.filter_due_this_week)
    DueSpec.ThisMonth -> stringResource(R.string.filter_due_this_month)
    is DueSpec.NextDays -> pluralStringResource(R.plurals.filter_due_next_days, spec.days, spec.days)
}

/** A start condition's value, as in "In the past" or "Has a start date"; the ranges read as the due ones. */
@Composable
internal fun startLabel(spec: DueSpec): String = when (spec) {
    is DueSpec.Window -> stringResource(
        when (spec.window) {
            DueWindow.OVERDUE -> R.string.filter_start_past
            DueWindow.TODAY -> R.string.smart_today
            DueWindow.UPCOMING -> R.string.smart_upcoming
            DueWindow.NO_DATE -> R.string.filter_start_none
        },
    )
    DueSpec.Dated -> stringResource(R.string.filter_start_dated)
    is DueSpec.Range -> dueLabel(spec)
}

@Composable
internal fun minPriorityLabel(priority: Priority): String = stringResource(
    when (priority) {
        Priority.NONE -> R.string.filter_priority_any
        Priority.LOW -> R.string.filter_priority_low
        Priority.MEDIUM -> R.string.filter_priority_medium
        Priority.HIGH -> R.string.filter_priority_high
    },
)

@Composable
internal fun priorityName(priority: Priority): String = stringResource(
    when (priority) {
        Priority.NONE -> R.string.priority_none
        Priority.LOW -> R.string.priority_low
        Priority.MEDIUM -> R.string.priority_medium
        Priority.HIGH -> R.string.priority_high
    },
)
