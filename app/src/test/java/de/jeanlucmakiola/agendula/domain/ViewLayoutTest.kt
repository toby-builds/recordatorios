package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

class ViewLayoutTest {

    private val home = View.home().blocks
    private val today = BlockSource.Smart(SmartList.TODAY)
    private val withTaskList = home + Block(8, BlockType.TASK_LIST, BlockSource.Smart(SmartList.ALL))

    @Test
    fun `an added block goes last with a new id`() {
        val added = home.withBlock(BlockType.WEEK_STRIP)
        assertThat(added.last()).isEqualTo(Block(8, BlockType.WEEK_STRIP))
        assertThat(added.layoutProblems()).isEmpty()
    }

    @Test
    fun `an added block goes before the task list, which stays last`() {
        val added = withTaskList.withBlock(BlockType.COUNT_TILE, today)
        assertThat(added.map { it.type }.takeLast(2)).containsExactly(BlockType.COUNT_TILE, BlockType.TASK_LIST).inOrder()
        assertThat(added.first { it.type == BlockType.COUNT_TILE && it.id == 9L }.width).isEqualTo(BlockWidth.HALF)
        assertThat(added.layoutProblems()).isEmpty()
    }

    @Test
    fun `a second task list or a block with the wrong source isn't added`() {
        assertThat(withTaskList.canAdd(BlockType.TASK_LIST)).isFalse()
        assertThat(withTaskList.withBlock(BlockType.TASK_LIST, today)).isEqualTo(withTaskList)
        assertThat(home.withBlock(BlockType.PREVIEW)).isEqualTo(home)
        assertThat(home.withBlock(BlockType.TAGS, today)).isEqualTo(home)
        assertThat(home.canAdd(BlockType.TASK_LIST)).isTrue()
    }

    @Test
    fun `a removed block comes back where it was`() {
        val removed = home.without(4)
        assertThat(removed.map { it.id }).containsExactly(1L, 2L, 3L, 5L, 6L, 7L).inOrder()
        val restored = removed.restored(home[3], 3)
        assertThat(restored).isEqualTo(home)
        assertThat(restored.restored(home[3], 0)).isEqualTo(home)
    }

    @Test
    fun `a removed task list comes back last whatever its index`() {
        val taskList = withTaskList.last()
        val restored = withTaskList.without(taskList.id).restored(taskList, 0)
        assertThat(restored.last()).isEqualTo(taskList)
        assertThat(restored.layoutProblems()).isEmpty()
    }

    @Test
    fun `blocks move into the given order and the task list stays last`() {
        val moved = withTaskList.reordered(listOf(8, 7, 6, 5, 4, 3, 2, 1))
        assertThat(moved.map { it.id }).containsExactly(7L, 6L, 5L, 4L, 3L, 2L, 1L, 8L).inOrder()
        assertThat(moved.layoutProblems()).isEmpty()
    }

    @Test
    fun `blocks the order leaves out keep their place after it`() {
        val moved = home.reordered(listOf(3, 2))
        assertThat(moved.map { it.id }).containsExactly(3L, 2L, 1L, 4L, 5L, 6L, 7L).inOrder()
    }

    @Test
    fun `a block resizes only to a width its type allows`() {
        assertThat(home.resized(2, BlockWidth.FULL).first { it.id == 2L }.width).isEqualTo(BlockWidth.FULL)
        assertThat(home.resized(1, BlockWidth.HALF).first { it.id == 1L }.width).isEqualTo(BlockWidth.HALF)
        assertThat(home.resized(4, BlockWidth.HALF)).isEqualTo(home)
        assertThat(home.resized(4, BlockWidth.HALF).layoutProblems()).isEmpty()
    }

    @Test
    fun `a block's settings replace it in place`() {
        val preview = home.first { it.id == 4L }
        val changed = preview.copy(ignoreScope = true, options = BlockOptions.Preview(count = 10, title = "Soon"))
        assertThat(home.replaced(changed)[3]).isEqualTo(changed)
    }

