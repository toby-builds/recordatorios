package de.jeanlucmakiola.agendula.ui.lists

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Upcoming
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TileColor
import de.jeanlucmakiola.agendula.domain.taskFilter
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.common.ListColorChip
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import de.jeanlucmakiola.agendula.ui.common.priorityAccent
import de.jeanlucmakiola.agendula.ui.tasklist.priorityLabel
import de.jeanlucmakiola.agendula.ui.views.scopeSummary
import de.jeanlucmakiola.agendula.ui.views.vector
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSurface
import de.jeanlucmakiola.floret.components.IconInfoCard
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.ReorderableColumn
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.LocalCompactLayout
import de.jeanlucmakiola.floret.identity.byDensity
import de.jeanlucmakiola.floret.identity.reducibleSpec
import de.jeanlucmakiola.floret.identity.rememberLoopingMotion
import de.jeanlucmakiola.floret.locale.currentLocale
import de.jeanlucmakiola.floret.locale.relativeTimeAgo
import de.jeanlucmakiola.floret.time.formatDateTimeCompact
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle

/** What the blocks of a view do when tapped. */
internal class BlockActions(
    /** Opens a task screen, within the scope of the view given, if any. */
    val openFilter: (TaskFilter, Long?) -> Unit,
    val openTask: (Task) -> Unit,
    /** Completes an open task, or reopens a completed one. */
    val toggleDone: (Task) -> Unit,
    /** Offers another source for the block whose source is gone. */
    val chooseSource: (Long) -> Unit,
    val newList: () -> Unit,
    val newFilter: () -> Unit,
    val reorderLists: (List<Long>) -> Unit,
    /** The view a block opens its tasks within: none when it ignores the scope. */
    val scopeFor: (Block) -> Long?,
)

/** The blocks drawn as tiles, side by side when half wide. */
internal val TILES = setOf(BlockType.PROGRESS, BlockType.COUNT_TILE)

/**
 * The name a block goes by: its own title, else its source's name or its kind's.
 * Empty for a section heading without text.
 */
@Composable
internal fun blockTitle(block: Block, state: ListsUiState.Content): String {
    val source = block.source
    return when (val options = block.options) {
        is BlockOptions.Progress -> options.title ?: source?.let { sourceLabel(it, state) } ?: stringResource(R.string.smart_today)
        is BlockOptions.CountTile -> options.title ?: source?.let { sourceLabel(it, state) }.orEmpty()
        is BlockOptions.Preview -> options.title ?: source?.let { sourceLabel(it, state) }.orEmpty()
        is BlockOptions.RecentlyCompleted -> options.title ?: stringResource(R.string.block_recent)
        is BlockOptions.WeekStrip -> options.title ?: stringResource(R.string.block_week_title)
        is BlockOptions.SectionHeading -> options.text
        is BlockOptions.TaskList -> stringResource(R.string.block_task_list)
        is BlockOptions.Lists -> stringResource(R.string.lists_header)
        BlockOptions.Tags -> stringResource(R.string.tags_header)
        BlockOptions.Filters -> stringResource(R.string.filters_header)
    }
}

/** The name a block's source goes by. */
@Composable
internal fun sourceLabel(source: BlockSource, state: ListsUiState.Content): String = when (source) {
    is BlockSource.Smart -> stringResource(smartListLabel(source.smart))
    is BlockSource.List -> state.lists.firstOrNull { it.id == source.listId }?.name.orEmpty()
    is BlockSource.Tag -> source.tag
    is BlockSource.Filter -> state.filterNames[source.filterId].orEmpty()
    is BlockSource.Rules -> scopeSummary(source.rule, state.lists.associate { it.id to it.name })
    is BlockSource.ListElsewhere -> ""
}

/** The task screen [block] opens: its source's, a block's custom rules named after it. */
@Composable
internal fun blockFilter(block: Block, state: ListsUiState.Content): TaskFilter? =
    when (val filter = block.source?.taskFilter) {
        is TaskFilter.Matching -> filter.copy(title = blockTitle(block, state).ifBlank { null })
        else -> filter
    }

/** Whether to mark [block] as reading past its view's scope. */
internal fun ListsUiState.Content.marksIgnoredScope(block: Block): Boolean = view.scope != null && block.ignoreScope

/**
 * A full-width block's content, under its header unless [showHeader] is off (an
 * edit frame shows the title itself). While [editing], a block that would show
 * nothing says what it is instead, and taps go to the frame rather than in.
 */
