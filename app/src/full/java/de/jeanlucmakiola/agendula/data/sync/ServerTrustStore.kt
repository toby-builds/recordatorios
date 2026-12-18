package de.jeanlucmakiola.agendula.data.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import de.jeanlucmakiola.agendula.data.di.SyncStateDataStore
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** What each account's user agreed to trust: pinned certificates and plain http. */
@Singleton
class ServerTrustStore @Inject constructor(
    @SyncStateDataStore private val dataStore: DataStore<Preferences>,
) {

    suspend fun get(accountId: Long): ServerTrust = read(dataStore.data.first(), accountId)

    fun observe(accountId: Long): Flow<ServerTrust> =
        dataStore.data.map { read(it, accountId) }.distinctUntilChanged()

    suspend fun put(accountId: Long, trust: ServerTrust) {
        dataStore.edit { keys(accountId).write(it, trust) }
    }

    suspend fun forget(accountId: Long) {
        dataStore.edit { keys(accountId).remove(it) }
    }

    private fun read(prefs: Preferences, accountId: Long) = keys(accountId).read(prefs)

    private fun keys(accountId: Long) =
        ServerTrustKeys("server_trust_certs_$accountId", "server_trust_cleartext_$accountId")
}
