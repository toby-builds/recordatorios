package de.jeanlucmakiola.agendula.ui.filters

import de.jeanlucmakiola.agendula.data.prefs.RuleCodec
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.Rule

/** What the bare rule editor is for, which names it and decides whether it offers *Save as filter*. */
enum class RulePurpose {
    /** A view's scope. */
    SCOPE,

    /** What a block shows: *Custom rules*, which can be saved as a filter. */
    SOURCE,
}

/**
 * What the rule editor hands back to the screen that opened it for a result:
 * the rules, or the filter they were saved as.
 */
sealed interface RuleEditResult {
    data class Rules(val rule: Rule) : RuleEditResult
    data class Filter(val filterId: Long) : RuleEditResult

    /** This result as a block's source. */
    val source: BlockSource
        get() = when (this) {
            is Rules -> BlockSource.Rules(rule)
            is Filter -> BlockSource.Filter(filterId)
        }

    fun encode(): String = when (this) {
        is Rules -> "rules:${RuleText.encode(rule)}"
        is Filter -> "filter:$filterId"
    }

    companion object {
        /** The key the result is put under in the opener's saved state. */
        const val KEY = "ruleEditResult"

        fun decode(text: String): RuleEditResult? = when {
            text.startsWith("rules:") -> RuleText.decode(text.removePrefix("rules:"))?.let(::Rules)
            text.startsWith("filter:") -> text.removePrefix("filter:").toLongOrNull()?.let(::Filter)
            else -> null
        }
    }
}

/** A rule as text, to hand between screens. Lists keep their ids, those of other stores their refs. */
internal object RuleText {
    private const val MODE = "here"

    fun encode(rule: Rule): String = RuleCodec.encode(rule, MODE)

    fun decode(text: String): Rule? = runCatching { RuleCodec.decode(text, MODE) }.getOrNull()
}
