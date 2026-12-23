package de.jeanlucmakiola.agendula.ui.filters

import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.TagMatch

/** How the conditions of a group combine: every one ([ALL]) or at least one ([ANY]). */
enum class Match { ALL, ANY }

/**
 * A rule as the simple editor shows it: up to five criteria joined by [match],
 * each of which can be turned round with *is not*. An empty criterion doesn't
 * narrow: no [due] means any due date, no [start] any start date, no lists any
 * list, no [tags] any tag, [Priority.NONE] any priority.
 *
 * [toRule] writes, in this order, the criteria that narrow:
 * - due: `or(due…)` over [due], under `not(…)` when [dueNegated];
 * - start: `or(start…)` over [start], under `not(…)` when [startNegated];
 * - lists: `list(…)`, under `not(…)` when [listsNegated];
 * - priority: `prio(…)`;
 * - tags: `or(tag…)`, or `and(tag…)` for [TagMatch.ALL], under `not(…)` when [tagsNegated];
 *
 * all inside `and(…)` for [Match.ALL] or `or(…)` for [Match.ANY]. A form that
 * narrows by nothing is every task, whatever [match] says.
 *
 * [of] reads those rules back unchanged, plus a few shapes that mean the same
 * (see [of]); anything else needs the advanced editor.
 */
