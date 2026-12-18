package de.jeanlucmakiola.agendula.ui.filters

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.ui.common.NameField
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.Position

/**
 * Creates or edits a [SavedFilter]: a name, then its rules in the simple or the
 * advanced editor (see [RuleEditorSections]). A new filter starts by picking a
 * template, or none.
 */
@Composable
fun FilterEditScreen(
    viewModel: FilterEditViewModel,
    isNew: Boolean,
    onSaved: (Long) -> Unit,
    onDeleted: () -> Unit,
    onBack: () -> Unit,
) {
    val draft by viewModel.draft.collectAsStateWithLifecycle()
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val tagsInUse by viewModel.tags.collectAsStateWithLifecycle()
    val filter = draft?.filter
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val save = { viewModel.save(onSaved) }

    CollapsingScaffold(
        title = stringResource(if (isNew) R.string.filter_new_title else R.string.filter_edit_title),
        onBack = onBack,
        largeTopBar = false,
        actions = {
            Button(
                onClick = save,
                enabled = filter?.name?.isNotBlank() == true,
                modifier = Modifier.padding(end = 12.dp),
            ) { Text(stringResource(R.string.save)) }
        },
    ) {
        val current = draft ?: return@CollapsingScaffold
        val filter = current.filter

        NameField(
            name = filter.name,
            placeholder = stringResource(R.string.filter_name_hint),
            autoFocus = isNew && !current.choosingTemplate && filter.name.isEmpty(),
            onNameChange = viewModel::rename,
            onImeAction = save,
        )

        RuleEditorSections(current.rules, lists, tagsInUse, onChange = viewModel::updateRules)

        if (filter.id > 0) {
            Spacer(Modifier.height(24.dp))
            GroupedRow(
                title = stringResource(R.string.filter_delete),
                position = Position.Alone,
                contentColor = MaterialTheme.colorScheme.error,
                leading = { Icon(Icons.Rounded.Delete, contentDescription = null) },
                onClick = { confirmDelete = true },
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (draft?.choosingTemplate == true) {
        TemplateChooser(
            lists = lists,
            title = stringResource(R.string.filter_new_title),
            onStart = viewModel::startFrom,
            onDismiss = onBack,
        )
    }

    if (confirmDelete && filter != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.filter_delete_title, filter.name)) },
            text = { Text(stringResource(R.string.filter_delete_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.delete(onDeleted) }) {
                    Text(stringResource(R.string.filter_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.dialog_cancel)) }
            },
        )
    }
}
