package de.jeanlucmakiola.floret.sync.push

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.jeanlucmakiola.floret.sync.floretSync

/** Re-registers every account daily, which renews the subscriptions; see [PushRegistrar]. */
open class PushRenewalWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result {
        applicationContext.floretSync.push?.updateAll()
        return Result.success()
    }

    companion object {
        const val NAME = "push-renewal"
    }
}