    @Test
    fun `the week holds today and starts on the week start`() {
        val thursday = LocalDate.of(2026, 11, 26)
        assertThat(weekDays(thursday, DayOfWeek.MONDAY).first()).isEqualTo(LocalDate.of(2026, 11, 23))
        assertThat(weekDays(thursday, DayOfWeek.SUNDAY).first()).isEqualTo(LocalDate.of(2026, 11, 22))
        assertThat(weekDays(thursday, DayOfWeek.SATURDAY).first()).isEqualTo(LocalDate.of(2026, 11, 21))
        assertThat(weekDays(thursday, DayOfWeek.THURSDAY).first()).isEqualTo(thursday)
        assertThat(weekDays(thursday, DayOfWeek.FRIDAY).first()).isEqualTo(LocalDate.of(2026, 11, 20))
        weekDays(thursday, DayOfWeek.SUNDAY).let { days ->
            assertThat(days).hasSize(7)
            assertThat(days).contains(thursday)
            assertThat(days.zipWithNext().all { (a, b) -> b == a.plusDays(1) }).isTrue()
        }
    }

    @Test
    fun `a week runs across month and year ends`() {
        val days = weekDays(LocalDate.of(2026, 12, 31), DayOfWeek.MONDAY)
        assertThat(days.first()).isEqualTo(LocalDate.of(2026, 12, 28))
        assertThat(days.last()).isEqualTo(LocalDate.of(2027, 1, 3))
        val leap = weekDays(LocalDate.of(2028, 3, 1), DayOfWeek.SUNDAY)
        assertThat(leap.first()).isEqualTo(LocalDate.of(2028, 2, 27))
        assertThat(leap).contains(LocalDate.of(2028, 2, 29))
    }

    @Test
    fun `due dots count the open top-level tasks due on each day`() {
        val zone = ZoneId.of("Europe/Berlin")
        val days = weekDays(LocalDate.of(2026, 11, 26), DayOfWeek.MONDAY)
        fun at(date: LocalDate) = date.atTime(LocalTime.of(10, 0)).atZone(zone).toInstant().toKotlinInstant()
        val tasks = listOf(
            testTask(id = 1, due = at(LocalDate.of(2026, 11, 23))),
            testTask(id = 2, due = at(LocalDate.of(2026, 11, 23))),
            testTask(id = 3, due = at(LocalDate.of(2026, 11, 26)), status = TaskStatus.COMPLETED),
            testTask(id = 4, due = at(LocalDate.of(2026, 11, 29)), parentId = 1),
            testTask(id = 5, due = at(LocalDate.of(2026, 11, 30))),
            testTask(id = 6, due = at(LocalDate.of(2026, 11, 29))),
            testTask(id = 7),
        )
        assertThat(dueCounts(tasks, days, zone))
            .containsExactly(LocalDate.of(2026, 11, 23), 2, LocalDate.of(2026, 11, 29), 1)
    }

    @Test
    fun `recently completed are the latest completed, newest first`() {
        fun done(id: Long, at: Long?, parent: Long? = null) = testTask(
            id = id,
            status = TaskStatus.COMPLETED,
            completedAt = at?.let { Instant.fromEpochSeconds(it) },
            parentId = parent,
        )
        val tasks = listOf(done(1, 100), done(2, 300), done(3, null), testTask(id = 4), done(5, 200), done(6, 400, parent = 1))
        assertThat(recentlyCompleted(tasks, 3).map { it.taskId }).containsExactly(2L, 5L, 1L).inOrder()
        assertThat(recentlyCompleted(tasks, 10).map { it.taskId }).containsExactly(2L, 5L, 1L, 3L).inOrder()
    }

    @Test
    fun `undo still brings a block back when a new one took its id meanwhile`() {
        val last = home.last()
        val removed = home.without(last.id)
        // A block added while the undo is offered keeps clear of the removed block's id.
        val added = removed.withBlock(BlockType.WEEK_STRIP, reserved = setOf(last.id))
        assertThat(added.last().id).isEqualTo(last.id + 1)
        // And one that took it anyway doesn't swallow the undo.
        val clash = removed + Block(last.id, BlockType.WEEK_STRIP)
        val restored = clash.restored(last, 6)
        assertThat(restored).hasSize(8)
        assertThat(restored[6].type).isEqualTo(last.type)
        assertThat(restored.layoutProblems()).isEmpty()
    }

    @Test
    fun `a removed task list doesn't come back next to a new one`() {
        val taskList = withTaskList.last()
        val other = withTaskList.without(taskList.id).withBlock(BlockType.TASK_LIST, BlockSource.Smart(SmartList.TODAY))
        assertThat(other.restored(taskList, 7)).isEqualTo(other)
    }
}
