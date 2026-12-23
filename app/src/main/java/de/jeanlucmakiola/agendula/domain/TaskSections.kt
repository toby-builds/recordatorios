package de.jeanlucmakiola.agendula.domain

import java.time.ZoneId
import kotlin.time.Instant

/** A due-date bucket a task list groups its rows under. [LATER] holds dues past Upcoming's reach (#196). */
enum class TaskSection { OVERDUE, TODAY, UPCOMING, NO_DATE, LATER, COMPLETED }

/** A non-empty run of tasks under one [TaskSection], already in display order. */
data class SectionedTasks(val section: TaskSection, val tasks: List<Task>)

/**
 * Group already-sorted tasks into due-date sections (the standard task-app
 * presentation). Pure + side-effect-free so it unit-tests with a fixed clock,
 * mirroring [TaskFiltering] / [DayWindow]. Completed tasks always fall to the
 * [TaskSection.COMPLETED] bucket regardless of their due date.
 *
 * [todayStart] is local midnight today and [todayEnd] local midnight tomorrow
 * (compute with [DayWindow]). Only non-empty sections are returned, in the
 * fixed order Overdue → Today → Upcoming → No date → Later → Completed. In the
 * Today list ([todayList]) every open task sits under Today, as it may be there
 * by its start date alone. Dues from [upcomingEnd] on (see [UpcomingRange.end])
 * fall to Later; `null` keeps them all under Upcoming.
 */
object TaskSections {

    fun of(
        tasks: List<Task>,
        todayStart: Instant,
        todayEnd: Instant,
        todayList: Boolean = false,
        upcomingEnd: Instant? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<SectionedTasks> =
        TaskGroups.of(tasks, TaskGrouping.DUE, todayStart, todayEnd, todayList, zone = zone, upcomingEnd = upcomingEnd).map { group ->
            SectionedTasks((group.key as TaskGroupKey.Section).section, group.tasks)
        }

    fun sectionOf(
        task: Task,
        todayStart: Instant,
        todayEnd: Instant,
        todayList: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
        upcomingEnd: Instant? = null,
    ): TaskSection {
        if (task.isCompleted) return TaskSection.COMPLETED
        if (todayList) return TaskSection.TODAY
        return when (dueWindowOf(task, todayStart, todayEnd, zone)) {
            DueWindow.OVERDUE -> TaskSection.OVERDUE
            DueWindow.TODAY -> TaskSection.TODAY
            DueWindow.UPCOMING -> if (withinUpcoming(task, upcomingEnd, zone)) TaskSection.UPCOMING else TaskSection.LATER
            DueWindow.NO_DATE -> TaskSection.NO_DATE
        }
    }
}
