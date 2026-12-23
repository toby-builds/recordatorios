package de.jeanlucmakiola.agendula.data.reminders

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.media.AudioAttributes
import android.net.Uri
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.util.TypedValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import de.jeanlucmakiola.agendula.MainActivity
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.prefs.ReminderDescription
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.domain.readableDescription
import de.jeanlucmakiola.agendula.data.prefs.is24Hour
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.calendarDate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.BreakIterator
import java.time.Instant as JInstant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Instant

/**
 * Posts one notification per due task on its list's channel, so each list can
 * have its own sound and importance. The tag is the task id, so a re-fired alarm
 * replaces rather than duplicates. Tapping opens the task's detail screen (see
 * [MainActivity.taskIntent]). A reminder whose list is persistent (see
 * [Settings.persistentRemindersFor]) re-posts silently when swiped away and is
 * remembered so a reboot brings it back.
 */
@Singleton
class TaskNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: ProviderResolver,
    private val dataSource: TasksDataSource,
    private val startupGate: StartupGate,
    @ApplicationScope private val scope: CoroutineScope,
    private val records: PersistentReminderStore,
    private val settingsPrefs: SettingsPrefs,
) {
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val channelPrefs get() = context.getSharedPreferences(CHANNEL_PREFS, Context.MODE_PRIVATE)
    /** The store the channels belong to; records and actions tell providers apart too, see [SettingsPrefs.storeScope]. */
    private val channelStore get() = resolver.mode().name.lowercase()

    /** Keeps a post and a restyle from overwriting each other with a stale snapshot. */
    private val postLock = Mutex()

    fun canPost(): Boolean {
        return context.canPostNotifications()
    }

    /**
     * Posts [task]'s reminder with the settings read under the lock, so a list
     * that just stopped being persistent is never posted persistent. This is
     * where a restore of a no longer persistent reminder is forgotten.
     */
    suspend fun postDue(
        task: Task,
        alert: Boolean = true,
        postedAt: Long? = null,
        restoring: PersistentRecord? = null,
    ): Boolean {
        return postLock.withLock {
            val settings = settingsPrefs.settings.first()
            val persistent = settings.persistentRemindersFor(task.listId)
            if (restoring != null && !persistent) {
                forget(restoring.taskId, restoring.store, restoring.occurrence)
                return@withLock false
            }
            // Sin permiso o con las notificaciones apagadas no se publica nada: se dice
            // que no, para que quien llama no lo marque como disparado y lo reintente.
            if (!canPost()) return@withLock false
            // A restore yields to a reminder already up and to a Done or Snooze that dropped the record meanwhile.
            if (restoring != null) {
                if (postedReminders(restoring.store).any { it.taskId == task.taskId }) return@withLock false
                records.find(restoring.store, restoring.taskId, restoring.occurrence) ?: return@withLock false
            }
            post(task, settings, alert, postedAt, persistent)
            true
        }
    }

    // canPost() checks POST_NOTIFICATIONS before we ever call notify().
    /**
     * El aviso minimo, cuando al dispararse la alarma el almacen no estaba listo:
     * el titulo y la hora viajan en la propia alarma, asi que se publica sin leer
     * la base. Devuelve si quedo publicado. El trabajo de fondo lo reemplaza luego
     * por el aviso completo, con el mismo identificador.
     */
    @SuppressLint("MissingPermission")
    fun postBare(taskId: Long, title: String?, triggerAt: Long): Boolean {
        if (!canPost()) return false
        val channelId = ensureListChannel(listId = 0L, listName = null)
        val hora = DateFormat.getTimeFormat(context).format(java.util.Date(triggerAt.coerceAtLeast(0L)))
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_campana)
            .setContentTitle(title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.task_untitled))
            .setContentText(hora)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(System.currentTimeMillis())
            .setAutoCancel(true)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(taskId.toString(), NOTIFICATION_ID, notification)
            true
        }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private suspend fun post(task: Task, settings: Settings, alert: Boolean, postedAt: Long?, persistent: Boolean) {
        val store = settingsPrefs.claimStoreScope()
        val occurrence = task.occurrenceStart?.toEpochMilliseconds() ?: ScheduledReminder.NO_OCCURRENCE
        val shownAt = postedAt ?: System.currentTimeMillis()
        val channelId = ensureListChannel(task.listId, task.listName)
        val title = task.title.ifBlank { context.getString(R.string.task_untitled) }
        val text = task.shownValue(TaskEnd.DUE)?.let { due ->
            context.getString(
                R.string.reminder_due_at,
                formatReminderDue(
                    due.toEpochMilliseconds(),
                    !task.hasTime(TaskEnd.DUE),
                    is24Hour = settings.timeFormat.is24Hour(DateFormat.is24HourFormat(context)),
                    relative = RelativeDays(
                        today = context.getString(R.string.reminder_day_today),
                        tomorrow = context.getString(R.string.reminder_day_tomorrow),
                        yesterday = context.getString(R.string.reminder_day_yesterday),
                    ),
                ),
            )
        }
        val description = reminderBody(settings.reminderDescription, lineChars()) {
            task.description?.readableDescription()
        }
        val notification = NotificationCompat.Builder(context, channelId)
            // La campana, no el visto: es el icono que Toby reconoce del aviso.
            .setSmallIcon(R.drawable.ic_notification_campana)
            .setContentTitle(title)
            .apply { (text ?: description)?.let(::setContentText) }
            .apply {
                expandedText(text, description)?.let { setStyle(NotificationCompat.BigTextStyle().bigText(it)) }
            }
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(shownAt)
            .setAutoCancel(!persistent)
            .setSilent(!alert)
            .apply { groupFor(task.taskId, persistent, alert)?.let(::setGroup) }
            .setDeleteIntent(if (persistent) dismissedIntent(task.taskId, occurrence, store) else null)
            .setContentIntent(snoozeIntent(task))
            .addExtras(
                Bundle().apply {
                    putLong(EXTRA_OCCURRENCE, occurrence)
                    putLong(EXTRA_DUE, task.due?.toEpochMilliseconds() ?: NO_DUE)
                    putString(EXTRA_STORE, store)
                },
            )
            .addAction(0, context.getString(R.string.reminder_action_done), actionIntent(task, ReminderActionReceiver.ACTION_DONE, store))
            // Aplazar de un toque en la cortina: cada opcion mueve la hora y cierra
            // el aviso sin abrir la app. La hoja queda para cuando se toca el cuerpo.
            .addAction(0, context.getString(R.string.reminder_action_snooze_10), aplazoIntent(task, 10, store))
            .addAction(0, context.getString(R.string.reminder_action_snooze_30), aplazoIntent(task, 30, store))
            .addAction(0, context.getString(R.string.reminder_action_snooze_60), aplazoIntent(task, 60, store))
            .addAction(
                0,
                context.getString(R.string.reminder_action_delete),
                actionIntent(task, ReminderActionReceiver.ACTION_DELETE, store),
            )
            .build()
        NotificationManagerCompat.from(context).notify(task.taskId.toString(), NOTIFICATION_ID, notification)
        remember(store, task.taskId, occurrence, task.due?.toEpochMilliseconds(), shownAt, persistent)
    }

    private suspend fun remember(store: String, taskId: Long, occurrence: Long, due: Long?, postedAt: Long, persistent: Boolean) {
        if (persistent) records.put(PersistentRecord(store, taskId, occurrence, due, postedAt)) else forget(taskId, store)
    }

    /** Characters per line of an expanded notification on this screen, at the user's font size. */
    private fun lineChars(): Int {
        val res = context.resources
        val widthDp = (res.configuration.screenWidthDp - NOTIFICATION_INSET_DP).toFloat()
        return notificationLineChars(
            textWidthPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, widthDp, res.displayMetrics),
            textSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, NOTIFICATION_TEXT_SP, res.displayMetrics),
        )
    }

    /** Takes [taskId]'s reminder down without touching its record; safe before the startup gate. */
    fun dismiss(taskId: Long) {
        NotificationManagerCompat.from(context).cancel(taskId.toString(), NOTIFICATION_ID)
    }

    suspend fun cancel(taskId: Long, store: String? = null) {
        dismiss(taskId)
        forget(taskId, store)
    }

    /**
     * Drops [taskId]'s remembered persistent reminder in [store]; with
     * [occurrence], only when it is that occurrence's.
     */
    suspend fun forget(taskId: Long, store: String? = null, occurrence: Long? = null) {
        val from = store ?: settingsPrefs.storeScope()
        records.removeIf { it.store == from && it.taskId == taskId && (occurrence == null || it.occurrence == occurrence) }
    }

    /** Notes that a remembered reminder's task wasn't found; one gone long enough is dropped. */
    suspend fun missed(taskId: Long, occurrence: Long) =
        records.missed(settingsPrefs.storeScope(), taskId, occurrence, System.currentTimeMillis())

    /** Notes that a remembered reminder's task was read, so an earlier miss no longer counts. */
    suspend fun found(taskId: Long, occurrence: Long, store: String? = null) =
        records.found(store ?: settingsPrefs.storeScope(), taskId, occurrence)

    suspend fun isCurrentStore(store: String?): Boolean = store == settingsPrefs.storeScope()

    /** Whether a task the store can't find is really gone; an external provider that fails a read finds nothing too. */
    fun missingMeansGone(): Boolean = resolver.mode() == StorageMode.OWN

    /**
     * Takes down every reminder of [store] posted that [isStale] says is done
     * with — completed, cancelled or deleted since it went off, here or on
     * another device — and returns the tasks of those still shown. The
     * occurrence is null for a reminder posted before it was recorded.
     */
    suspend fun withdrawStale(store: String, isStale: suspend (taskId: Long, occurrenceStart: Long?) -> Boolean): Set<Long> {
        val (stale, kept) = postedReminders(store).partition { isStale(it.taskId, it.occurrence) }
        stale.forEach { cancel(it.taskId, store) }
        return kept.mapTo(HashSet()) { it.taskId }
    }

    /**
     * Turns the shown reminders persistent or back, in place: the update doesn't
     * alert again and keeps each reminder's content and time. One posted before
     * occurrence and due were recorded is left alone, as a re-post couldn't tell
     * its occurrence. Reads the settings under the lock, so the latest wins
     * however fast they flip. Each goes by its list in [taskLists] when known
     * (a sync passes the tasks it read, catching moves), else by the list it
     * was posted in; one already styled right is left alone. [store] is the
     * current store's scope when the caller has it.
     */
    suspend fun restyleActive(taskLists: Map<Long, Long> = emptyMap(), store: String? = null) = postLock.withLock {
        val shown = postedReminders(store ?: settingsPrefs.storeScope()).ifEmpty { return@withLock }
        val settings = settingsPrefs.settings.first()
        var claimed: String? = null
        shown.forEach { posted ->
            val occurrence = posted.occurrence ?: return@forEach
            if (!posted.notification.extras.containsKey(EXTRA_DUE)) return@forEach
            val listId = taskLists[posted.taskId] ?: posted.listId ?: return@forEach
            val persistent = settings.persistentRemindersFor(listId)
            if ((posted.notification.deleteIntent != null) == persistent) return@forEach
            val scope = claimed ?: settingsPrefs.claimStoreScope().also { claimed = it }
            val due = posted.notification.extras.getLong(EXTRA_DUE).takeIf { it != NO_DUE }
            val notification = Notification.Builder.recoverBuilder(context, posted.notification)
                .setAutoCancel(!persistent)
                .setOnlyAlertOnce(true)
                .setGroup(groupFor(posted.taskId, persistent, alert = true))
                .setDeleteIntent(if (persistent) dismissedIntent(posted.taskId, occurrence, scope) else null)
                .build()
            manager.notify(posted.taskId.toString(), NOTIFICATION_ID, notification)
            remember(scope, posted.taskId, occurrence, due, posted.postedAt, persistent)
        }
    }

    /** Re-posts the shown reminders silently, so a changed snooze length or description shows on them. */
    suspend fun refreshShown() {
        startupGate.awaitReady()
        postedReminders(settingsPrefs.storeScope()).forEach { posted ->
            val occurrence = posted.occurrence ?: return@forEach
            runCatching {
                postIfOpen(dataSource, posted.taskId, occurrence, alert = false, exact = true, postedAt = posted.postedAt)
            }
        }
    }

    /** Re-posts [taskId]'s persistent reminder after a swipe, if it is still remembered. */
    suspend fun repostRemembered(taskId: Long, occurrence: Long) {
        val record = records.find(settingsPrefs.storeScope(), taskId, occurrence) ?: return
        repost(record)
    }

    private suspend fun repost(record: PersistentRecord) = postIfOpen(
        dataSource,
        record.taskId,
        record.occurrence,
        alert = false,
        exact = true,
        postedAt = record.postedAt,
        restoring = record,
    )

    /**
     * Brings back, silently and at their old time, the persistent reminders no
     * longer shown: taken down by a reboot or a force-stop, or by a swipe whose
     * re-post couldn't read the task. Another store's or provider's are dropped:
     * their ids name other tasks here. [store] and the tasks [shown] are the
     * caller's when it has them.
     */
    suspend fun restorePersistent(settings: Settings, store: String? = null, shown: Set<Long>? = null) {
        val all = records.all().ifEmpty { return }
        if (!settings.anyPersistentReminders) return records.clear()
        // Before it, the store is a guess, and a wrong one would drop every record.
        startupGate.awaitReady()
        // A list deleted elsewhere leaves its setting behind; a read finding no list proves nothing.
        val lists = runCatching { dataSource.taskLists().mapTo(HashSet()) { it.id } }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (lists != null && !settings.anyPersistentReminders(lists)) return records.clear()
        val scope = store ?: settingsPrefs.storeScope()
        val here = all.filter { it.store == scope }
        if (here.size != all.size) records.removeIf { it.store != scope }
        // Nothing could be shown; trying anyway would re-read every record on each sync.
        if (!canPost()) return
        val up = shown ?: postedReminders(scope).mapTo(HashSet()) { it.taskId }
        here.filter { it.taskId !in up }.forEach { runCatching { repost(it) } }
    }

    /** Whether a persistent reminder is remembered. */
    suspend fun hasRemembered(): Boolean = records.all().isNotEmpty()

    private class Posted(
        val taskId: Long,
        val listId: Long?,
        val occurrence: Long?,
        val postedAt: Long,
        val notification: Notification,
    )

    /**
     * [store]'s posted reminders; another store's or provider's ids name other
     * tasks. One posted before the provider was recorded is the bare store's.
     */
    private fun postedReminders(store: String): List<Posted> {
        val prefix = "$LIST_CHANNEL_PREFIX${channelStore}_"
        return manager.activeNotifications
            .filter { it.id == NOTIFICATION_ID && it.notification.channelId?.startsWith(prefix) == true }
            .filter { (it.notification.extras.getString(EXTRA_STORE) ?: channelStore) == store }
            .mapNotNull { posted ->
                val taskId = posted.tag?.toLongOrNull() ?: return@mapNotNull null
                val extras = posted.notification.extras
                val occurrence = if (extras.containsKey(EXTRA_OCCURRENCE)) extras.getLong(EXTRA_OCCURRENCE) else null
                val listId = posted.notification.channelId.removePrefix(prefix).toLongOrNull()
                Posted(taskId, listId, occurrence, posted.notification.`when`, posted.notification)
            }
    }

    /**
     * A persistent reminder keeps a group of its own; a fresh one goes ungrouped so
     * Android may bundle it, and a silent re-post shares [SILENT_GROUP] rather than
     * NotificationCompat's implicit "silent" group.
     */
    private fun groupFor(taskId: Long, persistent: Boolean, alert: Boolean): String? = when {
        persistent -> "$PERSISTENT_GROUP_PREFIX$taskId"
        alert -> null
        else -> SILENT_GROUP
    }

    private fun dismissedIntent(taskId: Long, occurrence: Long, store: String): PendingIntent =
        broadcast(taskId, ReminderActionReceiver.dismissedIntent(context, taskId, occurrence, store))

    private fun actionIntent(task: Task, action: String, store: String): PendingIntent = broadcast(
        task.taskId,
        ReminderActionReceiver.intent(
            context,
            action,
            task.taskId,
            task.occurrenceStart?.toEpochMilliseconds() ?: ScheduledReminder.NO_OCCURRENCE,
            store = store,
        ),
    )

    private fun snoozeIntent(task: Task): PendingIntent = PendingIntent.getActivity(
        context,
        task.taskId.toInt() xor SNOOZE_REQUEST_XOR,
        MainActivity.snoozeIntent(
            context,
            task.taskId,
            task.occurrenceStart?.toEpochMilliseconds() ?: ScheduledReminder.NO_OCCURRENCE,
        ),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun broadcast(taskId: Long, intent: Intent): PendingIntent = broadcast(taskId.toInt(), intent)

    /** Un PendingIntent propio por accion: dos acciones con el mismo codigo se pisan. */
    private fun broadcast(requestCode: Int, intent: Intent): PendingIntent = PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun aplazoIntent(task: Task, minutos: Int, store: String): PendingIntent = broadcast(
        task.taskId.toInt() xor (SNOOZE_MINUTOS_XOR + minutos),
        ReminderActionReceiver.aplazoIntent(
            context,
            task.taskId,
            task.occurrenceStart?.toEpochMilliseconds() ?: ScheduledReminder.NO_OCCURRENCE,
            minutos,
            store = store,
        ),
    )


    /**
     * Creates [listId]'s channel, or renames it after the list, and returns its id.
     * A new channel starts at the importance the old shared channel had, so
     * a user who silenced reminders before per-list channels stays silenced.
     */
    fun ensureListChannel(listId: Long, listName: String?): String {
        ensureGroup()
        val id = "$LIST_CHANNEL_PREFIX${channelStore}_$listId"
        val existente = manager.getNotificationChannel(id)
        val importance = existente?.importance ?: legacyImportance()
        // Un canal que ya marcaba el punto no cambia solo: hay que borrarlo y
        // volverlo a crear para que el punto se apague de verdad.
        if (existente != null && existente.canShowBadge()) manager.deleteNotificationChannel(id)
        manager.createNotificationChannel(
            NotificationChannel(
                id,
                listName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.reminder_channel_name),
                importance,
            ).apply {
                group = GROUP_ID
                // Sonido siempre: el que elija el, o el del telefono. Un canal sin
                // sonido es un aviso que no avisa.
                setSound(toneUri(), audioAttributes())
                setShowBadge(false)
            },
        )
        return id
    }

    /** El tono guardado, o null para el sonido del telefono. */
    private fun toneUri(): Uri? = channelPrefs.getString(KEY_TONE, null)?.takeIf { it.isNotBlank() }?.let(Uri::parse)

    private fun audioAttributes() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    /**
     * Pone el tono en todos los canales de avisos. Un canal no se puede editar
     * despues de creado, asi que se borra y se vuelve a crear con el tono nuevo:
     * es la unica forma de que el tono que el elige suene de verdad.
     */
    fun applyTone(uri: String?) {
        channelPrefs.edit().apply {
            if (uri.isNullOrBlank()) remove(KEY_TONE) else putString(KEY_TONE, uri)
        }.apply()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val propios = manager.notificationChannels.filter { it.id.startsWith(LIST_CHANNEL_PREFIX) }
        for (canal in propios) {
            val nombre = canal.name.toString()
            manager.deleteNotificationChannel(canal.id)
            manager.createNotificationChannel(
                NotificationChannel(canal.id, nombre, NotificationManager.IMPORTANCE_HIGH).apply {
                    group = GROUP_ID
                    setSound(toneUri(), audioAttributes())
                    setShowBadge(false)
                },
            )
        }
    }

    /** The old shared channel's importance, remembered past its deletion for lists made later. */
    private fun legacyImportance(): Int =
        manager.getNotificationChannel(LEGACY_CHANNEL_ID)?.importance
            ?: channelPrefs.getInt(KEY_LEGACY_IMPORTANCE, NotificationManager.IMPORTANCE_HIGH)

    private fun ensureGroup() {
        manager.createNotificationChannelGroup(
            NotificationChannelGroup(GROUP_ID, context.getString(R.string.reminder_channel_name))
                .apply { description = context.getString(R.string.reminder_channel_desc) },
        )
    }

    /**
     * Brings the channels in line with the current store's lists: one per list,
     * named after it and the group in the current language, none for a list that
     * is gone. Retires the old shared channel once its lists have theirs.
     */
    fun refreshChannel() {
        scope.launch {
            runCatching {
                startupGate.awaitReady()
                val lists = dataSource.taskLists()
                lists.forEach { ensureListChannel(it.id, it.name) }
                val prefix = "$LIST_CHANNEL_PREFIX${channelStore}_"
                val live = lists.map { "$prefix${it.id}" }.toSet()
                manager.notificationChannels
                    .filter { it.id.startsWith(prefix) && it.id !in live }
                    .forEach { manager.deleteNotificationChannel(it.id) }
                manager.getNotificationChannel(LEGACY_CHANNEL_ID)?.let { legacy ->
                    channelPrefs.edit { putInt(KEY_LEGACY_IMPORTANCE, legacy.importance) }
                    manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                }
            }
        }
    }

    companion object {
        const val GROUP_ID = "task_reminders"
        private const val LEGACY_CHANNEL_ID = "task_reminders"
        const val LIST_CHANNEL_PREFIX = "reminders_"
        private const val KEY_TONE = "tone_uri"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_OCCURRENCE = "de.jeanlucmakiola.agendula.extra.OCCURRENCE_START"
        private const val CHANNEL_PREFS = "reminder_channels"
        private const val KEY_LEGACY_IMPORTANCE = "legacy_importance"
        private const val EXTRA_DUE = "de.jeanlucmakiola.agendula.extra.DUE"
        private const val EXTRA_STORE = "de.jeanlucmakiola.agendula.extra.STORE"
        private const val NO_DUE = Long.MIN_VALUE
        private const val PERSISTENT_GROUP_PREFIX = "reminder_"
        private const val SILENT_GROUP = "reminders"
        /** Aparta el PendingIntent de la hoja del aplazo del que abre la tarea al tocar el aviso. */
        private const val SNOOZE_REQUEST_XOR = 0x5A5A

        /** Aparta uno de otro los PendingIntent de las tres acciones de aplazo de la cortina. */
        private const val SNOOZE_MINUTOS_XOR = 0x3C00

        /**
         * Whether a reminder can sound anywhere: the group is not blocked and at
         * least one reminder channel is on. No channel yet counts as on.
         */
        fun remindersAudible(manager: NotificationManager): Boolean {
            if (manager.getNotificationChannelGroup(GROUP_ID)?.isBlocked == true) return false
            val channels = manager.notificationChannels.filter { it.group == GROUP_ID || it.id == LEGACY_CHANNEL_ID }
            return channels.isEmpty() || channels.any { it.importance != NotificationManager.IMPORTANCE_NONE }
        }
    }
}

