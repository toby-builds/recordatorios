package de.jeanlucmakiola.agendula.data.reminders

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.jeanlucmakiola.agendula.R

/**
 * Si los avisos pueden sonar o no, dicho en lenguaje llano.
 *
 * Existe porque la app fallaba en silencio: con el permiso denegado, las
 * notificaciones apagadas o el canal por debajo de Alta, el aviso se descarta
 * sin decir nada ([TaskNotifier.canPost]). Una app de recordatorios que no
 * avisa cuando no puede avisar no sirve.
 */
object AvisoDiagnostico {

    /** El problema, en una frase para el; null cuando todo esta bien. */
    fun problema(context: Context): String? {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return context.getString(R.string.aviso_problema_permiso)
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return context.getString(R.string.aviso_problema_apagadas)
        }
        val canales = manager.notificationChannels.filter { it.id.startsWith(TaskNotifier.LIST_CHANNEL_PREFIX) }
        if (canales.any { it.importance < NotificationManager.IMPORTANCE_HIGH }) {
            return context.getString(R.string.aviso_problema_canal)
        }
        if (manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) {
            return context.getString(R.string.aviso_problema_nomolestar)
        }
        return null
    }
}
