package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Instant

class OverdueDigestTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 7, 20)
    private val now = at(today.atTime(20, 0))

    private fun at(time: LocalDateTime) = Instant.fromEpochMilliseconds(time.atZone(zone).toInstant().toEpochMilli())

    private fun overdue(task: Task) = OverdueDigest.isOverdue(task, now, zone)

    @Test
    fun `a timed due is overdue once it has passed`() {
        assertThat(overdue(testTask(due = at(today.atTime(10, 0))))).isTrue()
        assertThat(overdue(testTask(due = at(today.atTime(21, 0))))).isFalse()
    }

    @Test
    fun `an all-day due is overdue once its day is over`() {
        assertThat(overdue(testTask(due = allDayInstantOf(today), isAllDay = true))).isFalse()
        assertThat(overdue(testTask(due = allDayInstantOf(today.minusDays(1)), isAllDay = true))).isTrue()
    }

    @Test
    fun `without a due the start counts`() {
        assertThat(overdue(testTask(start = at(today.atTime(9, 0))))).isTrue()
        assertThat(overdue(testTask(start = allDayInstantOf(today.minusDays(2)), isAllDay = true))).isTrue()
        assertThat(overdue(testTask(start = allDayInstantOf(today), isAllDay = true))).isFalse()
    }

    @Test
    fun `a due ahead wins over a start behind`() {
        val task = testTask(start = at(today.minusDays(3).atTime(9, 0)), due = at(today.plusDays(1).atTime(9, 0)))
        assertThat(overdue(task)).isFalse()
    }

    @Test
    fun `an untimed due beside a timed start goes by its date`() {
        val task = testTask(start = at(today.minusDays(1).atTime(9, 0)), due = allDayInstantOf(today))
            .copy(untimed = TaskEnd.DUE)
        assertThat(overdue(task)).isFalse()
    }

    @Test
    fun `done, cancelled and undated tasks are never overdue`() {
        val past = at(today.minusDays(1).atTime(9, 0))
        assertThat(overdue(testTask(due = past, status = TaskStatus.COMPLETED))).isFalse()
        assertThat(overdue(testTask(due = past, status = TaskStatus.CANCELLED))).isFalse()
        assertThat(overdue(testTask())).isFalse()
    }

    @Test
    fun `the digest lists the longest overdue first, without hidden lists`() {
        val tasks = listOf(
            testTask(id = 1, title = "b", due = at(today.atTime(9, 0))),
            testTask(id = 2, title = "a", due = allDayInstantOf(today.minusDays(2)), isAllDay = true),
            testTask(id = 3, title = "hidden", listId = 9, due = at(today.atTime(8, 0))),
            testTask(id = 4, title = "later", due = at(today.atTime(23, 0))),
            testTask(id = 5, title = "c", start = at(today.minusDays(1).atTime(12, 0))),
        )
        val digest = OverdueDigest.select(tasks, hidden = setOf(9L), now, zone)
        assertThat(digest.map { it.taskId }).containsExactly(2L, 5L, 1L).inOrder()
    }

    @Test
    fun `a recurring series is listed once`() {
        val tasks = listOf(
            testTask(id = 10, due = at(today.minusDays(1).atTime(9, 0))).copy(seriesId = 7),
            testTask(id = 11, due = at(today.atTime(9, 0))).copy(seriesId = 7),
        )
        assertThat(OverdueDigest.select(tasks, emptySet(), now, zone).map { it.taskId }).containsExactly(10L)
    }

    @Test
    fun `nothing overdue is an empty digest`() {
        assertThat(OverdueDigest.select(listOf(testTask(due = at(today.plusDays(1).atTime(9, 0)))), emptySet(), now, zone))
            .isEmpty()
    }

    private fun millis(time: LocalDateTime) = time.atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `the next digest is the next of its times`() {
        val times = listOf(8 * 60, 20 * 60)
        assertThat(OverdueDigest.nextAt(times, millis(today.atTime(7, 0)), zone)).isEqualTo(millis(today.atTime(8, 0)))
        assertThat(OverdueDigest.nextAt(times, millis(today.atTime(8, 0)), zone)).isEqualTo(millis(today.atTime(20, 0)))
        assertThat(OverdueDigest.nextAt(times, millis(today.atTime(21, 0)), zone))
            .isEqualTo(millis(today.plusDays(1).atTime(8, 0)))
    }

    @Test
    fun `no times, no digest`() {
        assertThat(OverdueDigest.nextAt(emptyList(), millis(today.atTime(7, 0)), zone)).isNull()
    }

    @Test
    fun `a time the clock skips rings once it is past`() {
        // Berlin skips 02:00–03:00 on 29 March 2026.
        val day = LocalDate.of(2026, 3, 29)
        val next = OverdueDigest.nextAt(listOf(2 * 60 + 30), millis(day.atTime(1, 0)), zone)
        assertThat(next).isEqualTo(millis(day.atTime(3, 30)))
    }
}
