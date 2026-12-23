package de.jeanlucmakiola.agendula.ui.views

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import de.jeanlucmakiola.floret.components.GroupedListInset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.settings.ChipAccent
import de.jeanlucmakiola.agendula.ui.settings.CategoryIcon
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.ReorderableColumn
import de.jeanlucmakiola.floret.identity.byDensity

/** A view's row, room for a two-line scope summary; tighter when compact. */
private val ViewRowHeight: Dp
    @Composable @ReadOnlyComposable get() = byDensity(88.dp, 80.dp)

/**
 * The views in the order the view menu lists them: Home first, the others
 * dragged into place by their handle. A row opens the view's settings; the add
 * action starts a new view.
 */
@Composable
fun ManageViewsScreen(
    onBack: () -> Unit,
    onEditView: (Long) -> Unit,
    viewModel: ManageViewsViewModel = hiltViewModel(),
) {
    val views by viewModel.views.collectAsStateWithLifecycle()
    val listNames by viewModel.listNames.collectAsStateWithLifecycle()
    val reorderFailed by viewModel.reorderFailed.collectAsStateWithLifecycle()
    val home = views.firstOrNull()
    val others = views.drop(1)

    CollapsingScaffold(
        title = stringResource(R.string.view_manage),
        onBack = onBack,
        largeTopBar = false,
        actions = {
            ActionButton(
                shape = ActionShapes.AddView,
                morphTo = ActionShapes.AddListPressed,
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.view_add),
                onClick = { onEditView(0) },
            )
        },
    ) {
        if (home == null) return@CollapsingScaffold
        ViewRow(
            view = home,
            listNames = listNames,
            position = if (others.isEmpty()) Position.Alone else Position.Top,
            handle = null,
            dragging = false,
            onClick = { onEditView(home.id) },
        )
        // Home heads the run, so the others continue it rather than start their own.
        ReorderableColumn(
            items = others,
            keyOf = { it.id },
            onReorder = { ordered -> viewModel.reorder(listOf(home.id) + ordered.map { it.id }) },
            rowHeight = ViewRowHeight,
        ) { view, position, dragHandle, isDragging ->
            ViewRow(
                view = view,
                listNames = listNames,
                position = when (position) {
                    Position.Top, Position.Middle -> Position.Middle
                    Position.Bottom, Position.Alone -> Position.Bottom
                },
                handle = { DragHandle(dragHandle) },
                dragging = isDragging,
                gapBelow = false,
                onClick = { onEditView(view.id) },
            )
        }
        if (reorderFailed) {
            Text(
                stringResource(R.string.view_save_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = GroupedListInset).padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ViewRow(
    view: View,
    listNames: Map<Long, String>,
    position: Position,
    handle: (@Composable () -> Unit)?,
    dragging: Boolean,
    onClick: () -> Unit,
    gapBelow: Boolean = true,
) {
    val blocks = pluralStringResource(R.plurals.view_blocks, view.blocks.size, view.blocks.size)
    GroupedRow(
        title = viewName(view.name, view.id),
        summary = stringResource(R.string.view_summary, scopeSummary(view.scope, listNames), blocks),
        position = position,
        minHeight = ViewRowHeight,
        gapBelow = gapBelow,
        container = if (dragging) MaterialTheme.colorScheme.secondaryContainer else null,
        leading = { CategoryIcon(view.icon.vector, ChipAccent.Primary) },
        // Home has no handle: it stays first.
        trailing = handle ?: { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
        onClick = onClick,
    )
}

@Composable
private fun DragHandle(modifier: Modifier) {
    Box(modifier = modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.DragHandle,
            contentDescription = stringResource(R.string.view_reorder_handle),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
