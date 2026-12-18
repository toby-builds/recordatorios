package de.jeanlucmakiola.agendula.ui.lists

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.RuleCodec
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.TaskGroups
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.groupingKey
import de.jeanlucmakiola.agendula.domain.startOfDay
import de.jeanlucmakiola.agendula.domain.taskFilter
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** A block's custom rules source works in every block that takes a source. */
class CustomRulesBlocksTest {

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.of(2026, 11, 26)
    private val clock = RuleClock(startOfDay(today, zone), startOfDay(today.plusDays(1), zone), zone, DayOfWeek.MONDAY)
    private fun list(id: Long) = TaskList(id, "L$id", 0, "Local", "local", isSynced = false, isVisible = true, owner = null)

    private val urgent = Rule.AnyOf(listOf(Rule.HasTag("next"), Rule.MinPriority(Priority.HIGH)))
    private val open = listOf(
        testTask(id = 1, listId = 1, tags = listOf("next")),
        testTask(id = 2, listId = 2, priority = Priority.HIGH),
        testTask(id = 3, listId = 1),
    )
    private val done = listOf(
        testTask(id = 4, listId = 1, tags = listOf("next"), status = TaskStatus.COMPLETED),
        testTask(id = 5, listId = 2, status = TaskStatus.COMPLETED),
    )

    @Test
    fun `a rules source opens a task screen that matches by the rule, open and done`() {
        val filter = BlockSource.Rules(urgent).taskFilter
        assertThat(filter).isEqualTo(TaskFilter.Matching(urgent))
        val matched = (open + done).filter {
            TaskFiltering.matches(it, filter!!, clock.todayStart, clock.todayEnd, ruleClock = clock)
        }
        assertThat(matched.map { it.taskId }).containsExactly(1L, 2L, 4L)
        // Without a clock to read the rule against, nothing matches, as for a saved filter.
        assertThat(open.none { TaskFiltering.matches(it, filter!!, clock.todayStart, clock.todayEnd) }).isTrue()
        assertThat(filter!!.groupingKey()).isEqualTo("rules")
        assertThat(TaskGroups.offeredFor(filter)).isNotEmpty()
    }

    @Test
    fun `progress, counts and previews read a rules source through the view's scope unless ignored`() {
        val blocks = listOf(
            Block(1, BlockType.PROGRESS, BlockSource.Rules(urgent)),
            Block(2, BlockType.PROGRESS, BlockSource.Rules(urgent), BlockWidth.HALF, ignoreScope = true),
            Block(3, BlockType.COUNT_TILE, BlockSource.Rules(urgent), BlockWidth.HALF),
            Block(4, BlockType.PREVIEW, BlockSource.Rules(urgent)),
            Block(5, BlockType.TASK_LIST, BlockSource.Rules(urgent)),
        )
        val view = View(2, "Work", ViewIcon.WORK, Rule.InList(setOf(1L)), blocks)
        val state = homeContent(view, listOf(view), listOf(list(1), list(2)), open, done, emptySet(), emptyList(), clock, null)
        // Task 4 was completed before today, so it only shows as not open.
        assertThat(state.progress.getValue(1L)).isEqualTo(BlockProgress(done = 0, total = 1))
        assertThat(state.progress.getValue(2L)).isEqualTo(BlockProgress(done = 0, total = 2))
        assertThat(state.counts.getValue(3L)).isEqualTo(1)
        assertThat(state.previews.getValue(4L).map { it.taskId }).containsExactly(1L)
        assertThat(state.goneSources).isEmpty()
    }

    @Test
    fun `a rule survives the route to its task screen`() {
        val rule = Rule.AllOf(listOf(Rule.InList(setOf(3L), setOf("EXTERNAL:7")), Rule.Not(Rule.HasTag("a b&c"))))
        assertThat(RuleCodec.decode(RuleCodec.encode(rule, "ROUTE"), "ROUTE")).isEqualTo(rule)
    }

    @Test
    fun `progress counts open tasks and those done today, not everything ever done`() {
        val doneToday = testTask(id = 6, listId = 1, status = TaskStatus.COMPLETED, completedAt = clock.todayStart)
        val doneEarlier = testTask(id = 7, listId = 1, status = TaskStatus.COMPLETED, completedAt = startOfDay(today.minusDays(3), zone))
        val blocks = listOf(
            Block(1, BlockType.PROGRESS, BlockSource.List(1)),
            Block(2, BlockType.PROGRESS, BlockSource.Smart(SmartList.ALL)),
            Block(3, BlockType.PROGRESS, BlockSource.Smart(SmartList.COMPLETED)),
        )
        val view = View(2, "Work", ViewIcon.WORK, null, blocks)
        val state = homeContent(
            view, listOf(view), listOf(list(1), list(2)), open, listOf(doneToday, doneEarlier),
            emptySet(), emptyList(), clock, null,
        )
        assertThat(state.progress.getValue(1L)).isEqualTo(BlockProgress(done = 1, total = 3))
        assertThat(state.progress.getValue(2L)).isEqualTo(BlockProgress(done = 1, total = 4))
        assertThat(state.progress.getValue(3L)).isEqualTo(BlockProgress(done = 1, total = 1))
    }
}