/** The words a reminder uses for the days either side of today. */
internal class RelativeDays(val today: String, val tomorrow: String, val yesterday: String)

/**
 * The due line of a reminder. An all-day due is UTC midnight of its date, so it
 * is read as that date rather than in the device zone, where it lands on the
 * previous day west of Greenwich. With [relative], yesterday to tomorrow read as
 * words and the rest of the coming week as its weekday.
 */
internal fun formatReminderDue(
    millis: Long,
    allDay: Boolean,
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
    is24Hour: Boolean? = null,
    relative: RelativeDays? = null,
    today: LocalDate = LocalDate.now(zone),
): String {
    val at = JInstant.ofEpochMilli(millis).atZone(zone)
    val date = if (allDay) Instant.fromEpochMilliseconds(millis).calendarDate(allDay = true) else at.toLocalDate()
    val day = relative?.let { relativeDay(date, today, it, locale) }
        ?: date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    if (allDay) return day
    val time = when (is24Hour) {
        null -> at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        else -> at.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale))
    }
    return "$day, $time"
}

private fun relativeDay(date: LocalDate, today: LocalDate, words: RelativeDays, locale: Locale): String? {
    val days = ChronoUnit.DAYS.between(today, date)
    return when {
        days == 0L -> words.today
        days == 1L -> words.tomorrow
        days == -1L -> words.yesterday
        days in 2..6 -> date.format(DateTimeFormatter.ofPattern("EEEE", locale))
        else -> null
    }
}

