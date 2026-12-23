package de.jeanlucmakiola.agendula.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.time.Instant

/**
 * A condition on a task, nestable with [AllOf], [AnyOf] and [Not]. An empty [AllOf]
 * passes every task, an empty [AnyOf] none. Whether a task is open or done is not
 * a rule: the view a rule is used in decides that.
 */
sealed interface Rule {
    data class AllOf(val children: List<Rule>) : Rule
    data class AnyOf(val children: List<Rule>) : Rule
    data class Not(val child: Rule) : Rule

    /**
     * In one of [listIds], this store's lists. [elsewhere] holds the lists of
     * other task stores as stored, so saving here keeps them; they never match
     * a task here, so with no [listIds] this matches nothing.
     */
    data class InList(val listIds: Set<Long>, val elsewhere: Set<String> = emptySet()) : Rule

    /** Carries [tag], compared exactly. */
    data class HasTag(val tag: String) : Rule

    /** At [priority] or higher. */
    data class MinPriority(val priority: Priority) : Rule

    data class Due(val spec: DueSpec) : Rule

    /** Starts in [spec], read as [Due] reads the due date but against the start date. */
    data class Start(val spec: DueSpec) : Rule

    companion object {
        /** The rule every task passes. */
        val Everything: Rule = AllOf(emptyList())
    }
}

/**
 * When a task is due (or starts, for [Rule.Start]): one of the [DueWindow]s,
 * dated at all, or a range of days around today. Due today is
 * [DueWindow.TODAY]; there is no range for it.
 */
sealed interface DueSpec {
    data class Window(val window: DueWindow) : DueSpec

    /** Has the date at all: every window but [DueWindow.NO_DATE]. */
    data object Dated : DueSpec

    /** Due on a day in a range relative to today; an undated task is in none. */
    sealed interface Range : DueSpec {
        /** The first day of the range and the day after its last, when today is [today]. */
        fun days(today: LocalDate, weekStart: DayOfWeek): Pair<LocalDate, LocalDate>
    }

    /** The calendar week holding today, starting on [weekStart]. */
    data object ThisWeek : Range {
        override fun days(today: LocalDate, weekStart: DayOfWeek): Pair<LocalDate, LocalDate> {
            val first = today.with(TemporalAdjusters.previousOrSame(weekStart))
            return first to first.plusWeeks(1)
        }
    }

    /** The calendar month holding today. */
    data object ThisMonth : Range {
        override fun days(today: LocalDate, weekStart: DayOfWeek): Pair<LocalDate, LocalDate> {
            val first = today.withDayOfMonth(1)
            return first to first.plusMonths(1)
        }
    }

    /** Today and the [days] after it, the way [UpcomingRange] reaches ahead. */
    data class NextDays(val days: Int) : Range {
        init {
            require(days >= 0) { "days must not be negative: $days" }
        }

        override fun days(today: LocalDate, weekStart: DayOfWeek) = today to today.plusDays(days + 1L)
    }
}

/**
 * The day rules are read against: local today from [todayStart] to [todayEnd]
 * (see [DayWindow]) in [zone], with weeks starting on [weekStart].
 */
data class RuleClock(
    val todayStart: Instant,
    val todayEnd: Instant,
    val zone: ZoneId,
    val weekStart: DayOfWeek,
) {
    val today: LocalDate by lazy(LazyThreadSafetyMode.PUBLICATION) { todayStart.calendarDate(allDay = false, zone = zone) }
}

/** The first day of the week in [locale]; what an unset week start means. */
fun localeWeekStart(locale: Locale = Locale.getDefault()): DayOfWeek = WeekFields.of(locale).firstDayOfWeek

/** Whether [task] passes this rule, whatever its status. */
fun Rule.matches(task: Task, clock: RuleClock): Boolean = when (this) {
    is Rule.AllOf -> children.all { it.matches(task, clock) }
    is Rule.AnyOf -> children.any { it.matches(task, clock) }
    is Rule.Not -> !child.matches(task, clock)
    is Rule.InList -> task.listId in listIds
    is Rule.HasTag -> tag in task.tags
    is Rule.MinPriority -> task.priority >= priority
    is Rule.Due -> spec.matches(task, TaskEnd.DUE, clock)
    is Rule.Start -> spec.matches(task, TaskEnd.START, clock)
}

