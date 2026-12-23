package de.jeanlucmakiola.floret.reminders

/**
 * One reminder lead time and the date it counts back from: the target's start
 * when [fromStart], otherwise its due/end date. An app whose targets have one
 * date only never sets [fromStart], and its leads are plain minutes.
 */
data class ReminderLead(val minutes: Int, val fromStart: Boolean = false) {

    /** The stored form: `30` before due, `s30` before start. */
    fun toToken(): String = if (fromStart) "$START_PREFIX$minutes" else minutes.toString()

    companion object {
        private const val START_PREFIX = "s"

        /** [toToken] read back, or null when [token] is not one. */
        fun parse(token: String): ReminderLead? {
            val text = token.trim()
            val fromStart = text.startsWith(START_PREFIX)
            val minutes = text.removePrefix(START_PREFIX).toIntOrNull() ?: return null
            return ReminderLead(minutes, fromStart)
        }
    }
}

/** Distinct, start's first, then ascending — the canonical form stored and resolved. */
@JvmName("normalizeReminderLeads")
fun List<ReminderLead>.normalizeReminders(): List<ReminderLead> =
    distinct().sortedWith(compareBy({ !it.fromStart }, { it.minutes }))

/** Each lead as one counting back from the due/end date. */
fun List<Int>.asReminderLeads(): List<ReminderLead> = map { ReminderLead(it) }

/** As [reminderOverrideFor], for an override map that names each lead's date. */
@JvmName("reminderLeadOverrideFor")
fun Map<Long, List<ReminderLead>>.reminderOverrideFor(id: Long): ReminderOverride = when {
    !containsKey(id) -> ReminderOverride.Inherit
    getValue(id).isEmpty() -> ReminderOverride.None
    else -> ReminderOverride.Minutes.of(getValue(id))
}

/** As [applyReminderOverride], for an override map that names each lead's date. */
@JvmName("applyReminderLeadOverride")
fun MutableMap<Long, List<ReminderLead>>.applyReminderOverride(id: Long, override: ReminderOverride) {
    when (override) {
        ReminderOverride.Inherit -> remove(id)
        ReminderOverride.None -> put(id, emptyList())
        is ReminderOverride.Minutes -> put(id, override.leads.normalizeReminders())
    }
}

/** As [reminderOverrideForMinutes], for leads that name their date. */
fun reminderOverrideForLeads(leads: List<ReminderLead>, allowInherit: Boolean): ReminderOverride {
    val norm = leads.normalizeReminders()
    return when {
        norm.isNotEmpty() -> ReminderOverride.Minutes.of(norm)
        allowInherit -> ReminderOverride.Inherit
        else -> ReminderOverride.None
    }
}
