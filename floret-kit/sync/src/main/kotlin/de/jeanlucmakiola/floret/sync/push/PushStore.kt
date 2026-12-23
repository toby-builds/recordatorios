package de.jeanlucmakiola.floret.sync.push

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import de.jeanlucmakiola.caldav.PushSupport
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.time.Instant

/**
 * Per synced collection: what its server offers for push, and our subscription there.
 * Kept out of backups, since a subscription names this device's endpoint.
 */
class PushStore(
    private val dataStore: DataStore<Preferences>,
) {

    data class CollectionPush(
        val collectionId: Long,
        /** Null when the server offers no push for the collection. */
        val support: PushSupport? = null,
        /** Where our subscription lives on the server; null when there is none. */
        val subscription: String? = null,
        /** The push endpoint [subscription] was registered for. */
        val endpoint: String? = null,
        val expires: Instant? = null,
    )

    suspend fun all(): Map<Long, CollectionPush> = decode(dataStore.data.first()[KEY].orEmpty())

    fun observe(): Flow<Map<Long, CollectionPush>> = dataStore.data.map { decode(it[KEY].orEmpty()) }

    /**
     * Records what the last sync read about each collection's push support.
     *
     * @return whether anything changed, which is what makes a registration due.
     */
    suspend fun recordSupport(support: Map<Long, PushSupport?>): Boolean {
        if (support.isEmpty()) return false
        var changed = false
        update { current ->
            support.forEach { (collectionId, found) ->
                val before = current[collectionId] ?: CollectionPush(collectionId)
                if (before.support != found) {
                    changed = true
                    current[collectionId] = before.copy(support = found)
                }
            }
        }
        return changed
    }

    suspend fun recordSubscription(collectionId: Long, subscription: String?, endpoint: String?, expires: Instant?) =
        update { current ->
            val before = current[collectionId] ?: CollectionPush(collectionId)
            current[collectionId] = before.copy(subscription = subscription, endpoint = endpoint, expires = expires)
        }

    suspend fun clearSubscription(collectionId: Long) = recordSubscription(collectionId, null, null, null)

    suspend fun forget(collectionIds: Set<Long>) {
        if (collectionIds.isEmpty()) return
        update { current -> collectionIds.forEach(current::remove) }
    }

    private suspend fun update(change: (MutableMap<Long, CollectionPush>) -> Unit) {
        dataStore.edit { prefs ->
            // Re-read inside `edit`, which DataStore serialises.
            val current = decode(prefs[KEY].orEmpty()).toMutableMap()
            change(current)
            prefs[KEY] = current.values
                .filter { it.support != null || it.subscription != null }
                .map(::encode)
                .toSet()
        }
    }

    private fun encode(push: CollectionPush): String = listOf(
        push.collectionId.toString(),
        push.support?.topic,
        push.support?.vapidPublicKey,
        push.subscription,
        push.endpoint,
        push.expires?.epochSeconds?.toString(),
    ).joinToString(SEPARATOR) { it?.let(::escape).orEmpty() }

    private fun decode(entries: Set<String>): Map<Long, CollectionPush> =
        entries.mapNotNull { entry ->
            val parts = entry.split(SEPARATOR).map { part -> part.takeIf { it.isNotEmpty() }?.let(::unescape) }
            if (parts.size != FIELDS) return@mapNotNull null
            val collectionId = parts[0]?.toLongOrNull() ?: return@mapNotNull null
            collectionId to CollectionPush(
                collectionId = collectionId,
                support = parts[1]?.let { PushSupport(topic = it, vapidPublicKey = parts[2]) },
                subscription = parts[3],
                endpoint = parts[4],
                expires = parts[5]?.toLongOrNull()?.let(Instant::fromEpochSeconds),
            )
        }.toMap()

    // Server-chosen strings, escaped so none contains the separator.
    private fun escape(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun unescape(value: String): String = URLDecoder.decode(value, "UTF-8")

    private companion object {
        val KEY = stringSetPreferencesKey("push_lists")
        const val SEPARATOR = "|"
        const val FIELDS = 6
    }
}
