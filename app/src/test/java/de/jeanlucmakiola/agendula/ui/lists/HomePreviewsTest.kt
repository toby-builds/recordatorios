package de.jeanlucmakiola.agendula.ui.lists

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSortOrder
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.startOfDay
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Home as the active view lays it out, through its scope (#59). */
class HomePreviewsTest {

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 11, 26)
    private val clock = RuleClock(startOfDay(today, zone), startOfDay(today.plusDays(1), zone), zone, DayOfWeek.MONDAY)

    private fun list(id: Long, name: String) =
        TaskList(id, name, 0, "Local", "local", isSynced = false, isVisible = true, owner = null)

    private val work = list(1, "Work")
    private val home = list(2, "Home")
    private fun dueOn(day: LocalDate) = allDayInstantOf(day)

    private val upcoming = (1L..12L).map { testTask(id = it, listId = if (it % 2 == 0L) 1 else 2, due = dueOn(today.plusDays(it))) }
    private val todayWork = testTask(id = 20, listId = 1, due = dueOn(today), isAllDay = true, tags = listOf("x"))
    private val todayHome = testTask(id = 21, listId = 2, due = dueOn(today), isAllDay = true)
    private val doneToday = testTask(
        id = 22,
        listId = 1,
        status = TaskStatus.COMPLETED,
        completedAt = startOfDay(today, zone),
    )

    private fun content(
        view: View,
        open: List<Task> = upcoming.map { it.copy(isAllDay = true) } + todayWork + todayHome,
        lists: List<TaskList> = listOf(work, home),
        hidden: Set<Long> = emptySet(),
        filters: List<SavedFilter> = emptyList(),
    ) = homeContent(view, listOf(view), lists, open, listOf(doneToday), hidden, filters, clock, upcomingEnd = null)

    private fun scoped(scope: Rule?, blocks: List<Block> = View.home().blocks) =
        View(2, "Work", ViewIcon.WORK, scope, blocks)

    @Test
    fun `home previews the next three upcoming tasks, as 1_4 did`() {
        val state = content(View.home())
        val expected = upcoming.take(3).map { it.taskId }
        assertThat(state.previews.getValue(4L).map { it.taskId }).isEqualTo(expected)
        assertThat(state.progress.getValue(1L)).isEqualTo(BlockProgress(done = 1, total = 3))
        assertThat(state.counts.getValue(3L)).isEqualTo(14)
        assertThat(state.counts.getValue(2L)).isEqualTo(0)
        assertThat(state.goneSources).isEmpty()
        assertThat(state.scopedTasks).isSameInstanceAs(state.allTasks)
    }

    @Test
    fun `each preview takes its own count and source`() {
        val view = View.home().copy(
            blocks = listOf(
                Block(1, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING), options = BlockOptions.Preview(count = 5)),
                Block(2, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING), options = BlockOptions.Preview(count = 10)),
                Block(3, BlockType.PREVIEW, BlockSource.Tag("x")),
            ),
        )
        val state = content(view)
        assertThat(state.previews.getValue(1L)).hasSize(5)
        assertThat(state.previews.getValue(2L)).hasSize(10)
        assertThat(state.previews.getValue(3L).map { it.taskId }).containsExactly(20L)
    }

    @Test
    fun `every block reads its source through the scope`() {
        val state = content(scoped(Rule.InList(setOf(1L))))
        assertThat(state.progress.getValue(1L)).isEqualTo(BlockProgress(done = 1, total = 2))
        assertThat(state.counts.getValue(3L)).isEqualTo(7)
        assertThat(state.previews.getValue(4L).map { it.listId }.toSet()).containsExactly(1L)
        // The lists block shows the lists the scope keeps tasks to, with scoped counts.
        assertThat(state.sections.groups.flatMap { g -> g.lists.map { it.list.id to it.openCount } })
            .containsExactly(1L to 7)
        assertThat(state.sections.tags.map { it.tag to it.openCount }).containsExactly("x" to 1)
        assertThat(state.unscopedSections.groups.flatMap { g -> g.lists.map { it.list.id } }).containsExactly(1L, 2L)
        assertThat(state.scopedTasks.map { it.listId }.toSet()).containsExactly(1L)
        assertThat(state.allTasks.map { it.listId }.toSet()).containsExactly(1L, 2L)
    }

    @Test
    fun `a block that ignores the scope counts everything`() {
        val blocks = View.home().blocks.map { if (it.id == 3L) it.copy(ignoreScope = true) else it }
        val state = content(scoped(Rule.InList(setOf(1L)), blocks))
        assertThat(state.counts.getValue(3L)).isEqualTo(14)
        assertThat(state.sectionsFor(blocks.single { it.id == 3L })).isEqualTo(state.unscopedSections)
    }

    @Test
    fun `a list named in the scope counts in the smart lists though hidden`() {
        val hidden = setOf(1L)
        assertThat(content(View.home(), hidden = hidden).counts.getValue(3L)).isEqualTo(7)
        assertThat(content(scoped(Rule.InList(setOf(1L))), hidden = hidden).counts.getValue(3L)).isEqualTo(7)
        assertThat(content(scoped(Rule.HasTag("x")), hidden = hidden).counts.getValue(3L)).isEqualTo(0)
    }

    @Test
    fun `a block whose list or filter is deleted says so, and shows nothing`() {
        val blocks = listOf(
            Block(1, BlockType.COUNT_TILE, BlockSource.List(9), BlockWidth.HALF),
            Block(2, BlockType.PREVIEW, BlockSource.Filter(4)),
            Block(3, BlockType.COUNT_TILE, BlockSource.List(1), BlockWidth.HALF),
            Block(4, BlockType.TASK_LIST, BlockSource.Filter(5)),
        )
        val state = content(scoped(null, blocks), filters = listOf(SavedFilter(5, "f", Rule.HasTag("x"))))
        assertThat(state.goneSources).containsExactly(1L, 2L)
        assertThat(state.counts.keys).containsExactly(3L)
        assertThat(state.previews).isEmpty()
    }

    @Test
    fun `a scope list since deleted matches nothing and raises the notice`() {
        val state = content(scoped(Rule.InList(setOf(9L))))
        assertThat(state.scopeListsGone).isTrue()
        assertThat(state.counts.getValue(3L)).isEqualTo(0)
        assertThat(state.progress.getValue(1L)).isEqualTo(BlockProgress(done = 0, total = 0))
        assertThat(state.sections.groups).isEmpty()
        assertThat(state.scopedTasks).isEmpty()
        assertThat(content(scoped(Rule.InList(setOf(1L)))).scopeListsGone).isFalse()
    }

    @Test
    fun `a tag tile counts a subtask whose parent doesn't carry the tag`() {
        val parent = testTask(id = 30, listId = 1)
        val sub = testTask(id = 31, listId = 1, parentId = 30, tags = listOf("y"))
        val view = scoped(null, listOf(Block(1, BlockType.COUNT_TILE, BlockSource.Tag("y"), BlockWidth.HALF)))
        val state = content(view, open = listOf(parent, sub))
        assertThat(state.counts.getValue(1L)).isEqualTo(1)
        assertThat(state.counts.getValue(1L)).isEqualTo(state.sections.tags.single { it.tag == "y" }.openCount)
    }

    @Test
    fun `a scoped view hands on its scope as it applies, deleted lists matching nothing`() {
        val rule = Rule.AllOf(listOf(Rule.InList(setOf(1L)), Rule.HasTag("x")))
        assertThat(content(scoped(rule)).scopeRule).isEqualTo(rule)
        assertThat(content(scoped(Rule.InList(setOf(1L, 99L)))).scopeRule).isEqualTo(Rule.InList(setOf(1L)))
        assertThat(content(scoped(null)).scopeRule).isNull()
        assertThat(content(scoped(Rule.Not(Rule.InList(setOf(9L))))).scopeListsGone).isFalse()
    }

    @Test
    fun `recently completed shows the view's completed tasks, latest first, unless it ignores the scope`() {
        fun done(id: Long, listId: Long, minutes: Long) = testTask(
            id = id,
            listId = listId,
            status = TaskStatus.COMPLETED,
            completedAt = startOfDay(today, zone) + kotlin.time.Duration.parse("${minutes}m"),
        )
        val completed = listOf(done(30, 1, 10), done(31, 2, 30), done(32, 1, 20), done(33, 1, 5))
        val blocks = listOf(
            Block(1, BlockType.RECENTLY_COMPLETED),
            Block(2, BlockType.RECENTLY_COMPLETED, ignoreScope = true, options = BlockOptions.RecentlyCompleted(count = 5)),
        )
        val state = homeContent(
            scoped(Rule.InList(setOf(1L)), blocks), listOf(View.home()), listOf(work, home),
            openTasks = emptyList(), completedTasks = completed, hidden = emptySet(),
            savedFilters = emptyList(), clock = clock, upcomingEnd = null,
        )
        assertThat(state.recent.getValue(1L).map { it.taskId }).containsExactly(32L, 30L, 33L).inOrder()
        assertThat(state.recent.getValue(2L).map { it.taskId }).containsExactly(31L, 32L, 30L, 33L).inOrder()
    }

    @Test
    fun `the week strip counts the open tasks due on each day of the week, in the scope`() {
        val view = scoped(Rule.InList(setOf(1L)), listOf(Block(1, BlockType.WEEK_STRIP)))
        val week = content(view).weeks.getValue(1L)
        assertThat(week.today).isEqualTo(today)
        assertThat(week.days.first()).isEqualTo(LocalDate.of(2026, 11, 23))
        assertThat(week.days.last()).isEqualTo(LocalDate.of(2026, 11, 29))
        // Today's work task, then the even upcoming ones (list 1) due by Sunday.
        assertThat(week.due).containsExactly(today, 1, today.plusDays(2), 1)
    }

    private fun inputs(view: View, open: List<Task> = upcoming.map { it.copy(isAllDay = true) } + todayWork + todayHome) =
        HomeInputs(view, listOf(work, home), open, listOf(doneToday), emptySet(), emptyList(), clock, upcomingEnd = null)

    @Test
    fun `a new task shows when the view's task list holds it`() {
        val view = scoped(null, listOf(Block(1, BlockType.TASK_LIST, BlockSource.List(1))))
        assertThat(inputs(view).shows(testTask(id = 99, listId = 1))).isTrue()
        assertThat(inputs(view).shows(testTask(id = 99, listId = 2))).isFalse()
        val ignoring = scoped(Rule.HasTag("x"), listOf(Block(1, BlockType.TASK_LIST, BlockSource.List(1), ignoreScope = true)))
        assertThat(inputs(ignoring).shows(testTask(id = 99, listId = 1))).isTrue()
        val scopedOut = scoped(Rule.HasTag("x"), listOf(Block(1, BlockType.TASK_LIST, BlockSource.List(1))))
        assertThat(inputs(scopedOut).shows(testTask(id = 99, listId = 1))).isFalse()
    }

    @Test
    fun `a new task shows when a preview has it among its first, not when only a count goes up`() {
        val soon = testTask(id = 99, listId = 1, due = dueOn(today.plusDays(1)), isAllDay = true)
        val late = testTask(id = 98, listId = 1, due = dueOn(today.plusDays(30)), isAllDay = true)
        assertThat(inputs(View.home()).shows(soon)).isTrue()
        assertThat(inputs(View.home()).shows(late)).isFalse()
        assertThat(inputs(View.home()).shows(testTask(id = 97, listId = 1))).isFalse()
        // Already read back from the store, it still counts once.
        assertThat(inputs(View.home(), open = upcoming.map { it.copy(isAllDay = true) } + soon).shows(soon)).isTrue()
    }

    @Test
    fun `a preview shows its source's first tasks in that source's own sort`() {
        val view = View.home().copy(blocks = listOf(Block(1, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING))))
        val latestFirst = TaskSort(TaskSortOrder.DUE, reversed = true)
        val state = homeContent(
            view, listOf(view), listOf(work, home), upcoming.map { it.copy(isAllDay = true) }, emptyList(), emptySet(), emptyList(), clock,
            upcomingEnd = null,
            sortFor = { if (it == TaskFilter.Smart(SmartList.UPCOMING)) latestFirst else TaskSort() },
        )
        assertThat(state.previews.getValue(1L).map { it.taskId }).containsExactly(12L, 11L, 10L).inOrder()
    }
}
