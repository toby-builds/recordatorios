package de.jeanlucmakiola.agendula.domain

import java.time.LocalDate
import kotlin.time.Instant

/** The lists this rule names anywhere in it, as a condition or under a [Rule.Not]. */
fun Rule.namedListIds(): Set<Long> =
    flatten().filterIsInstance<Rule.InList>().flatMapTo(HashSet()) { it.listIds.asIterable() }

/** The lists this rule names outside any [Rule.Not]: the ones that narrow it. */
fun Rule.limitingListIds(): Set<Long> = when (this) {
    is Rule.InList -> listIds
    is Rule.AllOf -> children.flatMapTo(HashSet()) { it.limitingListIds() }
    is Rule.AnyOf -> children.flatMapTo(HashSet()) { it.limitingListIds() }
    is Rule.Not, is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> emptySet()
}

/**
 * What a new task gets so that a scope admits it, read from the conditions every
 * task in it meets: the [listId] when they leave one list, their [tags], the
 * least [priority] and a [dueDate] (see [scopePreset]).
 */
data class ScopePreset(
    val listId: Long? = null,
    val tags: List<String> = emptyList(),
    val priority: Priority = Priority.NONE,
    val dueDate: LocalDate? = null,
)

/**
 * The [ScopePreset] of this scope. The list is the one every task in it is in
 * (see [listUniverse]); otherwise only the conditions at its top, alone or joined
 * by all-of, count, and one under any-of or not says nothing a task can be given. The due date is the first of none, today and tomorrow that the top's
 * due conditions all admit; none of them, or no due condition, leaves it empty.
 */
fun Rule?.scopePreset(clock: RuleClock): ScopePreset {
    val required = this?.requiredConditions().orEmpty()
    val listId = this?.listUniverse()?.singleOrNull()
    if (required.isEmpty()) return ScopePreset(listId = listId)
    val dues = required.filterIsInstance<Rule.Due>()
    val dueDate = if (dues.isEmpty()) {
        null
    } else {
        listOf(clock.today, clock.today.plusDays(1))
            .takeUnless { dues.all { it.spec.matches(openTaskDated(null, null, false), TaskEnd.DUE, clock) } }
            ?.firstOrNull { day -> dues.all { it.spec.matches(openTaskDated(null, allDayInstantOf(day), true), TaskEnd.DUE, clock) } }
    }
    return ScopePreset(
        listId = listId,
        tags = required.filterIsInstance<Rule.HasTag>().map { it.tag }.distinct(),
        priority = required.filterIsInstance<Rule.MinPriority>().maxOfOrNull { it.priority } ?: Priority.NONE,
        dueDate = dueDate,
    )
}

private fun Rule.requiredConditions(): List<Rule> = when (this) {
    is Rule.AllOf -> children.flatMap { it.requiredConditions() }
    is Rule.AnyOf, is Rule.Not -> emptyList()
    is Rule.InList, is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> listOf(this)
}

/** An open task with this form's list, tags, priority and dates, to ask a scope whether it shows it. */
fun TaskForm.asOpenTask(): Task = openTaskDated(start, due, isAllDay).copy(listId = listId, tags = tags, priority = priority)

/**
 * The lists a task has to be in to pass this rule, or `null` when a task of any
 * list can. Read from list conditions joined by [Rule.AllOf] and [Rule.AnyOf]; a
 * [Rule.Not] says nothing about where a task is.
 */
fun Rule.listUniverse(): Set<Long>? = when (this) {
    is Rule.InList -> listIds
    is Rule.AllOf -> children.mapNotNull { it.listUniverse() }.reduceOrNull { a, b -> a intersect b }
    is Rule.AnyOf -> children.map { it.listUniverse() }.let { universes ->
        if (null in universes) null else universes.flatMapTo(HashSet()) { it.orEmpty() }
    }
    is Rule.Not, is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> null
}

/**
 * A view's scope as it applies now. [rule] is the stored scope without the lists
 * since deleted ([goneLists]), so a list condition left with none matches nothing
 * rather than every list; `null` admits every task. [namedLists] are the lists the
 * scope still names, which show even when kept out of the smart lists.
 */
