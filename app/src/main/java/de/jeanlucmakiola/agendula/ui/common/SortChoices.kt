package de.jeanlucmakiola.agendula.ui.common

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSortOrder
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.SelectedCheck
import de.jeanlucmakiola.floret.components.positionOf

/**
 * The sort orders, then the direction of the one in effect. With [offerDefault]
 * a first row follows the [default] ([current] `null`), which is unknown here
 * when `null`; without it, [current] is the sort.
 */
@Composable
fun SortSections(current: TaskSort?, default: TaskSort?, onSelect: (TaskSort?) -> Unit, offerDefault: Boolean = default != null) {
    val effective = current ?: default
    val rows = TaskSortOrder.entries.size + if (offerDefault) 1 else 0
    GroupedSectionHeader(stringResource(R.string.sort_title))
    if (offerDefault) {
        GroupedRow(
            title = stringResource(R.string.block_sort_default),
            summary = default?.let { sortSummary(it) },
            position = positionOf(0, rows),
            selected = current == null,
            trailing = if (current == null) ({ SelectedCheck() }) else null,
            onClick = { onSelect(null) },
        )
    }
    TaskSortOrder.entries.forEachIndexed { index, order ->
        val isSelected = current?.order == order || !offerDefault && effective?.order == order
        GroupedRow(
            title = stringResource(sortLabel(order)),
            position = positionOf(index + rows - TaskSortOrder.entries.size, rows),
            selected = isSelected,
            trailing = if (isSelected) ({ SelectedCheck() }) else null,
            // Picking the order already in effect keeps it, still following the default if it did.
            onClick = { onSelect(if (order == effective?.order) current ?: effective.takeUnless { offerDefault } else TaskSort(order)) },
        )
    }
    if (effective == null) return
    Spacer(Modifier.height(8.dp))
    GroupedSectionHeader(stringResource(R.string.sort_direction))
    listOf(false, true).forEachIndexed { index, reversed ->
        val isSelected = effective.reversed == reversed
        GroupedRow(
            title = stringResource(directionLabel(effective.order, reversed)),
            position = positionOf(index, 2),
            selected = isSelected,
            trailing = if (isSelected) ({ SelectedCheck() }) else null,
            onClick = { onSelect(effective.copy(reversed = reversed)) },
        )
    }
}

/** [SortSections] on a picker of its own, which stays open while choosing. */
@Composable
fun SortPicker(
    current: TaskSort?,
    default: TaskSort?,
    onSelect: (TaskSort?) -> Unit,
    onDismiss: () -> Unit,
    offerDefault: Boolean = default != null,
) {
    FullScreenPicker(title = stringResource(R.string.sort_title), onDismiss = onDismiss) {
        SortSections(current, default, onSelect, offerDefault)
        Spacer(Modifier.height(16.dp))
    }
}

/** A sort in a line, as in "Title, Z–A". */
@Composable
fun sortSummary(sort: TaskSort): String =
    stringResource(R.string.sort_summary, stringResource(sortLabel(sort.order)), stringResource(directionLabel(sort.order, sort.reversed)))

@StringRes
fun sortLabel(order: TaskSortOrder): Int = when (order) {
    TaskSortOrder.DUE -> R.string.sort_due
    TaskSortOrder.START -> R.string.sort_start
    TaskSortOrder.PRIORITY -> R.string.sort_priority
    TaskSortOrder.TITLE -> R.string.sort_title_alpha
    TaskSortOrder.CREATED -> R.string.sort_created
}

@StringRes
private fun directionLabel(order: TaskSortOrder, reversed: Boolean): Int = when (order) {
    TaskSortOrder.DUE, TaskSortOrder.START -> if (reversed) R.string.sort_latest_first else R.string.sort_soonest_first
    TaskSortOrder.PRIORITY -> if (reversed) R.string.sort_lowest_first else R.string.sort_highest_first
    TaskSortOrder.TITLE -> if (reversed) R.string.sort_z_a else R.string.sort_a_z
    TaskSortOrder.CREATED -> if (reversed) R.string.sort_oldest_first else R.string.sort_newest_first
}