/** The expanded body of a due reminder: the due line, then the task's description. */
internal fun expandedText(dueLine: String?, description: String?): String? = when {
    description == null -> null
    dueLine == null -> description
    else -> "$dueLine\n\n$description"
}

/** Characters per line assumed when the screen is not known. */
internal const val NOTIFICATION_LINE_CHARS = 40

/** A notification's body text size. */
internal const val NOTIFICATION_TEXT_SP = 14f

/** Width the expanded text doesn't get: the shade's margins, the template's padding and its icon column. */
internal const val NOTIFICATION_INSET_DP = 2 * 16 + 2 * 16 + 40

/** Average glyph advance as a share of the text size, for Latin body text. */
private const val AVERAGE_CHAR_EM = 0.52f

/** How many average characters fit on a [textWidthPx] wide line of [textSizePx] text. */
internal fun notificationLineChars(textWidthPx: Float, textSizePx: Float): Int =
    if (textWidthPx <= 0f || textSizePx <= 0f) NOTIFICATION_LINE_CHARS
    else (textWidthPx / (textSizePx * AVERAGE_CHAR_EM)).toInt().coerceAtLeast(10)

/**
 * The description a reminder shows, as [mode] asks; null when there is none to
 * show. [description] is only read when the mode shows it.
 */
