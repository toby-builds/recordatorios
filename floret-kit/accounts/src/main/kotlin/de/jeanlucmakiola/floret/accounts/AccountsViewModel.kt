package de.jeanlucmakiola.floret.accounts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.jeanlucmakiola.caldav.CalDavDiscovery
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

/**
 * The accounts list and detail screens' state, over the app's [AccountsBackend].
 *
 * Open so an app can scope it through its own DI, e.g. a `@HiltViewModel`
 * subclass with an `@Inject` constructor.
 */
open class AccountsViewModel(private val backend: AccountsBackend) : ViewModel() {

    /** Minutes between background syncs; 0 = manual only. */
    val syncIntervalMinutes: StateFlow<Int?> = backend.observeSyncInterval().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null,
    )

    val syncIntervalPresets: List<Int> get() = backend.syncIntervalPresets

    fun setSyncInterval(minutes: Int) {
        launchCatching { backend.setSyncInterval(minutes) }
    }

    val push: StateFlow<PushState?> = backend.observePush().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null,
    )

    /** Distributors are installed and removed outside the app, so this runs on resume. */
    fun refreshPush() {
        launchCatching { backend.refreshPush() }
    }

    /** @param packageName the distributor to use, or null to turn push off. */
    fun choosePushDistributor(packageName: String?) {
        launchCatching { backend.choosePushDistributor(packageName) }
    }

    /** False while the app cannot add or sync accounts. */
    val accountsUsable: StateFlow<Boolean> = backend.observeUsable().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = true,
    )

    /** An account row, plus whether its removal is under way. */
    data class AccountRow(
        val account: SyncedAccount,
        val needsSignIn: Boolean,
        /**
         * The row survives a removal: revoking the app password goes over the
         * network first, so several seconds pass before the row disappears.
         */
        val removing: Boolean = false,
        /**
         * ⚠️ On the row rather than in a flow of its own: a notice has to
         * survive the account it belongs to going away.
         */
        val notices: List<SyncNotice> = emptyList(),
        val lists: ListPush = ListPush.NONE,
    ) {
        /**
         * The last sync was refused over the server's certificate, typically a
         * pinned one that was renewed. Signing in again is the only route that
         * can trust the new one.
         */
        val certificateRefused: Boolean
            get() = account.lastSyncError?.let { SyncFailure.of(it).kind == SyncFailure.Kind.CERTIFICATE } == true

        /** Whether "Sign in again" is the way forward for this account. */
        val offersSignIn: Boolean get() = needsSignIn || certificateRefused
    }

    /** Accounts whose removal has started and not finished; also the double-tap guard. */
    private val removing = MutableStateFlow<Set<Long>>(emptySet())

    /** `null` until the first load, so the empty state does not flash. */
    val accounts: StateFlow<List<AccountRow>?> =
        combine(backend.observeAccounts(), removing) { accounts, pending ->
            accounts.map {
                AccountRow(
                    account = it.account,
                    needsSignIn = it.needsSignIn,
                    removing = it.account.id in pending,
                    notices = it.notices,
                    lists = it.lists,
                )
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = null,
        )

    fun syncNow(account: SyncedAccount) = backend.syncNow(account)

    fun rename(account: SyncedAccount, label: String) {
        launchCatching { backend.rename(account.id, label) }
    }

    fun trust(accountId: Long): Flow<ServerTrust> = backend.observeTrust(accountId)

    fun dismissNotices(account: SyncedAccount) {
        launchCatching { backend.dismissNotices(account.id) }
    }

    fun retry(notice: SyncNotice) {
        launchCatching { backend.retry(notice) }
    }

    fun remove(account: SyncedAccount, deleteLocalData: Boolean) {
        if (account.id in removing.value) return
        removing.update { it + account.id }
        launchCatching {
            try {
                backend.remove(account, deleteLocalData)
            } finally {
                // ⚠️ In a `finally`: a removal that ends any other way would
                // otherwise strand the id, and the row would stay pending.
                removing.update { it - account.id }
            }
        }
    }

    /** The account's collections, re-read from the server for the picker. */
    sealed interface ListsState {
        data object Loading : ListsState

        data class Ready(
            val accountId: Long,
            val collections: List<CollectionInfo>,
            val attached: Set<String>,
            val selected: Set<HttpUrl>,
        ) : ListsState {
            /** Synced collections this selection would stop syncing — the ones worth asking about. */
            val dropping: Boolean
                get() = collections.any { it.url.toString() in attached && it.url !in selected }
        }

        data object NeedsSignIn : ListsState

        data class Failed(val cause: CalDavDiscovery.Outcome.Cause?) : ListsState
    }

    private val mutableLists = MutableStateFlow<ListsState?>(null)

    /** Null while the picker is closed. */
    val lists: StateFlow<ListsState?> = mutableLists.asStateFlow()

    fun openLists(accountId: Long) {
        mutableLists.value = ListsState.Loading
        viewModelScope.launch {
            val found = try {
                backend.collections(accountId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                RemoteCollections.Failed(null)
            }
            val loaded = when (found) {
                is RemoteCollections.Found -> ListsState.Ready(
                    accountId = accountId,
                    collections = found.collections,
                    attached = found.attached,
                    selected = found.collections
                        .filter { it.url.toString() in found.attached }
                        .map { it.url }
                        .toSet(),
                )
                RemoteCollections.NeedsSignIn -> ListsState.NeedsSignIn
                is RemoteCollections.Failed -> ListsState.Failed(found.cause)
            }
            // Closed while it loaded: stay closed.
            if (mutableLists.value == ListsState.Loading) mutableLists.value = loaded
        }
    }

    fun toggleList(url: HttpUrl) {
        mutableLists.update { state ->
            if (state !is ListsState.Ready) return@update state
            val selected = if (url in state.selected) state.selected - url else state.selected + url
            state.copy(selected = selected)
        }
    }

    fun closeLists() {
        mutableLists.value = null
    }

    /** @param keepUnticked whether the data of collections that stop syncing stays on the device. */
    fun saveLists(keepUnticked: Boolean) {
        val state = mutableLists.value as? ListsState.Ready ?: return
        mutableLists.value = null
        launchCatching {
            backend.setSyncedCollections(
                accountId = state.accountId,
                offered = state.collections,
                selected = state.selected,
                keepUnticked = keepUnticked,
            )
        }
    }

    /** A backend failure is the app's to report; it must not take the process down. */
    private fun launchCatching(block: suspend () -> Unit) = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private companion object {
        /** Survives a configuration change without re-subscribing. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}
