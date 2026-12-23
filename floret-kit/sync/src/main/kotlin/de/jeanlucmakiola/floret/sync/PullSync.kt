package de.jeanlucmakiola.floret.sync

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Pull to sync over [SyncTrigger]: an expedited sync per account, and
 * [syncing] held until they finish.
 *
 * A sync waiting on its network constraint never starts, so if none is running
 * after [START_GRACE] the indicator lets go; the work stays queued and runs
 * once the device is back online.
 */
class PullSync(
    private val context: Context,
    private val accounts: SyncAccounts,
    accountStore: AccountStore,
    private val trigger: SyncTrigger,
    availability: SyncAvailability,
    private val scope: CoroutineScope,
) {

    val available: Flow<Boolean> =
        combine(availability.observe(), accountStore.observeAll()) { usable, all -> usable && all.isNotEmpty() }

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    fun syncAll() {
        if (_syncing.value) return
        _syncing.value = true
        scope.launch {
            try {
                val names = accounts.syncable().map { trigger.enqueue(it.displayName, expedited = true) }
                if (names.isNotEmpty()) awaitSyncs(names)
            } finally {
                _syncing.value = false
            }
        }
    }

    private suspend fun awaitSyncs(names: List<String>) {
        val workManager = WorkManager.getInstance(context)
        val states = combine(names.map { workManager.getWorkInfosForUniqueWorkFlow(it) }) { infos ->
            infos.flatMap { it }.map { it.state }
        }
        withTimeoutOrNull(MAX_WAIT) {
            val started = withTimeoutOrNull(START_GRACE) {
                states.first { all -> WorkInfo.State.RUNNING in all || all.all { it.isFinished } }
            } ?: return@withTimeoutOrNull
            if (started.all { it.isFinished }) return@withTimeoutOrNull
            states.map { all -> WorkInfo.State.RUNNING in all }.first { running -> !running }
        }
    }

    private companion object {
        val START_GRACE = 3.seconds
        val MAX_WAIT = 2.minutes
    }
}
