package de.jeanlucmakiola.agendula.ui.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.ui.common.icon
import de.jeanlucmakiola.agendula.ui.common.labelRes
import de.jeanlucmakiola.agendula.domain.DefaultDueDate
import de.jeanlucmakiola.agendula.domain.DefaultStartDate
import de.jeanlucmakiola.agendula.domain.QuickAddDateSets
import de.jeanlucmakiola.agendula.domain.TaskFormField
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.SelectedCheck
import de.jeanlucmakiola.agendula.ui.common.listAccent
import de.jeanlucmakiola.floret.components.positionOf

/** What a new task's edit form starts out as: its fields, its list, its dates, and the add affordances. */
@Composable
internal fun TaskFormScreen(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    visible: Boolean,
) {
    var showDefaultList by remember { mutableStateOf(false) }
    var showDefaultDue by remember { mutableStateOf(false) }
    var showDefaultStart by remember { mutableStateOf(false) }
    var showQuickAddDateSets by remember { mutableStateOf(false) }

    CollapsingScaffold(
        title = stringResource(R.string.settings_section_task_form),
        onBack = onBack,
        predictiveBack = true,
        visible = visible,
    ) {
        SettingsHint(stringResource(R.string.settings_form_fields_hint))
        Spacer(Modifier.height(8.dp))
        val fields = TaskFormField.entries
        fields.forEachIndexed { index, field ->
            val checked = field in state.settings.defaultEditFields
            GroupedRow(
                title = stringResource(formFieldLabel(field)),
                position = positionOf(index, fields.size),
                leading = {
                    Icon(
                        imageVector = formFieldIcon(field),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                trailing = {
                    Switch(checked = checked, onCheckedChange = { viewModel.setFormFieldDefault(field, it) })
                },
                onClick = { viewModel.setFormFieldDefault(field, !checked) },
            )
        }

        Spacer(Modifier.height(24.dp))
        GroupedRow(
            title = stringResource(R.string.settings_default_list),
            summary = defaultListLabel(state),
            position = Position.Top,
            onClick = { showDefaultList = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_default_due_date),
            summary = stringResource(defaultDueLabel(state.settings.defaultDueDate)),
            position = Position.Middle,
            onClick = { showDefaultDue = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_default_start_date),
            summary = defaultStartSummary(state.settings.defaultStartDate, state.settings.defaultDueDate),
            position = Position.Middle,
            onClick = { showDefaultStart = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_autofocus_title),
            summary = stringResource(R.string.settings_autofocus_title_hint),
            position = Position.Middle,
            trailing = {
                Switch(
                    checked = state.settings.autofocusTitle,
                    onCheckedChange = viewModel::setAutofocusTitle,
                )
            },
            onClick = { viewModel.setAutofocusTitle(!state.settings.autofocusTitle) },
        )
        GroupedRow(
            title = stringResource(R.string.settings_add_subtask_row),
            summary = stringResource(R.string.settings_add_subtask_row_hint),
            position = Position.Middle,
            trailing = {
                Switch(
                    checked = state.settings.showAddSubtaskRow,
                    onCheckedChange = viewModel::setShowAddSubtaskRow,
                )
            },
            onClick = { viewModel.setShowAddSubtaskRow(!state.settings.showAddSubtaskRow) },
        )
        GroupedRow(
            title = stringResource(R.string.settings_bottom_add_bar),
            summary = stringResource(R.string.settings_bottom_add_bar_hint),
            position = Position.Middle,
            trailing = {
                Switch(
                    checked = state.settings.bottomAddBar,
                    onCheckedChange = viewModel::setBottomAddBar,
                )
            },
            onClick = { viewModel.setBottomAddBar(!state.settings.bottomAddBar) },
        )
        GroupedRow(
            title = stringResource(R.string.settings_quick_add_date_sets),
            summary = stringResource(quickAddDateSetsLabel(state.settings.quickAddDateSets)),
            position = Position.Bottom,
            onClick = { showQuickAddDateSets = true },
        )
    }

    if (showDefaultList) {
        DefaultListPicker(
            lists = state.lists,
            selectedId = state.settings.defaultListId,
            onSelect = { viewModel.setDefaultList(it); showDefaultList = false },
            onDismiss = { showDefaultList = false },
        )
    }

    if (showDefaultDue) {
        OptionPicker(
            title = stringResource(R.string.settings_default_due_date),
            options = DefaultDueDate.entries,
            selected = state.settings.defaultDueDate,
            label = { stringResource(defaultDueLabel(it)) },
            onSelect = viewModel::setDefaultDueDate,
            onDismiss = { showDefaultDue = false },
        )
    }

    if (showDefaultStart) {
        OptionPicker(
            title = stringResource(R.string.settings_default_start_date),
            options = DefaultStartDate.entries,
            selected = state.settings.defaultStartDate,
            label = { stringResource(defaultStartLabel(it)) },
            summary = { if (it.needsDue) stringResource(R.string.settings_default_start_needs_due) else null },
            onSelect = viewModel::setDefaultStartDate,
            onDismiss = { showDefaultStart = false },
        )
    }

    if (showQuickAddDateSets) {
        OptionPicker(
            title = stringResource(R.string.settings_quick_add_date_sets),
            options = QuickAddDateSets.entries,
            selected = state.settings.quickAddDateSets,
            label = { stringResource(quickAddDateSetsLabel(it)) },
            summary = {
                stringResource(
                    when (it) {
                        QuickAddDateSets.DUE -> R.string.settings_quick_add_date_sets_due_hint
                        QuickAddDateSets.START -> R.string.settings_quick_add_date_sets_start_hint
                    },
                )
            },
            onSelect = viewModel::setQuickAddDateSets,
            onDismiss = { showQuickAddDateSets = false },
        )
    }
}

private fun quickAddDateSetsLabel(sets: QuickAddDateSets): Int = when (sets) {
    QuickAddDateSets.DUE -> R.string.settings_quick_add_date_sets_due
    QuickAddDateSets.START -> R.string.settings_quick_add_date_sets_start
}

private fun defaultDueLabel(due: DefaultDueDate): Int = when (due) {
    DefaultDueDate.NONE -> R.string.settings_default_due_none
    DefaultDueDate.TODAY -> R.string.settings_default_due_today
    DefaultDueDate.TOMORROW -> R.string.settings_default_due_tomorrow
    DefaultDueDate.DAY_AFTER_TOMORROW -> R.string.settings_default_due_day_after_tomorrow
    DefaultDueDate.NEXT_WEEK -> R.string.settings_default_due_next_week
    DefaultDueDate.NEXT_MONTH -> R.string.settings_default_due_next_month
}

/** The start's label, noting when no default due date gives it one to count from. */
@Composable
private fun defaultStartSummary(start: DefaultStartDate, due: DefaultDueDate): String {
    val label = stringResource(defaultStartLabel(start))
    return if (start.needsDue && due == DefaultDueDate.NONE) {
        stringResource(R.string.settings_default_start_without_due, label)
    } else {
        label
    }
}

private fun defaultStartLabel(start: DefaultStartDate): Int = when (start) {
    DefaultStartDate.NONE -> R.string.settings_default_start_none
    DefaultStartDate.TODAY -> R.string.settings_default_start_today_option
    DefaultStartDate.DUE_DATE -> R.string.settings_default_start_due_date
    DefaultStartDate.DAY_BEFORE_DUE -> R.string.settings_default_start_day_before_due
    DefaultStartDate.WEEK_BEFORE_DUE -> R.string.settings_default_start_week_before_due
}

/**
 * "First available" above the lists a new task can go into, grouped under their
 * account like the editor's list picker. Read-only lists are left out.
 */
@Composable
private fun DefaultListPicker(
    lists: List<TaskList>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val groups = remember(lists) {
        lists.filter { it.id > 0L && it.acceptsWrites }.groupBy { it.accountName }
    }
    FullScreenPicker(title = stringResource(R.string.settings_default_list), onDismiss = onDismiss) {
        val firstSelected = groups.values.none { inAccount -> inAccount.any { it.id == selectedId } }
        GroupedRow(
            title = stringResource(R.string.settings_default_list_first),
            position = Position.Alone,
            selected = firstSelected,
            trailing = if (firstSelected) ({ SelectedCheck() }) else null,
            onClick = { onSelect(null) },
        )
        groups.forEach { (account, inAccount) ->
            Spacer(Modifier.height(8.dp))
            if (account.isNotBlank()) GroupedSectionHeader(account)
            inAccount.forEachIndexed { index, list ->
                val selected = list.id == selectedId
                GroupedRow(
                    title = list.name,
                    position = positionOf(index, inAccount.size),
                    selected = selected,
                    leading = { Icon(Icons.Rounded.Circle, contentDescription = null, tint = listAccent(list.color, dark)) },
                    trailing = if (selected) ({ SelectedCheck() }) else null,
                    onClick = { onSelect(list.id) },
                )
            }
        }
    }
}

@Composable
private fun defaultListLabel(state: SettingsUiState): String =
    state.lists.firstOrNull { it.id == state.settings.defaultListId && it.acceptsWrites }?.name
        ?: stringResource(R.string.settings_default_list_first)

private fun formFieldLabel(field: TaskFormField): Int = field.labelRes()

private fun formFieldIcon(field: TaskFormField): ImageVector = field.icon()