@Composable
internal fun BlockBody(
    block: Block,
    state: ListsUiState.Content,
    actions: BlockActions,
    editing: Boolean,
    showHeader: Boolean = true,
    reorderingLists: Boolean = false,
    onToggleReorderLists: () -> Unit = {},
) {
    if (block.id in state.goneSources) {
        Notice(
            text = stringResource(R.string.view_source_gone),
            action = stringResource(R.string.view_choose_source),
            onAction = { actions.chooseSource(block.id) },
        )
        return
    }
    val marked = state.marksIgnoredScope(block)
    val open = { filter: TaskFilter -> actions.openFilter(filter, actions.scopeFor(block)) }
    val header: @Composable (String) -> Unit = { title -> if (showHeader) SectionHeader(title, marked = marked) }
    when (block.type) {
        BlockType.PREVIEW -> {
            val tasks = state.previews[block.id].orEmpty()
            val filter = blockFilter(block, state)
            val options = block.options as BlockOptions.Preview
            if (tasks.isEmpty()) {
                if (editing) BlockPlaceholder(stringResource(R.string.block_empty))
                return
            }
            header(blockTitle(block, state))
            TaskCard(
                tasks = tasks,
                onOpenTask = actions.openTask,
                onToggle = if (options.inlineDone) actions.toggleDone else null,
                onViewAll = if (options.showAll && filter != null) ({ open(filter) }) else null,
            )
        }
        BlockType.RECENTLY_COMPLETED -> {
            val tasks = state.recent[block.id].orEmpty()
            if (tasks.isEmpty()) {
                if (editing) BlockPlaceholder(stringResource(R.string.block_recent_empty))
                return
            }
            header(blockTitle(block, state))
            TaskCard(tasks = tasks, onOpenTask = actions.openTask, onToggle = actions.toggleDone, onViewAll = null, completedTime = true)
        }
        BlockType.WEEK_STRIP -> state.weeks[block.id]?.let { week ->
            header(blockTitle(block, state))
            WeekStrip(week, onOpenDay = { open(TaskFilter.DueOn(it)) })
        }
        BlockType.SECTION_HEADING -> {
            val text = (block.options as BlockOptions.SectionHeading).text
            if (text.isNotBlank()) {
                if (showHeader) SectionHeader(text)
            } else if (editing) {
                BlockPlaceholder(stringResource(R.string.block_heading_empty))
            }
        }
        BlockType.LISTS -> ListsBlock(
            options = block.options as BlockOptions.Lists,
            groups = state.sectionsFor(block).groups,
            anyLists = state.lists.isNotEmpty(),
            showHeader = showHeader,
            marked = marked,
            reordering = reorderingLists && !editing,
            onToggleReorder = onToggleReorderLists,
            onOpen = open,
            onNewList = actions.newList,
            onReorder = actions.reorderLists,
            actionsShown = !editing,
        )
        BlockType.TAGS -> {
            val tags = state.sectionsFor(block).tags
            if (tags.isEmpty()) {
                if (editing) BlockPlaceholder(stringResource(R.string.block_empty))
                return
            }
            header(stringResource(R.string.tags_header))
            TagsBlock(tags, open)
        }
        BlockType.FILTERS -> if (state.lists.isNotEmpty()) {
            FiltersBlock(
                filters = state.sectionsFor(block).filters,
                showHeader = showHeader,
                marked = marked,
                onOpen = open,
                onNewFilter = actions.newFilter,
                actionsShown = !editing,
            )
        } else if (editing) {
            BlockPlaceholder(stringResource(R.string.block_empty))
        }
        BlockType.TASK_LIST -> if (editing) {
            BlockPlaceholder(
                stringResource(R.string.block_task_list_summary, block.source?.let { sourceLabel(it, state) }.orEmpty()),
            )
        }
        BlockType.PROGRESS, BlockType.COUNT_TILE -> Tile(block, state, actions, Modifier.fillMaxWidth().padding(horizontal = GroupedListInset))
    }
}

/**
 * A progress or count tile: a notice for a source since deleted, an empty space
 * for one it can't show. A full progress tile is the Today hero; a half one, and
 * any progress tile while compact, the smaller ring tile. [editing] makes room for the edit controls.
 */
