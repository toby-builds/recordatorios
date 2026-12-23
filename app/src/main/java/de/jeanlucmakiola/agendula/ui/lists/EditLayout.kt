package de.jeanlucmakiola.agendula.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.ShortText
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.TileColor
import de.jeanlucmakiola.agendula.domain.canAdd
import de.jeanlucmakiola.agendula.domain.rows
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.common.NameField
import de.jeanlucmakiola.agendula.ui.settings.CategoryIcon
import de.jeanlucmakiola.agendula.ui.settings.ChipAccent
import de.jeanlucmakiola.agendula.ui.common.SortPicker
import de.jeanlucmakiola.agendula.ui.common.sortSummary
import de.jeanlucmakiola.agendula.ui.views.ViewIconPicker
import de.jeanlucmakiola.agendula.ui.views.label
import de.jeanlucmakiola.agendula.ui.views.vector
import de.jeanlucmakiola.agendula.ui.views.viewName
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.floret.components.ConnectedChoiceRow
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GridSpan
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.ReorderableGrid
import de.jeanlucmakiola.floret.components.inset
import de.jeanlucmakiola.floret.components.SelectedCheck
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.identity.FloretDensity

/** The top bar while a layout is edited: ✕ to discard, its title, *Add block* and ✓ Done. */
@Composable
internal fun EditLayoutTopBar(onDiscard: () -> Unit, onAdd: () -> Unit, onDone: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(TopAppBarDefaults.windowInsets)
                .height(72.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionButton(
                shape = ActionShapes.DiscardLayout,
                icon = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.edit_layout_discard),
                onClick = onDiscard,
                size = 48.dp,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.view_edit_layout),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            ActionButton(
                shape = ActionShapes.AddBlock,
                morphTo = ActionShapes.AddListPressed,
                icon = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.block_add),
                onClick = onAdd,
                size = 48.dp,
            )
            Button(onClick = onDone, modifier = Modifier.padding(start = 8.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.edit_layout_done))
            }
        }
    }
}

/**
 * The view's blocks to rearrange: dragged by their handle or after a long
 * press, made half or full width, removed, or tapped for their settings. *Add
 * block* closes the grid. The task list stays last and doesn't move.
 */
@Composable
internal fun EditLayoutContent(
    state: ListsUiState.Content,
    onMove: (List<Long>) -> Unit,
    onResize: (Block, BlockWidth) -> Unit,
    onRemove: (Block) -> Unit,
    onOpenSettings: (Block) -> Unit,
    onAdd: () -> Unit,
    bottomPadding: Dp,
) {
    val scroll = rememberScrollState()
    val rows = remember(state.view.blocks) { state.view.blocks.rows() }
    // Blocks show what they hold, but nothing in them opens while the layout is edited.
    val inert = BlockActions(
        openFilter = { _, _ -> },
        openTask = {},
        toggleDone = {},
        chooseSource = {},
        newList = {},
        newFilter = {},
        reorderLists = {},
        scopeFor = { null },
    )
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 8.dp, bottom = bottomPadding)) {
        ReorderableGrid(
            items = state.view.blocks,
            keyOf = { it.id },
            spanOf = { if (it.width == BlockWidth.HALF) GridSpan.Half else GridSpan.Full },
            onReorder = { blocks -> onMove(blocks.map { it.id }) },
            canDrag = { it.type != BlockType.TASK_LIST },
            scrollState = scroll,
            dragShape = { block, column ->
                val (start, end) = blockInsets(block, column)
                RoundedCornerShape(if (block.type in TILES) 22.dp else SectionCardRadius).inset(start, end)
            },
            moveEarlierLabel = stringResource(R.string.block_move_earlier),
            moveLaterLabel = stringResource(R.string.block_move_later),
        ) { block, column, dragHandle, dragging ->
            EditBlockFrame(
                block = block,
                state = state,
                actions = inert,
                column = column,
                beside = rows.first { row -> row.any { it.id == block.id } }.firstOrNull { it.id != block.id },
                dragHandle = dragHandle,
                dragging = dragging,
                onResize = { onResize(block, it) },
                onRemove = { onRemove(block) },
                onOpenSettings = { onOpenSettings(block) },
            )
        }
        AddBlockTile(onAdd)
    }
}

