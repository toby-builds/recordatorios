package de.jeanlucmakiola.floret.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import de.jeanlucmakiola.floret.accounts.SyncedAccount
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Base64
import kotlin.time.Instant

/** A CalDAV account as the sync keeps it. */
data class SyncAccount(
    val id: Long = 0,
    /** `user@host`: the system account's name, and what the sync trigger keys off. */
    val displayName: String,
    /** The name the user gave it, or null for the default. */
    val label: String? = null,
    val principalUrl: String? = null,
    val homeSetUrl: String? = null,
    val username: String? = null,
    val lastSyncAt: Instant? = null,
    /** Why the last sync failed, in the engine's words; read through `SyncFailure.of`. */
    val lastSyncError: String? = null,
) {
    fun toSynced() = SyncedAccount(
        id = id,
        displayName = displayName,
        label = label,
        principalUrl = principalUrl,
        username = username,
        lastSyncAtMillis = lastSyncAt?.toEpochMilliseconds(),
        lastSyncError = lastSyncError,
    )
}

/**
 * Where the accounts live. Ids are never reused: credentials, trust and every
 * other per-account record are keyed by them.
 */
interface AccountStore {

    fun observeAll(): Flow<List<SyncAccount>>

    suspend fun all(): List<SyncAccount>

    suspend fun account(id: Long): SyncAccount?

    /** @return the new account's id. */
    suspend fun insert(account: SyncAccount): Long

    /** Replaces where and as whom the account signs in: principal, home set and username. */
    suspend fun update(account: SyncAccount)

    suspend fun delete(id: Long)

    /** Blank or null goes back to the default name. */
    suspend fun setLabel(id: Long, label: String?)

    /** @param at null when the account could not be synced at all, which clears the last time. */
    suspend fun recordSync(id: Long, at: Instant?, error: String?)
}

/** An [AccountStore] in a preferences [DataStore], for an app with no database of its own for them. */
class DataStoreAccountStore(private val dataStore: DataStore<Preferences>) : AccountStore {

    override fun observeAll(): Flow<List<SyncAccount>> =
        dataStore.data.map { prefs -> decodeAll(prefs) }

    override suspend fun all(): List<SyncAccount> = observeAll().first()

    override suspend fun account(id: Long): SyncAccount? = all().firstOrNull { it.id == id }

    override suspend fun insert(account: SyncAccount): Long {
        var id = 0L
        dataStore.edit { prefs ->
            val current = decodeAll(prefs)
            id = maxOf(prefs[NEXT_ID] ?: 1L, (current.maxOfOrNull { it.id } ?: 0L) + 1)
            prefs[NEXT_ID] = id + 1
            prefs[KEY] = (current + account.copy(id = id)).map(::encode).toSet()
        }
        return id
    }

    override suspend fun update(account: SyncAccount) = change(account.id) {
        it.copy(principalUrl = account.principalUrl, homeSetUrl = account.homeSetUrl, username = account.username)
    }

    override suspend fun delete(id: Long) {
        dataStore.edit { prefs ->
            prefs[KEY] = decodeAll(prefs).filterNot { it.id == id }.map(::encode).toSet()
        }
    }

    override suspend fun setLabel(id: Long, label: String?) = change(id) { it.copy(label = label?.trim()?.ifEmpty { null }) }

    override suspend fun recordSync(id: Long, at: Instant?, error: String?) = change(id) {
        it.copy(lastSyncAt = at, lastSyncError = error)
    }

    private suspend fun change(id: Long, transform: (SyncAccount) -> SyncAccount) {
        dataStore.edit { prefs ->
            prefs[KEY] = decodeAll(prefs).map { if (it.id == id) transform(it) else it }.map(::encode).toSet()
        }
    }

    private fun decodeAll(prefs: Preferences) = prefs[KEY].orEmpty().mapNotNull(::decode).sortedBy { it.id }

    private fun encode(account: SyncAccount): String = listOf(
        account.id.toString(),
        text(account.displayName),
        text(account.label),
        text(account.principalUrl),
        text(account.homeSetUrl),
        text(account.username),
        account.lastSyncAt?.toEpochMilliseconds()?.toString().orEmpty(),
        text(account.lastSyncError),
    ).joinToString(SEPARATOR)

    private fun decode(entry: String): SyncAccount? {
        val parts = entry.split(SEPARATOR)
        if (parts.size != FIELDS) return null
        return SyncAccount(
            id = parts[0].toLongOrNull() ?: return null,
            displayName = untext(parts[1]) ?: return null,
            label = untext(parts[2]),
            principalUrl = untext(parts[3]),
            homeSetUrl = untext(parts[4]),
            username = untext(parts[5]),
            lastSyncAt = parts[6].toLongOrNull()?.let(Instant::fromEpochMilliseconds),
            lastSyncError = untext(parts[7]),
        )
    }

    /** Null as empty; anything else Base64, so no value can hold the separator. */
    private fun text(value: String?): String =
        value?.let { "=" + Base64.getUrlEncoder().encodeToString(it.toByteArray(Charsets.UTF_8)) }.orEmpty()

    private fun untext(value: String): String? =
        value.takeIf { it.startsWith("=") }?.let {
            runCatching { String(Base64.getUrlDecoder().decode(it.substring(1)), Charsets.UTF_8) }.getOrNull()
        }

    private companion object {
        val KEY = stringSetPreferencesKey("sync_accounts")
        val NEXT_ID = longPreferencesKey("sync_accounts_next_id")
        const val SEPARATOR = "|"
        const val FIELDS = 8
    }
}
