package de.jeanlucmakiola.agendula.ui.filters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.MoreVert
import de.jeanlucmakiola.floret.components.FloretMenu
import de.jeanlucmakiola.floret.components.FloretMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.floret.components.GroupedHint
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSurface
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.identity.FloretDensity

/** A picker the advanced editor has open, for the node at [path]. */
private sealed interface Picking {
    val path: RulePath

    /** [adding] puts a new condition into the group at [path] rather than changing the one there. */
    data class Field(override val path: RulePath, val adding: Boolean) : Picking
    data class Value(override val path: RulePath, val field: RuleField, val adding: Boolean) : Picking
}

/**
 * The advanced editor: the rule as nested groups, each *all of* or *any of*,
 * maybe negated, holding conditions and further groups. [rule] is a group at the
 * root (see [forAdvanced]); [onChange] gets each change to it.
 */
@Composable
internal fun AdvancedEditor(
    rule: Rule,
    lists: List<TaskList>,
    tagsInUse: List<String>,
    onChange: ((Rule) -> Rule) -> Unit,
) {
    var picking by remember { mutableStateOf<Picking?>(null) }
    val listNames = remember(lists) { lists.associate { it.id to it.name } }

    GroupCard(
        group = rule,
        path = emptyList(),
        listNames = listNames,
        onChange = onChange,
        onPick = { picking = it },
        modifier = Modifier.padding(horizontal = GroupedListInset),
    )
    GroupedHint(stringResource(R.string.filter_advanced_note), style = MaterialTheme.typography.bodySmall, verticalPadding = 8.dp)

    when (val open = picking) {
        null -> Unit
        is Picking.Field -> FieldPicker(
            selected = if (open.adding) null else rule.at(open.path)?.field,
            onSelect = { field -> picking = Picking.Value(open.path, field, open.adding) },
            onDismiss = { if (picking == open) picking = null },
        )
        is Picking.Value -> {
            val current = if (open.adding) null else rule.at(open.path)?.positive?.takeIf { it.field == open.field }
            val done = { condition: Rule ->
                onChange { root ->
                    if (open.adding) {
                        root.addTo(open.path, condition)
                    } else {
                        root.updateAt(open.path) { old -> if (old.negated) Rule.Not(condition) else condition }
                    }
                }
            }
            val dismiss = { picking = null }
            when (open.field) {
                RuleField.LIST -> {
                    val list = current as? Rule.InList
                    ListsPicker(
                        lists = lists,
                        selected = list?.listIds.orEmpty(),
                        onDone = { ids -> done(Rule.InList(ids, list?.elsewhere.orEmpty())) },
                        onDismiss = dismiss,
                    )
                }
                RuleField.TAG -> TagPicker(
                    tags = tagsInUse,
                    selected = (current as? Rule.HasTag)?.tag,
                    onSelect = { done(Rule.HasTag(it)) },
                    onDismiss = dismiss,
                )
                RuleField.PRIORITY -> PriorityPicker(
                    selected = (current as? Rule.MinPriority)?.priority,
                    onSelect = { done(Rule.MinPriority(it)) },
                    onDismiss = dismiss,
                )
                RuleField.DUE -> DuePicker(
                    selected = (current as? Rule.Due)?.spec,
                    onSelect = { done(Rule.Due(it)) },
                    onDismiss = dismiss,
                )
                RuleField.START -> DuePicker(
                    selected = (current as? Rule.Start)?.spec,
                    onSelect = { done(Rule.Start(it)) },
                    onDismiss = dismiss,
                    start = true,
                )
            }
        }
    }
}

/** One group: its kind and negation, its children, and the buttons that add to it. */
@Composable
private fun GroupCard(
    group: Rule,
    path: RulePath,
    listNames: Map<Long, String>,
    onChange: ((Rule) -> Rule) -> Unit,
    onPick: (Picking) -> Unit,
    modifier: Modifier = Modifier,
) {
    val match = group.groupMatch ?: Match.ALL
    val children = group.groupChildren
    val nested = path.isNotEmpty()
    GroupedSurface(
        position = Position.Alone,
        color = if (path.size % 2 == 0) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            GroupHeader(
                match = match,
                negated = group.negated,
                deletable = nested,
                onToggleMatch = {
                    val other = if (match == Match.ALL) Match.ANY else Match.ALL
                    onChange { it.updateAt(path) { g -> g.withGroupMatch(other) } }
                },
                onToggleNot = { onChange { it.updateAt(path, Rule::toggleNot) } },
                onDelete = { onChange { it.removeAt(path) } },
            )
            Spacer(Modifier.height(4.dp))
            if (children.isEmpty()) {
                GroupedHint(
                    stringResource(if (match == Match.ALL) R.string.filter_group_empty_all else R.string.filter_group_empty_any),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            children.forEachIndexed { index, child ->
                val childPath = path + index
                if (child.isGroup) {
                    GroupCard(
                        group = child,
                        path = childPath,
                        listNames = listNames,
                        onChange = onChange,
                        onPick = onPick,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                } else {
                    ConditionRow(
                        condition = child,
                        position = conditionPosition(children, index),
                        listNames = listNames,
                        onField = { onPick(Picking.Field(childPath, adding = false)) },
                        onValue = { child.field?.let { onPick(Picking.Value(childPath, it, adding = false)) } },
                        onToggleNot = { onChange { it.updateAt(childPath, Rule::toggleNot) } },
                        onRemove = { onChange { it.removeAt(childPath) } },
                    )
                }
            }
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = { onPick(Picking.Field(path, adding = true)) }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.filter_add_rule))
                }
                TextButton(onClick = { onChange { it.addTo(path, newGroupUnder(group)) } }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.filter_add_group))
                }
            }
        }
    }
}

