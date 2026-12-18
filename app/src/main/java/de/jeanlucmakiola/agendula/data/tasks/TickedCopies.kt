package de.jeanlucmakiola.agendula.data.tasks

import android.content.SharedPreferences
import org.json.JSONObject
import kotlin.time.Instant

/**
 * What ticking a provider occurrence left: the copy the provider detached, and
 * the series' columns before and after the tick, so an undo can move it back.
 * [parentUid] is the parent a recurring sub-task's copy sits under. The
 * sub-tasks it reset are kept apart, in [TickResets].
 */
internal class Tick(
    val copyId: Long,
    val seriesId: Long?,
    val before: Map<String, Any?>?,
    val after: Map<String, Any?>?,
    val at: Long,
    val parentUid: String? = null,
)

/**
 * The provider keeps no record of its ticks, so they are kept here for
 * [HORIZON_MS]. A recurring sub-task's copy stays known after that in [known],
 * with the parent it sits under: a detached copy carries nothing that marks it
 * as one.
 */
internal class TickedCopies(private val prefs: () -> SharedPreferences, private val known: () -> SharedPreferences) {

    fun key(authority: String, taskId: Long, occurrenceStart: Instant) =
        "$authority|$taskId|${wholeSecond(occurrenceStart).epochSeconds}"

    fun get(key: String): Tick? = prefs().getString(key, null)?.let(::decode)

    /** The tick that left [copyId], with its key. */
    fun forCopy(authority: String, copyId: Long): Pair<String, Tick>? =
        prefs().all.entries.firstNotNullOfOrNull { (key, value) ->
            if (!key.startsWith("$authority|")) return@firstNotNullOfOrNull null
            (value as? String)?.let(::decode)?.takeIf { it.copyId == copyId }?.let { key to it }
        }

    /** Every recurring sub-task's copy a tick in Agendula left in [authority], with the UID of the parent it sits under. */
    fun copies(authority: String): Map<Long, String> {
        val copies = HashMap<Long, String>()
        known().all.forEach { (key, value) ->
            if (key.startsWith("$authority|")) key.substringAfter('|').toLongOrNull()?.let { id -> (value as? String)?.let { copies[id] = it } }
        }
        prefs().all.forEach { (key, value) ->
            if (!key.startsWith("$authority|")) return@forEach
            (value as? String)?.let(::decode)?.let { tick -> tick.parentUid?.let { copies[tick.copyId] = it } }
        }
        return copies
    }

    /** Forgets the known copies [ids] of [authority], whose rows are gone. */
    fun forget(authority: String, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        known().edit().apply { ids.forEach { remove(knownKey(authority, it)) } }.apply()
    }

    /** Records [tick] under [key]; ticks past [HORIZON_MS] go, their sub-task copies stay known. */
    fun put(key: String, tick: Tick) {
        val (stale, keep) = expire(prefs().all.mapValues { (_, value) -> (value as? String)?.let(::decode) }, tick.at)
        known().edit().apply {
            keep.forEach { (authority, kept) -> kept.forEach { (id, parent) -> putString(knownKey(authority, id), parent) } }
        }.apply()
        prefs().edit().apply {
            stale.forEach(::remove)
            putString(key, encode(tick))
        }.apply()
    }

    /** Drops the tick under [key], and its copy from the known ones: moving back deleted it, and its id may be reused. */
    fun remove(key: String) {
        val copy = get(key)?.copyId
        prefs().edit().remove(key).apply()
        if (copy != null) forget(key.substringBefore('|'), listOf(copy))
    }

    private fun knownKey(authority: String, copyId: Long) = "$authority|$copyId"

    private fun encode(tick: Tick): String = JSONObject().apply {
        put("copy", tick.copyId)
        put("at", tick.at)
        tick.seriesId?.let { put("series", it) }
        tick.before?.let { put("before", columns(it)) }
        tick.after?.let { put("after", columns(it)) }
        tick.parentUid?.let { put("parent", it) }
    }.toString()

    private fun columns(values: Map<String, Any?>) = JSONObject().apply {
        values.forEach { (column, value) -> put(column, value ?: JSONObject.NULL) }
    }

    private fun decode(raw: String): Tick? = runCatching {
        val json = JSONObject(raw)
        Tick(
            copyId = json.getLong("copy"),
            seriesId = if (json.has("series")) json.getLong("series") else null,
            before = json.optJSONObject("before")?.let(::values),
            after = json.optJSONObject("after")?.let(::values),
            at = json.getLong("at"),
            parentUid = if (json.has("parent")) json.getString("parent") else null,
        )
    }.getOrNull()

    private fun values(json: JSONObject): Map<String, Any?> = json.keys().asSequence().associateWith { column ->
        when (val value = json.get(column)) {
            JSONObject.NULL -> null
            is Number -> value.toLong()
            else -> value.toString()
        }
    }

    companion object {
        /** As long as the own store keeps a tick undoable. */
        const val HORIZON_MS = 30L * 24 * 60 * 60 * 1000

        /**
         * The keys of [ticks] past the horizon at [now], unreadable ones included,
         * and per authority the sub-task copies they leave, with their parent's
         * UID, which stay known after the tick goes. A top-level copy is not kept.
         */
        fun expire(ticks: Map<String, Tick?>, now: Long): Pair<Set<String>, Map<String, Map<Long, String>>> {
            val stale = ticks.filter { (_, tick) -> now - (tick?.at ?: 0L) > HORIZON_MS }
            val keep = stale.entries
                .mapNotNull { (key, tick) -> tick?.parentUid?.let { Triple(key.substringBefore('|'), tick.copyId, it) } }
                .groupBy({ it.first }, { it.second to it.third })
                .mapValues { it.value.toMap() }
            return stale.keys to keep
        }
    }
}
