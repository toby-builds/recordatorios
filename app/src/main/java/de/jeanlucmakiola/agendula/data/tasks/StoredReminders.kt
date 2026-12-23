package de.jeanlucmakiola.agendula.data.tasks

import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.reminders.ReminderPlanner
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.allDayRing
import de.jeanlucmakiola.agendula.domain.TaskDates
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.calendarDate
import de.jeanlucmakiola.agendula.domain.forDates
import java.time.ZoneId
import kotlin.time.Instant

internal object StoredReminders {

    /**
     * The reminders to store for [form], given the task as it was.
     *
     * A date the task gets in this write brings the list's or the app's
     * default for it *as the task's own reminders*. The default is this
     * device's setting, which nothing else can see; stored on the task, it
     * travels with it to the server and fires on every client. The cost is
     * tasks.org's: changing the default later does not reach the tasks that
     * already have it.
     *
     * A task getting its first date takes the defaults only when the form
     * names no reminder; one that already had a date takes those of the new
     * date that no reminder of the form counts from, and those of a date
     * whose defaults had all rung when it moved — see [revived]. Otherwise the form is
     * kept, so an edit that clears every reminder means "use the default
     * here" as before.
     *
     * The form's reminders are already of its kind, timed or all-day — see
     * [switched]. Reminders the editor [chose][TaskForm.remindersChosen] are
     * kept as they are: it showed these defaults already.
     */
    fun of(form: TaskForm, current: Task?, settings: Settings, now: Long, zone: ZoneId): List<TaskReminder> =
        forSave(form, current, settings, now, zone).reminders

    /** [of] and [pastDefaults] for one save, from one reading of the defaults. */
    fun forSave(form: TaskForm, current: Task?, settings: Settings, now: Long, zone: ZoneId): ForSave {
        val past = if (form.remindersChosen) {
            ForSave(form.reminders.map { it.lead }.distinct(), form.pastReminders)
        } else {
            // In the frame the form holds them in, so an untouched untimed end does not read as moved.
            val defaulted = defaulted(
                form,
                current?.formValueOf(TaskEnd.START),
                current?.formValueOf(TaskEnd.DUE),
                current?.isAllDay ?: form.isAllDay,
                settings,
                now,
                zone,
                current?.untimed,
            )
            ForSave(defaulted.reminders, defaulted.past)
        }
        // Only from the editor, where the start was in view: a quick add stays quiet (#178, #208).
        if (settings.ringsPastOnSave && form.remindersChosen) return past
        return past.copy(pastDefaults = past.pastDefaults.filterNot { form.startsNow && it.fromStart })
    }

    /** See [forSave]. */
    data class ForSave(val reminders: List<TaskReminder>, val pastDefaults: List<TaskReminder>)

    /** [of] for a task whose dates were [start] and [due], whatever the form chose. */
    fun withDefaults(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        wasAllDay: Boolean,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        wasUntimed: TaskEnd? = null,
    ): List<TaskReminder> = defaulted(form, start, due, wasAllDay, settings, now, zone, wasUntimed).reminders

    /** The defaults [withDefaults] leaves out of [form] as already past. */
    fun leftOutAsPast(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        wasAllDay: Boolean,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        wasUntimed: TaskEnd? = null,
    ): List<TaskReminder> = defaulted(form, start, due, wasAllDay, settings, now, zone, wasUntimed).past

    /**
     * What the defaults make of [form] for a task whose dates were [start] and
     * [due]: [withDefaults], [leftOutAsPast], and whether any defaults applied
     * ([freshAnchors] not empty), from one reading.
     */
    fun defaulted(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        wasAllDay: Boolean,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        wasUntimed: TaskEnd? = null,
    ): Defaulted {
        val fresh = freshAnchors(form, start, due, wasAllDay, settings, now, zone, wasUntimed)
        val reminders = withDefaults(form, start, due, fresh, settings, now, zone, keepPast = false)
        val all = withDefaults(form, start, due, fresh, settings, now, zone, keepPast = true)
        return Defaulted(reminders, all - reminders.toSet(), applied = fresh.isNotEmpty())
    }

    /** See [defaulted]. */
    data class Defaulted(val reminders: List<TaskReminder>, val past: List<TaskReminder>, val applied: Boolean)

    /**
     * The defaults [of] leaves out of [form] as already past, for a save to ring
     * at once instead (#106): those the editor noted, or for a form it did not
     * choose, the ones [withDefaults] leaves out. Those from a start of
     * [now][TaskForm.startsNow] only with [Settings.ringsPastOnSave], from the editor (#208).
     */
    fun pastDefaults(form: TaskForm, current: Task?, settings: Settings, now: Long, zone: ZoneId): List<TaskReminder> =
        forSave(form, current, settings, now, zone).pastDefaults

    private fun withDefaults(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        fresh: Set<Boolean>,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        keepPast: Boolean,
    ): List<TaskReminder> {
        val wanted = form.reminders.map { it.lead }.distinct()
        if (fresh.isEmpty()) return wanted
        val defaults = defaultsFor(form, settings, now, zone, keepPast)
        if (anchorsOf(start, due).isEmpty() || wanted.isEmpty()) return wanted.ifEmpty { defaults }
        val named = namedEnds(form, wanted)
        return wanted + defaults.filter { it.fromStart in fresh && it.fromStart !in named }
    }