@Composable
internal fun Tile(block: Block, state: ListsUiState.Content, actions: BlockActions, modifier: Modifier = Modifier, editing: Boolean = false) {
    if (block.id in state.goneSources) {
        GoneTile(onChoose = { actions.chooseSource(block.id) }, modifier = modifier)
        return
    }
    val filter = blockFilter(block, state)
    val open = { filter?.let { actions.openFilter(it, actions.scopeFor(block)) } ?: Unit }
    val marked = state.marksIgnoredScope(block)
    when (val options = block.options) {
        is BlockOptions.Progress -> state.progress[block.id]?.takeIf { filter != null }?.let { progress ->
            val today = block.source == BlockSource.Smart(SmartList.TODAY)
            if (block.width == BlockWidth.HALF) {
                ProgressTile(progress.done, progress.total, blockTitle(block, state), today, options.wave, marked, open, modifier)
            } else {
                TodayHero(progress.done, progress.total, blockTitle(block, state), today, options.wave, marked, open, modifier)
            }
        }
        is BlockOptions.CountTile -> state.counts[block.id]?.takeIf { filter != null }?.let { count ->
            CountCard(tileStyle(block, options, state), count, marked, block.width == BlockWidth.FULL, editing, modifier, open)
        }
        else -> null
    } ?: Spacer(modifier.height(FloretDensity.tileHeight))
}

/** A notice standing in for something gone, with the way to fix it. */
@Composable
internal fun Notice(text: String, action: String, onAction: () -> Unit, modifier: Modifier = Modifier) {
    IconInfoCard(
        icon = Icons.Rounded.ErrorOutline,
        iconContentDescription = null,
        modifier = modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp)) { Text(action) }
    }
}

/** What an empty block shows while the layout is edited, so it can still be found. */
@Composable
private fun BlockPlaceholder(text: String) {
    GroupedSurface(position = Position.Alone, modifier = Modifier.padding(horizontal = GroupedListInset)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
        )
    }
}

/** A tile whose source was deleted: says so, and offers another. */
@Composable
private fun GoneTile(onChoose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onChoose,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = FloretDensity.tileHeight),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(byDensity(8.dp, 4.dp)),
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.view_source_gone), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.view_choose_source),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The small mark on a block that shows tasks outside its view's scope. */
@Composable
private fun IgnoredScopeMark(tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val description = stringResource(R.string.block_ignores_scope)
    Icon(
        Icons.Rounded.FilterAltOff,
        contentDescription = description,
        tint = tint,
        modifier = Modifier.size(16.dp),
    )
}

/** The corner a tile rounds to, rounder while pressed. */
@Composable
private fun pressCorner(interaction: MutableInteractionSource): Dp {
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (pressed) 34.dp else 22.dp, reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold)), label = "tileCorner")
    return corner
}

