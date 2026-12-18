package de.jeanlucmakiola.agendula.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps WorkManager in step with [AutoBackupPrefs]: a unique periodic request
 * while the backup is on and has a folder, nothing otherwise. Reactive, so every
 * settings change (and every launch) reconciles without the caller having to.
 * Turning the backup on, or pointing it at a new folder, also takes one backup
 * at once — here rather than at the call site, so it is ordered after any
 * cancellation an earlier "off" caused.
 */
@Singleton
class AutoBackupScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: AutoBackupPrefs,
    private val notifier: BackupNotifier,
    @ApplicationScope private val scope: CoroutineScope,
) {

    private data class Plan(val folderUri: String, val intervalMinutes: Int)

    /** Call once, first thing in `Application.onCreate`, so no settings change predates the collector. */
    fun start() {
        scope.launch {
            runCatching { forgetUngrantedFolder() }
            var previous: Plan? = null
            var first = true
            prefs.config
                .map { config -> config.folderUri?.takeIf { config.active }?.let { Plan(it, config.intervalMinutes) } }
                .distinctUntilChanged()
                .collect { plan ->
                    runCatching {
                        apply(plan?.intervalMinutes)
                        if (!first && plan != null && plan.folderUri != previous?.folderUri) runNow()
                    }
                    previous = plan
                    first = false
                }
        }
    }

    /** One backup now. A newer request replaces a queued or running one, so it runs on the current settings. */
    fun runNow() {
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME_NOW,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AutoBackupWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build(),
        )
    }

    /**
     * Whether a backup is running, or a [runNow] one is about to; a periodic one
     * waiting for its time, or any run waiting out a retry, does not count.
     */
    val running: Flow<Boolean> = WorkManager.getInstance(context).let { workManager ->
        combine(
            workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME_NOW),
            workManager.getWorkInfosForUniqueWorkFlow(WORK_NAME),
        ) { now, periodic ->
            now.any { it.state == WorkInfo.State.RUNNING || (it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount == 0) } ||
                periodic.any { it.state == WorkInfo.State.RUNNING }
        }.distinctUntilChanged()
    }

    /**
     * Settings restored onto another device (Android's own backup) bring the
     * folder along but not the grant to write to it; every run would fail.
     */
    private suspend fun forgetUngrantedFolder() {
        val folder = prefs.config.first().folderUri ?: return
        val granted = context.contentResolver.persistedUriPermissions.any {
            it.uri.toString() == folder && it.isWritePermission
        }
        if (!granted) prefs.forgetFolder(folder)
    }

    /** [intervalMinutes] null cancels. The first periodic run waits one interval. */
    private fun apply(intervalMinutes: Int?) {
        val workManager = WorkManager.getInstance(context)
        if (intervalMinutes == null) {
            workManager.cancelUniqueWork(WORK_NAME)
            workManager.cancelUniqueWork(WORK_NAME_NOW)
            notifier.cancelFailure()
            return
        }
        val minutes = intervalMinutes.toLong()
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(minutes, TimeUnit.MINUTES)
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private companion object {
        const val WORK_NAME = "auto-backup"
        const val WORK_NAME_NOW = "auto-backup-now"
        const val BACKOFF_MINUTES = 10L
    }
}