    /**
     * The dates whose defaults [withDefaults] brings in, as [TaskReminder.fromStart]:
     * those the task gains, and those [revived]. Empty = the defaults play no part.
     */
    fun freshAnchors(
        form: TaskForm,
        start: Instant?,
        due: Instant?,
        wasAllDay: Boolean,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        wasUntimed: TaskEnd? = null,
    ): Set<Boolean> {
        val wanted = form.reminders.map { it.lead }.distinct()
        val gained = anchorsOf(form.start, form.due) - anchorsOf(start, due)
        val was = TaskDates(start, due, wasAllDay, wasUntimed)
        return gained + revived(form, was, wanted, settings, now, zone)
    }

    /**
     * [reminders] for [form] once it has switched between timed and all-day.
     * Reminders that are exactly the old kind's default become the new kind's;
     * the rest keep what still means something: whole days, rounded to them on
     * an all-day task.
     */
    fun switched(
        reminders: List<TaskReminder>,
        form: TaskForm,
        settings: Settings,
        now: Long,
        zone: ZoneId,
    ): List<TaskReminder> {
        if (reminders.isEmpty()) return reminders
        return keptAcrossSwitch(reminders, form, settings) ?: defaultsFor(form, settings, now, zone)
    }

    /** What [switched] keeps of [reminders], or null when it swaps in the new kind's defaults. */
    fun keptAcrossSwitch(reminders: List<TaskReminder>, form: TaskForm, settings: Settings): List<TaskReminder>? {
        val oldDefaults = settings.defaultRemindersFor(form.listId, !form.isAllDay)
        val ofItsDates = oldDefaults.forDates(form.start != null, form.due != null)
        // Leaving all-day, a default saved before it named its time (#189) still counts as one.
        fun rings(of: List<TaskReminder>): Set<Any> =
            if (form.isAllDay) of.toSet() else of.mapTo(HashSet()) { it.allDayRing(settings.allDayReminderMinuteOfDay) }
        if (rings(reminders).let { it == rings(oldDefaults) || it == rings(ofItsDates) }) return null
        val kept = if (form.isAllDay) {
            reminders.map { it.inWholeDays() }
        } else {
            reminders.filter { it.allDay.minuteOfDay == null }
        }
        return kept.distinct().ifEmpty { null }
    }

    /**
     * The dates of a one-off task that moved after every default of theirs
     * had rung: a task saved then was left without them as past (#121), so
     * the new date brings them like a date the task gains. Only on a task
     * with reminders of its own and none from that date — no reminders at
     * all is the planner's default or turned off, and either holds.
     */
    private fun revived(
        form: TaskForm,
        was: TaskDates,
        wanted: List<TaskReminder>,
        settings: Settings,
        now: Long,
        zone: ZoneId,
    ): Set<Boolean> {
        if (form.rrule != null || wanted.isEmpty()) return emptySet()
        val named = namedEnds(form, wanted)
        val defaults = settings.defaultRemindersFor(form.listId, was.isAllDay).forDates(was.start != null, was.due != null)
        fun revived(fromStart: Boolean, before: Instant?, isNow: Instant?): Boolean {
            if (before == null || isNow == null || fromStart in named) return false
            val moved = if (was.isAllDay == form.isAllDay) {
                isNow != before
            } else {
                isNow.calendarDate(form.isAllDay, zone) != before.calendarDate(was.isAllDay, zone)
            }
            val leads = defaults.filter { it.fromStart == fromStart }
            return moved && leads.isNotEmpty() && leads.all {
                ReminderPlanner.ringsAt(was, fromStart, it.minutesBefore, settings.allDayReminderMinuteOfDay, zone) < now
            }
        }
        return setOfNotNull(
            true.takeIf { revived(true, was.start, form.start) },
            false.takeIf { revived(false, was.due, form.due) },
        )
    }

    /** The dates a reminder can count from, as [TaskReminder.fromStart]. */
    private fun anchorsOf(start: Any?, due: Any?): Set<Boolean> =
        setOfNotNull(true.takeIf { start != null }, false.takeIf { due != null })

    /** The dates [wanted] count from on [form], as [TaskReminder.fromStart]. */
    private fun namedEnds(form: TaskForm, wanted: List<TaskReminder>): Set<Boolean> {
        val dates = TaskDates(form.start, form.due, form.isAllDay)
        return wanted.map { dates.reminderEnd(it.fromStart) == TaskEnd.START }.toSet()
    }

    /**
     * The defaults [form] takes, of the dates it has (see [forDates]). A one-off
     * task leaves out what is already past and any from a start of
     * [now][TaskForm.startsNow], which would ring at once; with [keepPast] the
     * latter stay, as past.
     */
    private fun defaultsFor(
        form: TaskForm,
        settings: Settings,
        now: Long,
        zone: ZoneId,
        keepPast: Boolean = false,
    ): List<TaskReminder> =
        settings.defaultRemindersFor(form.listId, form.isAllDay)
            .forDates(form.start != null, form.due != null)
            .filter { reminder ->
                if (!keepPast && form.startsNow && reminder.fromStart && form.rrule == null) return@filter false
                keepPast || form.rrule != null || ReminderPlanner.ringsAt(
                    TaskDates(form.start, form.due, form.isAllDay, form.untimed),
                    reminder.fromStart,
                    reminder.minutesBefore,
                    settings.allDayReminderMinuteOfDay,
                    zone,
                ) >= now
            }
}
