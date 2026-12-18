package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class TaskSearchTest {

    private fun at(millis: Long) = Instant.fromEpochMilliseconds(millis)

    private fun done(id: Long, title: String, completedAt: Long) =
        testTask(id = id, title = title, status = TaskStatus.COMPLETED, completedAt = at(completedAt))

    @Test
    fun `a blank query finds nothing and offers nothing`() {
        val result = TaskSearch.inList(listOf(testTask(title = "Bread")), "  ")

        assertThat(result).isEqualTo(ListSearchResult.Empty)
    }

    @Test
    fun `matches open and completed tasks by title, ignoring case`() {
        val open = testTask(id = 1, title = "Brown bread")
        val completed = done(2, "Bread", 10)
        val other = testTask(id = 3, title = "Milk")

        val result = TaskSearch.inList(listOf(open, completed, other), "BREAD")

        assertThat(result.open).containsExactly(open)
        assertThat(result.completed).containsExactly(completed)
    }

    @Test
    fun `titles starting with the query rank first`() {
        val inside = testTask(id = 1, title = "Brown bread")
        val starts = testTask(id = 2, title = "Bread rolls")

        val result = TaskSearch.inList(listOf(inside, starts), "bread")

        assertThat(result.open).containsExactly(starts, inside).inOrder()
    }

    @Test
    fun `a title completed many times shows once, the latest`() {
        val older = done(1, "Bread", 10)
        val newer = done(2, "bread ", 20)

        val result = TaskSearch.inList(listOf(older, newer), "bread")

        assertThat(result.completed).containsExactly(newer)
    }

    @Test
    fun `a completed task already open again is left out`() {
        val open = testTask(id = 1, title = "Bread")
        val completed = done(2, "bread", 10)

        val result = TaskSearch.inList(listOf(open, completed), "bre")

        assertThat(result.open).containsExactly(open)
        assertThat(result.completed).isEmpty()
    }

    @Test
    fun `an exact title, open or completed, is the match and blocks creating`() {
        val completed = done(2, "Bread", 10)

        val reopenable = TaskSearch.inList(listOf(completed), " bread ")
        assertThat(reopenable.exactMatch).isEqualTo(completed)
        assertThat(reopenable.offerCreate).isFalse()

        val open = testTask(id = 1, title = "Bread")
        val alreadyOpen = TaskSearch.inList(listOf(open, completed), "bread")
        assertThat(alreadyOpen.exactMatch).isEqualTo(open)
        assertThat(alreadyOpen.offerCreate).isFalse()
    }

    @Test
    fun `a new title is offered for creating`() {
        val result = TaskSearch.inList(listOf(done(1, "Bread rolls", 10)), "Bread")

        assertThat(result.exactMatch).isNull()
        assertThat(result.offerCreate).isTrue()
    }

    @Test
    fun `cancelled tasks are not search hits`() {
        val cancelled = testTask(id = 1, title = "Bread", status = TaskStatus.CANCELLED)

        val result = TaskSearch.inList(listOf(cancelled), "bread")

        assertThat(result.open).isEmpty()
        assertThat(result.completed).isEmpty()
        assertThat(result.offerCreate).isTrue()
    }

    @Test
    fun `a series matches once, on its current occurrence`() {
        val past = testTask(id = 2, title = "Water plants", status = TaskStatus.COMPLETED, completedAt = at(5))
            .copy(seriesId = 1, occurrenceStart = at(100), distanceFromCurrent = -1)
        val current = testTask(id = 3, title = "Water plants")
            .copy(seriesId = 1, occurrenceStart = at(200), distanceFromCurrent = 0)

        val result = TaskSearch.inList(listOf(past, current), "water")

        assertThat(result.open).containsExactly(current)
        assertThat(result.completed).isEmpty()
    }

    @Test
    fun `a subtask's title does not stand in for a top-level task`() {
        val sub = done(2, "Milk", 10).copy(parentId = 1)

        val result = TaskSearch.inList(listOf(sub), "milk")

        assertThat(result.completed).containsExactly(sub)
        assertThat(result.exactMatch).isNull()
        assertThat(result.offerCreate).isTrue()
    }

    @Test
    fun `a title just added is not offered again`() {
        val result = TaskSearch.inList(emptyList(), "milk", pendingTitles = setOf("Milk"))

        assertThat(result.offerCreate).isFalse()
        assertThat(result.adding).isTrue()
    }

    @Test
    fun `a series shows its open occurrence even when the current one is done`() {
        val today = testTask(id = 2, title = "Water plants", status = TaskStatus.COMPLETED, completedAt = at(5))
            .copy(seriesId = 1, occurrenceStart = at(100), distanceFromCurrent = 0)
        val tomorrow = testTask(id = 3, title = "Water plants")
            .copy(seriesId = 1, occurrenceStart = at(200), distanceFromCurrent = 1)

        val result = TaskSearch.inList(listOf(today, tomorrow), "water")

        assertThat(result.open).containsExactly(tomorrow)
        assertThat(result.completed).isEmpty()
    }

    @Test
    fun `a closed series shows its latest completion`() {
        val older = done(2, "Water plants", 5).copy(seriesId = 1, occurrenceStart = at(100))
        val newer = done(3, "Water plants", 50).copy(seriesId = 1, occurrenceStart = at(200))

        assertThat(TaskSearch.inList(listOf(older, newer), "water").completed).containsExactly(newer)
    }

    @Test
    fun `an ended series is found by its last completion, not a later skipped occurrence`() {
        val completed = done(2, "Water plants", 50).copy(seriesId = 1, occurrenceStart = at(100), distanceFromCurrent = -1)
        val skipped = testTask(id = 3, title = "Water plants", status = TaskStatus.CANCELLED)
            .copy(seriesId = 1, occurrenceStart = at(200), distanceFromCurrent = 0)

        val result = TaskSearch.inList(listOf(completed, skipped), "water plants")

        assertThat(result.completed).containsExactly(completed)
        assertThat(result.exactMatch).isEqualTo(completed)
    }

    @Test
    fun `description and location match too, after title matches`() {
        val byNote = testTask(id = 1, title = "Call landlord").copy(description = "about the rent")
        val byTitle = testTask(id = 2, title = "Pay rent")

        val result = TaskSearch.inList(listOf(byNote, byTitle), "rent")

        assertThat(result.open).containsExactly(byTitle, byNote).inOrder()
    }

    @Test
    fun `the result carries the trimmed query`() {
        assertThat(TaskSearch.inList(emptyList(), "  Milk ").query).isEqualTo("Milk")
    }
}
