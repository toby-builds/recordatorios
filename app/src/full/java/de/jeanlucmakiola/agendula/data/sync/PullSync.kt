package de.jeanlucmakiola.agendula.data.sync

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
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
@Singleton
class PullSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accounts: AccountRepository,
    private val trigger: SyncTrigger,
    availability: SyncAvailability,
    @ApplicationScope private val scope: CoroutineScope,
) : ManualSync {

    override val available: Flow<Boolean> =
        combine(availability.observe(), accounts.observeAll()) { usable, all -> usable && all.isNotEmpty() }

    private val _syncing = MutableStateFlow(false)
    override val syncing: StateFlow<Boolean> = _syncing

    override fun syncAll() {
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
