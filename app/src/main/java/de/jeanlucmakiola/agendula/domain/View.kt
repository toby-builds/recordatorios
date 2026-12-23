package de.jeanlucmakiola.agendula.domain

import de.jeanlucmakiola.floret.components.GridSpan
import de.jeanlucmakiola.floret.components.gridRows

/**
 * A stored home layout: [blocks] in order, over the tasks [scope] admits (every
 * task when `null`). Home is the first view.
 */
data class View(
    val id: Long,
    val name: String,
    val icon: ViewIcon,
    val scope: Rule?,
    val blocks: List<Block>,
    val quickAdd: Boolean = true,
) {
    /** What is wrong with this view's blocks; empty when nothing is. */
    val problems: List<LayoutProblem> get() = blocks.layoutProblems()

    companion object {
        const val HOME_ID = 1L

        /**
         * The Home view every install starts with: the blocks of the fixed home
         * of 1.4, in its order. The name is empty so the UI shows its own,
         * translated one until the user renames it.
         */
        fun home(): View = View(
            id = HOME_ID,
            name = "",
            icon = ViewIcon.HOME,
            scope = null,
            blocks = listOf(
                Block(1, BlockType.PROGRESS, BlockSource.Smart(SmartList.TODAY)),
                Block(2, BlockType.COUNT_TILE, BlockSource.Smart(SmartList.OVERDUE), BlockWidth.HALF),
                Block(3, BlockType.COUNT_TILE, BlockSource.Smart(SmartList.ALL), BlockWidth.HALF),
                Block(4, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING)),
                Block(5, BlockType.LISTS),
                Block(6, BlockType.TAGS),
                Block(7, BlockType.FILTERS),
            ),
        )
    }
}

/** One block of a [View]. [source] is set exactly when [type] takes one. */
data class Block(
    val id: Long,
    val type: BlockType,
    val source: BlockSource? = null,
    val width: BlockWidth = type.widths.first(),
    val ignoreScope: Boolean = false,
    val options: BlockOptions = BlockOptions.defaultFor(type),
) {
    init {
        require(options.type == type) { "Options ${options.type} on a $type block" }
    }
}

/**
 * These views with Home first: the stored one, or the default when it is missing,
 * e.g. because its line didn't read.
 */
fun List<View>.withHomeFirst(): List<View> =
    listOf(firstOrNull { it.id == View.HOME_ID } ?: View.home()) + filter { it.id != View.HOME_ID }

/**
 * The view [step] places after the one with [activeId] in this order (before it
 * when negative), wrapping past either end; `null` when there is no other view.
 */
fun List<View>.neighbour(activeId: Long?, step: Int): View? {
    val index = indexOfFirst { it.id == activeId }
    if (index < 0 || size < 2) return null
    return get(Math.floorMod(index + step, size))
}

/** How much of a row a block takes: half-width blocks pack two to a row. */
enum class BlockWidth { HALF, FULL }

/** The kinds of block a view can hold. */
enum class BlockType(val widths: Set<BlockWidth>, val takesSource: Boolean) {
    PROGRESS(setOf(BlockWidth.FULL, BlockWidth.HALF), takesSource = true),
    COUNT_TILE(setOf(BlockWidth.HALF, BlockWidth.FULL), takesSource = true),
    PREVIEW(setOf(BlockWidth.FULL), takesSource = true),
    TASK_LIST(setOf(BlockWidth.FULL), takesSource = true),
    LISTS(setOf(BlockWidth.FULL), takesSource = false),
    TAGS(setOf(BlockWidth.FULL), takesSource = false),
    FILTERS(setOf(BlockWidth.FULL), takesSource = false),
    SECTION_HEADING(setOf(BlockWidth.FULL), takesSource = false),
    WEEK_STRIP(setOf(BlockWidth.FULL), takesSource = false),

    /** A preview of the completed tasks, latest first. */
    RECENTLY_COMPLETED(setOf(BlockWidth.FULL), takesSource = false),
}

/** The tasks a block shows. */
sealed interface BlockSource {
    data class Smart(val smart: SmartList) : BlockSource
    data class List(val listId: Long) : BlockSource

    /** A list of another task store, kept as stored ([ref], e.g. `OWN:3`) so it survives a switch; it shows nothing here. */
    data class ListElsewhere(val ref: String) : BlockSource
    data class Tag(val tag: String) : BlockSource
    data class Filter(val filterId: Long) : BlockSource
    data class Rules(val rule: Rule) : BlockSource
}

/** The settings of a block, one shape per [BlockType]. */
sealed interface BlockOptions {
    val type: BlockType

    /** [title] replaces the source's name when set. */
    data class Progress(val wave: Boolean = true, val title: String? = null) : BlockOptions {
        override val type get() = BlockType.PROGRESS
    }

    /** [color] and [icon] replace the source's own when set. */
    data class CountTile(
        val title: String? = null,
        val color: TileColor? = null,
        val icon: ViewIcon? = null,
    ) : BlockOptions {
        override val type get() = BlockType.COUNT_TILE
    }

    /** [title] replaces the source's name when set. */
    data class Preview(
        val count: Int = PREVIEW_COUNTS.first(),
        val showAll: Boolean = true,
        val inlineDone: Boolean = false,
        val title: String? = null,
    ) : BlockOptions {
        init {
            require(count in PREVIEW_COUNTS) { "Preview count $count" }
        }

        override val type get() = BlockType.PREVIEW
    }

