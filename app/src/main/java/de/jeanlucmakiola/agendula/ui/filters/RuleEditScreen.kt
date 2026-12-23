package de.jeanlucmakiola.agendula.ui.filters

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.ui.common.NameField
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.OptionalFormSection
import de.jeanlucmakiola.floret.components.Position

/**
 * Edits a bare rule, no filter around it: a view's scope or a block's custom
 * rules ([purpose]). Custom rules can be saved as a filter too, named here.
 * [onDone] gets what to hand back to the opener (see [RuleEditViewModel.save]).
 */
@Composable
fun RuleEditScreen(
    viewModel: RuleEditViewModel,
    purpose: RulePurpose,
    onDone: (RuleEditResult?) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val tagsInUse by viewModel.tags.collectAsStateWithLifecycle()
    val saveFailed by viewModel.saveFailed.collectAsStateWithLifecycle()
    val blockGone by viewModel.blockGone.collectAsStateWithLifecycle()
    val save = { viewModel.save(onDone) }
    val title = stringResource(if (purpose == RulePurpose.SCOPE) R.string.rule_scope_title else R.string.rule_source_title)

    CollapsingScaffold(
        title = title,
        onBack = onBack,
        largeTopBar = false,
        actions = {
            Button(
                onClick = save,
                enabled = state?.canSave == true,
                modifier = Modifier.padding(end = 12.dp),
            ) { Text(stringResource(R.string.save)) }
        },
    ) {
        val current = state ?: return@CollapsingScaffold
        if (saveFailed || blockGone) {
            Text(
                stringResource(if (blockGone) R.string.block_gone_while_editing else R.string.view_save_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = GroupedListInset).padding(bottom = 8.dp),
            )
        }

        RuleEditorSections(current.rules, lists, tagsInUse, onChange = viewModel::updateRules)

        if (purpose == RulePurpose.SOURCE) {
            Spacer(Modifier.height(24.dp))
            GroupedSwitchRow(
                title = stringResource(R.string.rule_save_as_filter),
                checked = current.saveAsFilter,
                onCheckedChange = viewModel::setSaveAsFilter,
                position = Position.Alone,
                summary = stringResource(R.string.rule_save_as_filter_hint),
                leading = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
            )
            OptionalFormSection(visible = current.saveAsFilter) {
                Spacer(Modifier.height(8.dp))
                NameField(
                    name = current.filterName,
                    placeholder = stringResource(R.string.filter_name_hint),
                    autoFocus = current.saveAsFilter,
                    onNameChange = viewModel::renameFilter,
                    onImeAction = save,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (state?.choosingTemplate == true) {
        TemplateChooser(
            lists = lists,
            title = title,
            onStart = viewModel::startFrom,
            onDismiss = onBack,
        )
    }
}
