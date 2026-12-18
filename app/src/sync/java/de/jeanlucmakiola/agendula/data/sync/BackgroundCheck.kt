package de.jeanlucmakiola.agendula.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * La comprobacion de fondo cada quince minutos: la regla de Toby.
 *
 * WorkManager ya viene con la app y no acepta menos de quince minutos, asi que no
 * hay nada nuevo que instalar ni que mantener vivo. Es lo unico que despierta al
 * proceso cuando la app esta cerrada; antes ese papel lo hacia el bucle de
 * cuarenta y cinco segundos, que solo corria mientras el proceso vivia.
 */
@HiltWorker
class BackgroundCheck @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val sync: RecordatoriosSync,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            sync.syncOnce()
            Result.success()
        } catch (error: Exception) {
            Log.w(TAG, "la comprobacion de fondo fallo", error)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "BackgroundCheck"
        private const val NAME = "recordatorios-comprobacion"

        /** Programada una sola vez por proceso; repetirla no crea una segunda. */
        fun schedule(context: Context, intervalMs: Long) {
            val minutos = (intervalMs / 60_000L).coerceAtLeast(MIN_MINUTES)
            runCatching {
                val request = PeriodicWorkRequestBuilder<BackgroundCheck>(minutos, TimeUnit.MINUTES).build()
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }.onFailure { Log.w(TAG, "no se pudo programar la comprobacion", it) }
        }

        private const val MIN_MINUTES = 15L
    }
}
