package de.jeanlucmakiola.agendula.data.backup

import android.content.Context
import android.util.Log
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import de.jeanlucmakiola.agendula.data.export.ExportFailedException
import de.jeanlucmakiola.agendula.data.export.ExportWriter
import de.jeanlucmakiola.agendula.data.export.TaskExporter
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.domain.export.ExportDocument
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException

/**
 * One automatic backup: every list of the current store, as the export's zip,
 * into a new dated file in the chosen folder, then rotation down to the kept
 * count. A transient failure is retried a few times with backoff; every
 * failure is recorded for the settings status line, and a run that has given
 * up twice in a row raises a notification. A periodic request runs again next
 * interval either way.
 */
@HiltWorker
class AutoBackupWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val prefs: AutoBackupPrefs,
    private val startupGate: StartupGate,
    private val exporter: TaskExporter,
    private val writer: ExportWriter,
    private val notifier: BackupNotifier,
) : CoroutineWorker(context, params) {

    // One at a time across the periodic and "now" chains.
    override suspend fun doWork(): Result = runLock.withLock { backUp() }

    private suspend fun backUp(): Result {
        val config = prefs.config.first()
        val folder = config.folderUri?.takeIf { config.enabled } ?: return Result.success()
        val now = System.currentTimeMillis()
        return try {
            startupGate.awaitReady()
            val documents = readLists()
            val tree = folder.toUri()
            val stamp = Instant.ofEpochMilli(now)
            writer.writeZipToTree(
                tree,
                documents,
                name = { taken -> AutoBackupPolicy.freeName(stamp, taken) },
                partialName = AutoBackupPolicy::partialName,
            ) { names, written ->
                AutoBackupPolicy.staleBackups(names, config.keepCount, written) + AutoBackupPolicy.abandonedPartials(names)
            }
            prefs.recordSuccess(now)
            notifier.cancelFailure()
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Automatic backup failed", error)
            // The user moved the backup elsewhere mid-run; the old folder's failure is not theirs.
            if (prefs.config.first().folderUri != folder) return Result.success()
            val reason = when (error) {
                is BackupFailedException -> error.failure
                is ExportFailedException -> BackupFailure.of(error.failure)
                else -> BackupFailure.WRITE_FAILED
            }
            val retry = reason.transient && runAttemptCount < MAX_RETRIES
            val failures = prefs.recordFailure(now, reason, final = !retry)
            if (!retry && failures >= FAILURE_NOTIFY_THRESHOLD) notifier.postFailure()
            if (retry) Result.retry() else Result.failure()
        }
    }

    /**
     * No lists is a failure, not an empty backup: it is what an unreachable task
     * app looks like, and an empty zip would rotate the real backups out.
     */
    private suspend fun readLists(): List<ExportDocument> {
        val documents = try {
            exporter.export()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw BackupFailedException(BackupFailure.READ_FAILED, error)
        }
        return documents.ifEmpty { throw BackupFailedException(BackupFailure.NO_LISTS) }
    }

    private class BackupFailedException(val failure: BackupFailure, cause: Throwable? = null) :
        Exception(failure.name, cause)

    private companion object {
        const val TAG = "AutoBackupWorker"
        const val FAILURE_NOTIFY_THRESHOLD = 2
        const val MAX_RETRIES = 3
        val runLock = Mutex()
    }
}
