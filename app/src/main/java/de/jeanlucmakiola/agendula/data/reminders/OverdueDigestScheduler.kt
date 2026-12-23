package de.jeanlucmakiola.agendula.data.reminders

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TaskQuery
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.domain.OverdueDigest
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock

/**
 * Arms the one alarm of the overdue digest (#197) at its next time. Re-armed
 * when it goes off, on app start, after a reboot or a clock change (see
 * [BootReceiver]), by the daily maintenance pass and when its settings change.
 * A digest missed while the device was off is skipped, not posted late.
 */
@Singleton
class OverdueDigestScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsPrefs: SettingsPrefs,
) {
    suspend fun reschedule() {
        val settings = settingsPrefs.settings.first()
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = pendingIntent()
        alarmManager.cancel(pending)
        if (!settings.digestsOverdue) return
        val at = OverdueDigest.nextAt(settings.overdueDigestTimes, System.currentTimeMillis(), ZoneId.systemDefault())
            ?: return
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        try {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, OverdueDigestReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Whether the overdue digest goes out: its own switch, under the reminders' master switch. */
val Settings.digestsOverdue: Boolean get() = remindersEnabled && overdueDigestEnabled

/**
 * Posts the overdue digest: "3 overdue tasks", their titles below, opening the
 * Overdue smart list. Its own channel, so it can be silenced apart from the
 * task reminders. Nothing overdue takes an earlier digest down instead.
 */
@Singleton
class OverdueDigestNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsPrefs: SettingsPrefs,
    private val dataSource: TasksDataSource,
) : ChannelRefresher {

    suspend fun post() {
        val settings = settingsPrefs.settings.first()
        if (!settings.digestsOverdue) return
        val tasks = dataSource.tasks(TaskQuery(includeCompleted = false))
        val overdue = OverdueDigest.select(tasks, settings.hiddenFromSmartLists, Clock.System.now(), ZoneId.systemDefault())
        if (overdue.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(TAG, NOTIFICATION_ID)
            return
        }
        show(overdue)
    }

    // canPostNotifications() checks POST_NOTIFICATIONS before we ever call notify().
    @SuppressLint("MissingPermission")
    private fun show(overdue: List<Task>) {
        if (!context.canPostNotifications()) return
        ensureChannel()
        val res = context.resources
        val title = res.getQuantityString(R.plurals.overdue_digest_title, overdue.size, overdue.size)
        val titles = overdue.map { it.title.ifBlank { context.getString(R.string.task_untitled) } }
        val style = NotificationCompat.InboxStyle().setBigContentTitle(title)
        titles.take(MAX_LINES).forEach(style::addLine)
        if (titles.size > MAX_LINES) {
            val more = titles.size - MAX_LINES
            style.setSummaryText(res.getQuantityString(R.plurals.overdue_digest_more, more, more))
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(titles.joinToString(", "))
            .setStyle(style)
            .setNumber(overdue.size)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    MainActivity.smartListIntent(context, SmartList.OVERDUE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(TAG, NOTIFICATION_ID, notification) }
    }

    private fun ensureChannel() {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.overdue_digest_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.overdue_digest_channel_desc) },
        )
    }

    /** Re-create the channel, if it exists, in the current language. */
    override fun refreshChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) != null) ensureChannel()
    }

    private companion object {
        const val CHANNEL_ID = "overdue_digest"
        const val TAG = "overdue_digest"
        const val NOTIFICATION_ID = 6
        const val MAX_LINES = 6
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class OverdueDigestModule {
    @Binds
    @IntoSet
    abstract fun bindOverdueDigestChannel(impl: OverdueDigestNotifier): ChannelRefresher
}
