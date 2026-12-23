package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.SeriesCollapse
import de.jeanlucmakiola.agendula.domain.TaskStatus
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class MovesPastTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(date: LocalDate, hour: Int) =
        Instant.fromEpochMilliseconds(date.atTime(hour, 0).atZone(berlin).toInstant().toEpochMilli())

    private val today = LocalDate.of(2026, 12, 7)
    private val now = at(today, 10)

    private fun daily(start: Instant) = TaskEntity(
        id = 1,
        listId = 1,
        uid = "series",
        title = "Water the plants",
        dtstart = start,
        due = start + 1.hours,
        timezone = "Europe/Berlin",
        rrule = "FREQ=DAILY",
    )

    private fun override(at: Instant, status: TaskStatus) =
        TaskEntity(id = 2, listId = 1, uid = "series", masterId = 1, recurrenceId = at, status = status)

    /** The occurrence the task list offers to tick, as it picks it. */
    private fun shown(master: TaskEntity): Instant {
        val row = TaskRow(task = master, listName = "List", listColor = 0, accountDisplayName = null)
        val occurrences = seriesOccurrences(master, emptyList(), now)!!.map {
            RoomTaskMapper.task(row, occurrenceStart = it.anchor, start = it.start, due = it.due, distanceFromCurrent = it.distance)
        }
        return SeriesCollapse.visible(occurrences).single().occurrenceStart!!
    }

    private fun leading(master: TaskEntity, count: Int) =
        seriesOccurrences(master, emptyList(), now)!!.map { it.anchor }.filter { it >= master.dtstart!! }.take(count)

    @Test
    fun `ticking the overdue occurrence a missed series shows moves the series on (#195)`() {
        // Missed for three days: the list shows this morning's, and hides the ones before it.
        val master = daily(at(today.minusDays(3), 9))
        val ticked = shown(master)
        assertThat(ticked).isEqualTo(at(today, 9))

        // A completed override there instead left the master open at its old date,
        // which Apple Reminders shows beside the override.
        assertThat(movesPast(leading(master, 5), ticked, now) { null }).isTrue()
    }

    @Test
    fun `the first open occurrence still moves the series on`() {
        val master = daily(at(today, 9))
        assertThat(movesPast(leading(master, 3), at(today, 9), now) { null }).isTrue()
    }

    @Test
    fun `closed occurrences before it are passed, an open one ahead of the tick is not`() {
        val master = daily(at(today.minusDays(1), 9))
        val closed = override(at(today.minusDays(1), 9), TaskStatus.COMPLETED)
        val tomorrow = at(today.plusDays(1), 9)
        assertThat(movesPast(leading(master, 4), tomorrow, now) { closed.takeIf { o -> o.recurrenceId == it } }).isFalse()
        assertThat(movesPast(leading(master, 4), at(today, 9), now) { closed.takeIf { o -> o.recurrenceId == it } }).isTrue()
    }

    @Test
    fun `a future occurrence past open ones forks an override`() {
        val master = daily(at(today.minusDays(2), 9))
        assertThat(movesPast(leading(master, 5), at(today.plusDays(1), 9), now) { null }).isFalse()
    }

    @Test
    fun `an open override before it is not skipped`() {
        val master = daily(at(today.minusDays(3), 9))
        val edited = override(at(today.minusDays(2), 9), TaskStatus.NEEDS_ACTION)
        val lookup = { a: Instant -> edited.takeIf { it.recurrenceId == a } }
        assertThat(movesPast(leading(master, 5), at(today.minusDays(1), 9), now, lookup)).isFalse()
    }

    @Test
    fun `an occurrence the series does not generate is not moved past`() {
        val master = daily(at(today.minusDays(1), 9))
        assertThat(movesPast(leading(master, 3), at(today, 9) + 1.days + 1.hours, now) { null }).isFalse()
    }
}
