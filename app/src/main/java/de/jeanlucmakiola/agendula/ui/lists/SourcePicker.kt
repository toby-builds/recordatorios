package de.jeanlucmakiola.agendula.ui.lists

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.ui.common.ListColorChip
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf

/**
 * A full-screen pick of what a block or screen shows: the lists by account, the
 * saved filters and the tags, each with its open count, led by the smart lists
 * when [withSmartLists], Completed among them unless not [withCompletedList].
 * *Lists & filters…* in the view menu opens it to push the picked one's screen;
 * a block whose source is gone, to choose another. With [onCustomRules] it leads
 * with *Custom rules…*, which opens the rule editor. With [onNewList] and
 * [onNewFilter] it leads with rows that make a list or a filter, so neither
 * depends on Home keeping its lists or filters block.
 */
@Composable
internal fun SourcePicker(
    title: String,
    state: ListsUiState.Content,
    withSmartLists: Boolean,
    onPick: (BlockSource) -> Unit,
    onDismiss: () -> Unit,
    withCompletedList: Boolean = true,
    onCustomRules: (() -> Unit)? = null,
    onNewList: (() -> Unit)? = null,
    onNewFilter: (() -> Unit)? = null,
) {
    val sections = state.unscopedSections
    val pick = { source: BlockSource ->
        onDismiss()
        onPick(source)
    }
    FullScreenPicker(title = title, onDismiss = onDismiss) {
        if (onCustomRules != null) {
            GroupedRow(
                title = stringResource(R.string.view_source_custom),
                summary = stringResource(R.string.view_source_custom_hint),
                position = Position.Alone,
                leading = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onCustomRules()
                },
            )
        }
        val creates = listOfNotNull(
            onNewList?.let { R.string.list_add to it },
            onNewFilter?.let { R.string.filter_new_title to it },
        )
        creates.forEachIndexed { index, (label, create) ->
            GroupedRow(
                title = stringResource(label),
                position = positionOf(index, creates.size),
                leading = { Icon(Icons.Rounded.Add, contentDescription = null) },
                onClick = {
                    onDismiss()
                    create()
                },
            )
        }
        if (withSmartLists) {
            GroupedSectionHeader(stringResource(R.string.view_source_smart))
            val smarts = if (withCompletedList) SmartList.entries else SmartList.entries - SmartList.COMPLETED
            smarts.forEachIndexed { index, smart ->
                GroupedRow(
                    title = stringResource(smartListLabel(smart)),
                    position = positionOf(index, smarts.size),
                    leading = { Icon(Icons.AutoMirrored.Rounded.ListAlt, contentDescription = null) },
                    onClick = { pick(BlockSource.Smart(smart)) },
                )
            }
        }
        sections.groups.forEach { group ->
            GroupedSectionHeader(group.accountName)
            group.lists.forEachIndexed { index, overview ->
                GroupedRow(
                    title = overview.list.name,
                    position = positionOf(index, group.lists.size),
                    leading = { ListColorChip(overview.list.color) },
                    trailing = { Count(overview.openCount) },
                    onClick = { pick(BlockSource.List(overview.list.id)) },
                )
            }
        }
        if (sections.filters.isNotEmpty()) {
            GroupedSectionHeader(stringResource(R.string.filters_header))
            sections.filters.forEachIndexed { index, overview ->
                GroupedRow(
                    title = overview.filter.name,
                    position = positionOf(index, sections.filters.size),
                    leading = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                    trailing = { Count(overview.openCount) },
                    onClick = { pick(BlockSource.Filter(overview.filter.id)) },
                )
            }
        }
        if (sections.tags.isNotEmpty()) {
            GroupedSectionHeader(stringResource(R.string.tags_header))
            sections.tags.forEachIndexed { index, overview ->
                GroupedRow(
                    title = overview.tag,
                    position = positionOf(index, sections.tags.size),
                    leading = { Icon(Icons.Rounded.Sell, contentDescription = null) },
                    trailing = { Count(overview.openCount) },
                    onClick = { pick(BlockSource.Tag(overview.tag)) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Count(count: Int) {
    Text(
        count.toString(),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The name of a smart list. */
internal fun smartListLabel(smart: SmartList): Int = when (smart) {
    SmartList.TODAY -> R.string.smart_today
    SmartList.OVERDUE -> R.string.smart_overdue
    SmartList.UPCOMING -> R.string.smart_upcoming
    SmartList.NO_DATE -> R.string.smart_no_date
    SmartList.COMPLETED -> R.string.smart_completed
    SmartList.ALL -> R.string.smart_all
}
