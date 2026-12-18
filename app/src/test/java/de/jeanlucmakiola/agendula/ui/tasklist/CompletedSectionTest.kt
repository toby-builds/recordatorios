package de.jeanlucmakiola.agendula.ui.tasklist

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.TaskGroupKey
import de.jeanlucmakiola.agendula.domain.TaskGroups
import de.jeanlucmakiola.agendula.domain.TaskGrouping
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

/** The one Completed section Today, All, the lists and the task list block share (#140). */
class CompletedSectionTest {

    private val done = TaskStatus.COMPLETED

    @Test
    fun `clear takes the completed tasks shown that can go`() {
        val content = TaskListUiState.Content(
            tasks = listOf(
                testTask(id = 1),
                testTask(id = 2, status = done),
                testTask(id = 3, status = done).copy(isReadOnly = true),
                testTask(id = 4, status = done).copy(subtaskDone = 1, subtaskTotal = 2),
                testTask(id = 5, status = done, listId = 2).copy(subtaskDone = 2, subtaskTotal = 2),
                testTask(id = 6, status = TaskStatus.CANCELLED),
            ),
        )
        assertThat(content.clearableCompleted().map { it.taskId }).containsExactly(2L, 5L)
    }

    @Test
    fun `completed tasks close any list in their own section`() {
        val tasks = listOf(testTask(id = 1, status = done), testTask(id = 2), testTask(id = 3, status = done))
        TaskGrouping.entries.forEach { grouping ->
            val groups = TaskGroups.of(tasks, grouping, Instant.DISTANT_PAST, Instant.DISTANT_PAST)
            assertThat(groups.last().key).isEqualTo(TaskGroupKey.COMPLETED)
            assertThat(groups.last().tasks.map { it.taskId }).containsExactly(1L, 3L).inOrder()
            assertThat(groups.dropLast(1).flatMap { it.tasks }.none { it.isCompleted }).isTrue()
        }
    }

    @Test
    fun `a day's list holds what is due that day, open or done`() {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.of(2026, 11, 26)
        fun on(date: LocalDate) = date.atTime(LocalTime.NOON).atZone(zone).toInstant().toKotlinInstant()
        val filter = TaskFilter.DueOn(day)
        val matching = listOf(
            testTask(id = 1, due = on(day)),
            testTask(id = 2, due = on(day), status = done),
            testTask(id = 3, due = on(day.plusDays(1))),
            testTask(id = 4),
        ).filter { TaskFiltering.matches(it, filter, Instant.DISTANT_PAST, Instant.DISTANT_PAST) }
        assertThat(matching.map { it.taskId }).containsExactly(1L, 2L)
        assertThat(matching.all { it.dateOf(TaskEnd.DUE, zone) == day }).isTrue()
        assertThat(TaskGroups.offeredFor(filter)).doesNotContain(TaskGrouping.DAY)
        assertThat(TaskGroups.offeredFor(TaskFilter.Smart(SmartList.ALL))).contains(TaskGrouping.DAY)
    }
}
