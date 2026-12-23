package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.data.tasks.room.AccountEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import de.jeanlucmakiola.floret.sync.AccountStore
import de.jeanlucmakiola.floret.sync.SyncAccount
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Instant

/** [AccountStore] over the Room `accounts` table, whose ids key every per-account record. */
@Singleton
class RoomAccountStore @Inject constructor(
    private val database: TasksDatabase,
    @IoDispatcher private val io: CoroutineDispatcher,
) : AccountStore {

    override fun observeAll(): Flow<List<SyncAccount>> =
        database.accounts().observeAll().map { accounts -> accounts.map { it.toSyncAccount() } }

    override suspend fun all(): List<SyncAccount> = withContext(io) {
        database.accounts().all().map { it.toSyncAccount() }
    }

    override suspend fun account(id: Long): SyncAccount? = withContext(io) {
        database.accounts().account(id)?.toSyncAccount()
    }

    override suspend fun insert(account: SyncAccount): Long = withContext(io) {
        database.accounts().insert(
            AccountEntity(
                displayName = account.displayName,
                principalUrl = account.principalUrl,
                homeSetUrl = account.homeSetUrl,
                username = account.username,
                label = account.label,
            ),
        )
    }

    override suspend fun update(account: SyncAccount) = withContext(io) {
        database.runInTransaction {
            val current = database.accounts().account(account.id) ?: return@runInTransaction
            database.accounts().update(
                current.copy(
                    principalUrl = account.principalUrl,
                    homeSetUrl = account.homeSetUrl,
                    username = account.username,
                ),
            )
        }
    }

    override suspend fun delete(id: Long) = withContext(io) {
        database.accounts().delete(id)
        Unit
    }

    override suspend fun setLabel(id: Long, label: String?) = withContext(io) {
        database.accounts().setLabel(id, label?.trim()?.ifEmpty { null })
    }

    override suspend fun recordSync(id: Long, at: Instant?, error: String?) = withContext(io) {
        database.accounts().recordSync(id, at, error)
    }
}

private fun AccountEntity.toSyncAccount() = SyncAccount(
    id = id,
    displayName = displayName,
    label = label,
    principalUrl = principalUrl,
    homeSetUrl = homeSetUrl,
    username = username,
    lastSyncAt = lastSyncAt,
    lastSyncError = lastSyncError,
)
