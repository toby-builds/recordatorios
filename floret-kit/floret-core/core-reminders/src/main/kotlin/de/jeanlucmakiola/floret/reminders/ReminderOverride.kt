package de.jeanlucmakiola.floret.reminders

/**
 * A target's override of the default reminder lead times — a list (Agendula) or
 * a calendar (Calendula). A target can carry several lead times at once ("1 week
 * before" *and* "on the day"), so the value is a set of minutes-before-due;
 * an app that only offers a single reminder just uses a one-element list.
 * Targets are keyed by id in the override map; this is the choice a picker
 * returns.
 */
sealed interface ReminderOverride {
    /** No override — the target uses the global default. */
    data object Inherit : ReminderOverride

    /** Explicit "no reminder" for this target, regardless of the global default. */
    data object None : ReminderOverride

    /**
     * Specific lead times in minutes before due (non-empty, distinct, ascending),
     * plus those counting back from the start instead ([fromStart], same form).
     */
    data class Minutes(val minutes: List<Int>, val fromStart: List<Int> = emptyList()) : ReminderOverride {
        /** Every lead, naming the date it counts from. */
        val leads: List<ReminderLead>
            get() = fromStart.map { ReminderLead(it, fromStart = true) } + minutes.asReminderLeads()

        companion object {
            /** [leads] split by the date they count from. */
            fun of(leads: List<ReminderLead>): Minutes {
                val norm = leads.normalizeReminders()
                return Minutes(
                    minutes = norm.filter { !it.fromStart }.map { it.minutes },
                    fromStart = norm.filter { it.fromStart }.map { it.minutes },
                )
            }
        }
    }
}

/** The lead times of a [ReminderOverride.Minutes]; empty for [ReminderOverride.Inherit] and [ReminderOverride.None]. */
fun ReminderOverride.minutesOrEmpty(): List<Int> = (this as? ReminderOverride.Minutes)?.minutes.orEmpty()

/** Distinct, ascending lead times — the canonical form stored and resolved. */
fun List<Int>.normalizeReminders(): List<Int> = distinct().sorted()

/**
 * The lead times for [id]: its override if one is set (an empty-list value means
 * an explicit "no reminder"), otherwise the global [default]. An empty result
 * means no reminder. Mirrors the absent/empty/value semantics of the override
 * map.
 */
fun <T> Map<Long, List<T>>.reminderLeadsFor(id: Long, default: List<T>): List<T> =
    if (containsKey(id)) getValue(id) else default

/**
 * Read [id]'s entry as a [ReminderOverride]: absent → [Inherit], empty → [None],
 * a non-empty value → [Minutes].
 */
fun Map<Long, List<Int>>.reminderOverrideFor(id: Long): ReminderOverride = when {
    !containsKey(id) -> ReminderOverride.Inherit
    getValue(id).isEmpty() -> ReminderOverride.None
    else -> ReminderOverride.Minutes(getValue(id))
}

/**
 * Apply [override] for [id] to this override map ([Inherit] removes the key).
 *
 * A minutes map cannot hold leads that count from the start: an override with
 * any [ReminderOverride.Minutes.fromStart] is refused rather than stored without
 * them (a start-only one would read back as an explicit "no reminder"). Use the
 * `Map<Long, List<ReminderLead>>` overload for those.
 */
fun MutableMap<Long, List<Int>>.applyReminderOverride(id: Long, override: ReminderOverride) {
    when (override) {
        ReminderOverride.Inherit -> remove(id)
        ReminderOverride.None -> put(id, emptyList())
        is ReminderOverride.Minutes -> {
            require(override.fromStart.isEmpty()) {
                "A minutes-only override map cannot store leads from the start: ${override.fromStart}"
            }
            put(id, override.minutes.normalizeReminders())
        }
    }
}

/**
 * The override a chosen lead-time set maps to when emitted from a picker. A
 * non-empty set is [ReminderOverride.Minutes]; an empty set (the last time was
 * cleared) reverts to [ReminderOverride.Inherit] on a per-target picker
 * ([allowInherit]) — so an accidental clear can't silently wipe the target's
 * default — and to explicit [ReminderOverride.None] otherwise (the global
 * default, where empty legitimately means no reminder). Pure, for unit tests.
 */
fun reminderOverrideForMinutes(minutes: List<Int>, allowInherit: Boolean): ReminderOverride {
    val norm = minutes.normalizeReminders()
    return when {
        norm.isNotEmpty() -> ReminderOverride.Minutes(norm)
        allowInherit -> ReminderOverride.Inherit
        else -> ReminderOverride.None
    }
}
