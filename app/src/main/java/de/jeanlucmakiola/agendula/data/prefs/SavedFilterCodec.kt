package de.jeanlucmakiola.agendula.data.prefs

import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.FilterCriteria
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.TagMatch
import de.jeanlucmakiola.agendula.domain.flatten
import de.jeanlucmakiola.agendula.domain.mapLists
import de.jeanlucmakiola.agendula.domain.withoutLists
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Stored form of the saved filters: one line per filter, `v2|id|name|rule`,
 * the rule in [RuleCodec]'s grammar and the name URL-encoded. Reading a line
 * drops a top-level list condition left with no list, so the filter goes back
 * to any list, as a flat filter did.
 *
 * Lines without the `v2|` mark are the flat format of 1.4 and earlier,
 * `id|name|due|lists|tags|match|priority`. They are still read, and [migrate]
 * rewrites them once.
 *
 * Fixed once released — don't change without a data migration.
 */
internal object SavedFilterCodec {

    private const val V2 = "v2"

    /** The filters in [raw], with only the list ids of [mode]'s store. */
    fun decode(raw: String?, mode: String): List<SavedFilter> =
        lines(raw).mapNotNull { runCatching { decodeLine(it, mode) }.getOrNull() }

    /**
     * [raw] with [filter] replacing the line of the same id, or appended. Other
     * stores' lists the stored line no longer has, e.g. pruned while the filter
     * was being edited, stay gone.
     */
    fun upsert(raw: String?, filter: SavedFilter, mode: String): String {
        val existing = lines(raw)
        val index = existing.indexOfFirst { idOf(it) == filter.id }
        val stored = existing.getOrNull(index)?.let { runCatching { decodeLine(it, mode) }.getOrNull() }
        val kept = stored?.rule?.elsewhereRefs()?.let { refs ->
            filter.copy(rule = filter.rule.mapLists { it.copy(elsewhere = it.elsewhere intersect refs) }.withoutLists { false })
        }
        val line = encodeLine(kept ?: filter, mode)
        val updated = if (index >= 0) existing.toMutableList().also { it[index] = line } else existing + line
        return updated.joinToString("\n")
    }

    /**
     * [raw] without the lists of [mode]'s store [gone] names (see [Rule.withoutLists]).
     */
    fun withoutLists(raw: String?, mode: String, gone: (Long) -> Boolean): String =
        lines(raw).joinToString("\n") { line ->
            // Most filters hold none of this store's lists; only those need reading.
            if ("$mode:" !in line && encode("$mode:") !in line) return@joinToString line
            val filter = runCatching { decodeLine(line, mode) }.getOrNull() ?: return@joinToString line
            val pruned = filter.copy(rule = filter.rule.withoutLists(gone))
            if (pruned == filter) line else encodeLine(pruned, mode)
        }

    fun remove(raw: String?, id: Long): String = lines(raw).filterNot { idOf(it) == id }.joinToString("\n")

    /** Whether [raw] still holds lines of the flat format. */
    fun needsMigration(raw: String?): Boolean = lines(raw).any { !isV2(it) }

    /**
     * [raw] with every flat line rewritten as a rule, lists of every store kept
     * as they are. Lines that never read as a filter are dropped.
     */
    fun migrate(raw: String?): String = lines(raw).mapNotNull { line ->
        if (isV2(line)) return@mapNotNull line
        // No store owns NO_STORE, so every list stays a qualified ref and comes back out unchanged.
        runCatching { decodeFlatLine(line, NO_STORE) }.getOrNull()?.let { encodeLine(it, NO_STORE) }
    }.joinToString("\n")

    private const val NO_STORE = "\u0000"

    private fun lines(raw: String?): List<String> = raw.orEmpty().split('\n').filter { it.isNotBlank() }

    private fun fields(line: String): List<String> = line.split('|')

    private fun isV2(line: String): Boolean = line.startsWith("$V2|")

    private fun idOf(line: String): Long? = fields(line).getOrNull(if (isV2(line)) 1 else 0)?.toLongOrNull()

    private fun Rule.elsewhereRefs(): Set<String> =
        flatten().filterIsInstance<Rule.InList>().flatMapTo(HashSet()) { it.elsewhere }

    private fun splitList(value: String): List<String> = value.split(',').filter { it.isNotEmpty() }

    private fun encodeLine(filter: SavedFilter, mode: String): String =
        listOf(V2, filter.id.toString(), encode(filter.name), RuleCodec.encode(filter.rule, mode)).joinToString("|")

    private fun decodeLine(line: String, mode: String): SavedFilter? {
        if (!isV2(line)) return decodeFlatLine(line, mode)
        val f = fields(line)
        if (f.size != 4) return null
        val id = f[1].toLongOrNull() ?: return null
        // A ref of this store naming no list is dropped, and a top-level list condition with
        // none of its lists readable drops out, as a flat filter's did.
        val rule = RuleCodec.decode(f[3], mode)
            .mapLists { list -> list.copy(elsewhere = list.elsewhere.filterNotTo(HashSet()) { it.startsWith("$mode:") }) }
            .withoutLists { false }
        return SavedFilter(id = id, name = decode(f[2]), rule = rule)
    }

    private fun decodeFlatLine(line: String, mode: String): SavedFilter? {
        val f = fields(line)
        if (f.size < 7) return null
        val id = f[0].toLongOrNull() ?: return null
        val (here, elsewhere) = splitRefs(splitList(f[3]), mode)
        val criteria = FilterCriteria(
            due = splitList(f[2]).mapNotNull { runCatching { DueWindow.valueOf(it) }.getOrNull() }.toSet(),
            listIds = here,
            listsElsewhere = elsewhere,
            tags = splitList(f[4]).map(::decode).toSet(),
            tagMatch = runCatching { TagMatch.valueOf(f[5]) }.getOrDefault(TagMatch.ANY),
            minPriority = runCatching { Priority.valueOf(f[6]) }.getOrDefault(Priority.NONE),
        )
        return SavedFilter(id = id, name = decode(f[1]), criteria = criteria)
    }

    /** [refs] split into [mode]'s list ids and the other stores' refs as they are. */
    private fun splitRefs(refs: List<String>, mode: String): Pair<Set<Long>, Set<String>> {
        val (here, elsewhere) = refs.partition { it.startsWith("$mode:") }
        return here.mapNotNull { it.removePrefix("$mode:").toLongOrNull() }.toSet() to elsewhere.toSet()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun decode(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
}
