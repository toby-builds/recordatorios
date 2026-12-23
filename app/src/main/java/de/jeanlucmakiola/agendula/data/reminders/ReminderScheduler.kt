package de.jeanlucmakiola.agendula.data.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import de.jeanlucmakiola.agendula.data.tasks.TaskQuery
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.domain.TaskReminder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The self-scheduled due-reminder engine. Nothing else delivers task reminders —
 * not the platform, not a tasks provider — so Agendula reads upcoming due tasks
 * and arms one exact [AlarmManager] alarm per reminder, within a rolling window. Re-run
 * on app start, on boot, on a store switch and on every change to the store (see
 * [ReminderRefresher]); it diffs against [ScheduledReminderStore] so only changed
 * alarms move, and takes down posted reminders whose task is done with.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataSource: TasksDataSource,
    private val settingsPrefs: SettingsPrefs,
    private val store: ScheduledReminderStore,
    private val providerResolver: ProviderResolver,
    private val snoozeScheduler: ReminderSnoozeScheduler,
    private val notifier: TaskNotifier,
    private val startupGate: StartupGate,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val syncLock = Mutex()

    /**
     * Diff the armed alarms against the store and move only what changed.
     *
     * Serialised: the diff is a read-modify-write over [ScheduledReminderStore],
     * and callers overlap (a store switch fires this while the launch sync may
     * still be running). Two interleaved runs would each write their own set as
     * the whole truth, leaving the other's alarms armed but unrecorded — never
     * cancelled, and firing against the wrong store's task ids.
     */
    suspend fun sync(afterReboot: Boolean = false, rearmAll: Boolean = false) = withContext(io) {
        // Outside the lock, which a reminder going off takes to mark itself fired.
        startupGate.awaitReady()
        syncLock.withLock { syncLocked(afterReboot, rearmAll) }
    }

    /** Re-check after the task write under the same lock used to arm alarms. */
    suspend fun syncAndVerify(taskId: Long, triggerAt: Long): Boolean = withContext(io) {
        startupGate.awaitReady()
        syncLock.withLock {
            syncLocked(afterReboot = false, rearmAll = false)
            store.all().any { it.taskId == taskId && it.triggerAt == triggerAt && isArmed(it) } ||
                store.fired().any { it.taskId == taskId && it.triggerAt == triggerAt }
        }
    }

    /**
     * [sync] from a broadcast, which gives up when the store isn't known within
     * [BROADCAST_GATE_WAIT_MS]: the launch sync, once it is, covers the pass.
     */
    suspend fun syncFromBroadcast(afterReboot: Boolean = false, rearmAll: Boolean = false) {
        if (withTimeoutOrNull(BROADCAST_GATE_WAIT_MS) { startupGate.awaitReady() } == null) return
        sync(afterReboot, rearmAll)
    }

    /**
     * [sync] para un camino con reloj encima: el aviso del servidor solo vive unos
     * segundos. Si el almacen no esta listo en [DEFER_GATE_WAIT_MS], vuelve con
     * false para que quien llama deje el trabajo encolado, en vez de quedarse
     * esperando aqui y morir con el proceso sin haber armado nada.
     */
    suspend fun syncOrDefer(afterReboot: Boolean = false, rearmAll: Boolean = false): Boolean {
        if (withTimeoutOrNull(DEFER_GATE_WAIT_MS) { startupGate.awaitReady() } == null) return false
        syncLock.withLock { syncLocked(afterReboot, rearmAll) }
        return true
    }

    /** Record that [reminder] went off, so a later pass neither re-arms nor re-fires it. */
    suspend fun markFired(reminder: ScheduledReminder) =
        withContext(io) { syncLock.withLock { store.markFired(reminder) } }

    /**
     * Rings [taskId] at once for [past], the reminders its save put at or before
     * now (#106), and marks them fired so [sync] does not arm them again within
     * the missed-reminder grace. [pastDefaults] are the defaults the save left
     * out of the task's own as past; [startsNow] that its start was the "now" it was given.
     */
    suspend fun remindPastOnSave(taskId: Long, past: Set<ScheduledReminder>, pastDefaults: List<TaskReminder>, startsNow: Boolean) =
        withContext(io) {
            syncLock.withLock {
                // Read under the lock, as a reminder going off would.
                val settings = settingsPrefs.settings.first()
                if (!settings.ringsPastOnSave) return@withLock
                val task = dataSource.task(taskId)?.takeUnless { it.isRecurring } ?: return@withLock
                val still = ReminderPlanner.afterSave(task, dataSource.reminders(taskId), pastDefaults, settings, ZoneId.systemDefault(), startsNow)
                val due = past intersect still
                if (due.isEmpty()) return@withLock
                val fired = store.fired()
                if (due.any { it in fired }) {
                    store.markFired(due)
                    return@withLock
                }
                // Armed by a pass that got in first: only an exact alarm is sure to go off at once.
                val armed = store.all().intersect(due)
                val ringing = if (store.armedExact() == true) armed else emptySet()
                if (ringing.isEmpty()) {
                    armed.forEach { cancel(it) }
                    notifier.postIfOpen(dataSource, taskId, ScheduledReminder.NO_OCCURRENCE)
                }
                store.markFired(due - ringing)
            }
        }

    /**
     * @param afterReboot every alarm is gone, so nothing in the store is armed;
     *   skips asking the system about each one.
     * @param rearmAll cancel every recorded alarm and arm the set afresh — after an
     *   exact-alarm grant, which leaves alarms set before it inexact.
     */
    private suspend fun syncLocked(afterReboot: Boolean, rearmAll: Boolean) {
        val settings = settingsPrefs.settings.first()
        // Gate on whether the store is readable, not on whether a provider
        // resolves: our own store deliberately resolves to no provider, so the
        // latter clears every reminder in the default mode.
        val readable = providerResolver.canReadStore()
        if (!settings.remindersEnabled || !readable) {
            clearAll()
            // Switched off, a reminder already up still goes when its task does.
            if (readable) {
                val store = settingsPrefs.storeScope()
                val shown = withdrawStale(store)
                runCatching { notifier.restorePersistent(settings, store, shown) }
            }
            return
        }
        val tasks = runCatching { dataSource.tasks(TaskQuery(includeCompleted = false)) }
            .getOrElse { return }
        // Per-task leads. One query for all of them.
        val perTask = runCatching { dataSource.reminders() }.getOrElse { emptyMap() }
        val now = System.currentTimeMillis()
        val desired = ReminderPlanner.plan(
            tasks = tasks,
            perTask = perTask,
            settings = settings,
            now = now,
            zone = ZoneId.systemDefault(),
        )

        // ⚠️ Revoking exact alarms cancels them without telling us, and a grant
        // leaves the old ones inexact — either way the armed set can't be trusted.
        val canExact = canScheduleExact()
        val rearm = rearmAll || store.armedExact() != canExact
        if (rearm) {
            store.all().forEach { cancel(it) }
            runCatching { snoozeScheduler.rearm() }
        }

        // ⚠️ The store survives reboot, force-stop and restore; the alarms don't.
        // Trusting it alone left every reminder after a reboot unarmed for good.
        // ⚠️ Kept through the missed-reminder grace even once it drops out of
        // the plan: a tick undone a moment later would otherwise re-arm a
        // trigger in the past, and the reminder would ring a second time.
        val fired = store.fired().filterTo(HashSet()) { it in desired || it.triggerAt >= now - ReminderPlanner.MISSED_GRACE_MS }
        val diff = ReminderDiff.of(store.all(), desired, fired) { !afterReboot && !rearm && isArmed(it) }
        diff.cancel.forEach { cancel(it) }
        // ⚠️ Only what was actually armed. A throw mid-loop used to skip the
        // write below entirely, so every alarm set on that pass went unrecorded
        // — uncancellable, and firing for tasks that no longer exist — and the
        // exception escaped into BootReceiver's goAsync().
        // El titulo viaja en la alarma: si al dispararse el almacen no esta listo,
        // el receptor publica con el lo que pueda, sin depender de la base.
        val titulos = tasks.associate { it.taskId to (it.title ?: "") }
        val armed = diff.arm.filter { schedule(it, titulos[it.taskId]) }
        store.replace(diff.keep + armed, fired = fired, exact = canExact)
        val store = settingsPrefs.storeScope()
        val shown = withdrawStale(store)
        if (shown?.isNotEmpty() != false || runCatching { notifier.hasRemembered() }.getOrDefault(true)) {
            // Catches a task moved to a list that is persistent differently.
            runCatching { notifier.restyleActive(tasks.associate { it.taskId to it.listId }, store) }
            runCatching { notifier.restorePersistent(settings, store, shown) }
        }
    }

    /**
     * A reminder already on screen outlives its alarm: completing the task in
     * the list, on a widget or on another device has to take it down too.
     * Returns the tasks of [store]'s reminders still shown, null when unknown.
     */
    private suspend fun withdrawStale(store: String): Set<Long>? {
        val missingMeansGone = notifier.missingMeansGone()
        return runCatching {
            notifier.withdrawStale(store) { taskId, occurrence ->
                runCatching {
                    val current = dataSource.occurrence(taskId, occurrence ?: ScheduledReminder.NO_OCCURRENCE)
                    if (current != null && occurrence != null) notifier.found(taskId, occurrence, store)
                    reminderIsStale(occurrence, current, missingMeansGone)
                }.getOrDefault(false)
            }
        }.getOrNull()
    }

    /** Whether the system still holds this alarm's PendingIntent. */
    private fun isArmed(reminder: ScheduledReminder): Boolean = pendingIntent(reminder, create = false) != null

    private fun alarmManager(): AlarmManager = context.getSystemService(AlarmManager::class.java)

    private fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager().canScheduleExactAlarms()

    private fun pendingIntent(reminder: ScheduledReminder, create: Boolean, title: String? = null): PendingIntent? {
        val flags = (if (create) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE) or
            PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(
            context,
            reminder.requestCode,
            DueReminderReceiver.intent(context, reminder, title),
            flags,
        )
    }

    /** @return whether the alarm is now armed, and so worth recording. */
    private fun schedule(reminder: ScheduledReminder, title: String? = null): Boolean {
        val triggerAt = reminder.triggerAt
        val pi = pendingIntent(reminder, create = true, title = title) ?: return false
        val am = alarmManager()
        val canExact = canScheduleExact()
        return try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                // Sin el acceso de alarmas exactas la alarma queda aproximada: puede
                // sonar con retraso, o no sonar con el telefono dormido. Antes esto
                // pasaba sin dejar rastro; ahora queda en el registro y la pantalla
                // de Notificaciones lo dice.
                Log.w(TAG, "alarma aproximada: falta el acceso a alarmas exactas")
                am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            true
        } catch (_: IllegalStateException) {
            // The concurrent-alarm ceiling, which [ReminderPlanner.MAX_ALARMS] keeps us under —
            // but the count is per uid and nothing here owns all of it.
            false
        } catch (_: SecurityException) {
            // Exact-alarm permission revoked between the check and the call.
            false
        }
    }

    private fun cancel(reminder: ScheduledReminder) {
        pendingIntent(reminder, create = false)?.let {
            alarmManager().cancel(it)
            it.cancel()
        }
    }

    companion object {
        private const val TAG = "ReminderScheduler"

        /** How long a broadcast waits for the store to be known: well inside the ten seconds it gets. */
        const val BROADCAST_GATE_WAIT_MS = 4_000L

        /** Mas margen para el aviso que se esta disparando: el broadcast tiene diez segundos. */
        const val DUE_GATE_WAIT_MS = 9_000L

        /** Lo que se le da al aviso del servidor para ver el almacen antes de encolar el armado. */
        const val DEFER_GATE_WAIT_MS = 5_000L
    }

    private suspend fun clearAll() {
        store.all().forEach { cancel(it) }
        store.replace(emptySet(), fired = emptySet())
    }
}
