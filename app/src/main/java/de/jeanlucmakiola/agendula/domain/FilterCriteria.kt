package de.jeanlucmakiola.agendula.domain

/**
 * The flat form of a filter, as the filter editor shows it: every criterion
 * must hold, and an empty one doesn't narrow. No [due] windows means any due
 * date, no [start] any start date, no lists any list, no [tags] any tag,
 * [Priority.NONE] any priority. [start] holds windows and [DueSpec.Dated] only.
 *
 * [listsElsewhere] are the filter's lists in other task stores, as stored (see
 * [Rule.InList.elsewhere]). With some of them but no [listIds] the filter
 * matches nothing here rather than every list.
 */
data class FilterCriteria(
    val due: Set<DueWindow> = emptySet(),
    val listIds: Set<Long> = emptySet(),
    val listsElsewhere: Set<String> = emptySet(),
    val tags: Set<String> = emptySet(),
    val tagMatch: TagMatch = TagMatch.ANY,
    val minPriority: Priority = Priority.NONE,
    val start: Set<DueSpec> = emptySet(),
) {
    init {
        require(start.all { it is DueSpec.Window || it == DueSpec.Dated }) { "Start ranges have no flat form: $start" }
    }

    /** Whether the filter narrows by list at all. */
    val anyList: Boolean get() = listIds.isEmpty() && listsElsewhere.isEmpty()

    /** These criteria as a rule: an [Rule.AllOf] of the criteria that narrow. */
    fun toRule(): Rule = Rule.AllOf(
        buildList {
            if (due.isNotEmpty()) add(Rule.AnyOf(DueWindow.entries.filter { it in due }.map { Rule.Due(DueSpec.Window(it)) }))
            if (start.isNotEmpty()) add(Rule.AnyOf(start.sortedBy(::flatStartRank).map(Rule::Start)))
            if (!anyList) add(Rule.InList(listIds, listsElsewhere))
            if (minPriority != Priority.NONE) add(Rule.MinPriority(minPriority))
            if (tags.isNotEmpty()) {
                val each = tags.sorted().map(Rule::HasTag)
                add(if (tagMatch == TagMatch.ALL) Rule.AllOf(each) else Rule.AnyOf(each))
            }
        },
    )

    companion object {
        /**
         * [rule] in flat form, or `null` when it has none: a [Rule.Not], a
         * relative due range, a group that mixes kinds of criteria, or one kind
         * given twice.
         */
        fun of(rule: Rule): FilterCriteria? {
            val parts = if (rule is Rule.AllOf) rule.children else listOf(rule)
            var criteria = FilterCriteria()
            val seen = mutableSetOf<Kind>()
            fun claim(kind: Kind): Boolean = seen.add(kind)
            for (part in parts) {
                criteria = when {
                    part is Rule.Due && part.spec is DueSpec.Window -> {
                        if (!claim(Kind.DUE)) return null
                        criteria.copy(due = setOf(part.spec.window))
                    }
                    part is Rule.Start && part.spec.isFlatStart -> {
                        if (!claim(Kind.START)) return null
                        criteria.copy(start = setOf(part.spec))
                    }
                    part is Rule.InList -> {
                        if (!claim(Kind.LISTS) || part.listIds.isEmpty() && part.elsewhere.isEmpty()) return null
                        criteria.copy(listIds = part.listIds, listsElsewhere = part.elsewhere)
                    }
                    part is Rule.MinPriority -> {
                        if (!claim(Kind.PRIORITY)) return null
                        criteria.copy(minPriority = part.priority)
                    }
                    // Tags straight under the top read as all of them.
                    part is Rule.HasTag -> {
                        if (Kind.TAG_GROUP in seen) return null
                        seen += Kind.TAGS
                        criteria.copy(tags = criteria.tags + part.tag, tagMatch = TagMatch.ALL)
                    }
                    else -> {
                        val group = groupOf(part) ?: return null
                        val windows = group.mapNotNull { ((it as? Rule.Due)?.spec as? DueSpec.Window)?.window }
                        val tags = group.mapNotNull { (it as? Rule.HasTag)?.tag }
                        val starts = group.mapNotNull { (it as? Rule.Start)?.spec?.takeIf { spec -> spec.isFlatStart } }
                        when {
                            part is Rule.AnyOf && starts.size == group.size -> {
                                if (!claim(Kind.START)) return null
                                criteria.copy(start = starts.toSet())
                            }
                            part is Rule.AnyOf && windows.size == group.size -> {
                                if (!claim(Kind.DUE)) return null
                                criteria.copy(due = windows.toSet())
                            }
                            tags.size == group.size -> {
                                if (!claim(Kind.TAGS) || !claim(Kind.TAG_GROUP)) return null
                                criteria.copy(tags = tags.toSet(), tagMatch = if (part is Rule.AllOf) TagMatch.ALL else TagMatch.ANY)
                            }
                            else -> return null
                        }
                    }
                }
            }
            return criteria
        }

        private enum class Kind { DUE, START, LISTS, PRIORITY, TAGS, TAG_GROUP }

        private val DueSpec.isFlatStart: Boolean get() = this is DueSpec.Window || this == DueSpec.Dated

        /** The windows in order, then *has a start date*. */
        private fun flatStartRank(spec: DueSpec): Int = (spec as? DueSpec.Window)?.window?.ordinal ?: DueWindow.entries.size

        /** The children of a non-empty [Rule.AllOf] or [Rule.AnyOf]; `null` for anything else. */
        private fun groupOf(rule: Rule): List<Rule>? = when (rule) {
            is Rule.AllOf -> rule.children
            is Rule.AnyOf -> rule.children
            else -> null
        }?.takeIf { it.isNotEmpty() }
    }
}
