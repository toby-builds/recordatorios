package de.jeanlucmakiola.agendula.data.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import de.jeanlucmakiola.agendula.data.sync.push.AvisosFcm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * La alarma propia: despierta el proceso cada [RecordatoriosSync.ALARM_MINUTES]
 * minutos y hace una pasada de sincronizacion, sin abrir la app.
 *
 * Existe porque el trabajo periodico de WorkManager no corre en el telefono de
 * Toby: la bateria agresiva de HiOS lo mata. Las alarmas exactas si le han
 * sonado puntuales, asi que la consulta viaja por el mismo camino que los
 * avisos. No usa Google ni ningun servicio de terceros: es una alarma del
 * propio Android y una peticion a su worker.
 *
 * La alarma se rearma aqui mismo, y tambien al arrancar el proceso
 * ([RecordatoriosSync.start]), porque un reinicio se lleva las alarmas.
 */
class SyncAlarmReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SyncAlarmEntryPoint {
        fun sync(): RecordatoriosSync
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != RecordatoriosSync.ACTION_SYNC_ALARM) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val sync = EntryPointAccessors.fromApplication(app, SyncAlarmEntryPoint::class.java).sync()
                Log.i(TAG, "alarma de sincronizacion")
                runCatching { sync.syncOnce() }.onFailure { Log.w(TAG, "la pasada fallo", it) }
                runCatching { sync.armBackgroundAlarm() }.onFailure { Log.w(TAG, "no se pudo rearmar", it) }
                // Si el telefono quedo sin apuntar al tema de Google (un arranque sin red),
                // esta pasada lo reintenta: sin tema, ningun aviso urgente llega.
                if (runCatching { AvisosFcm.necesitaRegistro(app) }.getOrDefault(false)) {
                    runCatching { AvisosFcm.registrar(app) }.onFailure { Log.w(TAG, "no se pudo apuntar al tema", it) }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "SyncAlarm"
    }
}