    /** [sort] is the view's own (or the default) sort when `null`. */
    data class TaskList(
        val sort: TaskSort? = null,
        val showCompleted: Boolean = true,
        val inlineDone: Boolean = true,
    ) : BlockOptions {
        override val type get() = BlockType.TASK_LIST
    }

    /** [accounts] limits the lists to those accounts; every account when `null`. */
    data class Lists(val accounts: Set<String>? = null, val counts: Boolean = true) : BlockOptions {
        init {
            require(accounts == null || accounts.isNotEmpty()) { "No accounts; null means every one" }
        }

        override val type get() = BlockType.LISTS
    }

    data object Tags : BlockOptions {
        override val type get() = BlockType.TAGS
    }

    data object Filters : BlockOptions {
        override val type get() = BlockType.FILTERS
    }

    data class SectionHeading(val text: String = "") : BlockOptions {
        override val type get() = BlockType.SECTION_HEADING
    }

    /** [title] heads the strip when set. */
    data class WeekStrip(val title: String? = null) : BlockOptions {
        override val type get() = BlockType.WEEK_STRIP
    }

    /** [title] replaces "Recently completed" when set. */
    data class RecentlyCompleted(val count: Int = PREVIEW_COUNTS.first(), val title: String? = null) : BlockOptions {
        init {
            require(count in PREVIEW_COUNTS) { "Preview count $count" }
        }

        override val type get() = BlockType.RECENTLY_COMPLETED
    }

    companion object {
        /** How many tasks a preview may show. */
        val PREVIEW_COUNTS = listOf(3, 5, 10)

        fun defaultFor(type: BlockType): BlockOptions = when (type) {
            BlockType.PROGRESS -> Progress()
            BlockType.COUNT_TILE -> CountTile()
            BlockType.PREVIEW -> Preview()
            BlockType.TASK_LIST -> TaskList()
            BlockType.LISTS -> Lists()
            BlockType.TAGS -> Tags
            BlockType.FILTERS -> Filters
            BlockType.SECTION_HEADING -> SectionHeading()
            BlockType.WEEK_STRIP -> WeekStrip()
            BlockType.RECENTLY_COMPLETED -> RecentlyCompleted()
        }
    }
}

/** The tonal colour roles a count tile can take. */
enum class TileColor { PRIMARY, SECONDARY, TERTIARY, ERROR }

/** The curated icons a view (or a tile) can carry, in the picker's order. Stored by name. */
enum class ViewIcon {
    HOME, DASHBOARD, WORK, HEART, BOLT, CALENDAR, TODAY, INBOX, LIST, DONE, FLAG,
    PERSON, GROUP, STAR, FILTER, TAG, FOLDER, ARCHIVE, ALARM, NOTIFICATIONS, LIGHTBULB,
    SCHOOL, BOOK, SHOPPING, MONEY, FITNESS, PETS, RESTAURANT, FLIGHT, PLACE, GLOBE,
    PALETTE, DEVICES, CODE, BUG, BUILD, NOTE, HISTORY, GRID, TREE,
}

/** Where the app opens. */
sealed interface StartDestination {
    data object LastUsed : StartDestination
    data class View(val id: Long) : StartDestination
    data class List(val id: Long) : StartDestination
    data class Filter(val id: Long) : StartDestination
}

/** Something [layoutProblems] found wrong with a list of blocks. */
sealed interface LayoutProblem {
    data class DuplicateId(val id: Long) : LayoutProblem
    data class WidthNotAllowed(val blockId: Long) : LayoutProblem
    data class SourceMismatch(val blockId: Long) : LayoutProblem
    data object SeveralTaskLists : LayoutProblem
    data object TaskListNotLast : LayoutProblem
}

/**
 * What breaks the layout rules: ids repeat, a width the type doesn't allow, a
 * source on a type that takes none or none where one is needed, and more than
 * one task list or one that isn't the last block.
 */
fun List<Block>.layoutProblems(): List<LayoutProblem> {
    val blocks = this
    val taskLists = blocks.count { it.type == BlockType.TASK_LIST }
    return buildList {
        blocks.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
            .forEach { add(LayoutProblem.DuplicateId(it)) }
        blocks.forEach { block ->
            if (block.width !in block.type.widths) add(LayoutProblem.WidthNotAllowed(block.id))
            if ((block.source != null) != block.type.takesSource) add(LayoutProblem.SourceMismatch(block.id))
        }
        if (taskLists > 1) add(LayoutProblem.SeveralTaskLists)
        if (taskLists > 0 && blocks.last().type != BlockType.TASK_LIST) add(LayoutProblem.TaskListNotLast)
    }
}

/**
 * These blocks made to follow the layout rules: blocks with a wrong source and
 * later blocks repeating an id dropped, widths a type doesn't allow made full, and only the
 * first task list kept, moved to the end.
 */
fun List<Block>.normalized(): List<Block> {
    val seen = HashSet<Long>()
    val kept = filter { (it.source != null) == it.type.takesSource && seen.add(it.id) }
        .map { if (it.width in it.type.widths) it else it.copy(width = BlockWidth.FULL) }
    val taskList = kept.firstOrNull { it.type == BlockType.TASK_LIST }
    return kept.filterNot { it.type == BlockType.TASK_LIST } + listOfNotNull(taskList)
}

/**
 * The blocks laid out in rows: a full block alone, half blocks two by two. A half
 * block followed by a full one, or by nothing, sits alone in its row. Packed by
 * floret-kit's [gridRows], as the edit grid packs them.
 */
fun List<Block>.rows(): List<List<Block>> =
    gridRows(map { if (it.width == BlockWidth.HALF) GridSpan.Half else GridSpan.Full }).map { row -> row.map(::get) }
