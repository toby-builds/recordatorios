package de.jeanlucmakiola.floret.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

/**
 * Whether CalDAV accounts can do anything right now. Agendula pauses them while
 * it shows a third-party task provider, where a sync would write rows nobody sees.
 */
fun interface SyncAvailability {

    fun observe(): Flow<Boolean>

    suspend fun accountsUsable(): Boolean = observe().first()

    companion object {
        val ALWAYS = SyncAvailability { flowOf(true) }
    }
}