/**
 * A progress block at full width: a wavy ring over "x of y done" for its source,
 * Today's as the hero always was. Tapping opens the source. With nothing to do it
 * drops the ring and reads as a calm, finished state rather than an empty 0. The
 * ring's wave moves when [wave] is on and motion isn't reduced.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TodayHero(
    done: Int,
    total: Int,
    title: String?,
    today: Boolean,
    wave: Boolean,
    marked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val left = total - done
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(pressCorner(interaction)),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        interactionSource = interaction,
        modifier = modifier.heightIn(min = byDensity(140.dp, 112.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(byDensity(20.dp, 16.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(byDensity(6.dp, 2.dp)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(if (today) Icons.Rounded.Today else Icons.Rounded.TaskAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(title ?: stringResource(R.string.smart_today), style = MaterialTheme.typography.titleMedium)
                    if (marked) IgnoredScopeMark(MaterialTheme.colorScheme.onPrimaryContainer)
                }
                val headline = when {
                    total == 0 -> stringResource(if (today) R.string.home_today_empty else R.string.block_progress_empty)
                    left == 0 -> stringResource(R.string.home_today_all_done)
                    else -> pluralStringResource(R.plurals.home_today_progress_count, total, done, total)
                }
                Text(headline, style = MaterialTheme.typography.headlineSmall)
                if (total > 0 && left > 0) {
                    Text(
                        pluralStringResource(R.plurals.home_today_remaining_count, left, left),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                    )
                }
            }
            if (total > 0) {
                ProgressRing(done, total, wave, byDensity(84.dp, 72.dp), MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

/** The progress block at half width: title and "x of y" beside a small ring, at least a tile's height. */
@Composable
private fun ProgressTile(
    done: Int,
    total: Int,
    title: String,
    today: Boolean,
    wave: Boolean,
    marked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(pressCorner(interaction)),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        interactionSource = interaction,
        modifier = modifier.heightIn(min = FloretDensity.tileHeight),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = byDensity(12.dp, 8.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (marked) IgnoredScopeMark(MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Text(
                    if (total == 0) {
                        stringResource(if (today) R.string.home_today_empty else R.string.block_progress_empty)
                    } else {
                        stringResource(R.string.block_progress_short, done, total)
                    },
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            if (total > 0) ProgressRing(done, total, wave, 48.dp, MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

/** A wavy ring of [done] out of [total]; the wave is still unless [wave] is on and motion runs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ProgressRing(done: Int, total: Int, wave: Boolean, size: Dp, color: Color) {
    val wavelength = WavyProgressIndicatorDefaults.CircularWavelength
    val style = if (size >= 72.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(size)) {
        CircularWavyProgressIndicator(
            progress = { done.toFloat() / total },
            modifier = Modifier.fillMaxSize(),
            color = color,
            trackColor = color.copy(alpha = 0.22f),
            wavelength = wavelength,
            // A still wave when switched off, when motion is reduced or the system removed animations (#157).
            waveSpeed = if (wave && rememberLoopingMotion()) wavelength else 0.dp,
        )
        Text(
            stringResource(R.string.progress_fraction_compact, done, total),
            // Letter spacing would not shrink with the text.
            style = style.copy(letterSpacing = 0.sp),
            maxLines = 1,
            // The ring keeps its size at large font scales, so the text shrinks to stay inside it.
            autoSize = TextAutoSize.StepBased(minFontSize = with(LocalDensity.current) { 6.dp.toSp() }, maxFontSize = style.fontSize),
            modifier = Modifier.padding(horizontal = size * 0.15f),
        )
    }
}

/** How a count tile looks: its icon, name and tonal colours. */
private data class TileStyle(val icon: ImageVector, val label: String, val container: Color, val onContainer: Color)

@Composable
private fun tileStyle(block: Block, options: BlockOptions.CountTile, state: ListsUiState.Content): TileStyle {
    val colors = MaterialTheme.colorScheme
    val source = block.source
    val label = blockTitle(block, state)
    val auto = when (source) {
        is BlockSource.Smart -> when (source.smart) {
            SmartList.TODAY -> TileStyle(Icons.Rounded.Today, label, colors.primaryContainer, colors.onPrimaryContainer)
            SmartList.OVERDUE -> TileStyle(Icons.Rounded.ErrorOutline, label, colors.errorContainer, colors.onErrorContainer)
            SmartList.UPCOMING -> TileStyle(Icons.Rounded.Upcoming, label, colors.tertiaryContainer, colors.onTertiaryContainer)
            else -> TileStyle(Icons.AutoMirrored.Rounded.ListAlt, label, colors.secondaryContainer, colors.onSecondaryContainer)
        }
        is BlockSource.Tag -> TileStyle(Icons.Rounded.Sell, label, colors.tertiaryContainer, colors.onTertiaryContainer)
        is BlockSource.Filter, is BlockSource.Rules -> TileStyle(Icons.Rounded.FilterList, label, colors.tertiaryContainer, colors.onTertiaryContainer)
        else -> TileStyle(Icons.AutoMirrored.Rounded.ListAlt, label, colors.secondaryContainer, colors.onSecondaryContainer)
    }
    val (container, onContainer) = options.color?.let { tileColors(it) } ?: (auto.container to auto.onContainer)
    return auto.copy(icon = options.icon?.vector ?: auto.icon, container = container, onContainer = onContainer)
}

/** A tile colour's container and the colour on it. */
@Composable
internal fun tileColors(color: TileColor): Pair<Color, Color> {
    val colors = MaterialTheme.colorScheme
    return when (color) {
        TileColor.PRIMARY -> colors.primaryContainer to colors.onPrimaryContainer
        TileColor.SECONDARY -> colors.secondaryContainer to colors.onSecondaryContainer
        TileColor.TERTIARY -> colors.tertiaryContainer to colors.onTertiaryContainer
        TileColor.ERROR -> colors.errorContainer to colors.onErrorContainer
    }
}

/**
 * Clean tonal tile. The expressive touch is subtle: rounded corners gently morph
 * rounder on press (the same quiet shape behaviour as the lists), not a loud
 * silhouette. Full width it lays out in a row: icon and name, count at the end.
 * A compact half tile puts the count beside the icon, or while [editing] beside the
 * name, clear of the edit controls over its top corner.
 */
@Composable
private fun CountCard(
    style: TileStyle,
    count: Int,
    marked: Boolean,
    full: Boolean,
    editing: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(pressCorner(interaction)),
        color = style.container,
        contentColor = style.onContainer,
        interactionSource = interaction,
        modifier = modifier.heightIn(min = if (full) FloretDensity.rowHeight else FloretDensity.tileHeight),
    ) {
        if (full) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = byDensity(8.dp, 4.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(style.icon, contentDescription = null)
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(
                        style.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (marked) IgnoredScopeMark(style.onContainer)
                }
                Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
            }
            return@Surface
        }
        Column(
            modifier = Modifier.fillMaxWidth().padding(byDensity(16.dp, 12.dp)),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            val compact = LocalCompactLayout.current
            val number: @Composable (Modifier) -> Unit = {
                Text(count.toString(), style = byDensity(MaterialTheme.typography.headlineMedium, MaterialTheme.typography.headlineSmall), modifier = it)
            }
            val label: @Composable (Modifier) -> Unit = {
                Text(style.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = it)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(style.icon, contentDescription = null)
                if (compact && !editing) number(Modifier.padding(start = 8.dp))
                Spacer(Modifier.weight(1f))
                if (marked) IgnoredScopeMark(style.onContainer)
            }
            when {
                !compact -> Column {
                    number(Modifier)
                    label(Modifier)
                }
                editing -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    number(Modifier.alignByBaseline())
                    label(Modifier.weight(1f).alignByBaseline())
                }
                else -> label(Modifier)
            }
        }
    }
}

/**
 * A grouped card of a few tasks, with a "view all" tail when [onViewAll] is set.
 * With [onToggle] each row leads with a checkbox that completes it, or reopens a
 * completed one; [completedTime] says when each was completed instead of its due.
 */
@Composable
private fun TaskCard(
    tasks: List<Task>,
    onOpenTask: (Task) -> Unit,
    onToggle: ((Task) -> Unit)?,
    onViewAll: (() -> Unit)?,
    completedTime: Boolean = false,
) {
    val count = tasks.size + if (onViewAll != null) 1 else 0
    Column {
        tasks.forEachIndexed { index, task ->
            GroupedSurface(
                position = positionOf(index, count),
                modifier = Modifier.padding(horizontal = GroupedListInset),
                onClick = { onOpenTask(task) },
            ) {
                UpcomingRowContent(task, onToggle?.let { toggle -> { toggle(task) } }, completedTime)
            }
        }
        if (onViewAll != null) {
            GroupedSurface(
                position = positionOf(count - 1, count),
                modifier = Modifier.padding(horizontal = GroupedListInset),
                onClick = onViewAll,
            ) { ViewAllRow() }
        }
    }
}

@Composable
private fun ViewAllRow() {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.home_upcoming_view_all),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.weight(1f))
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}

