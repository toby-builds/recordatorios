package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.allDayInstantOf
import de.jeanlucmakiola.agendula.domain.testTask
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import de.jeanlucmakiola.agendula.domain.asReminderLead
import de.jeanlucmakiola.floret.reminders.asReminderLeads
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class StoredRemindersTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-10-01T10:00:00Z")
    private val dayBeforeStart = TaskReminder(1_440, fromStart = true)
    private val dayBeforeDue = TaskReminder(1_440)
    private val hourBeforeDue = TaskReminder(60)
    private val settings = Settings(
        defaultReminders = listOf(dayBeforeStart, dayBeforeDue, hourBeforeDue).map { it.asReminderLead() },
    )

    private fun stored(form: TaskForm, current: de.jeanlucmakiola.agendula.domain.Task? = null, with: Settings = settings) =
        StoredReminders.of(form, current, with, now.toEpochMilliseconds(), zone)

    @Test
    fun `an end without a time is past or not by the time it rings at, not the one it is stored at`() {
        val today = LocalDate.of(2026, 10, 1)
        val withTimes = Settings(
            defaultReminders = listOf(TaskReminder(60), TaskReminder(0, fromStart = true)).map { it.asReminderLead() },
            allDayReminderMinuteOfDay = 13 * 60,
        )
        val untimedDue = TaskForm(
            title = "t", listId = 1, start = now - 1.hours,
            due = untimedInstantOf(TaskEnd.DUE, today, zone), untimed = TaskEnd.DUE,
        )
        val untimedStart = TaskForm(
            title = "t", listId = 1, start = untimedInstantOf(TaskEnd.START, today, zone),
            due = now + 5.days, untimed = TaskEnd.START,
        )
        assertThat(stored(untimedDue, with = withTimes.copy(allDayReminderMinuteOfDay = 9 * 60))).isEmpty()
        assertThat(stored(untimedStart, with = withTimes)).contains(TaskReminder(0, fromStart = true))
    }

    @Test
    fun `an untouched untimed end from another zone does not count as moved`() {
        val day = LocalDate.of(2026, 9, 3)
        val current = testTask(id = 1, start = now - 30.days, due = untimedInstantOf(TaskEnd.DUE, day, ZoneId.of("America/New_York")))
            .copy(untimed = TaskEnd.DUE, timeZone = "America/New_York")
        val own = TaskReminder(0, fromStart = true)
        val form = TaskForm(
            title = "t", listId = 1, start = current.start, due = current.formValueOf(TaskEnd.DUE),
            untimed = TaskEnd.DUE, reminders = listOf(own),
        )
        assertThat(stored(form, current)).containsExactly(own)
    }

    @Test
    fun `a new task takes the defaults for the dates it has`() {
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days)
        assertThat(stored(form)).containsExactly(dayBeforeStart, dayBeforeDue, hourBeforeDue)
        assertThat(stored(form.copy(start = null))).containsExactly(dayBeforeDue, hourBeforeDue)
        assertThat(stored(form.copy(due = null))).containsExactly(dayBeforeStart)
    }

    @Test
    fun `a default already past when the task gets it is left out`() {
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days)
        assertThat(stored(form)).containsExactly(dayBeforeDue, hourBeforeDue)
    }

    @Test
    fun `the defaults left out as past are the ones a save rings`() {
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days)
        assertThat(pastDefaults(form)).containsExactly(dayBeforeStart)
        assertThat(pastDefaults(form.copy(rrule = "FREQ=DAILY"))).isEmpty()
    }

    @Test
    fun `the past defaults follow the ones a save stores`() {
        val current = testTask(due = now + 1.hours)
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 1.hours)
        assertThat(stored(form, current)).containsExactly(hourBeforeDue)
        assertThat(pastDefaults(form, current)).containsExactly(dayBeforeStart, dayBeforeDue)
    }

    @Test
    fun `a save rings no past default the stored ones would not take`() {
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days, reminders = listOf(dayBeforeDue))
        assertThat(pastDefaults(form)).isEmpty()
        val current = testTask(due = now + 5.days)
        val cleared = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days, remindersChosen = true)
        assertThat(pastDefaults(cleared, current)).isEmpty()
        val named = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days, reminders = listOf(TaskReminder(0, fromStart = true)))
        assertThat(pastDefaults(named, current)).isEmpty()
    }

    @Test
    fun `a form from the editor rings the defaults it noted as past`() {
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days)
        val past = StoredReminders.leftOutAsPast(form, null, null, false, settings, now.toEpochMilliseconds(), zone)
        assertThat(past).containsExactly(dayBeforeStart)
        val chosen = form.copy(reminders = listOf(dayBeforeDue, hourBeforeDue), remindersChosen = true)
        assertThat(pastDefaults(chosen.copy(pastReminders = past))).containsExactly(dayBeforeStart)
        assertThat(pastDefaults(chosen)).isEmpty()
    }

    @Test
    fun `a default start of now rings no default from it on save (#106, #107)`() {
        val atStart = TaskReminder(0, fromStart = true)
        val withStart = Settings(defaultReminders = listOf(atStart, hourBeforeDue).map { it.asReminderLead() })
        val opened = now - 2.hours
        val form = TaskForm(title = "t", listId = 1, start = opened, startsNow = true)
        assertThat(StoredReminders.pastDefaults(form, null, withStart, now.toEpochMilliseconds(), zone)).isEmpty()
        val noted = form.copy(reminders = emptyList(), remindersChosen = true, pastReminders = listOf(atStart))
        assertThat(StoredReminders.pastDefaults(noted, null, withStart, now.toEpochMilliseconds(), zone)).isEmpty()
        assertThat(StoredReminders.pastDefaults(form.copy(startsNow = false), null, withStart, now.toEpochMilliseconds(), zone))
            .containsExactly(atStart)
        val alsoDue = form.copy(due = now - 1.hours)
        assertThat(StoredReminders.pastDefaults(alsoDue, null, withStart, now.toEpochMilliseconds(), zone))
            .containsExactly(hourBeforeDue)
    }

    @Test
    fun `a default start of now rings its defaults on an editor save when asked to (#208)`() {
        val atStart = TaskReminder(0, fromStart = true)
        val atDue = TaskReminder(0)
        val ringing = Settings(
            defaultReminders = listOf(atStart, atDue).map { it.asReminderLead() },
            remindPastOnSave = true,
        )
        val millis = now.toEpochMilliseconds()
        val form = TaskForm(title = "t", listId = 1, start = now - 30.seconds, due = now + 5.days, startsNow = true)
        val save = StoredReminders.forSave(form, null, ringing, millis, zone)
        assertThat(save.reminders).containsExactly(atDue)
        // A quick add never had the start in view, so it stays quiet (#178).
        assertThat(save.pastDefaults).isEmpty()
        val defaulted = StoredReminders.defaulted(form, null, null, false, ringing, millis, zone)
        assertThat(defaulted.reminders).containsExactly(atDue)
        assertThat(defaulted.past).containsExactly(atStart)
        val noted = form.copy(reminders = defaulted.reminders, remindersChosen = true, pastReminders = defaulted.past)
        assertThat(StoredReminders.forSave(noted, null, ringing, millis, zone).pastDefaults).containsExactly(atStart)
        val silent = ringing.copy(remindPastOnSave = false)
        assertThat(StoredReminders.forSave(form, null, silent, millis, zone).pastDefaults).isEmpty()
        assertThat(StoredReminders.forSave(noted, null, silent, millis, zone).pastDefaults).isEmpty()
    }

    @Test
    fun `a quick task with a default start of now says so`() {
        val quick = Settings(defaultStartDate = de.jeanlucmakiola.agendula.domain.DefaultStartDate.TODAY).quickTask("t", 1, now = now)
        assertThat(quick.start).isEqualTo(now)
        assertThat(quick.startsNow).isTrue()
    }

    private fun pastDefaults(form: TaskForm, current: de.jeanlucmakiola.agendula.domain.Task? = null) =
        StoredReminders.pastDefaults(form, current, settings, now.toEpochMilliseconds(), zone)

    @Test
    fun `a recurring task keeps it for the occurrences to come`() {
        val form = TaskForm(title = "t", listId = 1, start = now, due = now + 5.days, rrule = "FREQ=DAILY")
        assertThat(stored(form)).containsExactly(dayBeforeStart, dayBeforeDue, hourBeforeDue)
    }

    private fun switched(reminders: List<TaskReminder>, form: TaskForm, with: Settings = settings) =
        StoredReminders.switched(reminders, form, with, now.toEpochMilliseconds(), zone)

    @Test
    fun `a date the task gains brings its defaults`() {
        val current = testTask(start = now + 2.days)
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days, reminders = listOf(dayBeforeStart))
        assertThat(stored(form, current)).containsExactly(dayBeforeStart, dayBeforeDue, hourBeforeDue)
        val due = testTask(due = now + 5.days)
        assertThat(stored(form.copy(reminders = listOf(hourBeforeDue)), due)).containsExactly(hourBeforeDue, dayBeforeStart)
    }

    private fun moved(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        wasAllDay: Boolean = form.isAllDay,
        at: ZoneId = zone,
    ) = StoredReminders.withDefaults(form, start, due, wasAllDay, settings, now.toEpochMilliseconds(), at)

    @Test
    fun `a date moved after its defaults rang brings them`() {
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days, reminders = listOf(hourBeforeDue))
        assertThat(moved(form, start = now, due = now + 5.days)).containsExactly(hourBeforeDue, dayBeforeStart)
        // Its date still ahead, but the lead already past.
        assertThat(moved(form, start = now + 2.hours, due = now + 5.days)).containsExactly(hourBeforeDue, dayBeforeStart)
    }

    @Test
    fun `a moved due brings its defaults the same way`() {
        val ownStart = TaskReminder(0, fromStart = true)
        val form = TaskForm(title = "t", listId = 1, start = now - 3.days, due = now + 5.days, reminders = listOf(ownStart))
        assertThat(moved(form, start = now - 3.days, due = now)).containsExactly(ownStart, dayBeforeDue, hourBeforeDue)
    }

    @Test
    fun `a moved date keeps the form when its defaults had not rung or are named`() {
        val form = TaskForm(title = "t", listId = 1, start = now + 3.days, due = now + 5.days, reminders = listOf(hourBeforeDue))
        assertThat(moved(form, start = now + 2.days, due = now + 5.days)).containsExactly(hourBeforeDue)
        val ownStart = TaskReminder(30, fromStart = true)
        assertThat(moved(form.copy(reminders = listOf(ownStart)), start = now, due = now + 5.days)).containsExactly(ownStart)
    }

    @Test
    fun `a task without reminders of its own keeps none when a past date moves`() {
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days)
        assertThat(moved(form, start = now, due = now + 5.days)).isEmpty()
        assertThat(moved(form.copy(rrule = "FREQ=DAILY", reminders = listOf(hourBeforeDue)), start = now, due = now + 5.days))
            .containsExactly(hourBeforeDue)
    }

    @Test
    fun `turning all-day without moving the date is not a move`() {
        val form = TaskForm(
            title = "t",
            listId = 1,
            start = allDayInstantOf(LocalDate.of(2026, 10, 1)),
            due = allDayInstantOf(LocalDate.of(2026, 10, 6)),
            isAllDay = true,
            reminders = listOf(TaskReminder(1_440)),
        )
        assertThat(moved(form, start = now, due = now + 5.days, wasAllDay = false)).containsExactly(TaskReminder(1_440))
    }

    @Test
    fun `an all-day date is past by its own calendar, not by UTC midnight`() {
        val ownStart = TaskReminder(0, fromStart = true)
        val newYork = ZoneId.of("America/New_York")
        // 20:00 on Sep 30 in New York: Oct 1 has not begun there.
        val form = TaskForm(
            title = "t",
            listId = 1,
            start = allDayInstantOf(LocalDate.of(2026, 9, 28)),
            due = allDayInstantOf(LocalDate.of(2026, 10, 2)),
            isAllDay = true,
            reminders = listOf(ownStart),
        )
        val due = allDayInstantOf(LocalDate.of(2026, 10, 1))
        assertThat(
            StoredReminders.withDefaults(form, form.start, due, true, settings, Instant.parse("2026-10-01T00:00:00Z").toEpochMilliseconds(), newYork),
        ).containsExactly(ownStart)
    }

    @Test
    fun `a gained date the form already counts from keeps the form`() {
        val current = testTask(start = now + 2.days)
        val ownDue = TaskReminder(30)
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days, reminders = listOf(ownDue))
        assertThat(stored(form, current)).containsExactly(ownDue)
    }

    @Test
    fun `reminders the editor chose are stored as they are`() {
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, due = now + 5.days, remindersChosen = true)
        assertThat(stored(form)).isEmpty()
        assertThat(stored(form.copy(reminders = listOf(hourBeforeDue)), testTask(due = now + 5.days)))
            .containsExactly(hourBeforeDue)
    }

    @Test
    fun `an edit that keeps its dates keeps the form`() {
        val current = testTask(due = now + 5.days)
        val form = TaskForm(title = "t", listId = 1, due = now + 6.days)
        assertThat(stored(form, current)).isEmpty()
    }

    @Test
    fun `a default from before anchors existed swaps when the task turns all-day`() {
        val legacy = Settings(defaultReminders = listOf(15).asReminderLeads(), defaultAllDayReminders = listOf(0).asReminderLeads())
        val due = allDayInstantOf(LocalDate.of(2026, 10, 3))
        val form = TaskForm(title = "t", listId = 1, due = due, isAllDay = true)
        assertThat(switched(listOf(TaskReminder(15)), form, legacy)).containsExactly(TaskReminder(0))
    }

    @Test
    fun `a whole-day default from before #189 swaps for the timed ones when the task leaves all-day`() {
        val timed = Settings(
            defaultReminders = listOf(15).asReminderLeads(),
            defaultAllDayReminders = listOf(TaskReminder.allDay(0, 9 * 60).asReminderLead()),
            allDayReminderMinuteOfDay = 9 * 60,
        )
        val form = TaskForm(title = "t", listId = 1, due = now + 3.days)
        assertThat(switched(listOf(TaskReminder(0)), form, timed)).containsExactly(TaskReminder(15))
    }

    @Test
    fun `only the whole default swaps`() {
        val due = allDayInstantOf(LocalDate.of(2026, 10, 3))
        val form = TaskForm(title = "t", listId = 1, due = due, isAllDay = true)
        assertThat(switched(listOf(dayBeforeDue), form)).containsExactly(dayBeforeDue)
    }

    @Test
    fun `a reminder of its own turns into whole days on an all-day task`() {
        val due = allDayInstantOf(LocalDate.of(2026, 10, 3))
        val form = TaskForm(title = "t", listId = 1, due = due, isAllDay = true)
        assertThat(switched(listOf(TaskReminder(20 * 60)), form)).containsExactly(TaskReminder(1_440))
    }

    @Test
    fun `a time of day is dropped when the task turns timed`() {
        val form = TaskForm(title = "t", listId = 1, due = now + 2.days + 3.hours)
        val ownTime = TaskReminder.allDay(0, 17 * 60)
        assertThat(switched(listOf(ownTime, TaskReminder(2_880)), form)).containsExactly(TaskReminder(2_880))
        assertThat(switched(listOf(ownTime), form)).containsExactly(dayBeforeDue, hourBeforeDue)
    }

    @Test
    fun `a task with only a start takes the due defaults from its start (#178)`() {
        val dueDefault = Settings()
        val startOnly = TaskForm(title = "t", listId = 1, start = now + 2.hours)
        assertThat(stored(startOnly, with = dueDefault)).containsExactly(TaskReminder(0, fromStart = true))
        assertThat(stored(startOnly, testTask(), with = dueDefault)).containsExactly(TaskReminder(0, fromStart = true))
        val startDefault = Settings(defaultReminders = listOf(TaskReminder(30, fromStart = true).asReminderLead()))
        val dueOnly = TaskForm(title = "t", listId = 1, due = now + 2.hours)
        assertThat(stored(dueOnly, with = startDefault)).containsExactly(TaskReminder(30))
    }

    @Test
    fun `a start of now takes no due default from it (#178)`() {
        val form = TaskForm(title = "t", listId = 1, start = now - 2.hours, startsNow = true)
        assertThat(stored(form, with = Settings())).isEmpty()
        assertThat(StoredReminders.pastDefaults(form, null, Settings(), now.toEpochMilliseconds(), zone)).isEmpty()
        assertThat(stored(form.copy(start = now), with = Settings())).isEmpty()
        assertThat(StoredReminders.leftOutAsPast(form, null, null, false, Settings(), now.toEpochMilliseconds(), zone))
            .containsExactly(TaskReminder(0, fromStart = true))
    }

    @Test
    fun `a due swapped for a start keeps the reminder that now counts from it`() {
        val current = testTask(due = now + 5.days)
        val form = TaskForm(title = "t", listId = 1, start = now + 2.days, reminders = listOf(TaskReminder(0)))
        assertThat(stored(form, current, with = Settings())).containsExactly(TaskReminder(0))
    }

    @Test
    fun `a start-only default swaps when the task turns all-day`() {
        val legacy = Settings(defaultReminders = listOf(15).asReminderLeads(), defaultAllDayReminders = listOf(1_440).asReminderLeads())
        val start = allDayInstantOf(LocalDate.of(2026, 10, 3))
        val form = TaskForm(title = "t", listId = 1, start = start, isAllDay = true)
        assertThat(switched(listOf(TaskReminder(15, fromStart = true)), form, legacy))
            .containsExactly(TaskReminder(1_440, fromStart = true))
    }
}
