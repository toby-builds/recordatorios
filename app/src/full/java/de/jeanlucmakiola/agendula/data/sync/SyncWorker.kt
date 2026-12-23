package de.jeanlucmakiola.agendula.data.sync

import android.content.Context
import androidx.work.WorkerParameters
import de.jeanlucmakiola.floret.sync.SyncPushWorker as KitSyncPushWorker
import de.jeanlucmakiola.floret.sync.SyncWorker as KitSyncWorker

// WorkManager stores the worker's class name with every request, periodic ones
// included, so these keep the names scheduled work already carries.

class SyncWorker(context: Context, parameters: WorkerParameters) : KitSyncWorker(context, parameters)

class SyncPushWorker(context: Context, parameters: WorkerParameters) : KitSyncPushWorker(context, parameters)
