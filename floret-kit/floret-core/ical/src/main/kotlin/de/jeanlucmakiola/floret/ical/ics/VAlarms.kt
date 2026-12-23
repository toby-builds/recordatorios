package de.jeanlucmakiola.floret.ical.ics

import kotlin.time.Instant

/**
 * `VALARM`s a client can fire exactly as written, read and written as
 * [IcsComponent]s. Any other alarm is the caller's to keep verbatim, so it
 * still fires in the client that wrote it.
 */
object VAlarms {

    /** Apple's placeholder trigger for location alarms. Never a real time. */
    private const val APPLE_SENTINEL = "19760401T005545Z"

    private val NOT_FIRABLE = listOf("X-APPLE-PROXIMITY", "PROXIMITY", "REPEAT", "DURATION", "RELATED-TO")

    /** When an alarm fires. */
    sealed interface Trigger {
        /** [seconds] after the start, or after the end when [fromEnd]; negative is before. */
        data class Relative(val seconds: Long, val fromEnd: Boolean) : Trigger

        /** At a UTC instant. */
        data class Absolute(val at: Instant) : Trigger
    }

    /**
     * [alarm]'s trigger, or null when the alarm is not one to fire as written:
     *
     * - `ACTION` other than `DISPLAY`/`AUDIO`;
     * - Apple's default alarms (`X-APPLE-DEFAULT-ALARM:TRUE`), which are that
     *   Mac's preference rather than the component's data;
     * - location alarms (`X-APPLE-PROXIMITY`, RFC 9074 `PROXIMITY`, a nested
     *   component) and Apple's sentinel trigger they carry;
     * - repeating alarms (`REPEAT`/`DURATION`) and RFC 9074 snoozes (`RELATED-TO`);
     * - more than one `TRIGGER`, a duration that does not parse, or an absolute
     *   trigger that is not UTC (§3.8.6.3 requires it).
     */
    fun firableTrigger(alarm: IcsComponent): Trigger? {
        val action = alarm.property("ACTION")?.value?.trim()?.uppercase()
        if (action != "DISPLAY" && action != "AUDIO") return null
        if (alarm.property("X-APPLE-DEFAULT-ALARM")?.value?.trim().equals("TRUE", ignoreCase = true)) return null
        if (NOT_FIRABLE.any { alarm.property(it) != null }) return null
        if (alarm.components.isNotEmpty()) return null

        val trigger = alarm.properties("TRIGGER").singleOrNull() ?: return null
        val value = trigger.value.trim()
        if (value.startsWith(APPLE_SENTINEL)) return null

        val absolute = trigger.param("VALUE").equals("DATE-TIME", ignoreCase = true) ||
            (!value.startsWith("P", ignoreCase = true) && !value.startsWith("-") && !value.startsWith("+"))
        if (absolute) {
            val timed = IcsValues.parseTime(trigger) as? IcsValues.TimeValue.Timed ?: return null
            return if (timed.tzid == null) Trigger.Absolute(timed.instant) else null
        }
        val seconds = IcsValues.parseDuration(trigger.value) ?: return null
        return Trigger.Relative(seconds, fromEnd = trigger.param("RELATED").equals("END", ignoreCase = true))
    }

    /**
     * A `DISPLAY` alarm [seconds] from the start, or from the end when
     * [fromEnd]. [uid] goes out as `UID` and as Apple's `X-WR-ALARMUID`.
     * [acknowledged] marks it `ACKNOWLEDGED` (RFC 9074), so a client that
     * honours it does not show it as missed.
     */
    fun display(
        uid: String,
        description: String,
        seconds: Long,
        fromEnd: Boolean,
        acknowledged: Instant? = null,
    ): IcsComponent {
        val properties = mutableListOf(
            IcsProperty("UID", value = uid),
            IcsProperty("X-WR-ALARMUID", value = uid),
            IcsProperty("ACTION", value = "DISPLAY"),
            IcsProperty("DESCRIPTION", value = escapeText(description)),
            IcsProperty("TRIGGER", listOf(IcsParam("RELATED", if (fromEnd) "END" else "START")), IcsValues.formatDuration(seconds)),
        )
        if (acknowledged != null) properties += IcsProperty("ACKNOWLEDGED", value = acknowledged.toUtcBasic())
        return IcsComponent("VALARM", properties)
    }
}
