package de.jeanlucmakiola.agendula.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import dagger.hilt.android.AndroidEntryPoint
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Instant

/**
 * The "Done" and "Snooze" buttons on a reminder, plus the re-show when a snooze
 * elapses. All app-internal intents, so the receiver is not exported.
 *
 * - **Done** completes the task — only the reminded occurrence, for a series.
 *   Done and Snooze from a reminder of another store only take it down.
 * - **Snooze** hides the notification and arms [ReminderSnoozeScheduler]'s
 *   alarm, which lives outside [ScheduledReminderStore] so no scheduler pass
 *   can cancel it.
 * - **Show** re-posts it, if the task is still open by then.
 * - **Dismissed** puts a persistent reminder straight back, silently.
 */
@AndroidEntryPoint
class ReminderActionReceiver : BroadcastReceiver() {

    @Inject lateinit var notifier: TaskNotifier
    @Inject lateinit var snoozeScheduler: ReminderSnoozeScheduler
    @Inject lateinit var repository: TasksRepository
    @Inject lateinit var dataSource: TasksDataSource
    @Inject lateinit var settingsPrefs: SettingsPrefs
    @Inject lateinit var startupGate: StartupGate
    @Inject lateinit var aplazar: AplazarAviso

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L).takeIf { it > 0L } ?: return
        val occurrence = intent.getLongExtra(EXTRA_OCCURRENCE, ScheduledReminder.NO_OCCURRENCE)
        val action = intent.action ?: return
        // The store the reminder was posted in; known before the startup gate, unlike the current one.
        val store = intent.getStringExtra(EXTRA_STORE)
        // Aplazar ya no cierra el aviso aqui: lo cierra [AplazarAviso], y solo
        // cuando el servidor acepto la hora nueva. Este camino queda para un
        // aviso que siguiera en pantalla de una version anterior.
        if (action == ACTION_DONE || action == ACTION_DELETE) notifier.dismiss(taskId)
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    ACTION_DONE -> runCatching {
                        if (!forgetPersistent(taskId, occurrence, store)) return@runCatching
                        val anchor = occurrence.takeIf { it != ScheduledReminder.NO_OCCURRENCE }
                            ?.let(Instant::fromEpochMilliseconds)
                        repository.setCompleted(taskId, anchor, completed = true)
                    }

                    ACTION_DELETE -> runCatching {
                        if (!forgetPersistent(taskId, occurrence, store)) return@runCatching
                        repository.deleteTask(taskId)
                    }

                    ACTION_SNOOZE -> runCatching {
                        // Un aviso de otra tienda no se aplaza aqui: sus ids nombran otras tareas.
                        if (!actsHere(store, notifier::isCurrentStore)) return@runCatching
                        val minutes = settingsPrefs.settings.first().snoozeMinutes
                        aplazar.aplazar(taskId, occurrence, minutes)
                    }

                    // Aplazar de un toque desde la cortina: mueve la hora y cierra
                    // el aviso en el acto, sin abrir la app.
                    ACTION_SNOOZE_MINUTOS -> runCatching {
                        if (!actsHere(store, notifier::isCurrentStore)) return@runCatching
                        aplazar.aplazar(taskId, occurrence, intent.getIntExtra(EXTRA_MINUTOS, 10))
                    }

                    ACTION_SHOW -> runCatching {
                        snoozeScheduler.clear(taskId, occurrence)
                        val settings = settingsPrefs.settings.first()
                        if (!settings.remindersEnabled) return@runCatching
                        startupGate.awaitReady()
                        notifier.postIfOpen(dataSource, taskId, occurrence)
                    }

                    ACTION_DISMISSED -> runCatching {
                        if (store == null) return@runCatching
                        val settings = settingsPrefs.settings.first()
                        startupGate.awaitReady()
                        // Whether its list is still persistent is the re-post's call, on the task's list.
                        if (settings.anyPersistentReminders && notifier.isCurrentStore(store)) {
                            notifier.repostRemembered(taskId, occurrence)
                        } else {
                            notifier.forget(taskId, store, occurrence)
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * Before the action's own work, so a restore running meanwhile finds nothing
     * to bring back. False when the reminder was posted from another store,
     * whose task ids name other tasks here: the action then stops at this.
     */
    private suspend fun forgetPersistent(taskId: Long, occurrence: Long, store: String?): Boolean {
        forgetKnown(taskId, occurrence, store)
        return forgetGated(taskId, occurrence, store)
    }

    /** The record of a reminder whose store it names; needs no startup gate. */
    private suspend fun forgetKnown(taskId: Long, occurrence: Long, store: String?) {
        if (store != null) notifier.forget(taskId, store, occurrence)
    }

    /** The rest of [forgetPersistent], once the current store is known. */
    private suspend fun forgetGated(taskId: Long, occurrence: Long, store: String?): Boolean {
        startupGate.awaitReady()
        if (store == null) notifier.forget(taskId, occurrence = occurrence)
        return actsHere(store, notifier::isCurrentStore)
    }

    companion object {
        const val ACTION_DONE = "de.jeanlucmakiola.agendula.reminders.DONE"
        const val ACTION_SNOOZE = "de.jeanlucmakiola.agendula.reminders.SNOOZE"

        /** Aplazar sin abrir la app: los minutos viajan en [EXTRA_MINUTOS]. */
        const val ACTION_SNOOZE_MINUTOS = "de.jeanlucmakiola.agendula.reminders.SNOOZE_MINUTOS"
        const val ACTION_DELETE = "de.jeanlucmakiola.agendula.reminders.DELETE"
        const val ACTION_SHOW = "de.jeanlucmakiola.agendula.reminders.SHOW"
        const val ACTION_DISMISSED = "de.jeanlucmakiola.agendula.reminders.DISMISSED"

        private const val EXTRA_TASK_ID = "de.jeanlucmakiola.agendula.extra.TASK_ID"
        private const val EXTRA_OCCURRENCE = "de.jeanlucmakiola.agendula.extra.OCCURRENCE_START"
        private const val EXTRA_STORE = "de.jeanlucmakiola.agendula.extra.STORE"
        private const val EXTRA_MINUTOS = "de.jeanlucmakiola.agendula.extra.MINUTOS"

        /**
         * Whether a reminder posted from [postedIn] may act on its task id in the
         * current store; one from before the store was recorded may.
         */
        internal suspend fun actsHere(postedIn: String?, isCurrentStore: suspend (String) -> Boolean): Boolean =
            postedIn == null || isCurrentStore(postedIn)

        /**
         * Drops the persistent record first, so no restore re-posts what is being
         * snoozed, then arms the snooze before anything waits on the startup gate,
         * which may outlast the receiver's window; disarms it once the reminder
         * turns out to be another store's.
         */
        internal suspend fun snoozeArmedFirst(
            forget: suspend () -> Unit,
            arm: suspend () -> Unit,
            actsHere: suspend () -> Boolean,
            disarm: suspend () -> Unit,
        ) {
            forget()
            arm()
            if (!actsHere()) disarm()
        }

        /**
         * The data URI is what keeps two reminders' PendingIntents apart —
         * `filterEquals` never compares extras.
         */
        fun intent(context: Context, action: String, taskId: Long, occurrenceStart: Long, store: String? = null): Intent =
            Intent(context, ReminderActionReceiver::class.java)
                .setAction(action)
                .setData("agendula://reminder-action/$taskId/$occurrenceStart".toUri())
                .putExtra(EXTRA_TASK_ID, taskId)
                .putExtra(EXTRA_OCCURRENCE, occurrenceStart)
                .apply { if (store != null) putExtra(EXTRA_STORE, store) }

        /** Aplazar de un toque: los minutos viajan con el intent, sin pasar por la app. */
        fun aplazoIntent(context: Context, taskId: Long, occurrenceStart: Long, minutos: Int, store: String? = null): Intent =
            intent(context, ACTION_SNOOZE_MINUTOS, taskId, occurrenceStart, store)
                .putExtra(EXTRA_MINUTOS, minutos)

        /** A persistent reminder's delete intent, naming the store its task id belongs to. */
        fun dismissedIntent(context: Context, taskId: Long, occurrenceStart: Long, store: String): Intent =
            intent(context, ACTION_DISMISSED, taskId, occurrenceStart, store)
    }
}
