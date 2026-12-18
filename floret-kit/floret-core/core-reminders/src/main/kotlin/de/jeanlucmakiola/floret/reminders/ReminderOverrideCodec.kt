package de.jeanlucmakiola.floret.reminders

/**
 * Encodes a per-target reminder-override map (`id → lead times`, where an empty
 * list is an explicit "no reminder") to and from a single stored string, e.g.
 * `"12:30,60;7:none"`.
 *
 * Three separators, all configurable because each app already has bytes on disk
 * in its own dialect and the stored format must stay stable:
 *   - [entrySep] between targets (`;`)
 *   - [keyValueSep] between a target id and its lead times (Agendula `:`,
 *     Calendula `=`)
 *   - [listSep] between lead times within one target (`,`)
 *
 * A single legacy value (`id:30`, no [listSep]) still parses to a one-element
 * list, and a one-element list serialises back with no [listSep] — so an app
 * that stored a single value per target before multi-reminders round-trips
 * byte-identically. Only the exact [noneToken] means an explicit no-reminder
 * override (empty list); a non-sentinel value that parses to no valid minutes is
 * garbage and drops the entry, so the target inherits the global default rather
 * than silently reading as "no reminder". Never change an app's separators after
 * release without a migration.
 */
class ReminderOverrideCodec(
    private val entrySep: String = ";",
    private val keyValueSep: String = ":",
    private val listSep: String = ",",
    private val noneToken: String = "none",
) {
    /** Decode the stored string into a map (an empty-list value = explicit no-reminder). */
    fun parse(stored: String?): Map<Long, List<Int>> {
        if (stored.isNullOrBlank()) return emptyMap()
        return stored.split(entrySep).mapNotNull { entry ->
            val parts = entry.split(keyValueSep).takeIf { it.size == 2 } ?: return@mapNotNull null
            val id = parts[0].trim().toLongOrNull() ?: return@mapNotNull null
            when (val value = parts[1].trim()) {
                noneToken -> id to emptyList()
                else -> value.split(listSep).mapNotNull { it.trim().toIntOrNull() }
                    .normalizeReminders().takeIf { it.isNotEmpty() }?.let { id to it }
                    ?: return@mapNotNull null
            }
        }.toMap()
    }

    /**
     * As [parse], for a map whose leads name their date ([ReminderLead.toToken]).
     * A value written by [serialize] reads as leads counting back from due.
     */
    fun parseLeads(stored: String?): Map<Long, List<ReminderLead>> {
        if (stored.isNullOrBlank()) return emptyMap()
        return stored.split(entrySep).mapNotNull { entry ->
            val parts = entry.split(keyValueSep).takeIf { it.size == 2 } ?: return@mapNotNull null
            val id = parts[0].trim().toLongOrNull() ?: return@mapNotNull null
            when (val value = parts[1].trim()) {
                noneToken -> id to emptyList()
                else -> value.split(listSep).mapNotNull(ReminderLead::parse)
                    .normalizeReminders().takeIf { it.isNotEmpty() }?.let { id to it }
                    ?: return@mapNotNull null
            }
        }.toMap()
    }

    /** Encode a map read by [parseLeads] back to its stored string form. */
    fun serializeLeads(map: Map<Long, List<ReminderLead>>): String =
        map.entries.joinToString(entrySep) { (id, leads) ->
            val value =
                if (leads.isEmpty()) noneToken
                else leads.normalizeReminders().joinToString(listSep) { it.toToken() }
            "$id$keyValueSep$value"
        }

    /** Encode the map back to its stored string form. */
    fun serialize(map: Map<Long, List<Int>>): String =
        map.entries.joinToString(entrySep) { (id, minutes) ->
            val value =
                if (minutes.isEmpty()) noneToken
                else minutes.normalizeReminders().joinToString(listSep) { it.toString() }
            "$id$keyValueSep$value"
        }

    companion object {
        /** Agendula's dialect: `id:minutes` entries joined by `;`. */
        val DEFAULT = ReminderOverrideCodec()
    }
}
