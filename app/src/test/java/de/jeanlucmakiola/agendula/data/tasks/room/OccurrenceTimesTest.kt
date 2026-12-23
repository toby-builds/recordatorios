package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

class OccurrenceTimesTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(date: LocalDate, hour: Int) =
        Instant.fromEpochMilliseconds(date.atTime(hour, 0).atZone(berlin).toInstant().toEpochMilli())

    @Test
    fun `a due without a time stays on its day across a clock change (#101)`() {
        val master = TaskEntity(
            listId = 1,
            uid = "u",
            dtstart = at(LocalDate.of(2026, 10, 24), 10),
            due = untimedInstantOf(TaskEnd.DUE, LocalDate.of(2026, 10, 26), berlin),
            timezone = "Europe/Berlin",
            untimed = TaskEnd.DUE,
            rrule = "FREQ=WEEKLY",
        )
        val (_, due) = occurrenceTimes(master, at(LocalDate.of(2026, 10, 31), 10))
        assertThat(due).isEqualTo(untimedInstantOf(TaskEnd.DUE, LocalDate.of(2026, 11, 2), berlin))
    }

    @Test
    fun `a timed due keeps the master's length`() {
        val master = TaskEntity(
            listId = 1,
            uid = "u",
            dtstart = at(LocalDate.of(2026, 9, 1), 10),
            due = at(LocalDate.of(2026, 9, 1), 12),
            timezone = "Europe/Berlin",
        )
        val (_, due) = occurrenceTimes(master, at(LocalDate.of(2026, 9, 8), 10))
        assertThat(due).isEqualTo(at(LocalDate.of(2026, 9, 8), 12))
    }
}
