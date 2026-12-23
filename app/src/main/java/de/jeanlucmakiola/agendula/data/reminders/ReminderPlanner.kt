package de.jeanlucmakiola.agendula.data.reminders

import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.domain.AllDayReminder
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskDates
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.untimedDate
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.calendarDate
import de.jeanlucmakiola.agendula.domain.forDates
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant

/** Which alarms the scheduler wants armed, from the tasks and settings alone. */
internal object ReminderPlanner {

    const val WINDOW_MS = 30L * 24 * 60 * 60 * 1000 // 30 days

    /** How long after its trigger a missed reminder is still worth firing. */
    const val MISSED_GRACE_MS = 6L * 60 * 60 * 1000 // 6 hours

    private const val CREATED_SLACK_MS = 1_000L

    /**
     * Alarms this app will hold at once.
     *
     * Android 12+ throws at 500 per uid. Well under it, because the count is
     * per *uid* and this is not the only thing in the process that can arm
     * one — and because the alarms nearest in time are the ones that matter,
     * while the far edge of the window is re-armed by the next sync.
     */
    const val MAX_ALARMS = 400

    fun plan(
        tasks: List<Task>,
        perTask: Map<Long, List<TaskReminder>>,
        settings: Settings,
        now: Long,
        zone: ZoneId,
    ): Set<ScheduledReminder> = tasks
        // One reminder per *occurrence* and lead: a recurring series yields a row
        // per occurrence, all sharing a taskId, so this is a Set rather than a
        // taskId-keyed Map.
        .flatMap { triggers(it, perTask[it.taskId], settings, zone, now = now) }
        // The lower bound trails `now` so a reminder missed while the device was
        // off still fires once on boot instead of being silently dropped.
        .filter { it.triggerAt in (now - MISSED_GRACE_MS)..(now + WINDOW_MS) }
        // ⚠️ Bounded, soonest first: Android 12+ throws at 500 concurrent exact
        // alarms per app. What falls off is the far edge of the window, which the
        // next sync arms as it comes closer.
        .sortedBy { it.triggerAt }
        .take(MAX_ALARMS)
        .toSet()

    /**
     * When a reminder [leadMinutes] before the end [fromStart] picks (see
     * [TaskDates.reminderEnd]) fires. An end without a time beside a timed one
     * counts back from the all-day reminder time of its date, read in the
     * task's zone, not from the first or last second it is stored as (#101).
     */
    fun ringsAt(dates: TaskDates, fromStart: Boolean, leadMinutes: Int, allDayMinuteOfDay: Int, zone: ZoneId): Long {
        val anchor = checkNotNull(dates.valueOf(dates.reminderEnd(fromStart))) { "A reminder needs a date" }
        if (!dates.countsFromUntimed(fromStart)) return triggerAt(anchor, dates.isAllDay, leadMinutes, allDayMinuteOfDay, zone)
        val date = anchor.untimedDate(dates.timeZone, zone)
        return atMinuteOfDay(date, allDayMinuteOfDay, zone) - leadMinutes.coerceAtLeast(0) * 60_000L
    }

    /**
     * Every reminder of [task] not yet dismissed, past ones included: [own] if it
     * has reminders of its own, else its list's or the app's default — of which
     * [sinceCreated] keeps only those after the task was created, and with
     * [now], none due by then from a start no later than that.
     */
    fun triggers(
        task: Task,
        own: List<TaskReminder>?,
        settings: Settings,
        zone: ZoneId,
        sinceCreated: Boolean = true,
        now: Long? = null,
    ): List<ScheduledReminder> {
        if (task.isClosed || (task.due == null && task.start == null)) return emptyList()
        // Reminders set on the task itself win — every one of them;
        // otherwise the task's list may override the global lead, or opt
        // out entirely (override = null). All-day tasks have their own
        // day-scale defaults.
        //
        // ⚠️ Present-but-empty is "none", not "the default": the store's
        // answer for a task whose alarms another client turned off. A
        // default here would keep ringing for what the user switched off.
        // A default counts from a date the task has, or from its one date when
        // no default does (#178); its own reminders stand in each date for the
        // other when the task lacks it.
        val reminders = own ?: defaultsFor(task, settings)
        val created = task.created?.toEpochMilliseconds()
        val dates = task.dates
        return reminders.mapNotNull { reminder ->
            val anchor = dates.valueOf(dates.reminderEnd(reminder.fromStart))!!
            val trigger = ringsAt(dates, reminder.fromStart, reminder.minutesBefore, settings.allDayReminderMinuteOfDay, zone)
            // A default never rings for a moment before the task existed:
            // that is a task saved after its default had passed, not a
            // reminder missed while the device was off.
            if (sinceCreated && own == null && created != null && trigger < created) return@mapNotNull null
            // Nor, late, does any from a start the task was created at or
            // after, its own included: a start of "now" (#178). Whether one
            // rings on save is up to #106. One still ahead stays, in case
            // [created] is another client's clock running fast.
            if (sinceCreated && created != null && now != null && trigger <= now && startsByCreation(dates, reminder.fromStart, created)) {
                return@mapNotNull null
            }
            // Dismissed on another client already: firing it here within
            // the missed-reminder grace would ring for something done with.
            //
            // ⚠️ An all-day reminder without a time of its own is compared
            // from the start of its day, not from this device's time of
            // day: other clients ring it at midnight, or at their own hour,
            // so a dismissal at 07:00 must still silence the 09:00 this
            // device would ring it at.
            // Likewise one from a date without a time, which others ring as stored.
            val earliest = when {
                task.isAllDay && reminder.allDay.minuteOfDay == null ->
                    triggerAt(anchor, true, reminder.minutesBefore, 0, zone)
                dates.countsFromUntimed(reminder.fromStart) ->
                    minOf(trigger, triggerAt(anchor, false, reminder.minutesBefore, 0, zone))
                else -> trigger
            }
            val acknowledged = reminder.acknowledgedAt?.let { earliest <= it.toEpochMilliseconds() } == true
            if (acknowledged) return@mapNotNull null
            ScheduledReminder(
                taskId = task.taskId,
                triggerAt = trigger,
                occurrenceStart = task.occurrenceStart?.toEpochMilliseconds() ?: ScheduledReminder.NO_OCCURRENCE,
            )
        }
    }

