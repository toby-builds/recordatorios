package de.jeanlucmakiola.agendula.data.tasks

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs [action] once per burst of store changes: [register] hooks the store's
 * observer, and [request] asks for a pass without one. Started at most once.
 */
class StoreChangeDebouncer(
    private val scope: CoroutineScope,
    private val delayMillis: Long,
    private val register: (onChange: () -> Unit) -> AutoCloseable,
    private val action: suspend () -> Unit,
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val started = AtomicBoolean(false)

    /** @return whether this call started it; false when it already was. */
    @OptIn(FlowPreview::class)
    fun start(): Boolean {
        if (!started.compareAndSet(false, true)) return false
        runCatching { register { requests.trySend(Unit) } }
        scope.launch(Dispatchers.IO) {
            requests.receiveAsFlow().debounce(delayMillis).collect { runCatching { action() } }
        }
        return true
    }

    fun request() {
        requests.trySend(Unit)
    }
}