internal fun reminderBody(
    mode: ReminderDescription,
    lineChars: Int = NOTIFICATION_LINE_CHARS,
    description: () -> String?,
): String? {
    if (mode == ReminderDescription.HIDDEN) return null
    val text = description()?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return when (mode) {
        ReminderDescription.HIDDEN -> null
        ReminderDescription.SHORT -> shortDescription(text, lineChars = lineChars)
        ReminderDescription.FULL -> text
    }
}

/**
 * [description] cut to about [maxLines] lines of an expanded notification,
 * ending in an ellipsis when anything was left out. A long line counts as the
 * lines it wraps to and a blank line as one; text that fits comes back unchanged.
 */
internal fun shortDescription(
    description: String,
    maxLines: Int = 3,
    lineChars: Int = NOTIFICATION_LINE_CHARS,
): String {
    val perLine = lineChars.coerceAtLeast(2)
    val kept = mutableListOf<String>()
    var rowsLeft = maxLines
    val lines = description.lineSequence().iterator()
    while (lines.hasNext()) {
        val line = lines.next()
        val last = !lines.hasNext()
        val width = displayWidth(line)
        val rows = ((width + perLine - 1) / perLine).coerceAtLeast(1)
        // The ellipsis after a line that ends the budget needs a cell of its own.
        val fits = rows < rowsLeft || (rows == rowsLeft && (last || width < rows * perLine))
        if (fits) {
            if (last) return description
            kept += line
            rowsLeft -= rows
            if (rowsLeft == 0) return ellipsize(kept)
            continue
        }
        if (rowsLeft > 0) kept += cutAtWord(line, rowsLeft * perLine - 1)
        return ellipsize(kept)
    }
    return description
}

