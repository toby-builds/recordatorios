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

    private val berlin = java.time.ZoneId.of("Europe/Berlin")

    private fun ids(tasks: List<Task>, sort: TaskSort) = tasks.sortedWith(sort.comparator(berlin)).map { it.taskId }

    @Test
    fun `every order keeps its natural direction when not reversed`() {
        val a = testTask(id = 1, title = "apple", priority = Priority.LOW, due = at(300), start = at(50), created = at(10))
        val b = testTask(id = 2, title = "Banana", priority = Priority.HIGH, due = at(100), start = at(200), created = at(30))
        val c = testTask(id = 3, title = "cherry", priority = Priority.MEDIUM, due = at(200), start = at(100), created = at(20))
        val tasks = listOf(a, b, c)
        assertThat(ids(tasks, TaskSort(TaskSortOrder.DUE))).containsExactly(2L, 3L, 1L).inOrder()
        assertThat(ids(tasks, TaskSort(TaskSortOrder.START))).containsExactly(1L, 3L, 2L).inOrder()
        assertThat(ids(tasks, TaskSort(TaskSortOrder.PRIORITY))).containsExactly(2L, 3L, 1L).inOrder()
        assertThat(ids(tasks, TaskSort(TaskSortOrder.TITLE))).containsExactly(1L, 2L, 3L).inOrder()
        assertThat(ids(tasks, TaskSort(TaskSortOrder.CREATED))).containsExactly(2L, 3L, 1L).inOrder()
    }

    @Test
    fun `reversed turns the key round`() {
        val a = testTask(id = 1, title = "apple", priority = Priority.LOW, due = at(300), start = at(50), created = at(10))
        val b = testTask(id = 2, title = "Banana", priority = Priority.HIGH, due = at(100), start = at(200), created = at(30))
        val c = testTask(id = 3, title = "cherry", priority = Priority.MEDIUM, due = at(200), start = at(100), created = at(20))
        val tasks = listOf(a, b, c)
        for (order in TaskSortOrder.entries) {
            assertThat(ids(tasks, TaskSort(order, reversed = true)))
                .containsExactlyElementsIn(ids(tasks, TaskSort(order)).reversed()).inOrder()
        }
    }

    @Test
    fun `reversed still puts open before completed and tasks without the date last`() {
        val done = testTask(id = 1, title = "done", status = TaskStatus.COMPLETED, due = at(500), start = at(500))
        val early = testTask(id = 2, due = at(100), start = at(100))
        val late = testTask(id = 3, due = at(200), start = at(200))
        val undated = testTask(id = 4)
        val tasks = listOf(done, undated, early, late)
        assertThat(ids(tasks, TaskSort(TaskSortOrder.DUE, reversed = true))).containsExactly(3L, 2L, 4L, 1L).inOrder()
        assertThat(ids(tasks, TaskSort(TaskSortOrder.START, reversed = true))).containsExactly(3L, 2L, 4L, 1L).inOrder()
    }

    @Test
    fun `ties keep their natural order when reversed`() {
        val low = testTask(id = 1, title = "b", priority = Priority.LOW, due = at(100))
        val high = testTask(id = 2, title = "a", priority = Priority.HIGH, due = at(100))
        val later = testTask(id = 3, title = "c", due = at(200))
        assertThat(ids(listOf(low, high, later), TaskSort(TaskSortOrder.DUE, reversed = true))).containsExactly(3L, 2L, 1L).inOrder()
    }

    @Test
    fun `start ties go by due date, then priority`() {
        val dueLate = testTask(id = 1, start = at(100), due = at(300))
        val dueSoon = testTask(id = 2, start = at(100), due = at(200))
        val unstarted = testTask(id = 3, due = at(50))
        assertThat(ids(listOf(dueLate, unstarted, dueSoon), TaskSort(TaskSortOrder.START))).containsExactly(2L, 1L, 3L).inOrder()
    }

    @Test
    fun `the default sort is due date, soonest first`() {
        assertThat(TaskSort()).isEqualTo(TaskSort(TaskSortOrder.DUE, reversed = false))
    }
}
