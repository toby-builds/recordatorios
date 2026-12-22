package de.jeanlucmakiola.agendula.data.sync.push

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
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.sync.RecordatoriosSync
import org.json.JSONObject

/**
 * Arma las alarmas cuando el aviso del servidor no pudo hacerlo dentro de sus
 * segundos, porque el proceso acaba de nacer y la compuerta de arranque todavia
 * no ha abierto el almacen.
 *
 * Antes ese caso se perdia en silencio: el tope del aviso cancelaba el armado,
 * nadie lo reintentaba y el recordatorio no sonaba. Aqui el trabajo espera a la
 * compuerta sin reloj encima, que es lo que el aviso no puede permitirse.
 */
@HiltWorker
class ReminderSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val scheduler: ReminderScheduler,
    private val sync: RecordatoriosSync,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(KEY_UID).orEmpty()
        val rearmAll = inputData.getBoolean(KEY_REARMA, false)
        runCatching { scheduler.sync(rearmAll = rearmAll) }
        // Deja constancia de la hora que quedo armada, para poder comprobarlo desde
        // el servidor sin mirar el telefono.
        if (uid.isNotEmpty()) {
            runCatching {
                val fila = sync.local(uid)
                val alarma = sync.alarmaArmada(uid)
                sync.reportar(
                    JSONObject()
                        .put("id", uid)
                        .put("origen", "rearma")
                        .put("seq", 0L)
                        .put("dueAt", fila?.second ?: 0L)
                        .put("alarma", alarma ?: 0L)
                        .put("aplicado", fila != null),
                )
            }
        }
        return Result.success()
    }

    companion object {
        private const val UNICO = "reminder-sync"
        private const val KEY_UID = "uid"
        private const val KEY_REARMA = "rearma"

        /** Idempotente: dos avisos seguidos comparten un solo trabajo. */
        fun enqueue(context: Context, uid: String? = null, rearmAll: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<ReminderSyncWorker>()
                .setInputData(workDataOf(KEY_UID to (uid ?: ""), KEY_REARMA to rearmAll))
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNICO, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
