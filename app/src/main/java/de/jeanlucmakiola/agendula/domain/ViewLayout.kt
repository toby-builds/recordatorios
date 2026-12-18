package de.jeanlucmakiola.agendula.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/*
 * Editing a view's layout. Each edit returns blocks that keep the layout rules
 * (see [layoutProblems]): ids stay unique, widths stay the ones a type allows and
 * a task list stays the only one and the last.
 */

/** Whether a block of [type] can be added to these blocks: a second task list can't. */
fun List<Block>.canAdd(type: BlockType): Boolean = type != BlockType.TASK_LIST || none { it.type == BlockType.TASK_LIST }

/** An id no block here has, nor any of [reserved] (a removed block its undo may bring back). */
fun List<Block>.nextBlockId(reserved: Set<Long> = emptySet()): Long =
    (maxOf(maxOfOrNull { it.id } ?: 0L, reserved.maxOrNull() ?: 0L)) + 1

/**
 * These blocks with a new [type] block reading [source], at the end but before
 * a task list; unchanged when [canAdd] says no or [source] doesn't suit the type.
 * Its id is none of [reserved] either.
 */
fun List<Block>.withBlock(type: BlockType, source: BlockSource? = null, reserved: Set<Long> = emptySet()): List<Block> {
    if (!canAdd(type) || (source != null) != type.takesSource) return this
    val block = Block(nextBlockId(reserved), type, source)
    val taskList = indexOfFirst { it.type == BlockType.TASK_LIST }
    return if (taskList < 0) this + block else toMutableList().apply { add(taskList, block) }
}

/** These blocks without block [id]. */
fun List<Block>.without(id: Long): List<Block> = filterNot { it.id == id }

/**
 * [block] put back at [index], e.g. undoing its removal; a task list still goes
 * last. Unchanged when it is here already, or is a task list and one is; given a
 * new id when another block took its own meanwhile.
 */
fun List<Block>.restored(block: Block, index: Int): List<Block> {
    if (any { it == block } || !canAdd(block.type)) return this
    val back = if (any { it.id == block.id }) block.copy(id = nextBlockId()) else block
    return toMutableList().apply { add(index.coerceIn(0, size), back) }.normalized()
}

/** These blocks in the order of [ids]; blocks [ids] leaves out keep their place after them. A task list stays last. */
fun List<Block>.reordered(ids: List<Long>): List<Block> {
    val rank = ids.withIndex().associate { (i, id) -> id to i }
    return withIndex().sortedBy { (i, block) -> rank[block.id] ?: (ids.size + i) }.map { it.value }.normalized()
}

/** Block [id] made [width] wide, when its type allows that width. */
fun List<Block>.resized(id: Long, width: BlockWidth): List<Block> =
    map { if (it.id == id && width in it.type.widths) it.copy(width = width) else it }

/** [block] in place of the block with its id. */
fun List<Block>.replaced(block: Block): List<Block> = map { if (it.id == block.id) block else it }.normalized()

/** The seven days of the week holding [today], starting on [weekStart]. */
fun weekDays(today: LocalDate, weekStart: DayOfWeek): List<LocalDate> {
    val first = today.with(TemporalAdjusters.previousOrSame(weekStart))
    return (0L until 7L).map { first.plusDays(it) }
}

/** How many open, top-level tasks of [tasks] are due on each of [days]; days with none are left out. */
fun dueCounts(tasks: List<Task>, days: List<LocalDate>, zone: ZoneId): Map<LocalDate, Int> {
    val wanted = days.toSet()
    return tasks.asSequence()
        .filter { !it.isClosed && !it.isSubtask }
        .mapNotNull { task -> task.dateOf(TaskEnd.DUE, zone)?.takeIf { it in wanted } }
        .groupingBy { it }
        .eachCount()
}

/** The [count] completed, top-level tasks completed last, latest first; those without a completion time go last. */
fun recentlyCompleted(tasks: List<Task>, count: Int): List<Task> = tasks.asSequence()
    .filter { it.isCompleted && !it.isSubtask }
    .sortedWith(compareByDescending<Task, kotlin.time.Instant?>(nullsFirst()) { it.completedAt })
    .take(count)
    .toList()