/** One slim task row, a search hit: [UpcomingRowContent] tapped as a whole. */
@Composable
internal fun UpcomingRow(task: Task, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        UpcomingRowContent(task, onToggle = null, completedTime = false)
    }
}

/**
 * One slim task row's content, for a container that takes the tap: list-colour avatar (or a checkbox, with [onToggle]), title,
 * then a quiet meta line of the relative due date and (if set) a tinted priority
 * flag — the same calm one-line treatment as the task list, minus the swipe
 * machinery. A completed task is struck through; with [completedTime] the meta
 * line says when it was completed.
 */
@Composable
private fun UpcomingRowContent(task: Task, onToggle: (() -> Unit)?, completedTime: Boolean) {
    val dark = isSystemInDarkTheme()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val metaStyle = MaterialTheme.typography.bodySmall
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = byDensity(60.dp, 52.dp))
            .padding(start = if (onToggle != null) 4.dp else 16.dp, end = 16.dp)
            .padding(vertical = FloretDensity.cardRowInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (onToggle != null) 4.dp else 12.dp),
    ) {
        if (onToggle != null) {
            val description = stringResource(if (task.isCompleted) R.string.cd_reopen else R.string.cd_complete)
            Checkbox(
                checked = task.isCompleted,
                onCheckedChange = { onToggle() },
                enabled = !task.isReadOnly,
                modifier = Modifier.semantics { contentDescription = description },
            )
        } else {
            ListColorChip(task.effectiveColor)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                task.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (task.isCompleted) TextDecoration.LineThrough else null,
                color = if (task.isCompleted) muted else MaterialTheme.colorScheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val meta = if (completedTime) completedLabel(task) else upcomingDueLabel(task)
                meta?.let { Text(it, style = metaStyle, color = muted) }
                if (task.priority != Priority.NONE && !completedTime) {
                    if (meta != null) Text("·", style = metaStyle, color = muted)
                    Icon(
                        Icons.Rounded.Flag,
                        contentDescription = null,
                        tint = priorityAccent(task.priority, dark),
                        modifier = Modifier.size(13.dp),
                    )
                    Text(priorityLabel(task.priority), style = metaStyle, color = muted)
                }
            }
        }
    }
}