/**
 * One block in the edit grid with its controls: a tile carries them in its
 * corner, a section on its title line. Tapping the block opens its settings.
 * A half tile is as tall as the one [beside] it.
 */
@Composable
private fun EditBlockFrame(
    block: Block,
    state: ListsUiState.Content,
    actions: BlockActions,
    column: Int,
    beside: Block?,
    dragHandle: Modifier,
    dragging: Boolean,
    onResize: (BlockWidth) -> Unit,
    onRemove: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // A heading's own text shows as its content, under the name of its kind.
    val heading = block.type == BlockType.SECTION_HEADING
    val typeName = stringResource(block.type.label)
    val title = if (heading) typeName else blockTitle(block, state).ifBlank { typeName }
    val settingsLabel = stringResource(R.string.block_settings)
    // A long press belongs to the grid, which starts a drag; letting go of one doesn't open the settings.
    val tapTarget = Modifier
        .clickable(onClickLabel = settingsLabel) { if (!dragging) onOpenSettings() }
        .semantics { contentDescription = if (title == typeName) title else "$typeName, $title" }
    val controls: @Composable () -> Unit = {
        BlockControls(block, dragHandle, onResize, onRemove)
    }
    if (block.type in TILES) {
        val (start, end) = blockInsets(block, column)
        Box(Modifier.padding(start = start, end = end)) {
            AtLeastAsTallAs(
                other = { if (beside != null) Tile(beside, state, actions, Modifier.fillMaxWidth(), editing = true) },
                modifier = Modifier.clearAndSetSemantics {},
            ) { Tile(block, state, actions, Modifier.fillMaxWidth(), editing = true) }
            Box(Modifier.matchParentSize().clip(RoundedCornerShape(22.dp)).then(tapTarget))
            Row(Modifier.align(Alignment.TopEnd).padding(4.dp)) { controls() }
        }
        return
    }
    // A held section is lifted as a card, so the shadow has something to sit under.
    val card = MaterialTheme.colorScheme.surfaceContainerLow
    val lifted = if (dragging) {
        Modifier.drawBehind {
            val inset = SectionCardInset.toPx()
            drawRoundRect(
                color = card,
                topLeft = Offset(inset, 0f),
                size = Size(size.width - 2 * inset, size.height),
                cornerRadius = CornerRadius(SectionCardRadius.toPx()),
            )
        }
    } else {
        Modifier
    }
    Column(lifted.padding(bottom = if (dragging) 8.dp else 0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            controls()
        }
        Box {
            Box(Modifier.clearAndSetSemantics {}) {
                BlockBody(block, state, actions, editing = true, showHeader = heading)
            }
            Box(Modifier.matchParentSize().then(tapTarget))
        }
    }
}

/** Lays [content] out at least as tall as [other], which is only measured and never shown. */
@Composable
private fun AtLeastAsTallAs(other: @Composable () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(contents = listOf(content, other), modifier = modifier) { (shown, measured), constraints ->
        val height = measured.maxOfOrNull { it.maxIntrinsicHeight(constraints.maxWidth) } ?: 0
        val placeables = shown.map { it.measure(constraints.copy(minHeight = constraints.constrainHeight(height))) }
        layout(placeables.maxOf { it.width }, placeables.maxOf { it.height }) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}

/** How far a block's card sits in from the sides of its grid slot. */
private fun blockInsets(block: Block, column: Int): Pair<Dp, Dp> = when {
    block.type !in TILES -> SectionCardInset to SectionCardInset
    block.width == BlockWidth.FULL -> GroupedListInset to GroupedListInset
    column == 0 -> GroupedListInset to 0.dp
    else -> 0.dp to GroupedListInset
}

private val SectionCardInset = 8.dp
private val SectionCardRadius = 28.dp

/** A block's drag handle, its half/full switch where its type has both, and ✕. */
@Composable
private fun BlockControls(
    block: Block,
    dragHandle: Modifier,
    onResize: (BlockWidth) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (block.type != BlockType.TASK_LIST) {
            Box(
                modifier = dragHandle
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.block_drag),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (block.type.widths.size > 1) {
            val toFull = block.width == BlockWidth.HALF
            ActionButton(
                shape = ActionShapes.ResizeBlock,
                icon = Icons.Rounded.SwapHoriz,
                contentDescription = stringResource(if (toFull) R.string.block_make_full else R.string.block_make_half),
                onClick = { onResize(if (toFull) BlockWidth.FULL else BlockWidth.HALF) },
                size = 36.dp,
                iconSize = 20.dp,
            )
        }
        ActionButton(
            shape = ActionShapes.RemoveBlock,
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.block_remove),
            onClick = onRemove,
            size = 36.dp,
            iconSize = 20.dp,
        )
    }
}

