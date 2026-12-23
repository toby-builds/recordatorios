package de.jeanlucmakiola.agendula.ui.filters

import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule

/**
 * The advanced editor's view of a [Rule]: groups ([Rule.AllOf], [Rule.AnyOf],
 * either under a [Rule.Not]) holding conditions ([Rule.InList], [Rule.HasTag],
 * [Rule.MinPriority], [Rule.Due], [Rule.Start], each maybe under a [Rule.Not]) and further
 * groups. A path names a node by the child index at each group on the way down.
 */
typealias RulePath = List<Int>

/** What a condition checks. */
enum class RuleField { LIST, TAG, PRIORITY, DUE, START }

/** Whether this is a group, negated or not. */
val Rule.isGroup: Boolean
    get() = when (this) {
        is Rule.AllOf, is Rule.AnyOf -> true
        is Rule.Not -> child is Rule.AllOf || child is Rule.AnyOf
        else -> false
    }

/** Whether this group or condition is under a [Rule.Not]. */
val Rule.negated: Boolean get() = this is Rule.Not

/** The group or condition itself, without its [Rule.Not]. */
val Rule.positive: Rule get() = if (this is Rule.Not) child else this

/** A group's kind; `null` for a condition. */
val Rule.groupMatch: Match?
    get() = when (positive) {
        is Rule.AllOf -> Match.ALL
        is Rule.AnyOf -> Match.ANY
        else -> null
    }

/** A group's children; empty for a condition. */
val Rule.groupChildren: List<Rule>
    get() = when (val group = positive) {
        is Rule.AllOf -> group.children
        is Rule.AnyOf -> group.children
        else -> emptyList()
    }

/** What a condition checks; `null` for a group. */
val Rule.field: RuleField?
    get() = when (positive) {
        is Rule.InList -> RuleField.LIST
        is Rule.HasTag -> RuleField.TAG
        is Rule.MinPriority -> RuleField.PRIORITY
        is Rule.Due -> RuleField.DUE
        is Rule.Start -> RuleField.START
        else -> null
    }

/** This rule under a [Rule.Not], or out of it. */
fun Rule.toggleNot(): Rule = if (this is Rule.Not) child else Rule.Not(this)

/** [positive] replaced by [transform]'s result, keeping the [Rule.Not]. */
fun Rule.mapPositive(transform: (Rule) -> Rule): Rule =
    if (this is Rule.Not) Rule.Not(transform(child)) else transform(this)

/** This group as a group of [match], with the same children and negation. */
fun Rule.withGroupMatch(match: Match): Rule = mapPositive { group ->
    val children = group.groupChildren
    if (match == Match.ALL) Rule.AllOf(children) else Rule.AnyOf(children)
}

private fun Rule.withGroupChildren(children: List<Rule>): Rule = mapPositive { group ->
    if (group is Rule.AnyOf) Rule.AnyOf(children) else Rule.AllOf(children)
}

/** The node at [path]; `null` when there is none. */
fun Rule.at(path: RulePath): Rule? =
    if (path.isEmpty()) this else groupChildren.getOrNull(path.first())?.at(path.drop(1))

/** This rule with the node at [path] replaced by [transform]'s result; unchanged when there is none. */
fun Rule.updateAt(path: RulePath, transform: (Rule) -> Rule): Rule {
    if (path.isEmpty()) return transform(this)
    val children = groupChildren
    val index = path.first()
    if (index !in children.indices) return this
    return withGroupChildren(children.toMutableList().also { it[index] = it[index].updateAt(path.drop(1), transform) })
}

/** This rule without the node at [path]; the root can't be removed. */
fun Rule.removeAt(path: RulePath): Rule {
    if (path.isEmpty()) return this
    return updateAt(path.dropLast(1)) { group ->
        val children = group.groupChildren
        val index = path.last()
        if (index in children.indices) group.withGroupChildren(children.filterIndexed { i, _ -> i != index }) else group
    }
}

/** This rule with [child] added last to the group at [path]. */
fun Rule.addTo(path: RulePath, child: Rule): Rule = updateAt(path) { group ->
    if (group.isGroup) group.withGroupChildren(group.groupChildren + child) else group
}

/** A new, empty group for under [parent]: of the other kind, since one of the same adds nothing. */
fun newGroupUnder(parent: Rule): Rule = if (parent.groupMatch == Match.ANY) Rule.AllOf(emptyList()) else Rule.AnyOf(emptyList())

/**
 * This rule as the advanced editor shows it: a group at the root (a lone
 * condition goes into an all-of group) and no `not(not(…))`, which reads as
 * what it holds. Both mean the same as before.
 */
fun Rule.forAdvanced(): Rule {
    val tidy = withoutDoubleNegation()
    return if (tidy.isGroup) tidy else Rule.AllOf(listOf(tidy))
}

private fun Rule.withoutDoubleNegation(): Rule = when (this) {
    is Rule.Not -> if (child is Rule.Not) child.child.withoutDoubleNegation() else Rule.Not(child.withoutDoubleNegation())
    is Rule.AllOf -> Rule.AllOf(children.map { it.withoutDoubleNegation() })
    is Rule.AnyOf -> Rule.AnyOf(children.map { it.withoutDoubleNegation() })
    is Rule.InList, is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> this
}

/** Whether every task passes this rule by its shape alone, as an empty all-of group does. */
val Rule.admitsEverything: Boolean
    get() = when (this) {
        is Rule.AllOf -> children.all { it.admitsEverything }
        is Rule.AnyOf -> children.any { it.admitsEverything }
        is Rule.Not -> child.matchesNothing
        is Rule.MinPriority -> priority == Priority.NONE
        is Rule.InList, is Rule.HasTag, is Rule.Due, is Rule.Start -> false
    }

/** Whether no task passes this rule by its shape alone, as an empty any-of group or a list condition naming no list. */
val Rule.matchesNothing: Boolean
    get() = when (this) {
        is Rule.AllOf -> children.any { it.matchesNothing }
        is Rule.AnyOf -> children.all { it.matchesNothing }
        is Rule.Not -> child.admitsEverything
        is Rule.InList -> listIds.isEmpty() && elsewhere.isEmpty()
        is Rule.HasTag, is Rule.MinPriority, is Rule.Due, is Rule.Start -> false
    }

/** The values a due condition offers, besides "next N days". */
val DUE_CHOICES: List<DueSpec> = DueWindow.entries.map(DueSpec::Window) + listOf(DueSpec.ThisWeek, DueSpec.ThisMonth)

/** The values a start condition offers, besides "next N days": the due ones and *has a start date*. */
val START_CHOICES: List<DueSpec> = DueWindow.entries.map(DueSpec::Window) + listOf(DueSpec.Dated, DueSpec.ThisWeek, DueSpec.ThisMonth)

/** The "next N days" ranges offered before a custom one. */
val NEXT_DAYS_PRESETS: List<Int> = listOf(3, 7, 14, 30)

/** The longest "next N days" range that can be entered. */
const val NEXT_DAYS_MAX = 365

/** The priorities a condition can ask for at least. */
val PRIORITY_CHOICES: List<Priority> = listOf(Priority.LOW, Priority.MEDIUM, Priority.HIGH)