/** "Today" / "Tomorrow" for the near dates, else the compact date. */
@Composable
private fun upcomingDueLabel(task: Task): String? {
    val due = task.shownValue(TaskEnd.DUE) ?: return null
    // Read each time, so a row composed before midnight doesn't keep yesterday's today.
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val dueDate = remember(task, zone) { task.dateOf(TaskEnd.DUE, zone) }
    return when (dueDate) {
        today -> stringResource(R.string.home_due_today)
        today.plusDays(1) -> stringResource(R.string.home_due_tomorrow)
        else -> due.formatDateTimeCompact(!task.hasTime(TaskEnd.DUE), LocalUse24HourFormat.current)
    }
}

/** "Done 10 minutes ago", or nothing for a task without a completion time. */
@Composable
private fun completedLabel(task: Task): String? {
    val at = task.completedAt ?: return null
    return stringResource(R.string.block_recent_done_at, relativeTimeAgo(at.toEpochMilliseconds()))
}

/**
 * The week holding today, a day per column with up to three dots for the open
 * tasks due that day and today highlighted. Tapping a day opens its tasks.
 */
@Composable
private fun WeekStrip(week: WeekStripDays, onOpenDay: (LocalDate) -> Unit) {
    val locale = currentLocale()
    val dayFormat = de.jeanlucmakiola.agendula.ui.common.rememberDayFormat(long = true)
    GroupedSurface(position = Position.Alone, modifier = Modifier.padding(horizontal = GroupedListInset)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(byDensity(8.dp, 4.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            week.days.forEach { day ->
                val isToday = day == week.today
                val due = week.due[day] ?: 0
                val description = pluralStringResource(R.plurals.block_week_day, due, dayFormat.format(day, week.today), due)
                Surface(
                    onClick = { onOpenDay(day) },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {
                            contentDescription = description
                            selected = isToday
                        },
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = byDensity(10.dp, 6.dp)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            day.dayOfWeek.getDisplayName(TextStyle.NARROW, locale),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium)
                        DueDots(due)
                    }
                }
            }
        }
    }
}

/** Up to three dots, one per open task due; a fixed height so the days line up. */
@Composable
private fun DueDots(count: Int) {
    Row(
        modifier = Modifier.height(6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count.coerceAtMost(3)) {
            Surface(shape = CircleShape, color = androidx.compose.material3.LocalContentColor.current, modifier = Modifier.size(4.dp)) {}
        }
    }
}

