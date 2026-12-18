package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class TaskSortingTest {

    private fun at(millis: Long) = Instant.fromEpochMilliseconds(millis)

    @Test
    fun `open before completed, due-soonest first, dateless last`() {
        val completed = testTask(id = 1, title = "done", status = TaskStatus.COMPLETED, due = at(10))
        val dueLater = testTask(id = 2, title = "later", due = at(200))
        val dueSooner = testTask(id = 3, title = "sooner", due = at(100))
        val noDate = testTask(id = 4, title = "someday", due = null)

        val sorted = listOf(completed, noDate, dueLater, dueSooner).sortedWith(TaskSorting.default())

        assertThat(sorted.map { it.taskId }).containsExactly(3L, 2L, 4L, 1L).inOrder()
    }

    @Test
    fun `higher priority wins when due dates tie`() {
        val low = testTask(id = 1, title = "low", priority = Priority.LOW, due = at(100))
        val high = testTask(id = 2, title = "high", priority = Priority.HIGH, due = at(100))

        val sorted = listOf(low, high).sortedWith(TaskSorting.default())

        assertThat(sorted.map { it.taskId }).containsExactly(2L, 1L).inOrder()
    }

    @Test
    fun `dues without a time sort from the start of their day, all-day or not`() {
        val berlin = java.time.ZoneId.systemDefault()
        val day = java.time.LocalDate.of(2026, 11, 17)
        val allDay = testTask(id = 1, title = "a", due = allDayInstantOf(day), isAllDay = true)
        val timed = testTask(id = 2, title = "b", due = kotlin.time.Instant.fromEpochMilliseconds(day.atTime(10, 0).atZone(berlin).toInstant().toEpochMilli()))
        val untimed = testTask(id = 3, title = "c", start = timed.due, due = untimedInstantOf(TaskEnd.DUE, day, berlin))
            .copy(untimed = TaskEnd.DUE)
        val sorted = listOf(timed, untimed, allDay).sortedWith(TaskSorting.default())
        assertThat(sorted.map { it.taskId }).containsExactly(1L, 3L, 2L).inOrder()
    }
}
