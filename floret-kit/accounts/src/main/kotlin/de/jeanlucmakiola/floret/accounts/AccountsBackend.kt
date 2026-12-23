package de.jeanlucmakiola.floret.accounts

import de.jeanlucmakiola.caldav.CalDavDiscovery
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl

/**
 * What the accounts list and detail screens need from the app: its accounts and
 * their sync state, and the actions on them. Storage, scheduling and push stay
 * with the app; [AccountsViewModel] only shapes them for the screens.
 *
 * A suspend call that throws is dropped by the view model, so an app reports
 * its own failures (a notice, a sync error) rather than relying on it.
 */
interface AccountsBackend {

    /** Every account, observed, so a sync that lands updates an open screen. */
    fun observeAccounts(): Flow<List<AccountStatus>>

    /** False while the app cannot add or sync accounts; the screens then show their unavailable slot. */
    fun observeUsable(): Flow<Boolean> = flowOf(true)

    /** Minutes between background syncs; 0 = manual only. */
    fun observeSyncInterval(): Flow<Int>

    /** The choices the interval picker offers. Empty hides the row. */
    val syncIntervalPresets: List<Int>

    /** Store [minutes] and put every account on it. */
    suspend fun setSyncInterval(minutes: Int)

    /** Push as the screens show it, or null for an app without push. */
    fun observePush(): Flow<PushState?> = flowOf(null)

    /** Re-reads the installed push distributors; called on resume. */
    suspend fun refreshPush() = Unit

    /** @param packageName the distributor to use, or null to turn push off. */
    suspend fun choosePushDistributor(packageName: String?) = Unit

    /** A user-requested sync of [account], expedited. */
    fun syncNow(account: SyncedAccount)

    /** Names the account on screen; blank goes back to the default. */
    suspend fun rename(accountId: Long, label: String)

    /** What the user agreed to trust for [accountId] beyond the platform's defaults. */
    fun observeTrust(accountId: Long): Flow<ServerTrust>

    /** The user has read what the last sync changed. */
    suspend fun dismissNotices(accountId: Long)

    /** Clears a quarantined resource's failure count and syncs, so it is tried again. */
    suspend fun retry(notice: SyncNotice)

    /**
     * Revokes the credential, removes the account and, with [deleteLocalData],
     * the data it synced.
     */
    suspend fun remove(account: SyncedAccount, deleteLocalData: Boolean)

    /** The account's collections, re-read from the server for the picker. */
    suspend fun collections(accountId: Long): RemoteCollections

    /** @param keepUnticked whether the data of collections that stop syncing stays on the device. */
    suspend fun setSyncedCollections(
        accountId: Long,
        offered: List<CollectionInfo>,
        selected: Set<HttpUrl>,
        keepUnticked: Boolean,
    )
}

/** An account as the screens show it. */
data class SyncedAccount(
    val id: Long,
    /** `user@host`: the system account's name and what the sync trigger keys off. */
    val displayName: String,
    /** The name the user gave it, or null for the default. */
    val label: String? = null,
    val principalUrl: String? = null,
    val username: String? = null,
    val lastSyncAtMillis: Long? = null,
    /** The last sync's failure as the engine reported it; read through [SyncFailure.of]. */
    val lastSyncError: String? = null,
)

/** An account plus what the app knows about its sync. */
data class AccountStatus(
    val account: SyncedAccount,
    /** The server stopped accepting the credential and only the user can restart it. */
    val needsSignIn: Boolean = false,
    /** What the last syncs destroyed or gave up on, newest first. */
    val notices: List<SyncNotice> = emptyList(),
    val lists: ListPush = ListPush.NONE,
)

/**
 * Something a sync replaced or gave up on, named so the user can find it.
 *
 * @param subject the item's own title; blank shows `accounts_notice_untitled`.
 * @param key what [AccountsBackend.retry] needs to find the resource again.
 * @param cause why an edit was discarded; null for [Kind.QUARANTINED].
 */
data class SyncNotice(
    val accountId: Long,
    val collectionName: String,
    val kind: Kind,
    val subject: String,
    val key: String,
    val cause: Cause?,
) {
    enum class Kind { DISCARDED_EDIT, QUARANTINED }

    enum class Cause { SERVER_NEWER, DELETED_ON_SERVER, DELETE_LOST }
}

/** An account's synced collections, how many offer push, and how many hold a subscription. */
data class ListPush(val synced: Int, val capable: Int, val subscribed: Int) {
    companion object {
        val NONE = ListPush(synced = 0, capable = 0, subscribed = 0)
    }
}

/** A UnifiedPush distributor app. */
data class PushDistributor(val packageName: String, val label: String)

/** Push as the accounts screen shows it. */
data class PushState(
    val enabled: Boolean,
    val installed: List<PushDistributor>,
    /** The distributor in use; null when push is off or none is chosen. */
    val current: PushDistributor?,
    /** Summed over every account. */
    val lists: ListPush,
) {
    /** On, distributors installed, and none chosen or set as default. */
    val needsChoice: Boolean get() = enabled && current == null && installed.isNotEmpty()
}

/** The answer to [AccountsBackend.collections]. */
sealed interface RemoteCollections {
    /** @param attached the URLs (as strings) of the collections that sync now. */
    data class Found(val collections: List<CollectionInfo>, val attached: Set<String>) : RemoteCollections

    data object NeedsSignIn : RemoteCollections

    data class Failed(val cause: CalDavDiscovery.Outcome.Cause?) : RemoteCollections
}
