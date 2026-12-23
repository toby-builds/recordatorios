package de.jeanlucmakiola.agendula.data.sync.push

import android.content.Context
import androidx.work.WorkerParameters
import de.jeanlucmakiola.floret.sync.push.PushRenewalWorker as KitPushRenewalWorker

/** Kept under the class name the daily renewal was scheduled with. */
class PushRenewalWorker(context: Context, parameters: WorkerParameters) : KitPushRenewalWorker(context, parameters)
