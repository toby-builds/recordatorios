package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.time.Instant

/** The due date a new task starts with, counted from the day it is created. */
enum class DefaultDueDate {
    NONE, TODAY, TOMORROW, DAY_AFTER_TOMORROW, NEXT_WEEK, NEXT_MONTH;

    fun dateFrom(today: LocalDate): LocalDate? = when (this) {
        NONE -> null
        TODAY -> today
        TOMORROW -> today.plusDays(1)
        DAY_AFTER_TOMORROW -> today.plusDays(2)
        NEXT_WEEK -> today.plusWeeks(1)
        NEXT_MONTH -> today.plusMonths(1)
    }
}

/** The start date a new task starts with; all but [NONE] and [TODAY] need a due date. */
enum class DefaultStartDate {
    NONE, TODAY, DUE_DATE, DAY_BEFORE_DUE, WEEK_BEFORE_DUE;

    val needsDue: Boolean get() = this != NONE && this != TODAY

    /** The start for a task due on [due], kept between [today] and [due]. */
    fun dateFor(due: LocalDate, today: LocalDate): LocalDate? = when (this) {
        NONE -> null
        TODAY -> today
        DUE_DATE -> due
        DAY_BEFORE_DUE -> due.minusDays(1)
        WEEK_BEFORE_DUE -> due.minusWeeks(1)
    }?.let { minOf(maxOf(it, today), due) }
}

/** A new task's dates; whole-day defaults make it all-day once it has a due date. */
data class NewTaskDates(val start: Instant?, val due: Instant?, val isAllDay: Boolean)

/**
 * The dates a new task opens with, given its [dueDate] (a preset or the default)
 * and the default [start]. Without a due date only [DefaultStartDate.TODAY]
 * applies, as a timed start at [now].
 */
fun datesForDue(dueDate: LocalDate?, start: DefaultStartDate, today: LocalDate, now: Instant): NewTaskDates {
    if (dueDate == null) {
        return NewTaskDates(start = now.takeIf { start == DefaultStartDate.TODAY }, due = null, isAllDay = false)
    }
    val startDate = start.dateFor(dueDate, today)
    return NewTaskDates(start = startDate?.let(::allDayInstantOf), due = allDayInstantOf(dueDate), isAllDay = true)
}

/**
 * The dates a new task due at [time] on [dueDate] opens with: the default [start]
 * goes along at that time, a start of today being [now]. The start is never
 * before now nor after the due; a due already past wins, and the start is the due.
 */
fun datesForTimedDue(
    dueDate: LocalDate,
    time: LocalTime,
    start: DefaultStartDate,
    today: LocalDate,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): NewTaskDates {
    fun at(date: LocalDate) = Instant.fromEpochSeconds(LocalDateTime.of(date, time).atZone(zone).toEpochSecond())
    val due = at(dueDate)
    val startAt = when (start) {
        DefaultStartDate.NONE -> null
        DefaultStartDate.TODAY -> now
        else -> start.dateFor(dueDate, today)?.let(::at)
    }
    // A start counted back to today at the due's time may be past already; it starts now then.
    return NewTaskDates(start = startAt?.let { minOf(maxOf(it, now), due) }, due = due, isAllDay = false)
}

/**
 * The dates of a task typed as a range (`@14-15`): it starts on [date] at
 * [start] and is due at [end], the next day when [end] is not after [start].
 */
fun datesForTimedRange(
    date: LocalDate,
    start: LocalTime,
    end: LocalTime,
    zone: ZoneId = ZoneId.systemDefault(),
): NewTaskDates {
    fun at(day: LocalDate, time: LocalTime) = Instant.fromEpochSeconds(LocalDateTime.of(day, time).atZone(zone).toEpochSecond())
    val dueDate = if (end > start) date else date.plusDays(1)
    return NewTaskDates(start = at(date, start), due = at(dueDate, end), isAllDay = false)
}

/** What a date typed into quick add on its own (`@fri`, `@today@14`) sets; a range always sets both. */
enum class QuickAddDateSets { DUE, START }

/**
 * The dates of a task typed with [date], maybe at [time] or a range to [endTime]:
 * a range is its start and due; otherwise the date is the due (the default
 * [start] going along) or, with [sets] [QuickAddDateSets.START], the start alone.
 */
fun quickAddDates(
    date: LocalDate,
    time: LocalTime?,
    endTime: LocalTime?,
    sets: QuickAddDateSets,
    start: DefaultStartDate,
    today: LocalDate,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): NewTaskDates = when {
    time != null && endTime != null -> datesForTimedRange(date, time, endTime, zone)
    sets == QuickAddDateSets.START -> NewTaskDates(
        start = time?.let { Instant.fromEpochSeconds(LocalDateTime.of(date, it).atZone(zone).toEpochSecond()) } ?: allDayInstantOf(date),
        due = null,
        isAllDay = time == null,
    )
    time == null -> datesForDue(date, start, today, now)
    else -> datesForTimedDue(date, time, start, today, now, zone)
}

/**
 * A new task's dates from the [due] and [start] defaults, or from [presetDue]
 * when there is no default due, or when the view the task is added from would
 * [show] it with the preset but not with the default.
 */
fun newTaskDates(
    due: DefaultDueDate,
    start: DefaultStartDate,
    presetDue: LocalDate?,
    today: LocalDate,
    now: Instant,
    show: (NewTaskDates) -> Boolean = { true },
): NewTaskDates {
    val preset = datesForDue(presetDue, start, today, now)
    val dueDate = due.dateFrom(today) ?: return preset
    val dated = datesForDue(dueDate, start, today, now)
    return listOf(dated, preset).firstOrNull(show) ?: dated
}

/**
 * Whether an open task with these dates shows in [smartList], Upcoming reaching
 * up to [upcomingEnd], or passes [savedFilter]'s due conditions read with
 * [ruleClock]; with neither it shows anywhere, as does a saved filter without a clock.
 */
fun NewTaskDates.showsIn(
    smartList: SmartList?,
    savedFilter: SavedFilter?,
    todayStart: Instant,
    todayEnd: Instant,
    upcomingEnd: Instant? = null,
    ruleClock: RuleClock? = null,
): Boolean {
    val probe = openTaskDated(start, due, isAllDay)
    return when {
        savedFilter != null -> ruleClock == null || savedFilter.admitsDueOf(probe, ruleClock)
        smartList != null -> TaskFiltering.matches(probe, TaskFilter.Smart(smartList), todayStart, todayEnd, upcomingEnd = upcomingEnd)
        else -> true
    }
}

/**
 * The list a new task goes to when nothing names one: the default list when it
 * takes tasks and is one of [within], else the first of [within], else the first
 * synced list, else any. [within] counts only when one of its lists takes tasks.
 * [writable] are the lists that take tasks.
 */
fun defaultTaskList(writable: List<TaskList>, defaultListId: Long?, within: Set<Long> = emptySet()): Long? {
    val inside = writable.filter { it.id in within }
    val candidates = inside.ifEmpty { writable }
    return defaultListId?.takeIf { id -> candidates.any { it.id == id } }
        ?: inside.firstOrNull()?.id
        ?: writable.firstOrNull { !it.isLocal }?.id
        ?: writable.firstOrNull()?.id
}

/**
 * Where a new task is added from, past a view's scope: the list, tag, saved
 * filter or smart list a screen or a view's task list shows, which preset it.
 */
data class NewTaskOrigin(
    val listId: Long? = null,
    val tag: String? = null,
    val filter: SavedFilter? = null,
    val smartList: SmartList? = null,
)
