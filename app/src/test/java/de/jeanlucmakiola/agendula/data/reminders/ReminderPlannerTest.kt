package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.testTask
import de.jeanlucmakiola.agendula.domain.asReminderLead
import de.jeanlucmakiola.floret.reminders.asReminderLeads
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlin.time.Instant

class ReminderPlannerTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val newYork = ZoneId.of("America/New_York")
    private val date = LocalDate.of(2026, 7, 20)

    private fun millis(at: LocalDateTime, zone: ZoneId) = at.atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `an all-day reminder fires at the configured local time, not UTC midnight`() {
        val trigger = ReminderPlanner.triggerAt(allDayInstantOf(date), true, 0, 9 * 60, berlin)
        assertThat(trigger).isEqualTo(millis(date.atTime(9, 0), berlin))
    }

    @Test
    fun `an all-day reminder stays on its date west of Greenwich`() {
        val trigger = ReminderPlanner.triggerAt(allDayInstantOf(date), true, 0, 9 * 60, newYork)
        assertThat(trigger).isEqualTo(millis(date.atTime(9, 0), newYork))
    }

    @Test
    fun `the lead counts back from the all-day time`() {
        val trigger = ReminderPlanner.triggerAt(allDayInstantOf(date), true, 24 * 60, 8 * 60 + 30, berlin)
        assertThat(trigger).isEqualTo(millis(date.minusDays(1).atTime(8, 30), berlin))
    }

    @Test
    fun `a due without a time rings at the all-day time of its day, not at its last second`() {
        val start = Instant.fromEpochMilliseconds(millis(date.minusDays(1).atTime(14, 0), berlin))
        val due = untimedInstantOf(TaskEnd.DUE, date, berlin)
        val task = testTask(id = 1, start = start, due = due).copy(untimed = TaskEnd.DUE)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(1L to listOf(TaskReminder(0), TaskReminder(0, fromStart = true))),
            settings = Settings(allDayReminderMinuteOfDay = 9 * 60),
            now = start.toEpochMilliseconds() - 60_000,
            zone = berlin,
        )
        assertThat(plan.map { it.triggerAt }).containsExactly(
            millis(date.atTime(9, 0), berlin),
            start.toEpochMilliseconds(),
        )
    }

    @Test
    fun `a dismissal on a client that rang the untimed end at its stored moment silences it here`() {
        val start = untimedInstantOf(TaskEnd.START, date, berlin)
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(17, 0), berlin))
        val task = testTask(id = 1, start = start, due = due).copy(untimed = TaskEnd.START)
        val dismissed = Instant.fromEpochMilliseconds(millis(date.atTime(7, 30), berlin))
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(1L to listOf(TaskReminder(0, fromStart = true, acknowledgedAt = dismissed))),
            settings = Settings(allDayReminderMinuteOfDay = 9 * 60),
            now = dismissed.toEpochMilliseconds(),
            zone = berlin,
        )
        assertThat(plan).isEmpty()
    }

    @Test
    fun `a default from before the task existed does not ring`() {
        val created = Instant.fromEpochMilliseconds(millis(date.atTime(14, 0), berlin))
        val task = testTask(id = 1, due = allDayInstantOf(date), isAllDay = true, created = created)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = emptyMap(),
            settings = Settings(allDayReminderMinuteOfDay = 9 * 60),
            now = created.toEpochMilliseconds(),
            zone = berlin,
        )
        assertThat(plan).isEmpty()
        val own = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(1L to listOf(TaskReminder(0))),
            settings = Settings(allDayReminderMinuteOfDay = 9 * 60),
            now = created.toEpochMilliseconds(),
            zone = berlin,
        )
        assertThat(own).hasSize(1)
    }

    @Test
    fun `a timed reminder counts back from the instant itself`() {
        val due = Instant.fromEpochMilliseconds(1_000_000_000L)
        assertThat(ReminderPlanner.triggerAt(due, false, 15, 9 * 60, berlin))
            .isEqualTo(1_000_000_000L - 15 * 60_000L)
    }

    @Test
    fun `plan uses the all-day setting and skips what is out of the window`() {
        val now = millis(date.minusDays(1).atTime(12, 0), berlin)
        val allDay = testTask(id = 1, due = allDayInstantOf(date)).copy(isAllDay = true)
        val farAway = testTask(id = 2, due = allDayInstantOf(date.plusDays(60))).copy(isAllDay = true)
        val plan = ReminderPlanner.plan(
            tasks = listOf(allDay, farAway),
            perTask = emptyMap(),
            settings = Settings(allDayReminderMinuteOfDay = 7 * 60),
            now = now,
            zone = berlin,
        )
        assertThat(plan).containsExactly(ScheduledReminder(1, millis(date.atTime(7, 0), berlin)))
    }

    @Test
    fun `a reminder another client already dismissed is not fired again`() {
        val due = Instant.parse("2026-07-20T10:00:00Z")
        val task = testTask(id = 3, due = due)
        val trigger = due.toEpochMilliseconds() - 15 * 60_000L
        // Inside the missed-reminder grace, which is where a dismissal elsewhere matters.
        val now = trigger + 60_000L
        fun plan(acknowledged: Instant?) = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(3L to listOf(TaskReminder(15, acknowledgedAt = acknowledged))),
            settings = Settings(),
            now = now,
            zone = berlin,
        )

        assertThat(plan(acknowledged = Instant.fromEpochMilliseconds(trigger + 1))).isEmpty()
        // Dismissed before this trigger came due: an earlier one, still to fire.
        assertThat(plan(acknowledged = Instant.fromEpochMilliseconds(trigger - 1)))
            .containsExactly(ScheduledReminder(3, trigger))
        assertThat(plan(acknowledged = null)).containsExactly(ScheduledReminder(3, trigger))
    }

    @Test
    fun `a task whose alarms were turned off elsewhere has none, not the default`() {
        val due = Instant.parse("2026-07-20T10:00:00Z")
        val now = due.toEpochMilliseconds() - 60 * 60_000L
        fun plan(perTask: Map<Long, List<TaskReminder>>) = ReminderPlanner.plan(
            tasks = listOf(testTask(id = 4, due = due)),
            perTask = perTask,
            settings = Settings(defaultReminders = listOf(15).asReminderLeads()),
            now = now,
            zone = berlin,
        )

        assertThat(plan(mapOf(4L to emptyList()))).isEmpty()
        assertThat(plan(emptyMap())).hasSize(1)
    }

    @Test
    fun `an all-day reminder dismissed elsewhere before this device's hour stays dismissed`() {
        val task = testTask(id = 5, due = allDayInstantOf(date)).copy(isAllDay = true)
        // Rung at midnight on the Mac, dismissed at 07:00; this device rings at 09:00.
        val dismissed = date.atTime(7, 0).atZone(berlin).toInstant()
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(5L to listOf(TaskReminder(0, acknowledgedAt = Instant.fromEpochMilliseconds(dismissed.toEpochMilli())))),
            settings = Settings(allDayReminderMinuteOfDay = 9 * 60),
            now = millis(date.atTime(8, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).isEmpty()
    }

    @Test
    fun `an all-day task takes the all-day defaults, not the timed ones`() {
        val task = testTask(id = 6, due = allDayInstantOf(date)).copy(isAllDay = true, listId = 7)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = emptyMap(),
            settings = Settings(
                defaultReminders = listOf(5).asReminderLeads(),
                defaultAllDayReminders = listOf(0, 24 * 60).asReminderLeads(),
            ),
            now = millis(date.minusDays(2).atTime(12, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).containsExactly(
            ScheduledReminder(6, millis(date.atTime(9, 0), berlin)),
            ScheduledReminder(6, millis(date.minusDays(1).atTime(9, 0), berlin)),
        )
    }

    @Test
    fun `a list can override the all-day default`() {
        val task = testTask(id = 7, due = allDayInstantOf(date)).copy(isAllDay = true, listId = 8)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = emptyMap(),
            settings = Settings(perListAllDayReminderOverride = mapOf(8L to emptyList())),
            now = millis(date.minusDays(2).atTime(12, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).isEmpty()
    }

    @Test
    fun `a start-relative reminder counts back from the start`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(10, 0), berlin))
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val task = testTask(id = 3, due = due).copy(start = start)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(3L to listOf(TaskReminder(minutesBefore = 30, fromStart = true))),
            settings = Settings(),
            now = millis(date.atTime(0, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).containsExactly(ScheduledReminder(3, millis(date.atTime(9, 30), berlin)))
    }

    @Test
    fun `an all-day due is shown as its own date`() {
        val text = formatReminderDate(allDayInstantOf(date).toEpochMilliseconds(), true, newYork, Locale.US)
        assertThat(text).isEqualTo("Jul 20, 2026")
    }

    private val words = RelativeDays(today = "today", tomorrow = "tomorrow", yesterday = "yesterday")

    private fun relative(at: LocalDateTime, today: LocalDate = date) =
        formatReminderDate(millis(at, berlin), false, berlin, Locale.US, is24Hour = true, relative = words, today = today)

    @Test
    fun `a due near today reads as a word`() {
        assertThat(relative(date.atTime(9, 0))).isEqualTo("today, 09:00")
        assertThat(relative(date.plusDays(1).atTime(9, 0))).isEqualTo("tomorrow, 09:00")
        assertThat(relative(date.minusDays(1).atTime(9, 0))).isEqualTo("yesterday, 09:00")
    }

    @Test
    fun `any other date reads as its short weekday and date`() {
        assertThat(relative(date.plusDays(4).atTime(18, 30))).isEqualTo("Fri 24 Jul, 18:30")
        assertThat(relative(date.plusDays(7).atTime(9, 0))).isEqualTo("Mon 27 Jul, 09:00")
        assertThat(relative(date.minusDays(2).atTime(9, 0))).isEqualTo("Sat 18 Jul, 09:00")
    }

    @Test
    fun `a date in another year names the year`() {
        assertThat(relative(LocalDate.of(2027, 1, 4).atTime(9, 0))).isEqualTo("Mon 4 Jan 2027, 09:00")
    }

    @Test
    fun `the date follows the locale's pattern`() {
        val text = formatReminderDate(
            millis(date.plusDays(3).atTime(9, 0), berlin), false, berlin, Locale.GERMANY,
            is24Hour = true, relative = words, today = date, datePattern = { "EEE, d. MMM" },
        )
        assertThat(text).isEqualTo("Do., 23. Juli, 09:00")
    }

    @Test
    fun `a twelve-hour clock reads as one`() {
        val text = formatReminderDate(
            millis(date.plusDays(2).atTime(21, 5), berlin), false, berlin, Locale.US,
            is24Hour = false, relative = words, today = date,
        )
        assertThat(text).isEqualTo("Wed 22 Jul, 9:05 PM")
    }

    @Test
    fun `an all-day date later on keeps its weekday in any zone`() {
        val text = formatReminderDate(
            allDayInstantOf(date.plusDays(3)).toEpochMilliseconds(), true, newYork, Locale.US,
            relative = words, today = date,
        )
        assertThat(text).isEqualTo("Thu 23 Jul")
    }

    @Test
    fun `an all-day due tomorrow reads as tomorrow in any zone`() {
        val text = formatReminderDate(
            allDayInstantOf(date.plusDays(1)).toEpochMilliseconds(), true, newYork, Locale.US,
            relative = words, today = date,
        )
        assertThat(text).isEqualTo("tomorrow")
    }

    @Test
    fun `every stored reminder of a task is armed`() {
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val task = testTask(id = 4, due = due)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = mapOf(4L to listOf(TaskReminder(0), TaskReminder(60))),
            settings = Settings(defaultReminders = listOf(15).asReminderLeads()),
            now = millis(date.atTime(0, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).containsExactly(
            ScheduledReminder(4, millis(date.atTime(18, 0), berlin)),
            ScheduledReminder(4, millis(date.atTime(17, 0), berlin)),
        )
    }

    @Test
    fun `a task without its own reminders gets every default one`() {
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val task = testTask(id = 5, due = due)
        val plan = ReminderPlanner.plan(
            tasks = listOf(task),
            perTask = emptyMap(),
            settings = Settings(defaultReminders = listOf(5, 30).asReminderLeads()),
            now = millis(date.atTime(0, 0), berlin),
            zone = berlin,
        )
        assertThat(plan).containsExactly(
            ScheduledReminder(5, millis(date.atTime(17, 55), berlin)),
            ScheduledReminder(5, millis(date.atTime(17, 30), berlin)),
        )
    }

    @Test
    fun `a recurring occurrence carries its anchor`() {
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val task = testTask(id = 5, due = due).copy(isRecurring = true, occurrenceStart = due)
        val plan = ReminderPlanner.plan(listOf(task), emptyMap(), Settings(), millis(date.atTime(0, 0), berlin), berlin)
        assertThat(plan.single().occurrenceStart).isEqualTo(due.toEpochMilliseconds())
    }

    @Test
    fun `an all-day reminder with a time of its own rings at it`() {
        val nine = TaskReminder.allDay(daysBefore = 0, minuteOfDay = 9 * 60)
        val fivePmBefore = TaskReminder.allDay(daysBefore = 1, minuteOfDay = 17 * 60)
        assertThat(ReminderPlanner.triggerAt(allDayInstantOf(date), true, nine.minutesBefore, 7 * 60, berlin))
            .isEqualTo(millis(date.atTime(9, 0), berlin))
        assertThat(ReminderPlanner.triggerAt(allDayInstantOf(date), true, fivePmBefore.minutesBefore, 7 * 60, berlin))
            .isEqualTo(millis(date.minusDays(1).atTime(17, 0), berlin))
    }

    @Test
    fun `several times on one all-day task each ring`() {
        val task = testTask(id = 6, due = allDayInstantOf(date)).copy(isAllDay = true)
        val reminders = listOf(TaskReminder.allDay(0, 9 * 60), TaskReminder.allDay(0, 17 * 60))
        val plan = ReminderPlanner.plan(listOf(task), mapOf(6L to reminders), Settings(), millis(date.atTime(0, 0), berlin), berlin)
        assertThat(plan).containsExactly(
            ScheduledReminder(6, millis(date.atTime(9, 0), berlin)),
            ScheduledReminder(6, millis(date.atTime(17, 0), berlin)),
        )
    }

    @Test
    fun `a default counts only from a date the task has`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(9, 0), berlin))
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val both = testTask(id = 7, due = due).copy(start = start)
        val dueOnly = testTask(id = 8, due = due)
        val startOnly = testTask(id = 9).copy(start = start)
        val defaults = listOf(TaskReminder(60, fromStart = true), TaskReminder(0)).map { it.asReminderLead() }
        val now = millis(date.atTime(0, 0), berlin)

        val plan = ReminderPlanner.plan(
            listOf(both, dueOnly, startOnly),
            emptyMap(),
            Settings(defaultReminders = defaults),
            now,
            berlin,
        )

        assertThat(plan).containsExactly(
            ScheduledReminder(7, millis(date.atTime(8, 0), berlin)),
            ScheduledReminder(7, due.toEpochMilliseconds()),
            ScheduledReminder(8, due.toEpochMilliseconds()),
            ScheduledReminder(9, millis(date.atTime(8, 0), berlin)),
        )
    }

    @Test
    fun `a task's own reminder counts from the other date when its own is missing`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(9, 0), berlin))
        val task = testTask(id = 10).copy(start = start)
        val plan = ReminderPlanner.plan(
            listOf(task),
            mapOf(10L to listOf(TaskReminder(15))),
            Settings(),
            millis(date.atTime(0, 0), berlin),
            berlin,
        )
        assertThat(plan).containsExactly(ScheduledReminder(10, millis(date.atTime(8, 45), berlin)))
    }

    @Test
    fun `a save rings the reminders it put in the past, not the ones the task had`() {
        val now = millis(date.atTime(12, 0), berlin)
        val overdue = ScheduledReminder(1, now - 3 * 24 * 3_600_000L)
        val justNow = ScheduledReminder(1, now - 60_000L)
        val atNow = ScheduledReminder(1, now)
        val later = ScheduledReminder(1, now + 60_000L)
        assertThat(ReminderPlanner.pastOnSave(emptyList(), listOf(overdue, atNow, later), now))
            .containsExactly(overdue, atNow)
        assertThat(ReminderPlanner.pastOnSave(listOf(overdue), listOf(overdue, justNow, later), now))
            .containsExactly(justNow)
        assertThat(ReminderPlanner.pastOnSave(listOf(overdue), listOf(overdue), now)).isEmpty()
    }

    @Test
    fun `a save rings no default from a start of now the task was given (#106, #107)`() {
        val now = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin))
        val task = testTask(id = 3, start = now, created = now)
        val atStart = TaskReminder(0, fromStart = true)
        val settings = Settings(defaultReminders = listOf(atStart.asReminderLead()))
        val after = ReminderPlanner.afterSave(task, null, emptyList(), settings, berlin, startsNow = true)
        assertThat(ReminderPlanner.pastOnSave(emptyList(), after, now.toEpochMilliseconds())).isEmpty()
        val picked = ReminderPlanner.afterSave(task, null, emptyList(), settings, berlin, startsNow = false)
        assertThat(ReminderPlanner.pastOnSave(emptyList(), picked, now.toEpochMilliseconds()))
            .containsExactly(ScheduledReminder(3, now.toEpochMilliseconds()))
        val own = ReminderPlanner.afterSave(task, listOf(atStart), emptyList(), settings, berlin, startsNow = true)
        assertThat(own).containsExactly(ScheduledReminder(3, now.toEpochMilliseconds()))
    }

    @Test
    fun `a default start of now noted as past rings once on save and is not armed (#208)`() {
        val now = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin))
        val start = Instant.fromEpochMilliseconds(now.toEpochMilliseconds() - 30_000)
        val due = Instant.fromEpochMilliseconds(now.toEpochMilliseconds() + 3_600_000)
        val task = testTask(id = 3, start = start, due = due, created = now)
        val atStart = TaskReminder(0, fromStart = true)
        val atDue = TaskReminder(0)
        val settings = Settings(defaultReminders = listOf(atStart, atDue).map { it.asReminderLead() }, remindPastOnSave = true)
        val after = ReminderPlanner.afterSave(task, listOf(atDue), listOf(atStart), settings, berlin, startsNow = true)
        assertThat(ReminderPlanner.pastOnSave(emptyList(), after, now.toEpochMilliseconds()))
            .containsExactly(ScheduledReminder(3, start.toEpochMilliseconds()))
        assertThat(ReminderPlanner.plan(listOf(task), mapOf(3L to listOf(atDue)), settings, now.toEpochMilliseconds(), berlin))
            .containsExactly(ScheduledReminder(3, due.toEpochMilliseconds()))
    }

    @Test
    fun `triggers reach past the window but not a closed or dateless task`() {
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin))
        val own = listOf(TaskReminder(0), TaskReminder(30 * 24 * 60))
        val task = testTask(id = 4, due = due)
        assertThat(ReminderPlanner.triggers(task, own, Settings(), berlin)).containsExactly(
            ScheduledReminder(4, due.toEpochMilliseconds()),
            ScheduledReminder(4, due.toEpochMilliseconds() - 30L * 24 * 3_600_000L),
        )
        assertThat(ReminderPlanner.triggers(testTask(id = 4), own, Settings(), berlin)).isEmpty()
        val done = testTask(id = 4, due = due, status = de.jeanlucmakiola.agendula.domain.TaskStatus.COMPLETED)
        assertThat(ReminderPlanner.triggers(done, own, Settings(), berlin)).isEmpty()
    }

    @Test
    fun `a default from before the task existed counts only when asked to`() {
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin))
        val task = testTask(id = 4, due = due, created = due)
        val settings = Settings(defaultReminders = listOf(60).asReminderLeads())
        assertThat(ReminderPlanner.triggers(task, null, settings, berlin)).isEmpty()
        assertThat(ReminderPlanner.triggers(task, null, settings, berlin, sinceCreated = false))
            .containsExactly(ScheduledReminder(4, due.toEpochMilliseconds() - 3_600_000L))
    }

    @Test
    fun `a task with only one date takes the defaults of the other from it (#178)`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(9, 0), berlin))
        val due = Instant.fromEpochMilliseconds(millis(date.atTime(18, 0), berlin))
        val startOnly = testTask(id = 11, start = start)
        val dueOnly = testTask(id = 12, due = due)
        val now = millis(date.atTime(0, 0), berlin)

        assertThat(ReminderPlanner.plan(listOf(startOnly), emptyMap(), Settings(defaultReminders = listOf(15).asReminderLeads()), now, berlin))
            .containsExactly(ScheduledReminder(11, millis(date.atTime(8, 45), berlin)))
        val fromStart = Settings(defaultReminders = listOf(TaskReminder(60, fromStart = true).asReminderLead()))
        assertThat(ReminderPlanner.plan(listOf(dueOnly), emptyMap(), fromStart, now, berlin))
            .containsExactly(ScheduledReminder(12, millis(date.atTime(17, 0), berlin)))
    }

    @Test
    fun `nothing rings from a start of now, whatever the store kept (#178)`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin) + 800)
        val createdInSeconds = Instant.fromEpochMilliseconds(millis(date.atTime(12, 0), berlin))
        val task = testTask(id = 13, start = start, created = createdInSeconds)
        val now = start.toEpochMilliseconds() + 60_000
        val atStart = listOf(TaskReminder(0, fromStart = true))

        assertThat(ReminderPlanner.plan(listOf(task), emptyMap(), Settings(), now, berlin)).isEmpty()
        assertThat(ReminderPlanner.plan(listOf(task), mapOf(13L to atStart), Settings(), now, berlin)).isEmpty()
        assertThat(ReminderPlanner.triggers(task, atStart, Settings(), berlin, sinceCreated = false))
            .containsExactly(ScheduledReminder(13, start.toEpochMilliseconds()))
        assertThat(ReminderPlanner.afterSave(task, null, atStart, Settings(), berlin))
            .contains(ScheduledReminder(13, start.toEpochMilliseconds()))
        val fastClock = task.copy(created = Instant.fromEpochMilliseconds(start.toEpochMilliseconds() + 600_000))
        assertThat(ReminderPlanner.plan(listOf(fastClock), mapOf(13L to atStart), Settings(), start.toEpochMilliseconds() - 60_000, berlin))
            .containsExactly(ScheduledReminder(13, start.toEpochMilliseconds()))
        val nextDay = task.copy(start = Instant.fromEpochMilliseconds(start.toEpochMilliseconds() + 86_400_000))
        assertThat(ReminderPlanner.plan(listOf(nextDay), mapOf(13L to atStart), Settings(), now, berlin))
            .containsExactly(ScheduledReminder(13, nextDay.start!!.toEpochMilliseconds()))
    }

    @Test
    fun `a start without a time on the day the task was made still rings`() {
        val created = Instant.fromEpochMilliseconds(millis(date.atTime(8, 0), berlin))
        val untimed = testTask(id = 14, start = untimedInstantOf(TaskEnd.START, date, berlin), created = created)
            .copy(due = Instant.fromEpochMilliseconds(millis(date.plusDays(2).atTime(18, 0), berlin)), untimed = TaskEnd.START)
        val allDay = testTask(id = 15, start = allDayInstantOf(date), isAllDay = true, created = created)
        val atStart = listOf(TaskReminder(0, fromStart = true))

        val plan = ReminderPlanner.plan(
            listOf(untimed, allDay),
            mapOf(14L to atStart, 15L to atStart),
            Settings(),
            created.toEpochMilliseconds(),
            berlin,
        )
        assertThat(plan).containsExactly(
            ScheduledReminder(14, millis(date.atTime(9, 0), berlin)),
            ScheduledReminder(15, millis(date.atTime(9, 0), berlin)),
        )
    }

    @Test
    fun `a default from a start of now never rang, a save's own reminder did (#106, #178)`() {
        val start = Instant.fromEpochMilliseconds(millis(date.atTime(10, 0), berlin) + 800)
        val task = testTask(id = 16, start = start, created = Instant.fromEpochMilliseconds(millis(date.atTime(10, 0), berlin)))
        val now = millis(date.atTime(12, 0), berlin)
        val atStart = Settings(defaultReminders = listOf(TaskReminder(0, fromStart = true).asReminderLead()))

        assertThat(ReminderPlanner.anyRung(task, null, atStart, berlin, now)).isFalse()
        assertThat(ReminderPlanner.anyRung(task, listOf(TaskReminder(0, fromStart = true)), atStart, berlin, now)).isTrue()
        val later = testTask(id = 17, start = Instant.fromEpochMilliseconds(millis(date.atTime(11, 0), berlin)), created = task.created)
        assertThat(ReminderPlanner.anyRung(later, null, atStart, berlin, now)).isTrue()
    }
}

