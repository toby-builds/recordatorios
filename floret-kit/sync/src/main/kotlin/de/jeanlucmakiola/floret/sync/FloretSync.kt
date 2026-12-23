package de.jeanlucmakiola.floret.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import de.jeanlucmakiola.floret.accounts.AccountCreator
import de.jeanlucmakiola.floret.accounts.AccountsBackend
import de.jeanlucmakiola.floret.accounts.CalDavGateway
import de.jeanlucmakiola.floret.accounts.LoginFlowRecord
import de.jeanlucmakiola.floret.accounts.OkHttpCalDavGateway
import de.jeanlucmakiola.floret.sync.push.PushDistributors
import de.jeanlucmakiola.floret.sync.push.PushMessageHandler
import de.jeanlucmakiola.floret.sync.push.PushRegistrar
import de.jeanlucmakiola.floret.sync.push.PushStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * The sync, wired: one per process, which the app's `Application` hands out as
 * [FloretSyncHost.floretSync] and its DI graph binds the parts of.
 *
 * @param credentialsData where app passwords are kept, encrypted. Its own file,
 *   excluded from backup: a restored blob can never be decrypted.
 * @param stateData per-device sync state, excluded from backup as well.
 * @param scope the application scope, for work that outlives the screen that
 *   started it.
 * @param afterSync runs in the worker after every successful sync of an account.
 */
class FloretSync(
    context: Context,
    val config: SyncConfig,
    val accounts: AccountStore,
    val store: SyncStore<*>,
    credentialsData: DataStore<Preferences>,
    stateData: DataStore<Preferences>,
    val settings: SyncSettings,
    val scope: CoroutineScope,
    val availability: SyncAvailability = SyncAvailability.ALWAYS,
    val io: CoroutineDispatcher = Dispatchers.IO,
    val gateway: CalDavGateway = OkHttpCalDavGateway(config.userAgent, config.components, io),
    internal val afterSync: suspend (accountName: String, result: SyncEngine.Result.Synced) -> Unit = { _, _ -> },
) {
    private val context = context.applicationContext

    val credentials = CredentialStore(credentialsData, config.keyAlias)
    val serverTrust = ServerTrustStore(stateData)
    val accountState = AccountStateStore(stateData)
    val cadence = SyncCadenceStore(stateData)
    val quarantine = QuarantineStore(stateData)
    val notices = SyncNoticeStore(stateData)
    val collectionSupport = CollectionSupportStore(stateData)
    val pushStore = PushStore(stateData)

    val systemAccounts = SystemAccounts(this.context, config.accountType, config.authority)
    val trigger = SyncTrigger(this.context, config.workers)
    val notifier = SyncNoticeNotifier(this.context, config.notifications)
    val distributors: PushDistributors? = if (config.push) PushDistributors(this.context, settings) else null

    /** Null unless [SyncConfig.push]. */
    val push: PushRegistrar? = distributors?.let { distributors ->
        PushRegistrar(
            context = this.context,
            accounts = accounts,
            collections = store,
            store = pushStore,
            distributors = distributors,
            credentials = credentials,
            accountState = accountState,
            availability = availability,
            trust = serverTrust,
            userAgent = config.userAgent,
            renewalWorker = config.workers.pushRenewal,
            io = io,
        )
    }

    val pushMessages: PushMessageHandler? =
        if (config.push) PushMessageHandler(accounts, store, pushStore, trigger, io) else null

    val engine = SyncEngine(
        accounts = accounts,
        store = store,
        credentials = credentials,
        quarantine = quarantine,
        cadence = cadence,
        accountState = accountState,
        notices = notices,
        availability = availability,
        push = push,
        trust = serverTrust,
        userAgent = config.userAgent,
        components = config.components,
        io = io,
    )

    /** Creates, re-authenticates, reschedules and removes accounts. */
    val repository = SyncAccounts(
        accounts = accounts,
        store = store,
        credentials = credentials,
        systemAccounts = systemAccounts,
        syncTrigger = trigger,
        cadence = cadence,
        accountState = accountState,
        quarantine = quarantine,
        notices = notices,
        collectionSupport = collectionSupport,
        serverTrust = serverTrust,
        gateway = gateway,
        availability = availability,
        settings = settings,
        push = push,
        io = io,
    )

    val accountCreator: AccountCreator get() = repository

    val loginFlows = PendingLoginFlowStore(stateData, gateway)

    val loginFlowRecord: LoginFlowRecord get() = loginFlows

    val backend: AccountsBackend = SyncAccountsBackend(
        repository = repository,
        accounts = accounts,
        store = store,
        trigger = trigger,
        accountState = accountState,
        notices = notices,
        settings = settings,
        serverTrust = serverTrust,
        availability = availability,
        distributors = distributors,
        pushRegistrar = push,
        pushStore = pushStore,
        syncIntervalPresets = config.syncIntervalPresets,
        io = io,
    )

    val pullSync = PullSync(this.context, repository, accounts, trigger, availability, scope)

    val onEdit = SyncOnEdit(accounts, store, trigger, scope)

    /** A user-requested sync of [accountId]. */
    suspend fun syncNow(accountId: Long) {
        val name = accounts.account(accountId)?.displayName ?: return
        trigger.enqueue(name)
    }

    /**
     * Sync hard on app open: the periodic worker's interval is a floor, and in
     * the `rare` and `restricted` App Standby buckets it may not have run at
     * all. `KEEP` makes rescheduling idempotent, so this also repairs a schedule
     * lost to "clear app data" or to a restore.
     */
    suspend fun onLaunch() {
        runCatching {
            repository.rescheduleAll()
            repository.syncable().forEach { trigger.enqueue(it.displayName) }
            // A login flow the previous process died in the middle of.
            // Its password, if the user approved, exists nowhere else.
            loginFlows.reclaim()
        }
        // Last and on its own: it waits on the network, and must not hold up
        // the reclaim above. Re-registering on open is what the connector
        // recommends.
        runCatching { push?.updateAll() }
    }
}