private fun ellipsize(lines: List<String>): String =
    lines.joinToString("\n").trimEnd { it.isWhitespace() || it in ".,;:" } + "…"

/** [line] cut to at most [max] cells, at a word break when there is one, never inside a character. */
private fun cutAtWord(line: String, max: Int): String {
    var end = 0
    var width = 0
    forEachGrapheme(line) { _, clusterEnd, cells ->
        width += cells
        if (width > max) return@forEachGrapheme false
        end = clusterEnd
        true
    }
    if (end >= line.length || line[end].isWhitespace()) return line.substring(0, end)
    val cut = line.substring(0, end)
    val space = cut.indexOfLast { it.isWhitespace() }
    return if (space > end / 2) cut.substring(0, space) else cut
}

/** How many cells [text] takes; see [clusterCells]. */
internal fun displayWidth(text: String): Int {
    var width = 0
    forEachGrapheme(text) { _, _, cells ->
        width += cells
        true
    }
    return width
}

/** Calls [action] with each grapheme cluster's bounds and cells, until it returns false. */
private inline fun forEachGrapheme(text: String, action: (start: Int, end: Int, cells: Int) -> Boolean) {
    val clusters = BreakIterator.getCharacterInstance()
    clusters.setText(text)
    var start = clusters.first()
    var end = clusters.next()
    while (end != BreakIterator.DONE) {
        if (!action(start, end, clusterCells(text, start, end))) return
        start = end
        end = clusters.next()
    }
}