/** The user's lists by account, reorderable in place, or the way to make the first one. */
@Composable
private fun ListsBlock(
    options: BlockOptions.Lists,
    groups: List<AccountGroup>,
    anyLists: Boolean,
    showHeader: Boolean,
    marked: Boolean,
    reordering: Boolean,
    onToggleReorder: () -> Unit,
    onOpen: (TaskFilter) -> Unit,
    onNewList: () -> Unit,
    onReorder: (List<Long>) -> Unit,
    actionsShown: Boolean,
) {
    if (!anyLists) {
        EmptyLists(onNewList = onNewList)
        return
    }
    val shown = options.accounts?.let { accounts -> groups.filter { it.accountName in accounts } } ?: groups
    if (shown.isEmpty()) {
        if (!actionsShown) BlockPlaceholder(stringResource(R.string.block_empty))
        return
    }
    Column {
        if (showHeader) {
            if (actionsShown) {
                ListsHeader(marked, reordering, onToggleReorder, onNewList)
            } else {
                SectionHeader(stringResource(R.string.lists_header), marked = marked)
            }
        }
        shown.forEach { group ->
            AccountHeader(group.accountName)
            if (reordering) {
                ReorderableColumn(
                    items = group.lists,
                    keyOf = { it.list.id },
                    onReorder = { ordered -> onReorder(ordered.map { it.list.id }) },
                    rowHeight = FloretDensity.rowHeight,
                ) { overview, position, dragHandle, isDragging ->
                    GroupedRow(
                        title = overview.list.name,
                        position = position,
                        gapBelow = false,
                        container = if (isDragging) MaterialTheme.colorScheme.secondaryContainer else null,
                        leading = { ListColorChip(overview.list.color) },
                        trailing = {
                            Box(modifier = dragHandle.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.DragHandle,
                                    contentDescription = stringResource(R.string.lists_reorder_handle),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            } else {
                group.lists.forEachIndexed { index, overview ->
                    GroupedRow(
                        title = overview.list.name,
                        position = positionOf(index, group.lists.size),
                        leading = { ListColorChip(overview.list.color) },
                        trailing = {
                            if (options.counts && overview.openCount > 0) Count(overview.openCount)
                        },
                        onClick = { onOpen(TaskFilter.OfList(overview.list.id)) },
                    )
                }
            }
        }
    }
}

/** Each tag on an open task with its count. */
@Composable
private fun TagsBlock(tags: List<TagOverview>, onOpen: (TaskFilter) -> Unit) {
    Column {
        tags.forEachIndexed { index, overview ->
            GroupedRow(
                title = overview.tag,
                position = positionOf(index, tags.size),
                leading = {
                    Icon(Icons.Rounded.Sell, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                trailing = { Count(overview.openCount) },
                onClick = { onOpen(TaskFilter.Tagged(overview.tag)) },
            )
        }
    }
}

/** The saved filters, or a single row offering the first one. */
@Composable
private fun FiltersBlock(
    filters: List<FilterOverview>,
    showHeader: Boolean,
    marked: Boolean,
    onOpen: (TaskFilter) -> Unit,
    onNewFilter: () -> Unit,
    actionsShown: Boolean,
) {
    Column {
        if (showHeader) {
            SectionHeader(
                text = stringResource(R.string.filters_header),
                marked = marked,
                action = if (filters.isEmpty() || !actionsShown) {
                    null
                } else {
                    {
                        ActionButton(
                            shape = ActionShapes.AddFilter,
                            morphTo = ActionShapes.AddListPressed,
                            icon = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.filter_new_title),
                            onClick = onNewFilter,
                        )
                    }
                },
            )
        }
        if (filters.isEmpty()) {
            GroupedRow(
                title = stringResource(R.string.filter_new_title),
                summary = stringResource(R.string.filters_empty_hint),
                position = Position.Alone,
                leading = { Icon(Icons.Rounded.Add, contentDescription = null) },
                onClick = onNewFilter,
            )
            return@Column
        }
        filters.forEachIndexed { index, overview ->
            GroupedRow(
                title = overview.filter.name,
                position = positionOf(index, filters.size),
                leading = {
                    Icon(Icons.Rounded.FilterList, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                trailing = { Count(overview.openCount) },
                onClick = { onOpen(TaskFilter.Saved(overview.filter.id)) },
            )
        }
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

/** No lists at all — a fresh install, where nothing else on this screen works yet. */
@Composable
private fun EmptyLists(onNewList: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.lists_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FilledTonalButton(onClick = onNewList) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.lists_empty_action))
        }
    }
}

/** A block's heading; [marked] when the block reads past its view's scope. */
@Composable
internal fun SectionHeader(text: String, marked: Boolean = false, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = 28.dp,
                end = if (action == null) 28.dp else 20.dp,
                top = if (action == null) byDensity(16.dp, 12.dp) else 12.dp,
                bottom = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (marked) {
                Spacer(Modifier.width(6.dp))
                IgnoredScopeMark()
            }
        }
        action?.invoke()
    }
}

@Composable
private fun AccountHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 12.dp, bottom = 4.dp),
    )
}

/**
 * The lists, tags or filters block for home's lazy column, a row per item, so a
 * long list of them is only laid out as it scrolls in. [rowModifier] goes on
 * every item; lists being reordered stay one item, as the reorder needs them.
 */
