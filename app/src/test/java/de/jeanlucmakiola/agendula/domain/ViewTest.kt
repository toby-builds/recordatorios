package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ViewTest {

    private fun half(id: Long) = Block(id, BlockType.COUNT_TILE, BlockSource.Smart(SmartList.ALL), BlockWidth.HALF)
    private fun full(id: Long) = Block(id, BlockType.TAGS)
    private fun taskList(id: Long) = Block(id, BlockType.TASK_LIST, BlockSource.Smart(SmartList.TODAY))

    @Test
    fun `home is the 1_4 home in its order`() {
        val home = View.home()
        assertThat(home.scope).isNull()
        assertThat(home.quickAdd).isTrue()
        assertThat(home.problems).isEmpty()
        assertThat(home.blocks.rows().map { row -> row.map { it.type to it.source } }).containsExactly(
            listOf(BlockType.PROGRESS to BlockSource.Smart(SmartList.TODAY)),
            listOf(
                BlockType.COUNT_TILE to BlockSource.Smart(SmartList.OVERDUE),
                BlockType.COUNT_TILE to BlockSource.Smart(SmartList.ALL),
            ),
            listOf(BlockType.PREVIEW to BlockSource.Smart(SmartList.UPCOMING)),
            listOf(BlockType.LISTS to null),
            listOf(BlockType.TAGS to null),
            listOf(BlockType.FILTERS to null),
        ).inOrder()
        assertThat((home.blocks[3].options as BlockOptions.Preview)).isEqualTo(BlockOptions.Preview(count = 3, showAll = true))
    }

    @Test
    fun `half blocks pack two to a row, a lone one sits alone`() {
        val blocks = listOf(half(1), half(2), half(3), full(4), half(5), half(6), half(7))
        assertThat(blocks.rows().map { row -> row.map { it.id } }).containsExactly(
            listOf(1L, 2L),
            listOf(3L),
            listOf(4L),
            listOf(5L, 6L),
            listOf(7L),
        ).inOrder()
        assertThat(emptyList<Block>().rows()).isEmpty()
    }

    @Test
    fun `options must match the type`() {
        assertThrows<IllegalArgumentException> { Block(1, BlockType.TAGS, options = BlockOptions.Filters) }
        assertThrows<IllegalArgumentException> { BlockOptions.Preview(count = 4) }
        BlockType.entries.forEach { assertThat(BlockOptions.defaultFor(it).type).isEqualTo(it) }
    }

    @Test
    fun `layout problems name what breaks the rules`() {
        val blocks = listOf(
            taskList(1),
            Block(2, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING), BlockWidth.HALF),
            Block(2, BlockType.LISTS, BlockSource.Smart(SmartList.ALL)),
            Block(4, BlockType.PROGRESS),
            taskList(5),
            full(6),
        )
        assertThat(blocks.layoutProblems()).containsExactly(
            LayoutProblem.DuplicateId(2),
            LayoutProblem.WidthNotAllowed(2),
            LayoutProblem.SourceMismatch(2),
            LayoutProblem.SourceMismatch(4),
            LayoutProblem.SeveralTaskLists,
            LayoutProblem.TaskListNotLast,
        )
        assertThat(listOf(half(1), half(2), taskList(3)).layoutProblems()).isEmpty()
    }

    @Test
    fun `normalising fixes what layout problems find`() {
        val blocks = listOf(
            taskList(1),
            Block(2, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING), BlockWidth.HALF),
            Block(2, BlockType.TAGS),
            Block(4, BlockType.PROGRESS),
            taskList(5),
            full(6),
        )
        val normalized = blocks.normalized()
        assertThat(normalized.map { it.id }).containsExactly(2L, 6L, 1L).inOrder()
        assertThat(normalized[0].width).isEqualTo(BlockWidth.FULL)
        assertThat(normalized.layoutProblems()).isEmpty()
        assertThat(View.home().blocks.normalized()).isEqualTo(View.home().blocks)
        // A block dropped for its source doesn't take its id with it.
        assertThat(listOf(Block(5, BlockType.LISTS, BlockSource.Smart(SmartList.ALL)), full(5)).normalized())
            .containsExactly(full(5))
    }

    @Test
    fun `a block takes its type's first width unless told`() {
        assertThat(Block(1, BlockType.COUNT_TILE, BlockSource.Smart(SmartList.ALL)).width).isEqualTo(BlockWidth.HALF)
        assertThat(Block(1, BlockType.PROGRESS, BlockSource.Smart(SmartList.TODAY)).width).isEqualTo(BlockWidth.FULL)
        assertThrows<IllegalArgumentException> { BlockOptions.Lists(accounts = emptySet()) }
    }

    @Test
    fun `home comes first, the default standing in when it is missing`() {
        val work = View(2, "Work", ViewIcon.WORK, null, emptyList())
        val mine = View.home().copy(name = "Mine")
        assertThat(listOf(work, mine).withHomeFirst()).containsExactly(mine, work).inOrder()
        assertThat(listOf(work).withHomeFirst()).containsExactly(View.home(), work).inOrder()
        assertThat(emptyList<View>().withHomeFirst()).containsExactly(View.home())
    }

    @Test
    fun `neighbour steps through the order and wraps around`() {
        val home = View.home()
        val work = home.copy(id = 2, name = "Work")
        val personal = home.copy(id = 3, name = "Personal")
        val views = listOf(home, work, personal)
        assertThat(views.neighbour(2, 1)).isEqualTo(personal)
        assertThat(views.neighbour(2, -1)).isEqualTo(home)
        assertThat(views.neighbour(3, 1)).isEqualTo(home)
        assertThat(views.neighbour(View.HOME_ID, -1)).isEqualTo(personal)
        assertThat(views.neighbour(99, 1)).isNull()
        assertThat(views.neighbour(null, 1)).isNull()
        assertThat(listOf(home).neighbour(View.HOME_ID, 1)).isNull()
    }
}
