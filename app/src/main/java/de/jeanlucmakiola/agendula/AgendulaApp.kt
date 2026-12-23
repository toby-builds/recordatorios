package de.jeanlucmakiola.agendula

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import de.jeanlucmakiola.agendula.data.appname.LauncherNameManager
import de.jeanlucmakiola.agendula.data.backup.AutoBackupScheduler
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.di.ChannelRefresher
import de.jeanlucmakiola.agendula.data.reminders.OverdueDigestScheduler
import de.jeanlucmakiola.agendula.data.reminders.ReminderMaintenanceWorker
import de.jeanlucmakiola.agendula.data.reminders.ReminderRefresher
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.reminders.TaskNotifier
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.provider.ProviderSnapshotSource
import de.jeanlucmakiola.agendula.data.tasks.room.DatabaseCheckpoint
import de.jeanlucmakiola.agendula.widget.TaskWidgetUpdater
import de.jeanlucmakiola.floret.crash.CrashConfig
import de.jeanlucmakiola.floret.crash.CrashReporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Application entry point, registered as android:name=".AgendulaApp" (the `full`
 * flavor registers its `AgendulaSyncApp` subclass). Besides
 * Hilt init, it kicks off a reminder re-sync on launch (independent of any UI),
 * so alarms reflect tasks synced while the app was closed.
 */
@HiltAndroidApp
open class AgendulaApp : Application(), Configuration.Provider {

    /**
     * Lets `@HiltWorker` workers take injected dependencies. The manifest removes
     * WorkManager's default initializer so this one is used instead; without both
     * halves, a worker with a constructor argument fails to instantiate at
     * runtime rather than at build time.
     */
    @Inject lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // Install first thing so startup crashes are captured too (privacy-
        // respecting, on-device; the user submits the report by hand).
        CrashReporter.install(
            this,
            CrashConfig(
                appLabel = getString(R.string.app_name),
                newIssueUrl = getString(R.string.report_issue_url),
                chooseIssueUrl = getString(R.string.report_issue_url),
            ),
        )
        val entryPoint = EntryPointAccessors.fromApplication(this, AppEntryPoint::class.java)
        val scheduler = entryPoint.reminderScheduler()
        // Mirror the stored storage mode into ProviderResolver and import a
        // v0.3.x install's tasks, both before anything reads a store.
        val startupGate = entryPoint.startupGate()
        val scope = entryPoint.applicationScope()
        // A switch rebuilds the alarms through ReminderRefresher, which hears it
        // as a store change. Channels only once startup's own null -> stored
        // transition is past, which the launch sync below covers.
        val started = AtomicBoolean(false)
        entryPoint.providerResolver().onModeChanged {
            if (started.get()) runCatching { entryPoint.taskNotifier().refreshChannel() }
        }
        startupGate.start()
        entryPoint.autoBackupScheduler().start()
        refreshNotificationChannels()
        ProcessLifecycleOwner.get().lifecycle.addObserver(entryPoint.databaseCheckpoint())
        entryPoint.launcherNameManager().register(this)
        scope.launch {
            // Wait for the stored mode and the import to land first. Rescheduling
            // alarms against whichever store autoMode happens to pick would arm
            // them off the wrong one — or off an empty one, mid-import.
            runCatching {
                startupGate.awaitReady()
                started.set(true)
                scheduler.sync()
            }
            runCatching { entryPoint.taskWidgetUpdater().start() }
            runCatching { entryPoint.reminderRefresher().start() }
            runCatching { entryPoint.providerSnapshotSource().start() }
            runCatching { ReminderMaintenanceWorker.schedule(this@AgendulaApp) }
            runCatching { entryPoint.overdueDigestScheduler().reschedule() }
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshNotificationChannels()
        // Language or dark mode changed: week starts, the widget's strings and list colours follow.
        runCatching {
            val entryPoint = EntryPointAccessors.fromApplication(this, AppEntryPoint::class.java)
            entryPoint.settingsPrefs().onLocaleChanged()
            entryPoint.taskWidgetUpdater().requestRefresh()
        }
    }

    /** Channel names are stored by the system in whatever language created them. */
    private fun refreshNotificationChannels() {
        val entryPoint = EntryPointAccessors.fromApplication(this, AppEntryPoint::class.java)
        runCatching {
            entryPoint.taskNotifier().refreshChannel()
            entryPoint.channelRefreshers().forEach { it.refreshChannel() }
        }
    }

        @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AppEntryPoint {
        fun reminderScheduler(): ReminderScheduler
        fun overdueDigestScheduler(): OverdueDigestScheduler
        fun startupGate(): StartupGate
        fun providerResolver(): ProviderResolver

        @ApplicationScope
        fun applicationScope(): CoroutineScope
        fun databaseCheckpoint(): DatabaseCheckpoint
        fun taskNotifier(): TaskNotifier
        fun channelRefreshers(): Set<@JvmSuppressWildcards ChannelRefresher>
        fun taskWidgetUpdater(): TaskWidgetUpdater
        fun reminderRefresher(): ReminderRefresher
        fun providerSnapshotSource(): ProviderSnapshotSource
        fun autoBackupScheduler(): AutoBackupScheduler
        fun settingsPrefs(): SettingsPrefs
        fun launcherNameManager(): LauncherNameManager
    }
}
