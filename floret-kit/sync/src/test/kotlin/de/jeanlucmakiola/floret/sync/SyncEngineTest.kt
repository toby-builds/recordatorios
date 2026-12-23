package de.jeanlucmakiola.floret.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.caldav.PutOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.time.Clock
import kotlin.time.Instant

/** One account's collections, without a network. */
class SyncEngineTest {

    @TempDir lateinit var directory: File

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(directory, "state.preferences_pb") }
    }

    private val accounts by lazy { DataStoreAccountStore(dataStore) }
    private val quarantine by lazy { QuarantineStore(dataStore) }
    private val cadence by lazy { SyncCadenceStore(dataStore) }
    private val store = FakeStore()

    private val engine by lazy {
        SyncEngine(
            accounts = accounts,
            store = store,
            credentials = CredentialStore(dataStore, keyAlias = "test"),
            quarantine = quarantine,
            cadence = cadence,
            accountState = AccountStateStore(dataStore),
            notices = SyncNoticeStore(dataStore),
            availability = SyncAvailability.ALWAYS,
            push = null,
            trust = ServerTrustStore(dataStore),
            userAgent = "Test",
            components = CalendarComponent.EVENTS,
            io = Dispatchers.Unconfined,
        )
    }

    private val remotes = mapOf(
        "http://server/dav/a/" to FakeRemote("http://server/dav/a/".toHttpUrl()),
        "http://server/dav/b/" to FakeRemote("http://server/dav/b/".toHttpUrl()),
    )

    @AfterEach fun tearDown() = scope.cancel()

    @Test
    fun `a collection owing a delete goes first`() = runTest {
        val account = account()
        store.collections.value = listOf(
            LocalCollection(id = 1, accountId = account.id, name = "A", href = "http://server/dav/a/"),
            LocalCollection(id = 2, accountId = account.id, name = "B", href = "http://server/dav/b/", owesDeletes = true),
        )

        val reports = engine.syncCollections(account) { remotes.getValue(it.toString()) }

        assertThat(reports.map { it.collectionId }).containsExactly(2L, 1L).inOrder()
    }

    @Test
    fun `a failed collection is recorded, the rest still sync`() = runTest {
        val account = account()
        store.collections.value = listOf(
            LocalCollection(id = 1, accountId = account.id, name = "A", href = "http://server/dav/a/"),
            LocalCollection(id = 2, accountId = account.id, name = "Broken", href = null),
        )
        remotes.getValue("http://server/dav/a/").put("one.ics", vevent("u", "Hi"))

        val reports = engine.syncCollections(account) { remotes.getValue(it.toString()) }

        assertThat(reports.first { it.collectionId == 1L }.downloaded).isEqualTo(1)
        val stored = accounts.account(account.id)!!
        assertThat(stored.lastSyncAt).isNotNull()
        // Read back through SyncFailure as a misconfiguration the user can act on.
        assertThat(stored.lastSyncError).contains("has no collection URL")
    }

    @Test
    fun `only this account's quarantine counts are written back`() = runTest {
        val account = account()
        store.collections.value = listOf(
            LocalCollection(id = 1, accountId = account.id, name = "A", href = "http://server/dav/a/"),
        )
        quarantine.merge(mapOf(QuarantineStore.key(9, "x") to 2), emptySet())
        store.items += Item(id = 1, collectionId = 1, uid = "u", title = "Bad", isDirty = true)
        remotes.getValue("http://server/dav/a/").onPut = { PutOutcome.Rejected(400, "no") }

        engine.syncCollections(account) { remotes.getValue(it.toString()) }

        assertThat(quarantine.counts()).containsExactly(
            QuarantineStore.key(9, "x"), 2,
            QuarantineStore.key(1, "uid:u"), 1,
        )
    }

    @Test
    fun `only a due full reconciliation moves the cadence clock`() = runTest {
        val account = account()
        store.collections.value = listOf(
            LocalCollection(id = 1, accountId = account.id, name = "A", href = "http://server/dav/a/"),
        )
        val anHourAgo = Instant.fromEpochSeconds(Clock.System.now().epochSeconds - 3_600)
        cadence.record(mapOf(1L to anHourAgo))

        val report = engine.syncCollections(account) { remotes.getValue(it.toString()) }.single()

        // No sync-collection support, so the run reconciled in full anyway — but
        // it was not due, and recording it would keep the clock fresh for ever.
        assertThat(report.reconciledInFull).isTrue()
        assertThat(cadence.lastFullSync().getValue(1)).isEqualTo(anHourAgo)
    }

    private suspend fun account(): SyncAccount {
        val id = accounts.insert(SyncAccount(displayName = "me@server", username = "me", principalUrl = "http://server/"))
        return accounts.account(id)!!
    }
}
