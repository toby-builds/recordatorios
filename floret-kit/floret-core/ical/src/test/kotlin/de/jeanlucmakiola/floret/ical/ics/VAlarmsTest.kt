package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class VAlarmsTest {

    @Test
    fun `a relative trigger counts from the start unless RELATED=END`() {
        assertThat(VAlarms.firableTrigger(alarm("TRIGGER:-PT15M")))
            .isEqualTo(VAlarms.Trigger.Relative(-900, fromEnd = false))
        assertThat(VAlarms.firableTrigger(alarm("TRIGGER;RELATED=END:-P1D")))
            .isEqualTo(VAlarms.Trigger.Relative(-86_400, fromEnd = true))
    }

    @Test
    fun `an absolute trigger must be UTC`() {
        assertThat(VAlarms.firableTrigger(alarm("TRIGGER;VALUE=DATE-TIME:20261001T090000Z")))
            .isEqualTo(VAlarms.Trigger.Absolute(Instant.parse("2026-10-01T09:00:00Z")))
        assertThat(VAlarms.firableTrigger(alarm("TRIGGER:20261001T090000Z")))
            .isEqualTo(VAlarms.Trigger.Absolute(Instant.parse("2026-10-01T09:00:00Z")))
        assertThat(VAlarms.firableTrigger(alarm("TRIGGER;VALUE=DATE-TIME;TZID=Europe/Berlin:20261001T090000"))).isNull()
    }

    @Test
    fun `alarms that cannot fire as written are not read`() {
        listOf(
            alarm("TRIGGER:-PT15M", action = "EMAIL"),
            alarm("TRIGGER:-PT15M", "X-APPLE-DEFAULT-ALARM:TRUE"),
            alarm("TRIGGER:-PT15M", "REPEAT:2", "DURATION:PT5M"),
            alarm("TRIGGER:-PT15M", "RELATED-TO:other"),
            alarm("TRIGGER;VALUE=DATE-TIME:19760401T005545Z", "X-APPLE-PROXIMITY:ARRIVE"),
            alarm("TRIGGER:-PT15M", "TRIGGER:-PT5M"),
            alarm("TRIGGER:soon"),
            alarm("TRIGGER:-PT15M").copy(components = listOf(IcsComponent("X-LOCATION"))),
        ).forEach { assertThat(VAlarms.firableTrigger(it)).isNull() }
    }

    @Test
    fun `a written alarm reads back as its own trigger`() {
        val written = VAlarms.display("u-1", "Call, now", -900, fromEnd = true, acknowledged = Instant.parse("2026-10-01T09:00:00Z"))

        assertThat(VAlarms.firableTrigger(written)).isEqualTo(VAlarms.Trigger.Relative(-900, fromEnd = true))
        assertThat(IcsComponentWriter.write(written)).isEqualTo(
            "BEGIN:VALARM\r\nUID:u-1\r\nX-WR-ALARMUID:u-1\r\nACTION:DISPLAY\r\nDESCRIPTION:Call\\, now\r\n" +
                "TRIGGER;RELATED=END:-PT15M\r\nACKNOWLEDGED:20261001T090000Z\r\nEND:VALARM\r\n",
        )
    }

    private fun alarm(vararg lines: String, action: String = "DISPLAY"): IcsComponent =
        IcsComponentParser.parse((listOf("BEGIN:VALARM", "ACTION:$action") + lines + "END:VALARM").joinToString("\r\n"))
}
