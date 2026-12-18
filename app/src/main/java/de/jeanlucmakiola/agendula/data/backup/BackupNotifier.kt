package de.jeanlucmakiola.agendula.data.backup

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import de.jeanlucmakiola.agendula.MainActivity
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.di.ChannelRefresher
import de.jeanlucmakiola.agendula.data.reminders.canPostNotifications
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Says so when automatic backups keep failing — a revoked folder grant or an
 * unmounted SD card would otherwise go unnoticed until the backup is needed.
 * Its own low-importance channel, so it can be silenced on its own.
 */
@Singleton
class BackupNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : ChannelRefresher {

    // canPostNotifications() checks POST_NOTIFICATIONS before we ever call notify().
    @SuppressLint("MissingPermission")
    fun postFailure() {
        if (!context.canPostNotifications()) return
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.backup_failed_title))
            .setContentText(context.getString(R.string.backup_failed_text))
            .setCategory(NotificationCompat.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    MainActivity.backupIntent(context),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification) }
    }

    fun cancelFailure() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        // Un canal que ya marcaba el punto no se apaga solo: se borra y se crea de nuevo.
        if (manager.getNotificationChannel(CHANNEL_ID)?.canShowBadge() == true) {
            manager.deleteNotificationChannel(CHANNEL_ID)
        }
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.backup_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.backup_channel_description)
                setShowBadge(false)
            },
        )
    }

    /** Re-create the channel, if it exists, in the current language. */
    override fun refreshChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) ensureChannel()
    }

    private companion object {
        const val CHANNEL_ID = "auto_backup"
        const val NOTIFICATION_ID = 5
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BackupModule {
    @Binds
    @IntoSet
    abstract fun bindBackupChannel(impl: BackupNotifier): ChannelRefresher
}
