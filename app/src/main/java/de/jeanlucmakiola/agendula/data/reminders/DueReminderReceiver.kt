package de.jeanlucmakiola.agendula.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import dagger.hilt.android.AndroidEntryPoint
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.TaskQuery
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.domain.Task
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Instant

/**
 * Fires when a task's reminder alarm goes off. Re-reads the task (it may have
 * been completed or rescheduled since the alarm was set) and posts only if it's
 * still open.
 */
@AndroidEntryPoint
class DueReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var dataSource: TasksDataSource
    @Inject lateinit var notifier: TaskNotifier
    @Inject lateinit var settingsPrefs: SettingsPrefs
    @Inject lateinit var scheduler: ReminderScheduler
    @Inject lateinit var startupGate: StartupGate

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        if (taskId < 0L) return
        val pending = goAsync()
        scope.launch {
            try {
                val triggerAt = intent.getLongExtra(EXTRA_TRIGGER_AT, -1L)
                val occurrence = intent.getLongExtra(EXTRA_OCCURRENCE, ScheduledReminder.NO_OCCURRENCE)
                val titulo = intent.getStringExtra(EXTRA_TITLE)
                // PRIMERO el aviso, con lo que ya trae la propia alarma. Un proceso
                // recien nacido no tiene el almacen listo y el broadcast solo dura
                // unos diez segundos: esperar aqui a la compuerta antes de publicar
                // hacia que el aviso se perdiera entero con la app cerrada.
                val apagados = withTimeoutOrNull(AJUSTES_WAIT_MS) { settingsPrefs.settings.first() }
                    ?.remindersEnabled == false
                if (!apagados) {
                    val publicado = runCatching { notifier.postBare(taskId, titulo, triggerAt) }
                        .getOrDefault(false)
                    // Solo se marca como disparado si de verdad se publico: marcarlo
                    // antes dejaba el aviso perdido para siempre.
                    if (publicado && triggerAt >= 0L) {
                        runCatching { scheduler.markFired(ScheduledReminder(taskId, triggerAt, occurrence)) }
                    }
                }
                // Despues, el completo. En el acto si la compuerta ya abrio; si no, el
                // trabajo de fondo lo publica sobre la misma notificacion.
                val listo = withTimeoutOrNull(ReminderScheduler.DUE_GATE_WAIT_MS) { startupGate.awaitReady() } != null
                if (listo) {
                    val completo = runCatching { notifier.postIfOpen(dataSource, taskId, occurrence) }.getOrDefault(false)
                    if (completo && triggerAt >= 0L) {
                        runCatching { scheduler.markFired(ScheduledReminder(taskId, triggerAt, occurrence)) }
                    }
                } else {
                    runCatching { DueReminderWorker.enqueue(context, taskId, occurrence) }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val EXTRA_TASK_ID = "de.jeanlucmakiola.agendula.extra.TASK_ID"
        private const val EXTRA_TRIGGER_AT = "de.jeanlucmakiola.agendula.extra.TRIGGER_AT"
        private const val EXTRA_OCCURRENCE = "de.jeanlucmakiola.agendula.extra.OCCURRENCE_START"
        private const val EXTRA_TITLE = "de.jeanlucmakiola.agendula.extra.TITLE"

        /** Lo que se espera por los ajustes antes de publicar igual: poco, el broadcast dura diez segundos. */
        private const val AJUSTES_WAIT_MS = 2_000L

        /**
         * The trigger rides in the intent *data*, not just an extra: PendingIntent
         * identity ignores extras, so two occurrences of the same recurring task
         * would otherwise collapse into one alarm under FLAG_UPDATE_CURRENT.
         */
        fun intent(context: Context, reminder: ScheduledReminder, title: String? = null): Intent =
            Intent(context, DueReminderReceiver::class.java)
                .setData("agendula://reminder/${reminder.taskId}/${reminder.triggerAt}".toUri())
                .putExtra(EXTRA_TASK_ID, reminder.taskId)
                .putExtra(EXTRA_TRIGGER_AT, reminder.triggerAt)
                .putExtra(EXTRA_OCCURRENCE, reminder.occurrenceStart)
                .putExtra(EXTRA_TITLE, title)
    }
}

/**
 * The occurrence of [taskId] anchored at [occurrenceStart] (epoch millis), or the
 * task's current one when there is no anchor or it can no longer be found.
 *
 * ⚠️ A ticked or edited occurrence is a row of its own with its own id, so
 * matching list rows on [taskId] misses it; [TasksDataSource.task] with the
 * anchor finds it by start. The list scan is for a provider whose exception
 * rows that lookup does not reach.
 */
internal fun TasksDataSource.occurrence(taskId: Long, occurrenceStart: Long): Task? {
    val anchor = occurrenceStart.takeIf { it != ScheduledReminder.NO_OCCURRENCE }?.let(Instant::fromEpochMilliseconds)
    val found = task(taskId, anchor) ?: return null
    if (anchor == null || found.occurrenceStart == anchor) return found
    return tasks(TaskQuery(listId = found.listId, includeCompleted = true))
        .firstOrNull { (it.taskId == taskId || it.seriesId == taskId) && it.occurrenceStart == anchor }
        ?: found
}

/**
 * Whether a reminder posted for [occurrenceStart] is done with, given [current]
 * as [occurrence] resolved it.
 *
 * - No task: gone, but only when [missingMeansGone] — a provider that fails a
 *   read hands back nothing rather than throwing.
 * - [occurrenceStart] null: posted before reminders recorded their occurrence,
 *   so only a task that does not recur can be judged.
 * - A lookup that fell back to another occurrence says nothing about the
 *   reminded one, so it stays.
 */
internal fun reminderIsStale(occurrenceStart: Long?, current: Task?, missingMeansGone: Boolean): Boolean {
    if (current == null) return missingMeansGone
    return current.isOccurrence(occurrenceStart) && current.isClosed
}

/** Whether this is the occurrence a reminder recorded; [ScheduledReminder.NO_OCCURRENCE] matches any. */
internal fun Task.isOccurrence(occurrenceStart: Long?): Boolean = when (occurrenceStart) {
    null -> this.occurrenceStart == null
    ScheduledReminder.NO_OCCURRENCE -> true
    else -> this.occurrenceStart?.toEpochMilliseconds() == occurrenceStart
}

/**
 * Posts the reminder for [taskId]'s occurrence if it is still open, then checks
 * once more: a completion landing between the read and the post may already
 * have had its withdrawal pass, which ran before there was anything to withdraw.
 * With [exact], a lookup that fell back to another occurrence posts nothing.
 *
 * [restoring] brings back a persistent reminder, unless its task was moved to a
 * later due since or its list stopped being persistent (see [TaskNotifier.postDue]).
 * A persistent reminder that won't come back is forgotten; one whose task an
 * external store just failed to find is kept for a while.
 */
internal suspend fun TaskNotifier.postIfOpen(
    dataSource: TasksDataSource,
    taskId: Long,
    occurrenceStart: Long,
    alert: Boolean = true,
    exact: Boolean = false,
    postedAt: Long? = null,
    restoring: PersistentRecord? = null,
): Boolean {
    val task = dataSource.occurrence(taskId, occurrenceStart)
    if (task == null) {
        if (missingMeansGone()) forget(taskId, occurrence = occurrenceStart) else missed(taskId, occurrenceStart)
        return false
    }
    found(taskId, occurrenceStart)
    if (task.isClosed || (exact && !task.isOccurrence(occurrenceStart)) || (restoring != null && task.postponedSince(restoring))) {
        forget(taskId, occurrence = occurrenceStart)
        if (task.taskId != taskId) forget(task.taskId, occurrence = occurrenceStart)
        return false
    }
    val publicado = postDue(task, alert, postedAt, restoring)
    // An edited occurrence is a row of its own, posted and remembered under its own id.
    if (task.taskId != taskId) forget(taskId, occurrence = occurrenceStart)
    val now = runCatching { dataSource.occurrence(taskId, occurrenceStart) }.getOrElse { return true }
    when {
        now?.isClosed == true -> cancel(task.taskId)
        now == null -> if (missingMeansGone()) cancel(task.taskId) else dismiss(task.taskId)
    }
    // Lo que importa al receptor: si de verdad se publico. Con las notificaciones
    // apagadas postDue no publica, y antes se daba por publicado igual: el aviso se
    // marcaba disparado y se perdia para siempre.
    return publicado
}

/** Whether the task now falls due later than when [record]'s reminder went off, and not yet. */
private fun Task.postponedSince(record: PersistentRecord): Boolean {
    val due = due?.toEpochMilliseconds()
    return due != record.due && (due == null || due > System.currentTimeMillis())
}
