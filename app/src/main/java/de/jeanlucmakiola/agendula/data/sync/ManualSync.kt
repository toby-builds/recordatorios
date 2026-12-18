package de.jeanlucmakiola.agendula.data.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/** Pull to sync (#73): syncs every account at once. Inert in the `offline` flavor. */
interface ManualSync {
    /** Whether there is anything to sync: our own store, with at least one account. */
    val available: Flow<Boolean>

    /** True from [syncAll] until the syncs it started have finished. */
    val syncing: StateFlow<Boolean>

    fun syncAll()

    object None : ManualSync {
        override val available: Flow<Boolean> = flowOf(false)
        override val syncing: StateFlow<Boolean> = MutableStateFlow(false)
        override fun syncAll() = Unit
    }
}
