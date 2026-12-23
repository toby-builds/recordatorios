package de.jeanlucmakiola.agendula.data.prefs

import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The stored grammar of a [Rule], shared by saved filters ([SavedFilterCodec])
 * and views ([ViewCodec]): nested calls `and(…)`, `or(…)`, `not(…)`,
 * `list(OWN%3A3,…)`, `tag(…)`, `prio(HIGH)`, `due(TODAY)` or `due(DATED)`,
 * `range(week|month)` or `range(next,7)`, and for the start date `start(TODAY)`,
 * `start(DATED)`, `start(week|month)` or `start(next,7)`. Tags and list refs are URL-encoded,
 * and list ids are qualified by the store they belong to (`OWN:3`), since each
 * store numbers its lists on its own.
 *
 * Fixed once released, and part of both formats: a change here is a change to
 * both, with a version bump and a data migration for each. New conditions may
 * be added (as `start(…)` and `due(DATED)` were in 1.6); every earlier rule
 * still reads the same.
 */
internal object RuleCodec {

    /** [rule] as text, [mode]'s list ids qualified by it. */
    fun encode(rule: Rule, mode: String): String = when (rule) {
        is Rule.AllOf -> "and(${rule.children.joinToString(",") { encode(it, mode) }})"
        is Rule.AnyOf -> "or(${rule.children.joinToString(",") { encode(it, mode) }})"
        is Rule.Not -> "not(${encode(rule.child, mode)})"
        is Rule.InList -> {
            val refs = rule.listIds.sorted().map { "$mode:$it" } + rule.elsewhere.sorted()
            "list(${refs.joinToString(",") { encodeText(it) }})"
        }
        is Rule.HasTag -> "tag(${encodeText(rule.tag)})"
        is Rule.MinPriority -> "prio(${rule.priority.name})"
        is Rule.Due -> when (val spec = rule.spec) {
            is DueSpec.Window, DueSpec.Dated -> "due(${specArgs(spec)})"
            is DueSpec.Range -> "range(${specArgs(spec)})"
        }
        is Rule.Start -> "start(${specArgs(rule.spec)})"
    }

    private fun specArgs(spec: DueSpec): String = when (spec) {
        is DueSpec.Window -> spec.window.name
        DueSpec.Dated -> DATED
        DueSpec.ThisWeek -> "week"
        DueSpec.ThisMonth -> "month"
        is DueSpec.NextDays -> "next,${spec.days}"
    }

    private const val DATED = "DATED"


    /**
     * The rule [text] holds, with [mode]'s list ids; throws on text that isn't
     * the grammar. It prunes nothing: what [encode] wrote reads back equal.
     */
    fun decode(text: String, mode: String): Rule = RuleParser(text, mode).parse()

    /** Reads the grammar [encode] writes. */
    private class RuleParser(private val text: String, private val mode: String) {
        private var at = 0

        fun parse(): Rule = rule().also { require(at == text.length) { "Trailing input at $at" } }

        private fun rule(): Rule {
            val name = atom()
            expect('(')
            val rule = when (name) {
                "and" -> Rule.AllOf(list(::rule))
                "or" -> Rule.AnyOf(list(::rule))
                "not" -> Rule.Not(rule())
                "list" -> listRule(list(::atom).map(::decodeText))
                "tag" -> Rule.HasTag(decodeText(atom()))
                "prio" -> Rule.MinPriority(Priority.valueOf(atom()))
                "due" -> Rule.Due(window(atom()))
                "range" -> Rule.Due(range(list(::atom)))
                "start" -> Rule.Start(startSpec(list(::atom)))
                else -> throw IllegalArgumentException("Unknown rule $name")
            }
            expect(')')
            return rule
        }

        /** [mode]'s list ids; any other ref, one that names no id included, is kept as it is. */
        private fun listRule(refs: List<String>): Rule.InList {
            val here = HashSet<Long>()
            val elsewhere = HashSet<String>()
            refs.forEach { ref ->
                ref.removePrefix("$mode:").takeIf { it != ref }?.toLongOrNull()?.let(here::add) ?: elsewhere.add(ref)
            }
            return Rule.InList(here, elsewhere)
        }

        private fun window(arg: String): DueSpec = if (arg == DATED) DueSpec.Dated else DueSpec.Window(DueWindow.valueOf(arg))

        /** A window or `DATED` (upper case), else a range. */
        private fun startSpec(args: List<String>): DueSpec =
            if (args.size == 1 && args[0].firstOrNull()?.isUpperCase() == true) window(args[0]) else range(args)

        private fun range(args: List<String>): DueSpec.Range = when {
            args == listOf("week") -> DueSpec.ThisWeek
            args == listOf("month") -> DueSpec.ThisMonth
            args.size == 2 && args[0] == "next" -> DueSpec.NextDays(args[1].toInt())
            else -> throw IllegalArgumentException("Unknown range $args")
        }

        /** Comma-separated [item]s up to the closing parenthesis, which stays unread. */
        private fun <T> list(item: () -> T): List<T> {
            if (peek() == ')') return emptyList()
            val items = mutableListOf(item())
            while (peek() == ',') {
                at++
                items += item()
            }
            return items
        }

        private fun atom(): String {
            val start = at
            while (at < text.length && text[at] !in "(),") at++
            return text.substring(start, at)
        }

        private fun peek(): Char? = text.getOrNull(at)

        private fun expect(c: Char) {
            require(peek() == c) { "Expected $c at $at" }
            at++
        }
    }

    private fun encodeText(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun decodeText(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
}
