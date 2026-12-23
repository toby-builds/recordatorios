package de.jeanlucmakiola.agendula.data.tasks

import de.jeanlucmakiola.agendula.domain.TaskList

/**
 * Agendula's own order for an external provider's lists, which the provider has
 * no column for. Stored as `id=position` pairs. A list without one counts as
 * position 0, as a new list does in Agendula's own store.
 */
object ListOrder {

    fun decode(raw: String?): Map<Long, Int> = raw.orEmpty().split(',').mapNotNull { pair ->
        val (id, position) = pair.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        id.toLongOrNull()?.let { key -> position.toIntOrNull()?.let { key to it } }
    }.toMap()

    fun encode(order: Map<Long, Int>): String = order.entries.joinToString(",") { "${it.key}=${it.value}" }

    /**
     * Positions for every list in [shown] — the lists in their current order —
     * after one account's [listIds] were rearranged: those take each other's
     * slots in their new order, and every other list keeps its own.
     */
    fun reordered(shown: List<Long>, listIds: List<Long>): Map<Long, Int> {
        val moved = listIds.iterator()
        val moving = listIds.toSet()
        val result = shown.map { if (it in moving && moved.hasNext()) moved.next() else it }.toMutableList()
        moved.forEachRemaining { if (it !in result) result += it }
        return result.withIndex().associate { it.value to it.index }
    }

    fun sorted(lists: List<TaskList>, order: Map<Long, Int>): List<TaskList> = lists.sortedWith(
        compareBy<TaskList>({ it.accountName.lowercase() }, { order[it.id] ?: 0 }, { it.name.lowercase() })
            .thenBy { it.name },
    )
}