/** The dashed *Add block* tile that closes the edit grid. */
@Composable
private fun AddBlockTile(onAdd: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    Surface(
        onClick = onAdd,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GroupedListInset, vertical = 16.dp)
            .drawBehind {
                drawRoundRect(
                    color = outline,
                    cornerRadius = CornerRadius(22.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx()))),
                )
            },
    ) {
        Row(
            modifier = Modifier.heightIn(min = FloretDensity.cardRowHeight),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.block_add), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A block kind's name. */
internal val BlockType.label: Int
    get() = when (this) {
        BlockType.PROGRESS -> R.string.block_progress
        BlockType.COUNT_TILE -> R.string.block_count
        BlockType.PREVIEW -> R.string.block_preview
        BlockType.RECENTLY_COMPLETED -> R.string.block_recent
        BlockType.WEEK_STRIP -> R.string.block_week
        BlockType.TASK_LIST -> R.string.block_task_list
        BlockType.LISTS -> R.string.lists_header
        BlockType.TAGS -> R.string.tags_header
        BlockType.FILTERS -> R.string.filters_header
        BlockType.SECTION_HEADING -> R.string.block_heading
    }

/** What a block kind shows, in a line. */
private val BlockType.hint: Int
    get() = when (this) {
        BlockType.PROGRESS -> R.string.block_progress_hint
        BlockType.COUNT_TILE -> R.string.block_count_hint
        BlockType.PREVIEW -> R.string.block_preview_hint
        BlockType.RECENTLY_COMPLETED -> R.string.block_recent_hint
        BlockType.WEEK_STRIP -> R.string.block_week_hint
        BlockType.TASK_LIST -> R.string.block_task_list_hint
        BlockType.LISTS -> R.string.block_lists_hint
        BlockType.TAGS -> R.string.block_tags_hint
        BlockType.FILTERS -> R.string.block_filters_hint
        BlockType.SECTION_HEADING -> R.string.block_heading_hint
    }

private val BlockType.icon: ImageVector
    get() = when (this) {
        BlockType.PROGRESS -> Icons.Rounded.TaskAlt
        BlockType.COUNT_TILE -> Icons.Rounded.Apps
        BlockType.PREVIEW -> Icons.Rounded.ViewAgenda
        BlockType.RECENTLY_COMPLETED -> Icons.Rounded.History
        BlockType.WEEK_STRIP -> Icons.Rounded.CalendarViewWeek
        BlockType.TASK_LIST -> Icons.Rounded.Checklist
        BlockType.LISTS -> Icons.AutoMirrored.Rounded.ListAlt
        BlockType.TAGS -> Icons.Rounded.Sell
        BlockType.FILTERS -> Icons.Rounded.FilterList
        BlockType.SECTION_HEADING -> Icons.AutoMirrored.Rounded.ShortText
    }

/** The add picker's groups of block kinds, in order. */
private val BlockGroups = listOf(
    R.string.block_group_tasks to listOf(
        BlockType.PROGRESS,
        BlockType.COUNT_TILE,
        BlockType.PREVIEW,
        BlockType.RECENTLY_COMPLETED,
        BlockType.WEEK_STRIP,
        BlockType.TASK_LIST,
    ),
    R.string.block_group_browse to listOf(BlockType.LISTS, BlockType.TAGS, BlockType.FILTERS),
    R.string.block_group_layout to listOf(BlockType.SECTION_HEADING),
)

/**
 * The block kinds to add, grouped; a second task list is offered but can't be
 * picked. Picking one closes the picker.
 */
@Composable
internal fun AddBlockPicker(blocks: List<Block>, onPick: (BlockType) -> Unit, onDismiss: () -> Unit) {
    FullScreenPicker(title = stringResource(R.string.block_add), onDismiss = onDismiss) {
        BlockGroups.forEach { (header, types) ->
            GroupedSectionHeader(stringResource(header))
            types.forEachIndexed { index, type ->
                val addable = blocks.canAdd(type)
                GroupedRow(
                    title = stringResource(type.label),
                    summary = stringResource(if (addable) type.hint else R.string.block_task_list_taken),
                    position = positionOf(index, types.size),
                    dimmed = !addable,
                    leading = { CategoryIcon(type.icon, ChipAccent.Primary) },
                    onClick = if (addable) ({ onDismiss(); onPick(type) }) else null,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * A block's settings, full screen: its title (or a heading's text), its source,
 * the options of its kind, *Ignore view scope* where the view has a scope, and
 * remove. Changes are kept until Save; back leaves them.
 */
@Composable
internal fun BlockSettings(
    block: Block,
    state: ListsUiState.Content,
    onChange: ((Block) -> Block) -> Unit,
    onChooseSource: () -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf<BlockPicker?>(null) }
    fun options(transform: (BlockOptions) -> BlockOptions) = onChange { it.copy(options = transform(it.options)) }
    FullScreenPicker(
        title = stringResource(block.type.label),
        onDismiss = onDismiss,
        actions = {
            Button(onClick = onSave, modifier = Modifier.padding(end = 12.dp)) { Text(stringResource(R.string.save)) }
        },
    ) {
        TitleSection(block, state, ::options)

        if (block.type.takesSource) {
            GroupedSectionHeader(stringResource(R.string.block_section_tasks))
            GroupedRow(
                title = stringResource(R.string.block_source),
                // Gone only while it is still the stored source; a newly picked one is there.
                summary = block.source?.let { sourceLabel(it, state) }?.takeUnless {
                    block.id in state.goneSources && block.source == state.view.blocks.firstOrNull { it.id == block.id }?.source
                } ?: stringResource(R.string.view_source_gone),
                position = Position.Alone,
                leading = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                onClick = onChooseSource,
            )
        }

        TypeOptions(block, state, ::options, onPick = { choosing = it })

        if (state.view.scope != null) {
            GroupedSectionHeader(stringResource(R.string.block_section_scope))
            GroupedSwitchRow(
                title = stringResource(R.string.block_ignore_scope),
                summary = stringResource(R.string.block_ignore_scope_hint, viewName(state.view.name, state.view.id)),
                checked = block.ignoreScope,
                onCheckedChange = { on -> onChange { it.copy(ignoreScope = on) } },
                position = Position.Alone,
            )
        }

        Spacer(Modifier.height(24.dp))
        GroupedRow(
            title = stringResource(R.string.block_remove),
            position = Position.Alone,
            contentColor = MaterialTheme.colorScheme.error,
            leading = { Icon(Icons.Rounded.Delete, contentDescription = null) },
            onClick = onRemove,
        )
        Spacer(Modifier.height(24.dp))
    }

    when (choosing) {
        BlockPicker.COLOR -> (block.options as? BlockOptions.CountTile)?.let { tile ->
            OptionPicker(
                title = stringResource(R.string.block_color),
                options = listOf<TileColor?>(null) + TileColor.entries,
                selected = tile.color,
                label = { stringResource(it?.label ?: R.string.block_automatic) },
                leading = { color ->
                    val swatch = color?.let { tileColors(it).first } ?: MaterialTheme.colorScheme.surfaceContainerHighest
                    Box(Modifier.size(24.dp).clip(CircleShape).background(swatch))
                },
                onSelect = { color -> options { (it as BlockOptions.CountTile).copy(color = color) } },
                onDismiss = { choosing = null },
            )
        }
        BlockPicker.ICON -> (block.options as? BlockOptions.CountTile)?.let { tile ->
            ViewIconPicker(
                current = tile.icon,
                onSelect = { icon -> options { (it as BlockOptions.CountTile).copy(icon = icon) } },
                onDismiss = { choosing = null },
                automatic = true,
            )
        }
        BlockPicker.SORT -> (block.options as? BlockOptions.TaskList)?.let { list ->
            SortPicker(
                current = list.sort,
                default = null,
                offerDefault = true,
                onSelect = { sort -> options { (it as BlockOptions.TaskList).copy(sort = sort) } },
                onDismiss = { choosing = null },
            )
        }
        null -> Unit
    }
}

/** The pickers a block's settings open over themselves. */
private enum class BlockPicker { COLOR, ICON, SORT }

/** A block's own title, a heading's text; nothing for the kinds that keep a fixed one. */
@Composable
private fun TitleSection(block: Block, state: ListsUiState.Content, options: ((BlockOptions) -> BlockOptions) -> Unit) {
    val current = when (val o = block.options) {
        is BlockOptions.Progress -> o.title
        is BlockOptions.CountTile -> o.title
        is BlockOptions.Preview -> o.title
        is BlockOptions.RecentlyCompleted -> o.title
        is BlockOptions.WeekStrip -> o.title
        is BlockOptions.SectionHeading -> o.text
        else -> return
    }
    val heading = block.type == BlockType.SECTION_HEADING
    // An empty title shows the default one, which the field offers as its placeholder.
    val fallback = if (heading) stringResource(R.string.block_heading_text_hint) else blockTitle(block.copy(options = BlockOptions.defaultFor(block.type)), state)
    GroupedSectionHeader(stringResource(if (heading) R.string.block_heading_text else R.string.block_title))
    NameField(
        name = current.orEmpty(),
        placeholder = fallback,
        autoFocus = heading && current.isNullOrEmpty(),
        onNameChange = { text ->
            val title = text.takeIf { it.isNotBlank() }
            options { o ->
                when (o) {
                    is BlockOptions.Progress -> o.copy(title = title)
                    is BlockOptions.CountTile -> o.copy(title = title)
                    is BlockOptions.Preview -> o.copy(title = title)
                    is BlockOptions.RecentlyCompleted -> o.copy(title = title)
                    is BlockOptions.WeekStrip -> o.copy(title = title)
                    is BlockOptions.SectionHeading -> o.copy(text = text)
                    else -> o
                }
            }
        },
        onImeAction = {},
    )
}

/** The options of the block's kind. */
@Composable
private fun TypeOptions(
    block: Block,
    state: ListsUiState.Content,
    options: ((BlockOptions) -> BlockOptions) -> Unit,
    onPick: (BlockPicker) -> Unit,
) {
    when (val o = block.options) {
        is BlockOptions.Progress -> {
            GroupedSectionHeader(stringResource(R.string.block_section_options))
            GroupedSwitchRow(
                title = stringResource(R.string.block_wave),
                summary = stringResource(R.string.block_wave_hint),
                checked = o.wave,
                onCheckedChange = { on -> options { (it as BlockOptions.Progress).copy(wave = on) } },
                position = Position.Alone,
            )
        }
        is BlockOptions.CountTile -> {
            GroupedSectionHeader(stringResource(R.string.block_section_look))
            GroupedRow(
                title = stringResource(R.string.block_color),
                summary = stringResource(o.color?.label ?: R.string.block_automatic),
                position = Position.Top,
                leading = { Icon(Icons.Rounded.Palette, contentDescription = null) },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                onClick = { onPick(BlockPicker.COLOR) },
            )
            GroupedRow(
                title = stringResource(R.string.block_icon),
                summary = o.icon?.let { stringResource(it.label) } ?: stringResource(R.string.block_automatic),
                position = Position.Bottom,
                leading = { Icon(o.icon?.vector ?: Icons.Rounded.Apps, contentDescription = null) },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                onClick = { onPick(BlockPicker.ICON) },
            )
        }
        is BlockOptions.Preview -> {
            HowMany(o.count) { count -> options { (it as BlockOptions.Preview).copy(count = count) } }
            GroupedSectionHeader(stringResource(R.string.block_section_options))
            GroupedSwitchRow(
                title = stringResource(R.string.block_show_all),
                summary = stringResource(R.string.block_show_all_hint),
                checked = o.showAll,
                onCheckedChange = { on -> options { (it as BlockOptions.Preview).copy(showAll = on) } },
                position = Position.Top,
            )
            GroupedSwitchRow(
                title = stringResource(R.string.block_inline_done),
                summary = stringResource(R.string.block_inline_done_hint),
                checked = o.inlineDone,
                onCheckedChange = { on -> options { (it as BlockOptions.Preview).copy(inlineDone = on) } },
                position = Position.Bottom,
            )
        }
        is BlockOptions.RecentlyCompleted ->
            HowMany(o.count) { count -> options { (it as BlockOptions.RecentlyCompleted).copy(count = count) } }
        is BlockOptions.TaskList -> {
            GroupedSectionHeader(stringResource(R.string.block_section_options))
            GroupedRow(
                title = stringResource(R.string.sort_title),
                summary = o.sort?.let { sortSummary(it) } ?: stringResource(R.string.block_sort_default),
                position = Position.Top,
                leading = { Icon(Icons.Rounded.Sort, contentDescription = null) },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
                onClick = { onPick(BlockPicker.SORT) },
            )
            GroupedSwitchRow(
                title = stringResource(R.string.block_show_completed),
                summary = stringResource(R.string.block_show_completed_hint),
                checked = o.showCompleted,
                onCheckedChange = { on -> options { (it as BlockOptions.TaskList).copy(showCompleted = on) } },
                position = Position.Middle,
            )
            GroupedSwitchRow(
                title = stringResource(R.string.block_inline_done),
                summary = stringResource(R.string.block_inline_done_hint),
                checked = o.inlineDone,
                onCheckedChange = { on -> options { (it as BlockOptions.TaskList).copy(inlineDone = on) } },
                position = Position.Bottom,
            )
        }
        is BlockOptions.Lists -> ListsOptions(o, state, options)
        is BlockOptions.SectionHeading, is BlockOptions.WeekStrip, BlockOptions.Tags, BlockOptions.Filters -> Unit
    }
}

/** How many tasks a preview shows, as an inline choice. */
@Composable
private fun HowMany(count: Int, onSelect: (Int) -> Unit) {
    GroupedSectionHeader(stringResource(R.string.block_how_many))
    ConnectedChoiceRow(
        options = BlockOptions.PREVIEW_COUNTS,
        selected = count,
        label = { it.toString() },
        onSelect = onSelect,
    )
}

/** Which accounts' lists the lists block shows, and whether with their open counts. */
@Composable
private fun ListsOptions(o: BlockOptions.Lists, state: ListsUiState.Content, options: ((BlockOptions) -> BlockOptions) -> Unit) {
    val accounts = state.lists.map { it.accountName }.distinct().sortedBy { it.lowercase() }
    // An account no longer there stays listed while the block names it, so it can be unticked.
    val shown = (accounts + o.accounts.orEmpty()).distinct()
    if (shown.size > 1 || o.accounts != null) {
        GroupedSectionHeader(stringResource(R.string.block_accounts))
        val total = shown.size + 1
        GroupedRow(
            title = stringResource(R.string.block_accounts_all),
            position = positionOf(0, total),
            selected = o.accounts == null,
            trailing = if (o.accounts == null) ({ SelectedCheck() }) else null,
            onClick = { options { (it as BlockOptions.Lists).copy(accounts = null) } },
        )
        shown.forEachIndexed { index, account ->
            val chosen = o.accounts?.contains(account) == true
            GroupedRow(
                title = account,
                position = positionOf(index + 1, total),
                selected = chosen,
                trailing = if (chosen) ({ SelectedCheck() }) else null,
                onClick = {
                    options {
                        val lists = it as BlockOptions.Lists
                        val now = lists.accounts.orEmpty().let { set -> if (account in set) set - account else set + account }
                        lists.copy(accounts = now.takeIf { set -> set.isNotEmpty() })
                    }
                },
            )
        }
    }
    GroupedSectionHeader(stringResource(R.string.block_section_options))
    GroupedSwitchRow(
        title = stringResource(R.string.block_counts),
        summary = stringResource(R.string.block_counts_hint),
        checked = o.counts,
        onCheckedChange = { on -> options { (it as BlockOptions.Lists).copy(counts = on) } },
        position = Position.Alone,
    )
}

/** A tile colour's name. */
private val TileColor.label: Int
    get() = when (this) {
        TileColor.PRIMARY -> R.string.block_color_primary
        TileColor.SECONDARY -> R.string.block_color_secondary
        TileColor.TERTIARY -> R.string.block_color_tertiary
        TileColor.ERROR -> R.string.block_color_error
    }
