package de.jeanlucmakiola.agendula.data.tasks

/** SQLite's default bound-argument limit on older Android releases. */
internal const val MAX_SQL_ARGS = 999

/**
 * `idColumn IN (…)` selections over [ids], each with its arguments and
 * [filterArgs] after them, in chunks that keep every query within [limit]
 * bound arguments.
 */
internal fun inSelections(
    idColumn: String,
    ids: Collection<Long>,
    filter: String? = null,
    filterArgs: List<String> = emptyList(),
    limit: Int = MAX_SQL_ARGS,
): List<Pair<String, Array<String>>> = ids.distinct().chunked(limit - filterArgs.size).map { chunk ->
    val selection = buildString {
        append("$idColumn IN (${chunk.joinToString(",") { "?" }})")
        if (filter != null) append(" AND ($filter)")
    }
    selection to (chunk.map(Long::toString) + filterArgs).toTypedArray()
}
