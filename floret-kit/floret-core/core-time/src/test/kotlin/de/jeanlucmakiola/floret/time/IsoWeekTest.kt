package de.jeanlucmakiola.floret.time

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

class IsoWeekTest {

    @Test
    fun `first Thursday's week is week 1`() {
        // 2026-01-01 is a Thursday → ISO week 1.
        assertThat(LocalDate.of(2026, 1, 1).isoWeekNumber()).isEqualTo(1)
    }

    @Test
    fun `mid-year week`() {
        assertThat(LocalDate.of(2026, 6, 15).isoWeekNumber()).isEqualTo(25)
    }

    @Test
    fun `late-December days can roll into week 1 of the next ISO year`() {
        // 2018-12-31 (Mon) belongs to ISO week 1 of 2019.
        assertThat(LocalDate.of(2018, 12, 31).isoWeekNumber()).isEqualTo(1)
    }

    @Test
    fun `early-January days can belong to the last week of the previous ISO year`() {
        // 2021-01-01 (Fri) belongs to ISO week 53 of 2020.
        assertThat(LocalDate.of(2021, 1, 1).isoWeekNumber()).isEqualTo(53)
    }

    @Test
    fun `a 53-week year reports week 53`() {
        // 2020-12-31 (Thu) is ISO week 53.
        assertThat(LocalDate.of(2020, 12, 31).isoWeekNumber()).isEqualTo(53)
    }

    @Test
    fun `row week number follows the row's Thursday for every first weekday`() {
        // Each row below contains Thursday 2026-01-01, ISO week 1.
        val starts = (0L..6L).map { LocalDate.of(2026, 1, 1).minusDays(it) }
        assertThat(starts.map { it.rowWeekNumber() }).containsExactly(1, 1, 1, 1, 1, 1, 1)
    }

    @Test
    fun `sunday-first row takes the following Thursday's week`() {
        // Sun 2026-01-04 .. Sat 01-10 → Thursday 01-08, week 2.
        assertThat(LocalDate.of(2026, 1, 4).rowWeekNumber()).isEqualTo(2)
    }

    @Test
    fun `monday-first row matches the plain ISO week`() {
        assertThat(LocalDate.of(2018, 12, 31).rowWeekNumber()).isEqualTo(1)
        assertThat(LocalDate.of(2020, 12, 28).rowWeekNumber()).isEqualTo(53)
    }

    @Test
    fun `us numbering puts 1 January's week first`() {
        val us = WeekFields.of(Locale.US)
        // Sun 2026-12-27 .. Sat 2027-01-02 holds 1 January → week 1 in the US, 53 under ISO.
        assertThat(LocalDate.of(2026, 12, 27).rowWeekNumber(us)).isEqualTo(1)
        assertThat(LocalDate.of(2026, 12, 27).rowWeekNumber()).isEqualTo(53)
    }

    @Test
    fun `a German locale numbers like ISO`() {
        assertThat(LocalDate.of(2025, 12, 28).rowWeekNumber(WeekFields.of(Locale.GERMANY))).isEqualTo(1)
    }
}