/**
 * Cells one grapheme cluster takes: none for lone marks and selectors, two for
 * emoji and East Asian wide characters, one otherwise.
 */
private fun clusterCells(text: String, start: Int, end: Int): Int {
    var base = -1
    var emoji = false
    var i = start
    while (i < end) {
        val codePoint = text.codePointAt(i)
        if (codePoint == EMOJI_PRESENTATION || isPictographic(codePoint)) emoji = true
        if (base < 0 && !isZeroWidth(codePoint)) base = codePoint
        i += Character.charCount(codePoint)
    }
    return when {
        base < 0 -> 0
        emoji || WIDE_RANGES.any { base in it } -> 2
        else -> 1
    }
}

private const val EMOJI_PRESENTATION = 0xFE0F

private fun isZeroWidth(codePoint: Int): Boolean = when (Character.getType(codePoint).toByte()) {
    Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT -> true
    else -> codePoint in 0xFE00..0xFE0F || codePoint in 0xE0100..0xE01EF
}

/** Emoji blocks, approximating Extended_Pictographic without ICU. */
private fun isPictographic(codePoint: Int): Boolean =
    codePoint in 0x1F000..0x1FAFF || codePoint in 0x2600..0x27BF ||
        codePoint in 0x2300..0x23FF || codePoint in 0x2B00..0x2BFF

/** East Asian Wide and Fullwidth: Hangul, CJK punctuation, kana, Han, fullwidth forms. */
private val WIDE_RANGES = listOf(
    0x1100..0x115F,
    0x2E80..0x303E,
    0x3041..0x33FF,
    0x3400..0x4DBF,
    0x4E00..0x9FFF,
    0xA000..0xA4CF,
    0xAC00..0xD7A3,
    0xF900..0xFAFF,
    0xFE30..0xFE4F,
    0xFF00..0xFF60,
    0xFFE0..0xFFE6,
    0x20000..0x3FFFD,
)
