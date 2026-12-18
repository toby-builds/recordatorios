package de.jeanlucmakiola.floret.ical

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class SeriesOccurrencesTest {

    private fun at(iso: String) = Instant.parse(iso)

    @Test
    fun `a one-off event occurs once, when it overlaps`() {
        val event = SeriesTiming(at("2026-12-10T09:00:00Z"), at("2026-12-10T10:00:00Z"), false, "Europe/Berlin")
        assertThat(event.occurrenceStarts(at("2026-12-10T00:00:00Z"), at("2026-12-11T00:00:00Z")))
            .containsExactly(at("2026-12-10T09:00:00Z"))
        assertThat(event.occurrenceStarts(at("2026-12-11T00:00:00Z"), at("2026-12-12T00:00:00Z"))).isEmpty()
    }

    @Test
    fun `a daily series keeps its wall clock across the DST change`() {
        // 09:00 in Berlin: 08:00Z in winter, 07:00Z in summer.
        val event = SeriesTiming(
            at("2027-03-27T08:00:00Z"), at("2027-03-27T08:30:00Z"), false, "Europe/Berlin", "FREQ=DAILY;COUNT=3",
        )
        assertThat(event.occurrenceStarts(at("2027-03-01T00:00:00Z"), at("2027-04-01T00:00:00Z")))
            .containsExactly(at("2027-03-27T08:00:00Z"), at("2027-03-28T07:00:00Z"), at("2027-03-29T07:00:00Z"))
            .inOrder()
    }

    @Test
    fun `exdates are left out and rdates added`() {
        val event = SeriesTiming(
            at("2026-12-07T08:00:00Z"), at("2026-12-07T09:00:00Z"), false, "UTC", "FREQ=DAILY;COUNT=4",
            exDates = listOf("20261208T080000Z"),
            rDates = listOf("20261220T080000Z"),
        )
        assertThat(event.occurrenceStarts(at("2026-12-01T00:00:00Z"), at("2027-01-01T00:00:00Z")))
            .containsExactly(
                at("2026-12-07T08:00:00Z"), at("2026-12-09T08:00:00Z"), at("2026-12-10T08:00:00Z"), at("2026-12-20T08:00:00Z"),
            ).inOrder()
    }

    @Test
    fun `an all-day weekly series with an all-day exdate`() {
        val event = SeriesTiming(
            at("2026-12-01T00:00:00Z"), at("2026-12-02T00:00:00Z"), true, "UTC", "FREQ=WEEKLY",
            exDates = listOf("20261208"),
        )
        assertThat(event.occurrenceStarts(at("2026-12-01T00:00:00Z"), at("2026-12-23T00:00:00Z")))
            .containsExactly(at("2026-12-01T00:00:00Z"), at("2026-12-15T00:00:00Z"), at("2026-12-22T00:00:00Z"))
            .inOrder()
    }

    @Test
    fun `an endless series asked about the far future still answers`() {
        val event = SeriesTiming(at("2020-01-01T10:00:00Z"), at("2020-01-01T11:00:00Z"), false, "UTC", "FREQ=WEEKLY")
        assertThat(event.occurrenceStarts(at("2030-01-01T00:00:00Z"), at("2030-01-08T00:00:00Z")))
            .containsExactly(at("2030-01-02T10:00:00Z")) // 2020-01-01 was a Wednesday
    }

    @Test
    fun `a rule beyond the simple shapes yields its first occurrence`() {
        val event = SeriesTiming(
            at("2026-12-10T10:00:00Z"), at("2026-12-10T11:00:00Z"), false, "UTC", "FREQ=MONTHLY;BYDAY=2TH",
        )
        assertThat(event.occurrenceStarts(at("2026-12-01T00:00:00Z"), at("2027-06-01T00:00:00Z")))
            .containsExactly(at("2026-12-10T10:00:00Z"))
    }

    @Test
    fun `an occurrence that started before the range still overlaps it`() {
        val event = SeriesTiming(at("2026-12-10T23:00:00Z"), at("2026-12-11T01:00:00Z"), false, "UTC")
        assertThat(event.occurrenceStarts(at("2026-12-11T00:00:00Z"), at("2026-12-12T00:00:00Z")))
            .containsExactly(at("2026-12-10T23:00:00Z"))
    }
}
