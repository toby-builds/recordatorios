package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/** A task list (the `tasklists` table). Lists group under their account. */
data class TaskList(
    val id: Long,
    val name: String,
    val color: Int,
    val accountName: String,
    val accountType: String,
    val isSynced: Boolean,
    val isVisible: Boolean,
    val owner: String?,
    /**
     * The CalDAV account this list belongs to, or null for a device-only one.
     *
     * ⚠️ Distinct from [accountName], which is a label and is filled in with a
     * placeholder for a device-only list. This is what a write has to be aimed
     * at, so it has to be able to say "nowhere".
     */
    val accountId: Long? = null,
    /**
     * A share we may read and not write. Renaming or deleting it is the owner's
     * to do, and attempting either answers 403.
     */
    val isReadOnly: Boolean = false,
    /**
     * The account's calendar home set itself (#180). Deleting it would remove the
     * account's only calendar, events included, so the app never does.
     */
    val isAccountHome: Boolean = false,
) {
    /** A device-only list Agendula (or another app) created locally, not synced. */
    val isLocal: Boolean
        get() = accountType == LocalAccount.TYPE || accountType == LocalAccount.DMFS_TYPE

    /** Whether a task may be created in, moved to, or edited within this list. */
    val acceptsWrites: Boolean
        get() = !isReadOnly
}

enum class TaskStatus { NEEDS_ACTION, IN_PROCESS, COMPLETED, CANCELLED }

/** Completed or cancelled. */
val TaskStatus.isClosed: Boolean get() = this == TaskStatus.COMPLETED || this == TaskStatus.CANCELLED

/** iCalendar priority, bucketed for the UI. */
enum class Priority { NONE, LOW, MEDIUM, HIGH }

/**
 * One occurrence of a task. [taskId] is the underlying task row and the stable
 * target for edits and navigation; [occurrenceStart] distinguishes occurrences of
 * the same series.
 */
data class Task(
    val taskId: Long,
    val listId: Long,
    val title: String,
    val description: String?,
    val location: String?,
    val url: String?,
    /** `CATEGORIES`, as the task spells them. */
    val tags: List<String> = emptyList(),
    val priority: Priority,
    val status: TaskStatus,
    val percentComplete: Int?,
    val start: Instant?,
    val due: Instant?,
    val isAllDay: Boolean,
    val timeZone: String?,
    val completedAt: Instant?,
    val listColor: Int,
    val taskColor: Int?,
    val listName: String?,
    val accountName: String?,
    val parentId: Long?,
    /**
     * This row carries a recurrence rule, so it is one occurrence of a series and
     * [start]/[due] are that occurrence's resolved times — *not* the master's
     * anchor. Edits go through
     * [de.jeanlucmakiola.agendula.data.tasks.TasksDataSource.updateInstance], which
     * forks a `RECURRENCE-ID` override instead of re-anchoring the series.
     */
    val isRecurring: Boolean,
    /**
     * This occurrence's `RECURRENCE-ID` anchor — what identifies it within its
     * series — or `null` when the task does not recur. Together with [taskId] it
     * is a stable, collision-free identity for an occurrence, which is what list
     * keys and [de.jeanlucmakiola.agendula.data.tasks.TasksDataSource.updateInstance]
     * address it by.
     */
    val occurrenceStart: Instant? = null,
    val distanceFromCurrent: Int?,
    val created: Instant?,
    val lastModified: Instant?,
    /**
     * Direct-subtask progress, filled in by the repository over the *full* task
     * set so a parent's progress chip counts completed children even on smart
     * lists that hide them. Both 0 when the task has no subtasks.
     */
    val subtaskTotal: Int = 0,
    val subtaskDone: Int = 0,
    /**
     * The series master's row id when this is an occurrence of a recurring task —
     * a generated occurrence *or* a `RECURRENCE-ID` override — else `null`.
     * Series-wide writes ("this and following", "all") address this row.
     */
    val seriesId: Long? = null,
    /** The series' `RRULE`, for display and for prefilling the editor. */
    val recurrenceRule: String? = null,
    /** The series' next occurrence counts from completion, not its schedule (#79). */
    val repeatFromCompletion: Boolean = false,
    /** The series has `RDATE`s, which a tick does not move past, so it cannot repeat from completion. */
    val hasRecurrenceDates: Boolean = false,
    /**
     * The task's list is a read-only share. An edit here would never reach the
     * server, and the dirty row would then block every later download of it.
     */
    val isReadOnly: Boolean = false,
    /** The end that has a date but no time while the other has one; see [TaskEnd]. */
    val untimed: TaskEnd? = null,
    /**
     * How long the task is expected to take, in minutes — the "duración" of a
     * recordatorio — or `null` when it has none. Distinct from the RFC 5545
     * `DURATION` the store keeps in its own column, which cannot coexist with a
     * due date (and a recordatorio always has one).
     */
    val estimatedMinutes: Int? = null,
) {
    val dates: TaskDates get() = TaskDates(start, due, isAllDay, untimed, timeZone)

    fun valueOf(end: TaskEnd): Instant? = if (end == TaskEnd.START) start else due

    /** Whether [end] carries a time of day; as [TaskDates.hasTime], without building one. */
    fun hasTime(end: TaskEnd): Boolean = !isAllDay && untimed != end

    /** [end] as an editor holds it: an untimed end re-written in this device's zone, on its own date. */
    fun formValueOf(end: TaskEnd): Instant? {
        val value = valueOf(end) ?: return null
        return if (isAllDay || untimed != end) value else untimedMoved(end, value, 0, timeZone)
    }

    /** The calendar date of [end]: all-day in UTC, untimed in the task's zone, timed in [zone]. */
    fun dateOf(end: TaskEnd, zone: ZoneId = ZoneId.systemDefault()): LocalDate? = valueOf(end)?.let {
        when {
            isAllDay -> it.calendarDate(allDay = true)
            untimed == end -> it.untimedDate(timeZone)
            else -> it.calendarDate(allDay = false, zone = zone)
        }
    }

    /**
     * [end] for code that shows or buckets a date without a time by the
     * all-day convention: without a time it is the all-day value of its date.
     * Read it with `allDay = !hasTime(end)`.
     */
    fun shownValue(end: TaskEnd): Instant? =
        if (hasTime(end)) valueOf(end) else dateOf(end)?.let(::allDayInstantOf)

    /** One occurrence of a series, whether generated or overridden. */
    val isOccurrence: Boolean get() = seriesId != null && occurrenceStart != null

    val isCompleted: Boolean get() = status == TaskStatus.COMPLETED
    val isClosed: Boolean get() = status.isClosed
    val isSubtask: Boolean get() = parentId != null && parentId > 0
    /** The task's own colour if set, else the list colour. */
    val effectiveColor: Int get() = taskColor ?: listColor

    /**
     * Stable identity for a lazy-list key. Two occurrences of one series can show
     * up in the same list, so [taskId] alone is not unique — and folding
     * `(taskId, occurrenceStart)` into a Long could collide, which as a Compose
     * key is a visible bug.
     */
    val occurrenceKey: String
        get() = if (occurrenceStart == null) "$taskId" else "$taskId@${occurrenceStart.toEpochMilliseconds()}"
}

