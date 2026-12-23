package de.jeanlucmakiola.agendula.domain

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

class UpcomingRangeTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 3, 10)
    private val now = at(today, hour = 9)

    private fun at(date: LocalDate, hour: Int = 0): Instant =
        Instant.fromEpochMilliseconds(date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli())

    @Test
    fun `all has no end`() {
        assertThat(UpcomingRange.ALL.lastDay(today)).isNull()
        assertThat(UpcomingRange.ALL.end(now, zone)).isNull()
    }

    @Test
    fun `the end is local midnight after the last day`() {
        assertThat(UpcomingRange.TWO_WEEKS.end(now, zone)).isEqualTo(at(today.plusDays(15)))
        assertThat(UpcomingRange.WEEK.end(now, zone)).isEqualTo(at(today.plusDays(8)))
    }

    @Test
    fun `months follow the calendar`() {
        assertThat(UpcomingRange.MONTH.lastDay(LocalDate.of(2026, 1, 31))).isEqualTo(LocalDate.of(2026, 2, 28))
        assertThat(UpcomingRange.THREE_MONTHS.lastDay(today)).isEqualTo(LocalDate.of(2026, 6, 10))
        assertThat(UpcomingRange.YEAR.lastDay(today)).isEqualTo(LocalDate.of(2027, 3, 10))
    }
}