internal fun LazyListScope.browseBlock(
    block: Block,
    state: ListsUiState.Content,
    actions: BlockActions,
    reorderingLists: Boolean,
    onToggleReorderLists: () -> Unit,
    rowModifier: Modifier,
) {
    val key = "block-${block.id}"
    val open = { filter: TaskFilter -> actions.openFilter(filter, actions.scopeFor(block)) }
    val sections = state.sectionsFor(block)
    when (block.type) {
        BlockType.LISTS -> {
            val options = block.options as BlockOptions.Lists
            val shown = options.accounts?.let { accounts -> sections.groups.filter { it.accountName in accounts } } ?: sections.groups
            if (state.lists.isEmpty() || reorderingLists || shown.isEmpty()) {
                item(key = key) {
                    Column(rowModifier) {
                        BlockBody(block, state, actions, editing = false, reorderingLists = reorderingLists, onToggleReorderLists = onToggleReorderLists)
                    }
                }
                return
            }
            item(key = "$key-header") {
                ListsHeader(state.marksIgnoredScope(block), reordering = false, onToggleReorderLists, actions.newList, rowModifier)
            }
            shown.forEach { group ->
                item(key = "$key-acct-${group.accountName}") { Box(rowModifier) { AccountHeader(group.accountName) } }
                itemsIndexed(group.lists, key = { _, o -> "$key-list-${o.list.id}" }) { index, overview ->
                    GroupedRow(
                        title = overview.list.name,
                        position = positionOf(index, group.lists.size),
                        modifier = rowModifier,
                        leading = { ListColorChip(overview.list.color) },
                        trailing = { if (options.counts && overview.openCount > 0) Count(overview.openCount) },
                        onClick = { open(TaskFilter.OfList(overview.list.id)) },
                    )
                }
            }
        }
        BlockType.TAGS -> {
            val tags = sections.tags
            if (tags.isEmpty()) return
            item(key = "$key-header") {
                Box(rowModifier) { SectionHeader(stringResource(R.string.tags_header), marked = state.marksIgnoredScope(block)) }
            }
            itemsIndexed(tags, key = { _, t -> "$key-tag-${t.tag}" }) { index, overview ->
                GroupedRow(
                    title = overview.tag,
                    position = positionOf(index, tags.size),
                    modifier = rowModifier,
                    leading = { Icon(Icons.Rounded.Sell, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailing = { Count(overview.openCount) },
                    onClick = { open(TaskFilter.Tagged(overview.tag)) },
                )
            }
        }
        else -> {
            val filters = sections.filters
            if (state.lists.isEmpty() || filters.isEmpty()) {
                item(key = key) { Column(rowModifier) { BlockBody(block, state, actions, editing = false) } }
                return
            }
            item(key = "$key-header") { Box(rowModifier) { FiltersHeader(state.marksIgnoredScope(block), actions.newFilter) } }
            itemsIndexed(filters, key = { _, f -> "$key-filter-${f.filter.id}" }) { index, overview ->
                GroupedRow(
                    title = overview.filter.name,
                    position = positionOf(index, filters.size),
                    modifier = rowModifier,
                    leading = { Icon(Icons.Rounded.FilterList, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailing = { Count(overview.openCount) },
                    onClick = { open(TaskFilter.Saved(overview.filter.id)) },
                )
            }
        }
    }
}

/** The Lists header with its reorder and new-list actions. */
@Composable
private fun ListsHeader(marked: Boolean, reordering: Boolean, onToggleReorder: () -> Unit, onNewList: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier) {
        SectionHeader(
            text = stringResource(R.string.lists_header),
            marked = marked,
            action = {
                ActionButton(
                    shape = ActionShapes.Reorder,
                    icon = if (reordering) Icons.Rounded.Check else Icons.Rounded.SwapVert,
                    contentDescription = stringResource(if (reordering) R.string.lists_reorder_done else R.string.lists_reorder),
                    onClick = onToggleReorder,
                )
                ActionButton(
                    shape = ActionShapes.AddList,
                    morphTo = ActionShapes.AddListPressed,
                    icon = Icons.Rounded.Add,
                    contentDescription = stringResource(R.string.list_add),
                    onClick = onNewList,
                )
            },
        )
    }
}

/** The Filters header with its new-filter action. */
@Composable
private fun FiltersHeader(marked: Boolean, onNewFilter: () -> Unit) {
    SectionHeader(
        text = stringResource(R.string.filters_header),
        marked = marked,
        action = {
            ActionButton(
                shape = ActionShapes.AddFilter,
                morphTo = ActionShapes.AddListPressed,
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.filter_new_title),
                onClick = onNewFilter,
            )
        },
    )
}
