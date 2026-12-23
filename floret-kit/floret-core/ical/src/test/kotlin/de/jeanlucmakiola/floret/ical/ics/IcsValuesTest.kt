package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import kotlinx.datetime.LocalDateTime
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class IcsValuesTest {

    @Test
    fun `the forms other clients write`() {
        assertThat(IcsValues.parseDuration("-PT15M")).isEqualTo(-900L)
        assertThat(IcsValues.parseDuration("+PT5M")).isEqualTo(300L)
        assertThat(IcsValues.parseDuration("PT0S")).isEqualTo(0L)
        assertThat(IcsValues.parseDuration("P1W")).isEqualTo(7 * 86_400L)
        assertThat(IcsValues.parseDuration("-P1DT2H")).isEqualTo(-(86_400L + 7_200L))
        assertThat(IcsValues.parseDuration("-P0DT0H15M0S")).isEqualTo(-900L)
        assertThat(IcsValues.parseDuration("-PT90S")).isEqualTo(-90L)
    }

    @Test
    fun `what is not a duration is null`() {
        listOf("", "P", "PT", "-P1DT", "15M", "PT15", "P1H", "20261001T090000Z", "P99999999999999999999D")
            .forEach { assertThat(IcsValues.parseDuration(it)).isNull() }
    }

    @Test
    fun `written in days and time, and read back the same`() {
        assertThat(IcsValues.formatDuration(-900)).isEqualTo("-PT15M")
        assertThat(IcsValues.formatDuration(0)).isEqualTo("PT0S")
        assertThat(IcsValues.formatDuration(-86_400)).isEqualTo("-P1D")
        assertThat(IcsValues.formatDuration(-(86_400L + 5_400L))).isEqualTo("-P1DT1H30M")
        listOf(-900L, 0L, -86_400L, -93_784L, 3_600L).forEach {
            assertThat(IcsValues.parseDuration(IcsValues.formatDuration(it))).isEqualTo(it)
        }
    }

    @Test
    fun `a DATE is UTC midnight of its date, with or without VALUE=DATE`() {
        val midnight = Instant.parse("2026-09-04T00:00:00Z")
        assertThat(IcsValues.parseTime(IcsProperty("DUE", listOf(IcsParam("VALUE", "DATE")), "20260904")))
            .isEqualTo(IcsValues.TimeValue.Date(midnight))
        assertThat(IcsValues.parseTime(IcsProperty("DUE", value = "20260904")))
            .isEqualTo(IcsValues.TimeValue.Date(midnight))
    }

    @Test
    fun `a UTC and a known zoned DATE-TIME are timed`() {
        assertThat(IcsValues.parseTime(IcsProperty("DUE", value = "20260904T080000Z")))
            .isEqualTo(IcsValues.TimeValue.Timed(Instant.parse("2026-09-04T08:00:00Z"), null))
        assertThat(IcsValues.parseTime(IcsProperty("DUE", listOf(IcsParam("TZID", "Europe/Berlin")), "20260904T100000")))
            .isEqualTo(IcsValues.TimeValue.Timed(Instant.parse("2026-09-04T08:00:00Z"), "Europe/Berlin"))
    }

    @Test
    fun `a floating time or an unknown zone reads but is not representable`() {
        val floating = IcsValues.parseTime(IcsProperty("DUE", value = "20260904T100000"))
        assertThat(floating).isInstanceOf(IcsValues.TimeValue.Unrepresentable::class.java)
        assertThat(IcsValues.readInstant(floating)).isEqualTo(Instant.parse("2026-09-04T10:00:00Z"))
        val unknown = IcsValues.parseTime(IcsProperty("DUE", listOf(IcsParam("TZID", "W. Europe Standard Time")), "20260904T100000"))
        assertThat(unknown).isInstanceOf(IcsValues.TimeValue.Unrepresentable::class.java)
    }

    @Test
    fun `a malformed value is unrepresentable with no instant`() {
        listOf("2026090", "20261340", "20260904T1000", "20260904T250000Z", "20260904T100000+0100").forEach {
            assertThat(IcsValues.readInstant(IcsValues.parseTime(IcsProperty("DUE", value = it)))).isNull()
        }
    }

    @Test
    fun `an impossible day is clamped to the month's last, as java_time reads it`() {
        assertThat(IcsValues.parseTime(IcsProperty("DUE", listOf(IcsParam("VALUE", "DATE")), "20260230")))
            .isEqualTo(IcsValues.TimeValue.Date(Instant.parse("2026-02-28T00:00:00Z")))
    }

    @Test
    fun `date-times are written in UTC, or in a zone that exists`() {
        val at = Instant.parse("2026-09-04T08:00:00Z")
        assertThat(IcsValues.formatDateTime(at, null)).isEqualTo("20260904T080000Z")
        assertThat(IcsValues.formatDateTime(at, "Europe/Berlin")).isEqualTo("20260904T100000")
        assertThat(IcsValues.formatDateTime(at, "Nowhere/Else")).isEqualTo("20260904T080000Z")
        assertThat(IcsValues.formatDate(at)).isEqualTo("20260904")
    }

    @Test
    fun `only a floating date-time has a floating wall clock`() {
        assertThat(IcsValues.floatingWall(IcsProperty("DUE", value = "20260904T100000")))
            .isEqualTo(LocalDateTime(2026, 9, 4, 10, 0))
        assertThat(IcsValues.floatingWall(IcsProperty("DUE", value = "20260904T100000Z"))).isNull()
        assertThat(IcsValues.floatingWall(IcsProperty("DUE", listOf(IcsParam("TZID", "Europe/Berlin")), "20260904T100000"))).isNull()
        assertThat(IcsValues.floatingWall(IcsProperty("DUE", value = "20260904"))).isNull()
    }

    @Test
    fun `a text list splits on unescaped commas and keeps unknown escapes`() {
        assertThat(IcsValues.parseTextList("""a\,b,c\;d,e\:f""")).containsExactly("a,b", "c;d", "e\\:f").inOrder()
        assertThat(IcsValues.formatTextList(listOf("a,b", "c"))).isEqualTo("""a\,b,c""")
    }
}
