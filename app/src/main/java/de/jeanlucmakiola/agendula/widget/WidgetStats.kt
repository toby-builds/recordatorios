package de.jeanlucmakiola.agendula.widget

import android.content.Context
import android.text.format.DateFormat
import de.jeanlucmakiola.agendula.data.prefs.is24Hour
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskFiltering
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskSorting
import de.jeanlucmakiola.agendula.domain.comparator
import de.jeanlucmakiola.floret.prefs.ThemeMode
import de.jeanlucmakiola.floret.time.DayWindow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Clock
import kotlin.time.Instant

/** One day of the Week widget's strip. [first] is that day's earliest task, in sort order. */
internal data class WeekDay(val date: LocalDate, val count: Int, val overdueCount: Int, val first: WidgetTaskRow?)

/** One tile of the Lists widget. */
internal data class ListTile(val id: Long, val name: String, val color: Int, val openCount: Int, val acceptsWrites: Boolean)

internal data class WidgetStatsSnapshot(
    val todayDone: Int,
    val todayRemaining: Int,
    val todayTasks: List<WidgetTaskRow>,
    /** Open dated tasks, earliest due first — Up next shows the head, optionally narrowed to one list. */
    val upcoming: List<WidgetTaskRow>,
    val week: List<WeekDay>,
    val lists: List<ListTile>,
    val dynamicColor: Boolean,
    val themeMode: ThemeMode,
    val use24Hour: Boolean,
)

internal sealed interface WidgetStatsData {
    /** No readable store yet, mirroring [TaskWidgetData.Unavailable]. */
    data object Unavailable : WidgetStatsData
    data class Ready(val snapshot: WidgetStatsSnapshot) : WidgetStatsData
}

private const val MAX_TODAY_ROWS = 20

/** Whether this open task is on the Today widget's plate: in the app's Today, or overdue. */
private fun Task.isDueToday(now: Instant, today: LocalDate, todayStart: Instant, todayEnd: Instant, zone: ZoneId): Boolean =
    TaskFiltering.isToday(this, todayStart, todayEnd, zone) ||
        shownValue(TaskEnd.DUE)?.let { isOverdue(it, !hasTime(TaskEnd.DUE), now, today, zone) } == true

/**
 * How far through today a set of [open] and [completed] tasks says you are:
 * the app's Today tasks done and still open ([TaskFiltering.isToday]) plus the
 * overdue ones, the open ones in [comparator] order, and those tasks as rows.
 */
internal fun todayProgress(
    open: List<Task>,
    completed: List<Task>,
    comparator: Comparator<Task>,
    now: Instant,
    today: LocalDate,
    zone: ZoneId,
): Triple<Int, Int, List<WidgetTaskRow>> {
    val (todayStart, todayEnd) = DayWindow.today(now, zone)
    val done = completed.count { TaskFiltering.isToday(it, todayStart, todayEnd, zone) }
    val remaining = open.filter { it.isDueToday(now, today, todayStart, todayEnd, zone) }.sortedWith(comparator)
    return Triple(done, remaining.size, remaining.take(MAX_TODAY_ROWS).map { it.toWidgetRow(now, today, zone) })
}

/** Open dated tasks by due as the app sorts them ([TaskSorting]), overdue included; undated tasks are skipped. */
internal fun upcoming(open: List<Task>, now: Instant, today: LocalDate, zone: ZoneId): List<WidgetTaskRow> =
    open.filter { it.due != null }.sortedWith(TaskSorting.default(zone)).take(MAX_UPCOMING_ROWS).map { it.toWidgetRow(now, today, zone) }

private const val MAX_UPCOMING_ROWS = 200

/**
 * Seven [WeekDay]s starting at [today]. Today's bucket holds what the Today
 * widget counts — the app's Today tasks plus every overdue one; every other day
 * holds the rest by their own due date.
 */
internal fun weekDays(open: List<Task>, comparator: Comparator<Task>, now: Instant, today: LocalDate, zone: ZoneId): List<WeekDay> {
    val (todayStart, todayEnd) = DayWindow.today(now, zone)
    val (todays, later) = open.partition { it.isDueToday(now, today, todayStart, todayEnd, zone) }
    return (0..6L).map { offset ->
        val date = today.plusDays(offset)
        val dayTasks = if (offset == 0L) {
            todays
        } else {
            later.filter { task -> task.dateOf(TaskEnd.DUE, zone) == date }
        }
        val overdueCount = if (offset == 0L) {
            dayTasks.count { task ->
                task.shownValue(TaskEnd.DUE)?.let { isOverdue(it, !task.hasTime(TaskEnd.DUE), now, today, zone) } == true
            }
        } else {
            0
        }
        val first = dayTasks.sortedWith(comparator).firstOrNull()?.toWidgetRow(now, today, zone)
        WeekDay(date, dayTasks.size, overdueCount, first)
    }
}

/** One tile per visible list: its open, non-subtask count — a subtask whose parent is also open is left out. */
internal fun listTiles(open: List<Task>, lists: List<TaskList>): List<ListTile> {
    val present = open.mapTo(HashSet()) { it.taskId }
    val counted = open.filter { (it.parentId ?: 0L) <= 0L || it.parentId !in present }
    val counts = counted.groupingBy { it.listId }.eachCount()
    return lists.filter { it.isVisible }.map { list ->
        ListTile(list.id, list.name, list.color, counts[list.id] ?: 0, list.acceptsWrites)
    }
}

private fun Instant.toLocalDate(zone: ZoneId): LocalDate =
    java.time.Instant.ofEpochMilli(toEpochMilliseconds()).atZone(zone).toLocalDate()

/**
 * Live stats for the Today, Up next, Lists and Week widgets — the ALL and
 * COMPLETED smart lists, filtered the same way the app's own smart lists are
 * ([de.jeanlucmakiola.agendula.data.prefs.Settings.visibleIn]).
 */
internal fun Context.widgetStats(): Flow<WidgetStatsData> {
    val ep = widgetEntryPoint()
    val repository = ep.tasksRepository()
    return combine(
        repository.tasks(TaskFilter.Smart(SmartList.ALL)),
        repository.tasks(TaskFilter.Smart(SmartList.COMPLETED)),
        repository.taskLists(),
        ep.settingsPrefs().settings,
    ) { openRaw, completedRaw, lists, settings ->
        val open = settings.visibleIn(TaskFilter.Smart(SmartList.ALL), openRaw)
        val completed = settings.visibleIn(TaskFilter.Smart(SmartList.ALL), completedRaw)
        val now = Clock.System.now()
        val zone = ZoneId.systemDefault()
        val today = now.toLocalDate(zone)
        val comparator = settings.defaultSort.comparator()
        val (done, remaining, todayTasks) = todayProgress(open, completed, settings.sortFor(TaskFilter.Smart(SmartList.TODAY)).comparator(zone), now, today, zone)
        val data: WidgetStatsData = WidgetStatsData.Ready(
            WidgetStatsSnapshot(
                todayDone = done,
                todayRemaining = remaining,
                todayTasks = todayTasks,
                upcoming = upcoming(open, now, today, zone),
                week = weekDays(open, comparator, now, today, zone),
                lists = listTiles(open, lists),
                dynamicColor = settings.dynamicColor,
                themeMode = settings.themeMode,
                use24Hour = settings.timeFormat.is24Hour(DateFormat.is24HourFormat(this)),
            ),
        )
        data
    }.catch { emit(WidgetStatsData.Unavailable) }
}
