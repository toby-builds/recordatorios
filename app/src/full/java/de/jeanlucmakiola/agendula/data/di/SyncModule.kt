package de.jeanlucmakiola.agendula.data.di

import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import de.jeanlucmakiola.agendula.MainActivity
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.prefs.SYNC_INTERVAL_PRESETS
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.sync.ManualSync
import de.jeanlucmakiola.agendula.data.sync.RemoteListRepository
import de.jeanlucmakiola.agendula.data.sync.RemoteLists
import de.jeanlucmakiola.agendula.data.sync.RoomAccountStore
import de.jeanlucmakiola.agendula.data.sync.RoomSyncedLists
import de.jeanlucmakiola.agendula.data.sync.RoomTaskRowStore
import de.jeanlucmakiola.agendula.data.sync.SettingsSyncSettings
import de.jeanlucmakiola.agendula.data.sync.StorageSyncAvailability
import de.jeanlucmakiola.agendula.data.sync.SyncContract
import de.jeanlucmakiola.agendula.data.sync.SyncPushWorker
import de.jeanlucmakiola.agendula.data.sync.SyncRequests
import de.jeanlucmakiola.agendula.data.sync.SyncWorker
import de.jeanlucmakiola.agendula.data.sync.TaskSyncStore
import de.jeanlucmakiola.agendula.data.sync.push.PushRenewalWorker
import de.jeanlucmakiola.agendula.data.tasks.room.LocalWriteListener
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.floret.accounts.AccountCreator
import de.jeanlucmakiola.floret.accounts.AccountsBackend
import de.jeanlucmakiola.floret.accounts.CalDavGateway
import de.jeanlucmakiola.floret.accounts.LoginFlowRecord
import de.jeanlucmakiola.floret.sync.FloretSync
import de.jeanlucmakiola.floret.sync.SyncConfig
import de.jeanlucmakiola.floret.sync.SyncNotifications
import de.jeanlucmakiola.floret.sync.SyncWorkers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Provider
import javax.inject.Singleton

/** See [CredentialsDataStore] for why this is a separate file. */
private val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = CREDENTIALS_DATASTORE,
    corruptionHandler = replaceCorrupted(),
)

/** See [SyncStateDataStore] for why this is a separate file. */
private val Context.syncStateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SYNC_STATE_DATASTORE,
    corruptionHandler = replaceCorrupted(),
)

/**
 * Named here and in `backup_rules.xml` / `data_extraction_rules.xml`, which
 * exclude `datastore/$CREDENTIALS_DATASTORE.preferences_pb` by this name.
 */
const val CREDENTIALS_DATASTORE = "agendula_credentials"

/**
 * Named here and in `backup_rules.xml` / `data_extraction_rules.xml`, which
 * exclude `datastore/$SYNC_STATE_DATASTORE.preferences_pb` by this name.
 */
const val SYNC_STATE_DATASTORE = "agendula_sync_state"

/** CalDAV sync: floret-kit's, wired to Agendula's database and the seams `main` declares. */
@Module
@InstallIn(SingletonComponent::class)
abstract class SyncBindModule {

    @Binds
    @Singleton
    abstract fun bindRemoteLists(impl: RemoteListRepository): RemoteLists
}

@Module
@InstallIn(SingletonComponent::class)
object SyncProvideModule {

    @Provides
    @Singleton
    @CredentialsDataStore
    fun provideCredentialsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.credentialsDataStore

    @Provides
    @Singleton
    @SyncStateDataStore
    fun provideSyncStateDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.syncStateDataStore

    @Provides
    @Singleton
    fun provideFloretSync(
        @ApplicationContext context: Context,
        accounts: RoomAccountStore,
        rows: RoomTaskRowStore,
        lists: RoomSyncedLists,
        @CredentialsDataStore credentials: DataStore<Preferences>,
        @SyncStateDataStore state: DataStore<Preferences>,
        settings: SettingsSyncSettings,
        availability: StorageSyncAvailability,
        @ApplicationScope scope: CoroutineScope,
        @IoDispatcher io: CoroutineDispatcher,
        reminderScheduler: Provider<ReminderScheduler>,
    ): FloretSync = FloretSync(
        context = context,
        config = SyncConfig(
            userAgent = USER_AGENT,
            components = CalendarComponent.TASKS,
            accountType = SyncContract.ACCOUNT_TYPE,
            authority = SyncContract.AUTHORITY,
            keyAlias = KEY_ALIAS,
            notifications = Notifications,
            push = true,
            syncIntervalPresets = SYNC_INTERVAL_PRESETS,
            workers = SyncWorkers(
                sync = SyncWorker::class.java,
                pushSoon = SyncPushWorker::class.java,
                pushRenewal = PushRenewalWorker::class.java,
            ),
        ),
        accounts = accounts,
        store = TaskSyncStore(rows, lists),
        credentialsData = credentials,
        stateData = state,
        settings = settings,
        scope = scope,
        availability = availability,
        io = io,
        afterSync = { _, result ->
            // Here rather than left to ReminderRefresher's debounce: once the
            // worker returns, nothing keeps the process alive for it.
            if (result.reports.any { it.hadWork || it.discardedEdits.isNotEmpty() }) {
                reminderScheduler.get().sync()
            }
        },
    )

    @Provides
    fun provideAccountCreator(sync: FloretSync): AccountCreator = sync.accountCreator

    @Provides
    fun provideLoginFlowRecord(sync: FloretSync): LoginFlowRecord = sync.loginFlowRecord

    @Provides
    fun provideAccountsBackend(sync: FloretSync): AccountsBackend = sync.backend

    @Provides
    fun provideCalDavGateway(sync: FloretSync): CalDavGateway = sync.gateway

    @Provides
    @Singleton
    fun provideManualSync(sync: FloretSync): ManualSync = object : ManualSync {
        override val available: Flow<Boolean> get() = sync.pullSync.available
        override val syncing: StateFlow<Boolean> get() = sync.pullSync.syncing
        override fun syncAll() = sync.pullSync.syncAll()
    }

    @Provides
    fun provideSyncRequests(sync: Provider<FloretSync>): SyncRequests =
        SyncRequests { accountId -> sync.get().syncNow(accountId) }

    @Provides
    fun provideLocalWriteListener(sync: Provider<FloretSync>): LocalWriteListener =
        LocalWriteListener { listIds -> sync.get().onEdit.onWritten(listIds) }

    @Provides
    @IntoSet
    fun syncNoticeChannel(sync: Provider<FloretSync>): ChannelRefresher =
        ChannelRefresher { sync.get().notifier.refreshChannel() }

    /** Sync hard on app open; see [FloretSync.onLaunch]. */
    @Provides
    @IntoSet
    fun syncOnOpenHook(sync: Provider<FloretSync>): LaunchHook = LaunchHook { sync.get().onLaunch() }

    /**
     * Sent with every request, and what Nextcloud's Settings → Security → Devices
     * & sessions names the app password after.
     */
    private const val USER_AGENT = "Agendula (Android)"

    /** The Keystore alias app passwords have always been encrypted under. */
    private const val KEY_ALIAS = "agendula.caldav.credentials"

    private object Notifications : SyncNotifications {
        override val smallIcon: Int = R.drawable.ic_notification

        override fun openApp(context: Context): Intent = MainActivity.openIntent(context)

        override fun signIn(context: Context, accountId: Long): Intent =
            MainActivity.openIntent(context).putExtra(MainActivity.EXTRA_SIGN_IN_ACCOUNT_ID, accountId)
    }
}