/**
 * Whether [task]'s due date alone settles this rule: `true` or `false` when it
 * does, `null` when the rule's other conditions decide.
 */
fun Rule.dueVerdict(task: Task, clock: RuleClock): Boolean? = when (this) {
    is Rule.Due -> spec.matches(task, TaskEnd.DUE, clock)
    is Rule.Not -> child.dueVerdict(task, clock)?.not()
    is Rule.AllOf -> children.map { it.dueVerdict(task, clock) }.let { v ->
        if (false in v) false else if (null in v) null else true
    }
    is Rule.AnyOf -> children.map { it.dueVerdict(task, clock) }.let { v ->
        if (true in v) true else if (null in v) null else false
    }
    is Rule.InList, is Rule.HasTag, is Rule.MinPriority, is Rule.Start -> null
}

/** Whether [task]'s [end] date falls in this spec. */
fun DueSpec.matches(task: Task, end: TaskEnd, clock: RuleClock): Boolean {
    val at = task.wallClock(end, clock.zone)
    return when (this) {
        is DueSpec.Window -> windowOf(at, clock.todayStart, clock.todayEnd) == window
        DueSpec.Dated -> at != null
        is DueSpec.Range -> {
            val (first, afterLast) = days(clock.today, clock.weekStart)
            at != null && at >= startOfDay(first, clock.zone) && at < startOfDay(afterLast, clock.zone)
        }
    }
}

/**
 * This rule without the lists [gone] names, e.g. lists since deleted. A list
 * condition left without lists matches nothing, as it did with them gone, so a
 * nested rule reads the same. Only at the top, where a flat filter keeps its
 * criteria, does it drop out instead, so the filter goes back to any list.
 *
 * That widening is a saved filter's; a view's scope uses [withoutListIds],
 * where a list condition left without lists matches nothing at every level.
 */
fun Rule.withoutLists(gone: (Long) -> Boolean): Rule {
    val pruned = withoutListIds(gone)
    return when {
        pruned.isEmptyList() -> Rule.Everything
        pruned is Rule.AllOf -> pruned.children.filterNot { it.isEmptyList() }
            .let { if (it.size == pruned.children.size) pruned else Rule.AllOf(it) }
        else -> pruned
    }
}

private fun Rule.isEmptyList(): Boolean = this is Rule.InList && listIds.isEmpty() && elsewhere.isEmpty()

/** This rule without the lists [gone] names; a list condition left without lists matches nothing. */
fun Rule.withoutListIds(gone: (Long) -> Boolean): Rule = mapLists { list ->
    list.listIds.filterNotTo(HashSet(), gone).let { if (it.size == list.listIds.size) list else list.copy(listIds = it) }
}

/** This rule with each list condition replaced by [transform]; the same instance when nothing changed. */
fun Rule.mapLists(transform: (Rule.InList) -> Rule.InList): Rule = when (this) {
    is Rule.InList -> transform(this)
    is Rule.AllOf -> children.map { it.mapLists(transform) }.let { if (it == children) this else Rule.AllOf(it) }
    is Rule.AnyOf -> children.map { it.mapLists(transform) }.let { if (it == children) this else Rule.AnyOf(it) }
    is Rule.Not -> child.mapLists(transform).let { if (it == child) this else Rule.Not(it) }
    is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> this
}

/** Every condition in this rule, itself included. */
fun Rule.flatten(): Sequence<Rule> = sequence {
    yield(this@flatten)
    when (this@flatten) {
        is Rule.AllOf -> children.forEach { yieldAll(it.flatten()) }
        is Rule.AnyOf -> children.forEach { yieldAll(it.flatten()) }
        is Rule.Not -> yieldAll(child.flatten())
        is Rule.InList, is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> Unit
    }
}

/** Whether this rule depends on where the week starts. */
val Rule.readsWeekStart: Boolean
    get() = flatten().any { (it as? Rule.Due)?.spec == DueSpec.ThisWeek || (it as? Rule.Start)?.spec == DueSpec.ThisWeek }
