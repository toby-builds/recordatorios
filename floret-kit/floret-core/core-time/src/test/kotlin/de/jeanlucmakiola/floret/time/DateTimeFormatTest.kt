package de.jeanlucmakiola.floret.time

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Instant

class DateTimeFormatTest {

    private val originalZone: TimeZone = TimeZone.getDefault()

    private val originalLocale: Locale = Locale.getDefault()
    private val originalFormatLocale: Locale = Locale.getDefault(Locale.Category.FORMAT)

    @AfterEach
    fun restoreZone() {
        TimeZone.setDefault(originalZone)
        Locale.setDefault(originalLocale)
        Locale.setDefault(Locale.Category.FORMAT, originalFormatLocale)
    }

    @Test
    fun `formats in the FORMAT locale, not the display language`() {
        Locale.setDefault(Locale.US)
        Locale.setDefault(Locale.Category.FORMAT, Locale.FRANCE)
        assertThat(allDayJuly20.formatDate(allDay = true)).contains("juil")
    }

    @Test
    fun `follows a locale switched at runtime`() {
        Locale.setDefault(Locale.US)
        assertThat(allDayJuly20.formatDate(allDay = true)).contains("Jul")
        assertThat(allDayJuly20.formatDateTimeCompact(allDay = true)).doesNotContain("juil")
        Locale.setDefault(Locale.FRANCE)
        assertThat(allDayJuly20.formatDate(allDay = true)).contains("juil")
        val compact = Instant.fromEpochMilliseconds(
            LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).withMonth(7)
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        ).formatDateTimeCompact(allDay = true)
        assertThat(compact).contains("juil")
    }

    private val july20: LocalDate = LocalDate.of(2026, 7, 20)

    /** The all-day storage form: UTC midnight of the calendar date. */
    private val allDayJuly20: Instant = Instant.fromEpochMilliseconds(
        july20.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )

    /** What the locale renders for a given date — so the test doesn't pin a format. */
    private fun medium(date: LocalDate): String =
        date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

    @Test
    fun `an all-day date reads the same whatever the device zone`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York")) // UTC-4 in July
        assertThat(allDayJuly20.formatDate(allDay = true)).isEqualTo(medium(july20))

        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin")) // UTC+2 in July
        assertThat(allDayJuly20.formatDate(allDay = true)).isEqualTo(medium(july20))

        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland")) // UTC+12
        assertThat(allDayJuly20.formatDate(allDay = true)).isEqualTo(medium(july20))
    }

    @Test
    fun `reading an all-day value as timed slips a day west of UTC`() {
        // Guards the regression directly: this is what the all-day flag prevents.
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        assertThat(allDayJuly20.formatDate()).isEqualTo(medium(july20.minusDays(1)))
        assertThat(allDayJuly20.formatDate(allDay = true)).isEqualTo(medium(july20))
    }

    @Test
    fun `timed values still render in the device zone`() {
        // 2026-07-20T23:30Z — the next day already, in Auckland.
        val lateUtc = Instant.fromEpochMilliseconds(
            july20.atTime(23, 30).atZone(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
        assertThat(lateUtc.formatDate()).isEqualTo(medium(july20.plusDays(1)))
    }

    @Test
    fun `formatDateTime drops the time for all-day and keeps it otherwise`() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        assertThat(allDayJuly20.formatDateTime(allDay = true)).isEqualTo(medium(july20))
        assertThat(allDayJuly20.formatDateTime(allDay = false)).contains("·")
    }

    @Test
    fun `compact form is zone-correct for all-day too`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val compact = allDayJuly20.formatDateTimeCompact(allDay = true)
        // No time part, and the day must not have slipped to the 19th.
        assertThat(compact).doesNotContain("·")
        assertThat(compact).contains("20")
    }
}

class StripYearTest {

    @Test
    fun `drops a trailing year with its separator`() {
        assertThat(stripYear("MMM d, y")).isEqualTo("MMM d")
        assertThat(stripYear("d MMM y")).isEqualTo("d MMM")
    }

    @Test
    fun `keeps the dot that closes the previous field`() {
        assertThat(stripYear("dd.MM.y")).isEqualTo("dd.MM.")
        assertThat(stripYear("d. M. y")).isEqualTo("d. M.")
    }

    @Test
    fun `drops a leading year with its separator`() {
        assertThat(stripYear("y年M月d日")).isEqualTo("M月d日")
        assertThat(stripYear("y. MMM d.")).isEqualTo("MMM d.")
    }

    @Test
    fun `keeps quoted literals whole`() {
        assertThat(stripYear("d MMM y 'г'.")).isEqualTo("d MMM")
        assertThat(stripYear("d 'de' MMM 'de' y")).isEqualTo("d 'de' MMM")
    }

    @Test
    fun `every available locale yields a valid pattern`() {
        for (locale in java.util.Locale.getAvailableLocales()) {
            val medium = java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                FormatStyle.MEDIUM, null, java.time.chrono.IsoChronology.INSTANCE, locale,
            )
            val date = LocalDate.of(2026, 7, 20)
            val year = DateTimeFormatter.ofPattern("y", locale).format(date)
            val formatted = DateTimeFormatter.ofPattern(stripYear(medium), locale).format(date)
            assertThat(formatted).doesNotContain(year)
        }
    }
}