    /**
     * Whether a reminder [fromStart] counts from a timed start no later than
     * [created], give or take [CREATED_SLACK_MS] for one stored in whole seconds.
     */
    private fun startsByCreation(dates: TaskDates, fromStart: Boolean, created: Long): Boolean {
        if (dates.reminderEnd(fromStart) != TaskEnd.START || !dates.hasTime(TaskEnd.START)) return false
        val start = dates.start ?: return false
        return start.toEpochMilliseconds() <= created + CREATED_SLACK_MS
    }

    /** The list's or the app's default reminders for [task], of the dates it has. */
    private fun defaultsFor(task: Task, settings: Settings): List<TaskReminder> =
        settings.defaultRemindersFor(task.listId, task.isAllDay).forDates(task.start != null, task.due != null)

    /**
     * [task]'s reminders once saved: its [own], with defaults older than the
     * task, and the [pastDefaults] the save left out of them. With [startsNow]
     * (see [de.jeanlucmakiola.agendula.domain.TaskForm.startsNow]) no default
     * counts from the start.
     */
    fun afterSave(
        task: Task,
        own: List<TaskReminder>?,
        pastDefaults: List<TaskReminder>,
        settings: Settings,
        zone: ZoneId,
        startsNow: Boolean = false,
    ): Set<ScheduledReminder> {
        val kept = own ?: defaultsFor(task, settings).filterNot { startsNow && it.fromStart }
        return triggers(task, kept + pastDefaults, settings, zone, sinceCreated = false).toSet()
    }

    /**
     * Whether a reminder of [task] has rung by [now], as far as a save can tell
     * (#106): any of [own], which a save rang if the planner did not; else a
     * default the planner rang.
     */
    fun anyRung(task: Task, own: List<TaskReminder>?, settings: Settings, zone: ZoneId, now: Long): Boolean =
        triggers(task, own, settings, zone, sinceCreated = own == null, now = now).any { it.triggerAt <= now }

    /**
     * The reminders a save just put at or before [now] (#106): those of [after]
     * that [before], the task as it was, did not have already.
     */
    fun pastOnSave(before: Collection<ScheduledReminder>, after: Collection<ScheduledReminder>, now: Long): Set<ScheduledReminder> =
        after.filterTo(HashSet()) { it.triggerAt <= now } - before.toSet()

    /**
     * When a reminder [leadMinutes] before [anchor] fires.
     *
     * ⚠️ An all-day anchor is UTC midnight of its date (see `AllDayTime.kt`), a
     * storage convention and not a moment — firing off it rang at 02:00 in
     * Berlin and the evening before in New York. It is read as its calendar
     * date instead, and the lead as [TaskReminder.allDay]: whole days ring at
     * [allDayMinuteOfDay] local time, anything else at the time it names.
     */
    fun triggerAt(
        anchor: Instant,
        allDay: Boolean,
        leadMinutes: Int,
        allDayMinuteOfDay: Int,
        zone: ZoneId,
    ): Long {
        if (!allDay) return anchor.toEpochMilliseconds() - leadMinutes.coerceAtLeast(0) * 60_000L
        val (days, minuteOfDay) = AllDayReminder.of(leadMinutes)
        return atMinuteOfDay(anchor.calendarDate(allDay = true).minusDays(days.toLong()), minuteOfDay ?: allDayMinuteOfDay, zone)
    }

    private fun atMinuteOfDay(date: LocalDate, minuteOfDay: Int, zone: ZoneId): Long =
        date.atTime(LocalTime.of(minuteOfDay / 60 % 24, minuteOfDay % 60)).atZone(zone).toInstant().toEpochMilli()
}
