package de.jeanlucmakiola.floret.android

import android.content.BroadcastReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

/**
 * Runs [block] off the main thread with the broadcast kept alive until it
 * returns: `goAsync()` plus a one-off scope, finishing the pending result even if
 * [block] throws. Call it from `onReceive`; the usual ~10s receiver budget still
 * applies.
 */
fun BroadcastReceiver.goAsync(
    context: CoroutineContext = Dispatchers.IO,
    block: suspend CoroutineScope.() -> Unit,
) {
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + context).launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}
