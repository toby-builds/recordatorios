package de.jeanlucmakiola.floret.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.time.Instant

class DataStoreAccountStoreTest {

    @TempDir lateinit var directory: File

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(directory, "accounts.preferences_pb") }
    }

    private val store by lazy { DataStoreAccountStore(dataStore) }

    @AfterEach fun tearDown() = scope.cancel()

    @Test
    fun `an account survives a round trip, separators and all`() = runTest {
        val account = SyncAccount(
            displayName = "me|you@cloud.example.com",
            label = "Work = home",
            principalUrl = "https://cloud.example.com/remote.php/dav/principals/users/me/",
            homeSetUrl = null,
            username = "me",
            lastSyncAt = Instant.fromEpochMilliseconds(1_700_000_000_000),
            lastSyncError = "HTTP 503 | retry",
        )

        val id = store.insert(account)

        assertThat(store.account(id)).isEqualTo(account.copy(id = id))
    }

    @Test
    fun `ids are never reused`() = runTest {
        val first = store.insert(SyncAccount(displayName = "a"))
        store.delete(first)

        val second = store.insert(SyncAccount(displayName = "b"))

        assertThat(second).isGreaterThan(first)
    }

    @Test
    fun `a failed sync clears the last time`() = runTest {
        val id = store.insert(SyncAccount(displayName = "a"))
        store.recordSync(id, Instant.fromEpochMilliseconds(5), null)

        store.recordSync(id, at = null, error = "no stored password")

        val account = store.account(id)!!
        assertThat(account.lastSyncAt).isNull()
        assertThat(account.lastSyncError).isEqualTo("no stored password")
    }

    @Test
    fun `an update changes where the account signs in, not what it is called`() = runTest {
        val id = store.insert(SyncAccount(displayName = "a", label = "Mine", username = "old"))

        store.update(SyncAccount(id = id, displayName = "ignored", principalUrl = "https://new/", username = "new"))

        val account = store.account(id)!!
        assertThat(account.displayName).isEqualTo("a")
        assertThat(account.label).isEqualTo("Mine")
        assertThat(account.principalUrl).isEqualTo("https://new/")
        assertThat(account.username).isEqualTo("new")
    }

    @Test
    fun `a blank label goes back to the default`() = runTest {
        val id = store.insert(SyncAccount(displayName = "a", label = "Mine"))

        store.setLabel(id, "  ")

        assertThat(store.account(id)!!.label).isNull()
    }
}
