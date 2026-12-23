package de.jeanlucmakiola.agendula.data.tasks

import android.content.SharedPreferences

/**
 * The sub-tasks a provider tick reset, as [SubtaskReset.encode] writes them,
 * kept for [TickedCopies.HORIZON_MS] under the series and the anchor the tick
 * moved it to: whether or not the provider left a copy that [TickedCopies]
 * could record, moving the series back from there finds them.
 */
internal class TickResets(private val prefs: () -> SharedPreferences) {

    fun put(authority: String, seriesId: Long, anchor: Long, reset: String, at: Long) {
        val stale = expire(prefs().all, at)
        prefs().edit().apply {
            stale.forEach(::remove)
            putString(key(authority, seriesId, anchor), encode(at, reset))
        }.apply()
    }

    fun get(authority: String, seriesId: Long, anchor: Long): String? =
        prefs().getString(key(authority, seriesId, anchor), null)?.let(::decode)

    fun remove(authority: String, seriesId: Long, anchor: Long) {
        prefs().edit().remove(key(authority, seriesId, anchor)).apply()
    }

    companion object {
        fun key(authority: String, seriesId: Long, anchor: Long) = "$authority|$seriesId|$anchor"

        fun encode(at: Long, reset: String) = "$at|$reset"

        /** The reset an entry holds, or null when it is not one. */
        fun decode(raw: String): String? = raw.substringBefore('|', "").toLongOrNull()?.let { raw.substringAfter('|') }

        /** The keys of [entries] past the horizon at [now], unreadable ones included. */
        fun expire(entries: Map<String, *>, now: Long): Set<String> = entries.filter { (_, value) ->
            val at = (value as? String)?.substringBefore('|', "")?.toLongOrNull() ?: 0L
            now - at > TickedCopies.HORIZON_MS
        }.keys
    }
}
