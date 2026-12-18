package de.jeanlucmakiola.agendula.domain

import kotlin.math.abs

/** What a search inside one list turns up for a query. */
data class ListSearchResult(
    /** The trimmed query this result answers. */
    val query: String,
    val open: List<Task>,
    val completed: List<Task>,
    /** The top-level task already titled exactly as the query, open or completed, if any. */
    val exactMatch: Task?,
    /** The query is not blank and no top-level task carries it as its title yet. */
    val offerCreate: Boolean,
    /** A task titled as the query is being added and has not shown up yet. */
    val adding: Boolean = false,
) {
    companion object {
        val Empty = ListSearchResult("", emptyList(), emptyList(), exactMatch = null, offerCreate = false)
    }
}

/**
 * Search over one list's tasks, open and completed alike, so an old task can be
 * reopened instead of typed again (#95).
 */
object TaskSearch {

    /**
     * One task per series: its open occurrence nearest the current one, or,
     * with none open, the latest completed. Other tasks as they are.
     */
    fun currentOccurrences(tasks: List<Task>): List<Task> =
        tasks.sortedWith(
            compareBy<Task>(
                { it.isClosed },
                { it.status == TaskStatus.CANCELLED },
                { if (it.isClosed) 0 else abs(it.distanceFromCurrent ?: 0) },
            ).thenByDescending { it.completedAt },
        ).distinctBy { it.seriesId ?: it.taskId }

    /** Whether [query] appears in [task]'s title, description or location. */
    fun matches(task: Task, query: String): Boolean =
        listOfNotNull(task.title, task.description, task.location).any { it.contains(query, ignoreCase = true) }

    /**
     * [pendingTitles] are titles just added whose task has not shown up in
     * [tasks] yet; they count as taken so the same title is not offered twice.
     */
    fun inList(tasks: List<Task>, query: String, pendingTitles: Collection<String> = emptySet()): ListSearchResult {
        val q = query.trim()
        if (q.isEmpty()) return ListSearchResult.Empty
        val key = titleKey(q)
        val hits = currentOccurrences(tasks.filter { matches(it, q) }).map { Hit(it, q) }
        val open = hits.filter { !it.task.isClosed }.sortedWith(relevance)
        val openKeys = open.mapTo(HashSet()) { it.dedupKey }
        val completed = hits
            .filter { it.task.isCompleted && it.dedupKey !in openKeys }
            .sortedByDescending { it.task.completedAt }
            .distinctBy { it.dedupKey }
            .sortedWith(relevance)
        val exact = (open + completed).firstOrNull { it.key == key && !it.task.isSubtask }?.task
        val adding = exact == null && pendingTitles.any { titleKey(it) == key }
        return ListSearchResult(
            query = q,
            open = open.map { it.task },
            completed = completed.map { it.task },
            exactMatch = exact,
            offerCreate = exact == null && !adding,
            adding = adding,
        )
    }

    fun titleKey(title: String): String = title.trim().lowercase()

    private class Hit(val task: Task, query: String) {
        val key = titleKey(task.title)
        val dedupKey = key to task.isSubtask

        /** 0: title starts with the query, 1: title contains it, 2: only the description or location does. */
        val rank = when {
            key.startsWith(query, ignoreCase = true) -> 0
            key.contains(query, ignoreCase = true) -> 1
            else -> 2
        }
    }

    private val relevance = compareBy<Hit>({ it.rank }, { it.key })
}
