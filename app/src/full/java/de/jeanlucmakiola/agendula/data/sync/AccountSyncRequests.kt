package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** [SyncRequests] by account id; [SyncTrigger] keys on the account's stable display name. */
class AccountSyncRequests @Inject constructor(
    private val database: TasksDatabase,
    private val trigger: SyncTrigger,
    @IoDispatcher private val io: CoroutineDispatcher,
) : SyncRequests {

    override suspend fun syncNow(accountId: Long) {
        val name = withContext(io) { database.accounts().account(accountId)?.displayName } ?: return
        trigger.enqueue(name)
    }
}
