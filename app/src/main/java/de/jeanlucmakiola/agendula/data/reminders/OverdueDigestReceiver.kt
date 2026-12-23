package de.jeanlucmakiola.agendula.data.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import de.jeanlucmakiola.agendula.data.tasks.StartupGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** The overdue digest's alarm: arms the next one, then posts this one. */
@AndroidEntryPoint
class OverdueDigestReceiver : BroadcastReceiver() {

    @Inject lateinit var scheduler: OverdueDigestScheduler
    @Inject lateinit var notifier: OverdueDigestNotifier
    @Inject lateinit var startupGate: StartupGate

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        scope.launch {
            try {
                runCatching { scheduler.reschedule() }
                // Before the gate the store is a guess; a digest skipped here is better than a wrong one.
                if (withTimeoutOrNull(ReminderScheduler.BROADCAST_GATE_WAIT_MS) { startupGate.awaitReady() } == null) {
                    return@launch
                }
                runCatching { notifier.post() }
            } finally {
                pending.finish()
            }
        }
    }
}