/** A group's kind, which a tap switches, its negation, and its ⋮ menu. */
@Composable
private fun GroupHeader(
    match: Match,
    negated: Boolean,
    deletable: Boolean,
    onToggleMatch: () -> Unit,
    onToggleNot: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (negated) {
            InlineChip(text = stringResource(R.string.filter_group_not), onClick = onToggleNot, toggles = false)
        }
        InlineChip(
            text = stringResource(if (match == Match.ALL) R.string.filter_group_all else R.string.filter_group_any),
            onClick = onToggleMatch,
        )
        Text(
            stringResource(
                when {
                    negated && match == Match.ALL -> R.string.filter_group_not_all_hint
                    negated -> R.string.filter_group_not_any_hint
                    match == Match.ALL -> R.string.filter_group_all_hint
                    else -> R.string.filter_group_any_hint
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.filter_group_menu))
            }
            FloretMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                groups = listOf(
                    listOfNotNull(
                        FloretMenuItem(
                            stringResource(if (negated) R.string.filter_group_negate_off else R.string.filter_group_negate),
                            Icons.Rounded.DoNotDisturbOn,
                            onClick = onToggleNot,
                        ),
                        if (deletable) FloretMenuItem(stringResource(R.string.filter_group_delete), Icons.Rounded.Delete, onClick = onDelete) else null,
                    ),
                ),
            )
        }
    }
}

/**
 * One condition: what it checks, which a tap changes, its operator, which a tap
 * turns round, and its value, which a tap on the row changes; ✕ removes it.
 */
@Composable
private fun ConditionRow(
    condition: Rule,
    position: Position,
    listNames: Map<Long, String>,
    onField: () -> Unit,
    onValue: () -> Unit,
    onToggleNot: () -> Unit,
    onRemove: () -> Unit,
) {
    val field = condition.field ?: return
    GroupedRow(
        title = conditionValue(condition.positive, listNames),
        position = position,
        minHeight = FloretDensity.nestedRowHeight,
        leading = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                InlineChip(text = fieldLabel(field), onClick = onField, quiet = true)
                InlineChip(text = operatorLabel(field, condition.negated), onClick = onToggleNot, toggles = false)
            }
        },
        trailing = {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.filter_rule_remove))
            }
        },
        onClick = onValue,
    )
}

/** Where the condition at [index] sits in its run of conditions, which read as one connected list. */
private fun conditionPosition(children: List<Rule>, index: Int): Position {
    var first = index
    while (first > 0 && !children[first - 1].isGroup) first--
    var last = index
    while (last < children.lastIndex && !children[last + 1].isGroup) last++
    return positionOf(index - first, last - first + 1)
}

/**
 * A small pill inside a row, tapped in place: a group's kind, a condition's field
 * or operator. [toggles] marks one that switches between two values, which reads
 * as a switch to accessibility; [quiet] draws it without a container.
 */
@Composable
private fun InlineChip(text: String, onClick: () -> Unit, toggles: Boolean = true, quiet: Boolean = false) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (quiet) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (quiet) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.semantics {
            role = Role.Button
            if (toggles) stateDescription = text
        },
    ) {
        Row(
            modifier = Modifier.heightIn(min = 32.dp).padding(start = 12.dp, end = if (toggles) 4.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            if (toggles) Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
    }
}

@Composable
private fun operatorLabel(field: RuleField, negated: Boolean): String = stringResource(
    when {
        field == RuleField.PRIORITY -> if (negated) R.string.filter_op_below else R.string.filter_op_at_least
        negated -> R.string.filter_op_is_not
        else -> R.string.filter_op_is
    },
)

/** What a condition compares against, as in "Work, Home", "focus", "High" or "Next 7 days". */
@Composable
private fun conditionValue(condition: Rule, listNames: Map<Long, String>): String = when (condition) {
    is Rule.InList -> {
        val deleted = stringResource(R.string.view_scope_list_deleted)
        val elsewhere = stringResource(R.string.view_scope_list_elsewhere)
        val names = condition.listIds.map { listNames[it] ?: deleted }.sorted() + List(condition.elsewhere.size) { elsewhere }
        if (names.isEmpty()) stringResource(R.string.filter_value_no_list) else names.joinToString(", ")
    }
    is Rule.HasTag -> condition.tag
    is Rule.MinPriority -> priorityName(condition.priority)
    is Rule.Due -> dueLabel(condition.spec)
    is Rule.Start -> startLabel(condition.spec)
    else -> ""
}
