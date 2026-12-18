package de.jeanlucmakiola.agendula.data.reminders

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import kotlinx.coroutines.flow.first

/**
 * Posts a reminder whose alarm went off before the store was known, once it
 * is: [DueReminderReceiver] can only wait for that within its broadcast.
 */
@HiltWorker
class DueReminderWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dataSource: TasksDataSource,
    private val notifier: TaskNotifier,
    private val settingsPrefs: SettingsPrefs,
    private val startupGate: StartupGate,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L).takeIf { it >= 0L } ?: return Result.success()
        val occurrence = inputData.getLong(KEY_OCCURRENCE, ScheduledReminder.NO_OCCURRENCE)
        startupGate.awaitReady()
        if (!settingsPrefs.settings.first().remindersEnabled) return Result.success()
        runCatching { notifier.postIfOpen(dataSource, taskId, occurrence) }
        return Result.success()
    }

    companion object {
        private const val KEY_TASK_ID = "task_id"
        private const val KEY_OCCURRENCE = "occurrence"

        fun enqueue(context: Context, taskId: Long, occurrence: Long) {
            val request = OneTimeWorkRequestBuilder<DueReminderWorker>()
                .setInputData(workDataOf(KEY_TASK_ID to taskId, KEY_OCCURRENCE to occurrence))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("due-reminder-$taskId-$occurrence", ExistingWorkPolicy.KEEP, request)
        }
    }
}
