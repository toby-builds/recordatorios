package de.jeanlucmakiola.agendula.ui.views

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.deletable
import de.jeanlucmakiola.agendula.ui.common.NameField
import de.jeanlucmakiola.agendula.ui.settings.CategoryIcon
import de.jeanlucmakiola.agendula.ui.settings.ChipAccent
import de.jeanlucmakiola.agendula.ui.settings.SettingsHint
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.Position

/**
 * A view's settings: its name, icon and scope, the quick-add switch, and delete
 * for any view but Home. The scope opens in the rule editor ([onEditScope]), and
 * comes back through [EditViewViewModel.setScope].
 */
@Composable
fun EditViewScreen(
    viewModel: EditViewViewModel,
    onEditScope: (Rule?) -> Unit,
    onBack: () -> Unit,
    onEditLayout: () -> Unit = {},
) {
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val listNames by viewModel.listNames.collectAsStateWithLifecycle()
    val quickAddTarget by viewModel.quickAddTarget.collectAsStateWithLifecycle()
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()
    val view = draft
    val isNew = view?.id == 0L
    var choosingIcon by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val save = { viewModel.save(onBack) }

    CollapsingScaffold(
        title = stringResource(if (isNew) R.string.view_new_title else R.string.view_edit_title),
        onBack = onBack,
        largeTopBar = false,
        actions = {
            Button(
                onClick = save,
                enabled = view != null && (view.id == View.HOME_ID || view.name.isNotBlank()),
                modifier = Modifier.padding(end = 12.dp),
            ) { Text(stringResource(R.string.save)) }
        },
    ) {
        if (view == null) return@CollapsingScaffold

        val homeLabel = stringResource(R.string.view_home)
        LaunchedEffect(view.id) { viewModel.fillHomeName(homeLabel) }
        NameField(
            name = view.name,
            placeholder = if (view.id == View.HOME_ID) homeLabel else stringResource(R.string.view_name_hint),
            autoFocus = isNew,
            onNameChange = viewModel::rename,
            onImeAction = save,
        )
        if (saveFailed) {
            Text(
                stringResource(R.string.view_save_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = GroupedListInset).padding(top = 8.dp),
            )
        }

        GroupedSectionHeader(stringResource(R.string.view_section_icon))
        GroupedRow(
            title = stringResource(view.icon.label),
            position = Position.Alone,
            leading = { CategoryIcon(view.icon.vector, ChipAccent.Primary) },
            trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
            onClick = { choosingIcon = true },
        )

        GroupedSectionHeader(stringResource(R.string.view_section_scope))
        GroupedRow(
            title = scopeSummary(view.scope, listNames),
            summary = stringResource(if (view.scope == null) R.string.view_scope_none_hint else R.string.view_scope_hint),
            position = Position.Alone,
            leading = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
            trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
            onClick = { onEditScope(view.scope) },
        )
        SettingsHint(stringResource(R.string.view_scope_blocks_hint))

        GroupedSectionHeader(stringResource(R.string.view_section_layout))
        // A new view has no layout stored to open yet.
        if (!isNew) {
            // Opening it saves the view first, which a blank name can't be.
            val canSave = view.id == View.HOME_ID || view.name.isNotBlank()
            GroupedRow(
                title = stringResource(R.string.view_edit_layout),
                summary = pluralStringResource(R.plurals.view_blocks, view.blocks.size, view.blocks.size),
                position = Position.Top,
                leading = { Icon(Icons.Rounded.Dashboard, contentDescription = null) },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                dimmed = !canSave,
                onClick = if (canSave) ({ viewModel.saveAndEditLayout(onEditLayout) }) else null,
            )
        }
        GroupedSwitchRow(
            title = stringResource(R.string.view_quick_add),
            checked = view.quickAdd,
            onCheckedChange = viewModel::setQuickAdd,
            position = if (isNew) Position.Alone else Position.Bottom,
            summary = quickAddTarget?.takeIf { view.quickAdd }?.let { stringResource(R.string.view_quick_add_target, it) }
                ?: stringResource(R.string.view_quick_add_hint),
            leading = { Icon(Icons.Rounded.PostAdd, contentDescription = null) },
        )

        if (view.deletable && !isNew) {
            Spacer(Modifier.height(24.dp))
            GroupedRow(
                title = stringResource(R.string.view_delete),
                position = Position.Alone,
                contentColor = MaterialTheme.colorScheme.error,
                leading = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                onClick = { confirmDelete = true },
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (choosingIcon && view != null) {
        ViewIconPicker(
            current = view.icon,
            onSelect = { icon -> icon?.let(viewModel::setIcon) },
            onDismiss = { choosingIcon = false },
        )
    }

    if (confirmDelete && view != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.view_delete_title, viewName(view.name, view.id))) },
            text = { Text(stringResource(R.string.view_delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.delete(onBack) }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }
}

/** How many icons lead the picker as suggestions. */
private const val SUGGESTED_ICONS = 10
private const val ICONS_PER_ROW = 5
private val IconGap = 12.dp

/**
 * The curated view icons in a full-screen grid; picking one closes it. With
 * [automatic] a row on top picks none, for a tile that takes its source's icon.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ViewIconPicker(
    current: ViewIcon?,
    onSelect: (ViewIcon?) -> Unit,
    onDismiss: () -> Unit,
    automatic: Boolean = false,
) {
    FullScreenPicker(title = stringResource(R.string.view_icon_title), onDismiss = onDismiss) {
        if (automatic) {
            Spacer(Modifier.height(8.dp))
            GroupedRow(
                title = stringResource(R.string.block_automatic),
                position = Position.Alone,
                checked = current == null,
                onClick = {
                    onSelect(null)
                    onDismiss()
                },
            )
        }
        val (suggested, more) = ViewIcon.entries.withIndex().partition { it.index < SUGGESTED_ICONS }
        listOf(R.string.view_icon_suggested to suggested, R.string.view_icon_more to more).forEach { (header, icons) ->
            GroupedSectionHeader(stringResource(header))
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = GroupedListInset)) {
                val tile = (maxWidth - IconGap * (ICONS_PER_ROW - 1)) / ICONS_PER_ROW
                FlowRow(
                    maxItemsInEachRow = ICONS_PER_ROW,
                    horizontalArrangement = Arrangement.spacedBy(IconGap),
                    verticalArrangement = Arrangement.spacedBy(IconGap),
                ) {
                    icons.forEach { (_, icon) ->
                        val chosen = icon == current
                        Surface(
                            onClick = {
                                onSelect(icon)
                                onDismiss()
                            },
                            shape = if (chosen) CircleShape else RoundedCornerShape(20.dp),
                            color = if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (chosen) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(tile).semantics { selected = chosen },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(icon.vector, contentDescription = stringResource(icon.label), modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