data class AppliedScope(
    val rule: Rule?,
    val goneLists: Set<Long> = emptySet(),
    val namedLists: Set<Long> = emptySet(),
    /**
     * Whether a gone list narrowed the scope, so that part now matches nothing.
     * One under a [Rule.Not] widens it instead, which needs no notice.
     */
    val narrowedByGone: Boolean = false,
) {
    fun admits(task: Task, clock: RuleClock): Boolean = rule == null || rule.matches(task, clock)

    /** [hidden], the lists kept out of the smart lists, less the ones this scope names. */
    fun hiddenFromSmart(hidden: Set<Long>): Set<Long> = if (namedLists.isEmpty()) hidden else hidden - namedLists

    /** The lists a task in this scope can be in; `null` when any. */
    val lists: Set<Long>? get() = rule?.listUniverse()

    companion object {
        val None = AppliedScope(null)
    }
}

/**
 * This view's scope against the lists that [exist]. A read that found no list at
 * all proves nothing, so then no list counts as gone.
 */
fun View.appliedScope(exist: Set<Long>): AppliedScope {
    val scope = scope ?: return AppliedScope.None
    val named = scope.namedListIds()
    val gone = if (exist.isEmpty()) emptySet() else named - exist
    val rule = if (gone.isEmpty()) scope else scope.withoutListIds { it in gone }
    return AppliedScope(rule, gone, named - gone, narrowedByGone = gone.any { it in scope.limitingListIds() })
}

/** The scope [block] reads its tasks through: none when it ignores the view's. */
fun AppliedScope.forBlock(block: Block): AppliedScope = if (block.ignoreScope) AppliedScope.None else this

/**
 * Whether this source no longer exists: a list or saved filter since deleted. A
 * read that found no list at all proves nothing about a list.
 */
fun BlockSource.isGone(lists: Set<Long>, filters: Set<Long>): Boolean = when (this) {
    is BlockSource.List -> lists.isNotEmpty() && listId !in lists
    is BlockSource.Filter -> filterId !in filters
    is BlockSource.Smart, is BlockSource.ListElsewhere, is BlockSource.Tag, is BlockSource.Rules -> false
}

/**
 * What a block's source is read against: [clock]'s day, Upcoming ending at
 * [upcomingEnd] (`null` for no end), and the saved [filters] by id.
 */
class SourceContext(
    val clock: RuleClock,
    val upcomingEnd: Instant?,
    val filters: Map<Long, SavedFilter>,
)

/**
 * Whether [task] is in this source. A smart list goes by its own rules, statuses
 * included, and leaves out the lists in [hidden]; any other source by what the
 * task is, whatever its status. A list of another store holds nothing here.
 */
fun BlockSource.contains(task: Task, context: SourceContext, hidden: Set<Long> = emptySet()): Boolean {
    val clock = context.clock
    return when (this) {
        is BlockSource.Smart -> task.listId !in hidden && TaskFiltering.matches(
            task,
            TaskFilter.Smart(smart),
            clock.todayStart,
            clock.todayEnd,
            upcomingEnd = context.upcomingEnd,
        )
        is BlockSource.List -> task.listId == listId
        is BlockSource.ListElsewhere -> false
        is BlockSource.Tag -> tag in task.tags
        is BlockSource.Filter -> context.filters[filterId]?.rule?.matches(task, clock) == true
        is BlockSource.Rules -> rule.matches(task, clock)
    }
}

/**
 * Whether a count or preview of this source shows [task]: an open task in it, or
 * a completed one for the Completed list.
 */
fun BlockSource.counts(task: Task, context: SourceContext, hidden: Set<Long> = emptySet()): Boolean {
    val completedList = this == BlockSource.Smart(SmartList.COMPLETED)
    return (if (completedList) task.isCompleted else !task.isClosed) && contains(task, context, hidden)
}

/** The task screen this source opens; `null` for one that has none. */
val BlockSource.taskFilter: TaskFilter?
    get() = when (this) {
        is BlockSource.Smart -> TaskFilter.Smart(smart)
        is BlockSource.List -> TaskFilter.OfList(listId)
        is BlockSource.Tag -> TaskFilter.Tagged(tag)
        is BlockSource.Filter -> TaskFilter.Saved(filterId)
        is BlockSource.Rules -> TaskFilter.Matching(rule)
        is BlockSource.ListElsewhere -> null
    }

/**
 * A new view showing [scope]'s tasks, named [name]: one task list over everything
 * in it, completed ones included, with the quick-add bar.
 */
