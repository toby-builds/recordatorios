package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.reminders.ReminderPlanner
import de.jeanlucmakiola.agendula.domain.AllDayReminder
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.asReminderLead
import de.jeanlucmakiola.agendula.domain.testTask
import de.jeanlucmakiola.floret.reminders.ReminderLead
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

/** #189: the whole-day all-day defaults of earlier versions carry over, each at the time it rang at. */
class AllDayDefaultsMigrationTest {

    private val tenAm = 10 * 60

    private fun allDay(days: Int, minuteOfDay: Int, fromStart: Boolean = false) =
        TaskReminder.allDay(days, minuteOfDay, fromStart).asReminderLead()

    @Test
    fun `nothing stored is on the day at the all-day time`() {
        assertThat(allDayDefaults(timed = null, legacy = null, minuteOfDay = tenAm))
            .containsExactly(allDay(0, tenAm))
    }

    @Test
    fun `stored whole days each take the all-day time`() {
        assertThat(allDayDefaults(timed = null, legacy = "0,1440,s2880", minuteOfDay = tenAm))
            .containsExactly(allDay(0, tenAm), allDay(1, tenAm), allDay(2, tenAm, fromStart = true))
    }

    @Test
    fun `an explicit none stays none`() {
        assertThat(allDayDefaults(timed = null, legacy = "", minuteOfDay = tenAm)).isEmpty()
        assertThat(allDayDefaults(timed = "", legacy = "0", minuteOfDay = tenAm)).isEmpty()
    }

    @Test
    fun `hours from before whole days round as they did`() {
        // 1.1 stored "3 hours before" as 180; it has read as on the day since.
        assertThat(allDayDefaults(timed = null, legacy = "180,1260", minuteOfDay = tenAm))
            .containsExactly(allDay(0, tenAm), allDay(1, tenAm))
    }

    @Test
    fun `the new key wins once written`() {
        assertThat(allDayDefaults(timed = "-600,-780,360", legacy = "0", minuteOfDay = 9 * 60))
            .containsExactly(allDay(0, tenAm), allDay(0, 13 * 60), allDay(1, 18 * 60))
    }

    @Test
    fun `a timed entry reads back as its day and time`() {
        val (days, minute) = AllDayReminder.of(allDay(1, 18 * 60).minutes)
        assertThat(days).isEqualTo(1)
        assertThat(minute).isEqualTo(18 * 60)
    }

    @Test
    fun `midnight becomes the first minute of the day`() {
        assertThat(allDayDefaults(timed = null, legacy = "0", minuteOfDay = 0)).containsExactly(allDay(0, 1))
    }

    @Test
    fun `list overrides carry over the same way`() {
        val overrides = allDayOverrides(timed = null, legacy = "3:0,1440;4:none", minuteOfDay = tenAm)
        assertThat(overrides).containsExactly(
            3L, listOf(allDay(1, tenAm), allDay(0, tenAm)).sortedBy { it.minutes },
            4L, emptyList<ReminderLead>(),
        )
    }

    @Test
    fun `list overrides read the new key once written`() {
        val overrides = allDayOverrides(timed = "3:-600,360;4:none", legacy = "3:0", minuteOfDay = 9 * 60)
        assertThat(overrides).containsExactly(3L, listOf(allDay(0, tenAm), allDay(1, 18 * 60)).sortedBy { it.minutes }, 4L, emptyList<ReminderLead>())
    }

    @Test
    fun `an override with nothing readable inherits`() {
        assertThat(allDayOverrides(timed = "3:-99999", legacy = null, minuteOfDay = tenAm)).isEmpty()
    }

    @Test
    fun `migrated defaults ring when the old ones did`() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 7, 20)
        val task = testTask(id = 1, due = allDayInstantOf(date), isAllDay = true)
        val legacy = listOf(ReminderLead(0), ReminderLead(1_440), ReminderLead(10_080))
        val before = Settings(defaultAllDayReminders = legacy, allDayReminderMinuteOfDay = 7 * 60 + 30)
        val after = before.copy(defaultAllDayReminders = legacy.atAllDayTime(7 * 60 + 30))
        fun rings(settings: Settings) =
            ReminderPlanner.triggers(task, null, settings, zone, sinceCreated = false).map { it.triggerAt }.toSet()
        assertThat(rings(after)).isEqualTo(rings(before))
        assertThat(rings(after)).hasSize(3)
    }

    @Test
    fun `migrated defaults keep their time when the all-day time changes`() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 7, 20)
        val task = testTask(id = 1, due = allDayInstantOf(date), isAllDay = true)
        val migrated = Settings(defaultAllDayReminders = listOf(ReminderLead(0)).atAllDayTime(tenAm), allDayReminderMinuteOfDay = tenAm)
        val moved = migrated.copy(allDayReminderMinuteOfDay = 18 * 60)
        val trigger = ReminderPlanner.triggers(task, null, moved, zone, sinceCreated = false).single().triggerAt
        assertThat(trigger).isEqualTo(date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli())
    }
}