/** An open, unsaved task with only these dates, to ask a view whether it would show one. */
fun openTaskDated(start: Instant?, due: Instant?, isAllDay: Boolean): Task = Task(
    taskId = 0L, listId = 0L, title = "", description = null, location = null, url = null,
    priority = Priority.NONE, status = TaskStatus.NEEDS_ACTION, percentComplete = null,
    start = start, due = due, isAllDay = isAllDay, timeZone = null, completedAt = null,
    listColor = 0, taskColor = null, listName = null, accountName = null, parentId = null,
    isRecurring = false, distanceFromCurrent = null, created = null, lastModified = null,
)

/** Detail bundle: a task, its parent (if it's a subtask), and its direct children. */
data class TaskDetail(
    val task: Task,
    val subtasks: List<Task>,
    val parent: Task? = null,
)

// --- pure provider <-> domain value mapping (unit-testable) ------------------

fun priorityFromICal(value: Int?): Priority = when {
    value == null || value <= 0 -> Priority.NONE
    value in 1..4 -> Priority.HIGH
    value == 5 -> Priority.MEDIUM
    else -> Priority.LOW // 6..9
}

/** Representative iCalendar priority for a bucket (1 high, 5 medium, 9 low). */
fun Priority.toICal(): Int = when (this) {
    Priority.NONE -> PRIORITY_NONE
    Priority.HIGH -> 1
    Priority.MEDIUM -> 5
    Priority.LOW -> 9
}

fun statusFromInt(value: Int?): TaskStatus = when (value) {
    ICalStatus.IN_PROCESS -> TaskStatus.IN_PROCESS
    ICalStatus.COMPLETED -> TaskStatus.COMPLETED
    ICalStatus.CANCELLED -> TaskStatus.CANCELLED
    else -> TaskStatus.NEEDS_ACTION
}

fun TaskStatus.toInt(): Int = when (this) {
    TaskStatus.NEEDS_ACTION -> ICalStatus.NEEDS_ACTION
    TaskStatus.IN_PROCESS -> ICalStatus.IN_PROCESS
    TaskStatus.COMPLETED -> ICalStatus.COMPLETED
    TaskStatus.CANCELLED -> ICalStatus.CANCELLED
}

/** Tags as every writer stores them: trimmed, no blanks, each spelling once, order kept. */
fun normalizeTags(tags: List<String>): List<String> = tags.map(String::trim).filter(String::isNotEmpty).distinct()

/** Every tag on [tasks], each spelling once, alphabetically ignoring case. */
fun tagsInUse(tasks: Iterable<Task>): List<String> =
    tasks.flatMap { it.tags }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