data class SimpleRule(
    val match: Match = Match.ALL,
    val due: Set<DueSpec> = emptySet(),
    val dueNegated: Boolean = false,
    val listIds: Set<Long> = emptySet(),
    val listsElsewhere: Set<String> = emptySet(),
    val listsNegated: Boolean = false,
    val tags: Set<String> = emptySet(),
    val tagMatch: TagMatch = TagMatch.ANY,
    val tagsNegated: Boolean = false,
    val minPriority: Priority = Priority.NONE,
    val start: Set<DueSpec> = emptySet(),
    val startNegated: Boolean = false,
) {
    /** Whether the form narrows by list at all. */
    val anyList: Boolean get() = listIds.isEmpty() && listsElsewhere.isEmpty()

    /** The "next N days" range among [due], if one is picked. */
    val nextDays: DueSpec.NextDays? get() = due.firstNotNullOfOrNull { it as? DueSpec.NextDays }

    /** The "next N days" range among [start], if one is picked. */
    val startNextDays: DueSpec.NextDays? get() = start.firstNotNullOfOrNull { it as? DueSpec.NextDays }

    /** [due] with [spec] added, or taken out when it is there. A second "next N days" replaces the first. */
    fun toggleDue(spec: DueSpec): SimpleRule = copy(due = due.toggleSpec(spec))

    /** [due] with the "next N days" range set to [spec], or dropped for `null`. */
    fun withNextDays(spec: DueSpec.NextDays?): SimpleRule = copy(due = due.withNextDays(spec))

    /** [start] with [spec] added, or taken out when it is there, as [toggleDue]. */
    fun toggleStart(spec: DueSpec): SimpleRule = copy(start = start.toggleSpec(spec))

    /** [start] with the "next N days" range set to [spec], or dropped for `null`. */
    fun withStartNextDays(spec: DueSpec.NextDays?): SimpleRule = copy(start = start.withNextDays(spec))

    /** This form with *is not* dropped from the sections that pick nothing, where it can't apply. */
    fun tidy(): SimpleRule = copy(
        dueNegated = dueNegated && due.isNotEmpty(),
        startNegated = startNegated && start.isNotEmpty(),
        listsNegated = listsNegated && !anyList,
        tagsNegated = tagsNegated && tags.isNotEmpty(),
    )

    fun toRule(): Rule {
        val parts = buildList {
            if (due.isNotEmpty()) add(Rule.AnyOf(due.sortedBy(::dueRank).map(Rule::Due)).negatedIf(dueNegated))
            if (start.isNotEmpty()) add(Rule.AnyOf(start.sortedBy(::dueRank).map(Rule::Start)).negatedIf(startNegated))
            if (!anyList) add(Rule.InList(listIds, listsElsewhere).negatedIf(listsNegated))
            if (minPriority != Priority.NONE) add(Rule.MinPriority(minPriority))
            if (tags.isNotEmpty()) {
                val each = tags.sorted().map(Rule::HasTag)
                add((if (tagMatch == TagMatch.ALL) Rule.AllOf(each) else Rule.AnyOf(each)).negatedIf(tagsNegated))
            }
        }
        return if (match == Match.ANY && parts.isNotEmpty()) Rule.AnyOf(parts) else Rule.AllOf(parts)
    }

    companion object {
        /**
         * [rule] as the simple form, or `null` when it has none. The form reads:
         * - what [toRule] writes, so `of(form.toRule()) == form` for any form that
         *   narrows, and `of(rule)!!.toRule() == rule` for any rule [toRule] wrote;
         * - a lone criterion in place of the `and(…)`, as a pinned list's scope is;
         * - each criterion in any order, and as its bare condition (`tag(a)` for
         *   `or(tag(a))`, `due(TODAY)` for `or(due(TODAY))`);
         * - several bare tags straight in the top group, read with its own
         *   all/any, and several bare due conditions in an `or(…)` top group.
         *
         * Those read back written the canonical way, meaning the same. Not readable:
         * a criterion given twice in other ways, a negated priority, a `not(not(…))`,
         * an empty or doubled-up due/tag group, two "next N days", a list condition
         * naming no list, nested groups beyond these, and an empty `or()`, which
         * matches nothing.
         */
        fun of(rule: Rule): SimpleRule? {
            val (match, parts) = when (rule) {
                is Rule.AllOf -> Match.ALL to rule.children
                is Rule.AnyOf -> if (rule.children.isEmpty()) return null else Match.ANY to rule.children
                else -> Match.ALL to listOf(rule)
            }
            val pieces = parts.map { piece(it) ?: return null }.groupBy { it::class }
            var form = SimpleRule(match = match)
            for ((_, kind) in pieces) {
                val merged = if (kind.size == 1) kind.single() else merge(kind, match) ?: return null
                form = when (merged) {
                    is Piece.Due -> {
                        if (merged.specs.count { it is DueSpec.NextDays } > 1) return null
                        form.copy(due = merged.specs, dueNegated = merged.negated)
                    }
                    is Piece.Start -> {
                        if (merged.specs.count { it is DueSpec.NextDays } > 1) return null
                        form.copy(start = merged.specs, startNegated = merged.negated)
                    }
                    is Piece.Lists -> form.copy(
                        listIds = merged.list.listIds,
                        listsElsewhere = merged.list.elsewhere,
                        listsNegated = merged.negated,
                    )
                    is Piece.Prio -> form.copy(minPriority = merged.priority)
                    is Piece.Tags -> form.copy(
                        tags = merged.tags,
                        tagMatch = merged.match ?: TagMatch.ANY,
                        tagsNegated = merged.negated,
                    )
                }
            }
            return form
        }

        /** One criterion of the top group; [bare] when it was a lone condition, not a group of them. */
        private sealed interface Piece {
            val negated: Boolean
            val bare: Boolean

            data class Due(val specs: Set<DueSpec>, override val negated: Boolean, override val bare: Boolean) : Piece
            data class Start(val specs: Set<DueSpec>, override val negated: Boolean, override val bare: Boolean) : Piece
            data class Lists(val list: Rule.InList, override val negated: Boolean) : Piece {
                override val bare get() = true
            }
            data class Prio(val priority: Priority) : Piece {
                override val negated get() = false
                override val bare get() = true
            }

            /** [match] is `null` for a bare tag, which reads either way. */
            data class Tags(val tags: Set<String>, val match: TagMatch?, override val negated: Boolean, override val bare: Boolean) : Piece
        }

        private fun piece(part: Rule): Piece? {
            val negated = part is Rule.Not
            val inner = if (part is Rule.Not) part.child else part
            return when (inner) {
                is Rule.Due -> Piece.Due(setOf(inner.spec), negated, bare = true)
                is Rule.Start -> Piece.Start(setOf(inner.spec), negated, bare = true)
                is Rule.InList -> if (inner.listIds.isEmpty() && inner.elsewhere.isEmpty()) null else Piece.Lists(inner, negated)
                is Rule.MinPriority -> if (negated || inner.priority == Priority.NONE) null else Piece.Prio(inner.priority)
                is Rule.HasTag -> Piece.Tags(setOf(inner.tag), null, negated, bare = true)
                is Rule.AnyOf -> group(inner.children, TagMatch.ANY, negated, dueAllowed = true)
                is Rule.AllOf -> group(inner.children, TagMatch.ALL, negated, dueAllowed = false)
                is Rule.Not -> null
            }
        }

        /** A group of due or start conditions (an `or` only) or of tags; `null` for anything else, or a repeat. */
        private fun group(children: List<Rule>, match: TagMatch, negated: Boolean, dueAllowed: Boolean): Piece? {
            if (children.isEmpty()) return null
            val specs = children.mapNotNull { (it as? Rule.Due)?.spec }
            val starts = children.mapNotNull { (it as? Rule.Start)?.spec }
            val tags = children.mapNotNull { (it as? Rule.HasTag)?.tag }
            return when {
                dueAllowed && specs.size == children.size && specs.toSet().size == specs.size ->
                    Piece.Due(specs.toSet(), negated, bare = false)
                dueAllowed && starts.size == children.size && starts.toSet().size == starts.size ->
                    Piece.Start(starts.toSet(), negated, bare = false)
                tags.size == children.size && tags.toSet().size == tags.size ->
                    Piece.Tags(tags.toSet(), match, negated, bare = false)
                else -> null
            }
        }

        /** Bare tags joined by the top group, or bare due (or start) conditions under an `or(…)` top. */
        private fun merge(pieces: List<Piece>, top: Match): Piece? {
            if (pieces.any { it.negated || !it.bare }) return null
            return when (val first = pieces.first()) {
                is Piece.Tags -> {
                    val tags = pieces.flatMap { (it as Piece.Tags).tags }
                    if (tags.toSet().size != tags.size) return null
                    Piece.Tags(tags.toSet(), if (top == Match.ALL) TagMatch.ALL else TagMatch.ANY, negated = false, bare = false)
                }
                is Piece.Due -> {
                    if (top != Match.ANY) return null
                    val specs = pieces.flatMap { (it as Piece.Due).specs }
                    if (specs.toSet().size != specs.size) return null
                    first.copy(specs = specs.toSet(), bare = false)
                }
                is Piece.Start -> {
                    if (top != Match.ANY) return null
                    val specs = pieces.flatMap { (it as Piece.Start).specs }
                    if (specs.toSet().size != specs.size) return null
                    first.copy(specs = specs.toSet(), bare = false)
                }
                is Piece.Lists, is Piece.Prio -> null
            }
        }

        /** The order [toRule] writes due and start conditions in: the windows as listed, *dated*, then the ranges. */
        internal fun dueRank(spec: DueSpec): Int = when (spec) {
            is DueSpec.Window -> spec.window.ordinal
            DueSpec.Dated -> DueWindow.entries.size
            DueSpec.ThisWeek -> DueWindow.entries.size + 1
            DueSpec.ThisMonth -> DueWindow.entries.size + 2
            is DueSpec.NextDays -> DueWindow.entries.size + 3
        }
    }
}

private fun Rule.negatedIf(negated: Boolean): Rule = if (negated) Rule.Not(this) else this

private fun Set<DueSpec>.toggleSpec(spec: DueSpec): Set<DueSpec> = when {
    spec in this -> this - spec
    spec is DueSpec.NextDays -> withNextDays(spec)
    else -> this + spec
}

private fun Set<DueSpec>.withNextDays(spec: DueSpec.NextDays?): Set<DueSpec> =
    filterNot { it is DueSpec.NextDays }.toSet() + listOfNotNull(spec)
