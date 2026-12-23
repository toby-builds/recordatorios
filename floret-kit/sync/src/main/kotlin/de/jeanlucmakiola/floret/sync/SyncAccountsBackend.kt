package de.jeanlucmakiola.floret.sync

import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.ServerTrust
import de.jeanlucmakiola.floret.accounts.AccountStatus
import de.jeanlucmakiola.floret.accounts.AccountsBackend
import de.jeanlucmakiola.floret.accounts.ListPush
import de.jeanlucmakiola.floret.accounts.PushDistributor
import de.jeanlucmakiola.floret.accounts.PushState
import de.jeanlucmakiola.floret.accounts.RemoteCollections
import de.jeanlucmakiola.floret.accounts.SyncNotice
import de.jeanlucmakiola.floret.accounts.SyncedAccount
import de.jeanlucmakiola.floret.sync.push.PushDistributors
import de.jeanlucmakiola.floret.sync.push.PushRegistrar
import de.jeanlucmakiola.floret.sync.push.PushStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import okhttp3.HttpUrl

/** The accounts screens' [AccountsBackend] on the kit's sync. */
class SyncAccountsBackend(
    private val repository: SyncAccounts,
    private val accounts: AccountStore,
    private val store: SyncStore<*>,
    private val trigger: SyncTrigger,
    private val accountState: AccountStateStore,
    private val notices: SyncNoticeStore,
    private val settings: SyncSettings,
    private val serverTrust: ServerTrustStore,
    private val availability: SyncAvailability,
    /** Null for an app without push. */
    private val distributors: PushDistributors?,
    private val pushRegistrar: PushRegistrar?,
    pushStore: PushStore,
    override val syncIntervalPresets: List<Int>,
    private val io: CoroutineDispatcher,
) : AccountsBackend {

    /** Per account: its synced collections, how many offer push, and how many hold a subscription. */
    private val listPush: Flow<Map<Long, ListPush>> =
        combine(store.observeCollections(), pushStore.observe()) { collections, pushes ->
            collections.groupBy { it.accountId }.mapValues { (_, synced) ->
                ListPush(
                    synced = synced.size,
                    capable = synced.count { pushes[it.id]?.support != null },
                    subscribed = synced.count { pushes[it.id]?.subscription != null },
                )
            }
        }.distinctUntilChanged()

    override fun observeAccounts(): Flow<List<AccountStatus>> = combine(
        accounts.observeAll(),
        accountState.observeNeedingSignIn(),
        notices.observeAll(),
        listPush,
    ) { all, stopped, allNotices, perAccount ->
        val byAccount = allNotices.groupBy { it.accountId }
        all.map {
            AccountStatus(
                account = it.toSynced(),
                needsSignIn = it.id in stopped,
                notices = byAccount[it.id].orEmpty(),
                lists = perAccount[it.id] ?: ListPush.NONE,
            )
        }
    }

    override fun observeUsable(): Flow<Boolean> = availability.observe()

    override fun observeSyncInterval(): Flow<Int> = settings.syncIntervalMinutes

    override suspend fun setSyncInterval(minutes: Int) {
        settings.setSyncIntervalMinutes(minutes)
        repository.rescheduleAll(intervalChanged = true)
    }

    /** Distributors are installed and removed outside the app; bumped on resume. */
    private val pushRefresh = MutableStateFlow(0)

    private data class DistributorState(
        val enabled: Boolean,
        val installed: List<PushDistributor>,
        val current: PushDistributor?,
    )

    /** Package queries only on a setting change or a refresh, and off the main thread. */
    private fun distributorState(distributors: PushDistributors): Flow<DistributorState> = combine(
        settings.pushEnabled.distinctUntilChanged(),
        pushRefresh,
    ) { enabled, _ ->
        val installed = distributors.installed()
        val current = distributors.saved().takeIf { enabled }?.let { chosen ->
            installed.firstOrNull { it.packageName == chosen }
                ?: PushDistributor(chosen, distributors.labelOf(chosen))
        }
        DistributorState(enabled, installed, current)
    }.flowOn(io)

    override fun observePush(): Flow<PushState?> {
        val distributors = distributors ?: return flowOf(null)
        return combine(distributorState(distributors), listPush) { state, perAccount ->
            PushState(
                enabled = state.enabled,
                installed = state.installed,
                current = state.current,
                lists = ListPush(
                    synced = perAccount.values.sumOf { it.synced },
                    capable = perAccount.values.sumOf { it.capable },
                    subscribed = perAccount.values.sumOf { it.subscribed },
                ),
            )
        }
    }

    /**
     * With push on and none chosen yet, a newly installed distributor is adopted
     * and registered first, so the row never names one nothing has registered with.
     */
    override suspend fun refreshPush() {
        val distributors = distributors ?: return
        if (settings.pushEnabled.first() && distributors.saved() == null) {
            runCatching { pushRegistrar?.updateAll() }
        }
        pushRefresh.update { it + 1 }
    }

    override suspend fun choosePushDistributor(packageName: String?) {
        val distributors = distributors ?: return
        if (packageName == null) distributors.disable() else distributors.select(packageName)
        runCatching { pushRegistrar?.updateAll() }
        pushRefresh.update { it + 1 }
    }

    /**
     * The app's own trigger, expedited: the user is looking at the button.
     *
     * Not `ContentResolver.requestSync`: that is gated behind
     * `hasAuthorityAccess()` at current targetSdks and returns silently when it
     * refuses, which would leave the user pressing a button that does nothing.
     */
    override fun syncNow(account: SyncedAccount) {
        trigger.enqueue(account.displayName, expedited = true)
    }

    override suspend fun rename(accountId: Long, label: String) {
        accounts.setLabel(accountId, label.trim().ifEmpty { null })
    }

    override fun observeTrust(accountId: Long): Flow<ServerTrust> = serverTrust.observe(accountId)

    override suspend fun dismissNotices(accountId: Long) {
        notices.dismiss(accountId)
    }

    override suspend fun retry(notice: SyncNotice) {
        repository.retryQuarantined(notice.accountId, notice.key)
    }

    override suspend fun remove(account: SyncedAccount, deleteLocalData: Boolean) {
        repository.remove(account.id, account.displayName, deleteLocalData)
    }

    override suspend fun collections(accountId: Long): RemoteCollections = repository.collections(accountId)

    override suspend fun setSyncedCollections(
        accountId: Long,
        offered: List<CollectionInfo>,
        selected: Set<HttpUrl>,
        keepUnticked: Boolean,
    ) {
        repository.setSyncedCollections(accountId, offered, selected, keepUnticked)
    }
}
