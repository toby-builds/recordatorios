package de.jeanlucmakiola.agendula.ui.edit

import com.google.common.truth.Truth.assertThat
import java.time.LocalDate
import java.time.LocalTime
import org.junit.jupiter.api.Test

class QuickPicksTest {

    private val today = LocalDate.of(2026, 12, 28)

    @Test
    fun `quick dates resolve relative to today across a year boundary`() {
        assertThat(QuickDate.Today.resolve(today)).isEqualTo(today)
        assertThat(QuickDate.Tomorrow.resolve(today)).isEqualTo(LocalDate.of(2026, 12, 29))
        assertThat(QuickDate.NextWeek.resolve(today)).isEqualTo(LocalDate.of(2027, 1, 4))
    }

    @Test
    fun `a date maps back to its quick date or to none`() {
        assertThat(QuickDate.of(today, today)).isEqualTo(QuickDate.Today)
        assertThat(QuickDate.of(LocalDate.of(2027, 1, 4), today)).isEqualTo(QuickDate.NextWeek)
        assertThat(QuickDate.of(LocalDate.of(2026, 12, 30), today)).isNull()
        assertThat(QuickDate.of(today.minusDays(1), today)).isNull()
    }

    @Test
    fun `a time maps to its preset only on an exact match`() {
        assertThat(QuickTime.of(LocalTime.of(8, 0))).isEqualTo(QuickTime.Morning)
        assertThat(QuickTime.of(LocalTime.of(20, 0))).isEqualTo(QuickTime.Evening)
        assertThat(QuickTime.of(LocalTime.of(8, 1))).isNull()
        assertThat(QuickTime.of(LocalTime.of(8, 0, 30, 500))).isEqualTo(QuickTime.Morning)
    }

    @Test
    fun `the default time is the next full hour today and the morning on another day`() {
        assertThat(defaultPickerTime(today, today.atTime(9, 41))).isEqualTo(LocalTime.of(10, 0))
        assertThat(defaultPickerTime(today, today.atTime(0, 0))).isEqualTo(LocalTime.of(1, 0))
        assertThat(defaultPickerTime(today, today.atTime(23, 10))).isEqualTo(LocalTime.of(23, 59))
        assertThat(defaultPickerTime(today.plusDays(1), today.atTime(23, 10))).isEqualTo(LocalTime.of(8, 0))
    }

    @Test
    fun `a time without a date lands on the first day it is still ahead`() {
        val now = today.atTime(16, 30)
        assertThat(defaultPickerDate(LocalTime.of(20, 0), now)).isEqualTo(today)
        assertThat(defaultPickerDate(LocalTime.of(16, 30), now)).isEqualTo(today)
        assertThat(defaultPickerDate(LocalTime.of(8, 0), now)).isEqualTo(LocalDate.of(2026, 12, 29))
        assertThat(defaultPickerDate(LocalTime.of(8, 0), today.atTime(23, 0))).isEqualTo(LocalDate.of(2026, 12, 29))
    }

    @Test
    fun `a time without a date does not land before the floor`() {
        val now = today.atTime(16, 30)
        val start = LocalDate.of(2027, 1, 4).atTime(9, 0)
        assertThat(defaultPickerDate(LocalTime.of(20, 0), now, start)).isEqualTo(LocalDate.of(2027, 1, 4))
        assertThat(defaultPickerDate(LocalTime.of(8, 0), now, start)).isEqualTo(LocalDate.of(2027, 1, 5))
        assertThat(defaultPickerDate(LocalTime.of(20, 0), now, today.minusDays(3).atTime(9, 0))).isEqualTo(today)
    }

    @Test
    fun `the default time keeps after the floor and before the ceiling`() {
        val now = today.atTime(16, 30)
        val start = LocalDate.of(2027, 1, 4).atTime(9, 0)
        assertThat(defaultPickerTime(start.toLocalDate(), now, floor = start)).isEqualTo(LocalTime.of(10, 0))
        assertThat(defaultPickerTime(today.plusDays(1), now, floor = start)).isEqualTo(LocalTime.of(8, 0))
        val due = today.atTime(16, 45)
        assertThat(defaultPickerTime(today, now, ceiling = due)).isEqualTo(LocalTime.of(16, 45))
    }

    @Test
    fun `a time without a date does not land after the ceiling`() {
        val now = today.atTime(16, 30)
        val due = today.atTime(10, 0)
        assertThat(defaultPickerDate(LocalTime.of(8, 0), now, ceiling = due)).isEqualTo(today)
        assertThat(defaultPickerDate(LocalTime.of(12, 0), now, ceiling = due)).isEqualTo(today.minusDays(1))
        assertThat(defaultPickerDate(LocalTime.of(20, 0), now, ceiling = today.plusDays(3).atTime(9, 0))).isEqualTo(today)
    }

    @Test
    fun `no time without a date lands on today, or the nearest day the other end allows`() {
        assertThat(defaultNoTimeDate(today)).isEqualTo(today)
        assertThat(defaultNoTimeDate(today, floor = today.plusDays(2).atTime(9, 0))).isEqualTo(today.plusDays(2))
        assertThat(defaultNoTimeDate(today, ceiling = today.minusDays(1).atTime(9, 0))).isEqualTo(today.minusDays(1))
        assertThat(defaultNoTimeDate(today, floor = today.minusDays(3).atTime(9, 0))).isEqualTo(today)
    }
}