fun pinnedView(id: Long, name: String, icon: ViewIcon, scope: Rule): View = View(
    id = id,
    name = name,
    icon = icon,
    scope = scope,
    blocks = listOf(Block(1, BlockType.TASK_LIST, BlockSource.Smart(SmartList.ALL))),
    quickAdd = true,
)

/**
 * The view pinning [list], or else [filter], makes: named after it, with its
 * scope, and an id of 0 for the store to give it one. `null` with neither.
 */
fun pinnedViewOf(list: TaskList?, filter: SavedFilter?): View? = when {
    list != null -> pinnedView(0, list.name, ViewIcon.LIST, Rule.InList(setOf(list.id)))
    filter != null -> pinnedView(0, filter.name, ViewIcon.FILTER, filter.rule)
    else -> null
}

/** A new view with no scope and Home's default blocks. */
fun newView(id: Long, name: String): View = View.home().copy(id = id, name = name, icon = ViewIcon.DASHBOARD)

/**
 * These views in the order of [ids], Home first whatever [ids] says. Views [ids]
 * leaves out keep their place after the ones it names.
 */
fun List<View>.reordered(ids: List<Long>): List<View> {
    val rank = ids.withIndex().associate { (i, id) -> id to i }
    val (home, rest) = partition { it.id == View.HOME_ID }
    return home + rest.withIndex().sortedBy { (i, view) -> rank[view.id] ?: (ids.size + i) }.map { it.value }
}

/** Whether a view can be deleted: any but Home. */
val View.deletable: Boolean get() = id != View.HOME_ID

/**
 * Where the app opens: the view [viewId] shows, with [push] (a list or filter)
 * on top of it when the start destination is one.
 */
data class StartPlan(val viewId: Long, val push: TaskFilter? = null)

/**
 * How this start destination opens, given the [views] there are and the one
 * [lastUsed]. A list or filter opens over Home, so back leads there; one since
 * deleted opens Home alone, as does a view since deleted. [lists] are the lists
 * there are, `null` when they couldn't be read, and then a list is opened anyway.
 */
fun StartDestination.plan(views: Set<Long>, lastUsed: Long, lists: Set<Long>?, filters: Set<Long>): StartPlan {
    fun known(id: Long) = id.takeIf { it in views } ?: View.HOME_ID
    return when (this) {
        StartDestination.LastUsed -> StartPlan(known(lastUsed))
        is StartDestination.View -> StartPlan(known(id))
        is StartDestination.List ->
            StartPlan(View.HOME_ID, TaskFilter.OfList(id).takeIf { lists == null || id in lists })
        is StartDestination.Filter -> StartPlan(View.HOME_ID, TaskFilter.Saved(id).takeIf { id in filters })
    }
}

/** The start destination before one is chosen. */
val DefaultStartDestination: StartDestination = StartDestination.View(View.HOME_ID)

/**
 * How much of this source is done today, as `done to total` over [tasks] that
 * [admits] lets through. Today counts its own rows, completed ones included. Any
 * other source counts its open tasks and those completed today that it would hold
 * were they open, so the ring fills as the day's work gets done rather than with
 * everything ever completed. Completed, all done by definition, counts what was
 * completed today against itself.
 */
fun BlockSource.progress(
    tasks: List<Task>,
    context: SourceContext,
    hidden: Set<Long>,
    admits: (Task) -> Boolean,
): Pair<Int, Int> {
    val clock = context.clock
    val shown = tasks.filter(admits)
    fun doneToday(task: Task): Boolean {
        val at = task.completedAt
        return task.isCompleted && at != null && at >= clock.todayStart && at < clock.todayEnd
    }
    if (this == BlockSource.Smart(SmartList.COMPLETED)) {
        val done = shown.count { doneToday(it) && contains(it, context, hidden) }
        return done to done
    }
    if (this == BlockSource.Smart(SmartList.TODAY)) {
        val inToday = shown.filter { contains(it, context, hidden) }
        return inToday.count { it.isClosed } to inToday.size
    }
    val open = shown.count { !it.isClosed && contains(it, context, hidden) }
    val done = shown.count { doneToday(it) && contains(it.copy(status = TaskStatus.NEEDS_ACTION), context, hidden) }
    return done to open + done
}
