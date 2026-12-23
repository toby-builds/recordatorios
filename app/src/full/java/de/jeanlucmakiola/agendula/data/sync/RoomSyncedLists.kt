package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.floret.sync.LocalCollection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** [SyncedLists] over `task_lists`. */
@Singleton
class RoomSyncedLists @Inject constructor(
    private val database: TasksDatabase,
    private val settings: SettingsPrefs,
    @IoDispatcher private val io: CoroutineDispatcher,
) : SyncedLists {

    override suspend fun collections(accountId: Long): List<LocalCollection> = withContext(io) {
        val owing = database.tasks().listsWithTombstones().toSet()
        database.taskLists().syncedForAccount(accountId).map { it.toLocalCollection(owesDeletes = it.id in owing) }
    }

    override fun observeCollections(): Flow<List<LocalCollection>> =
        database.taskLists().observeSynced().map { lists -> lists.map { it.toLocalCollection() } }

    /**
     * Points [collections] at [accountId], re-attaching what a previous removal
     * left behind rather than inserting a second copy.
     *
     * ⚠️ Removing an account leaves its lists as device-only ones on purpose, so
     * a plain insert gives the user their old "Personal" full of tasks *and* a
     * freshly synced "Personal" holding the same tasks from the server. The row
     * keeps its name, colour, ordering and tasks, and loses only its cursor when
     * it changes hands.
     *
     * ⚠️ On a re-authentication this also has to see the account's *own* lists,
     * or every list it already syncs would be inserted a second time.
     */
    override suspend fun attach(accountId: Long, collections: Set<CollectionInfo>): List<Long> = withContext(io) {
        database.runInTransaction<List<Long>> {
            val known = database.taskLists().attachable(accountId).associateBy { it.href }
            val inserted = mutableListOf<Long>()
            collections.forEach { collection ->
                val href = collection.url.toString()
                val current = known[href]
                if (current == null) {
                    inserted += database.taskLists().insert(
                        TaskListEntity(
                            name = collection.displayName ?: collection.url.pathSegments
                                .lastOrNull { it.isNotEmpty() }
                                .orEmpty(),
                            color = collection.color ?: DEFAULT_LIST_COLOR,
                            accountId = accountId,
                            isReadOnly = collection.readOnly,
                            href = href,
                        ),
                    )
                } else {
                    // A cursor from a previous owner says nothing about this one,
                    // while the current owner's is still good.
                    val changingHands = current.accountId != accountId
                    database.taskLists().update(
                        current.copy(
                            accountId = accountId,
                            isReadOnly = collection.readOnly,
                            syncToken = current.syncToken.takeUnless { changingHands },
                            ctag = current.ctag.takeUnless { changingHands },
                        ),
                    )
                }
            }
            inserted
        }
    }

    override suspend fun detach(collectionIds: Set<Long>, keepData: Boolean) {
        if (collectionIds.isEmpty()) return
        withContext(io) {
            database.runInTransaction {
                collectionIds.forEach { id ->
                    if (keepData) database.taskLists().setAccount(id, null) else database.taskLists().delete(id)
                }
            }
            if (!keepData) runCatching { settings.forgetDeletedLists(collectionIds, StorageMode.OWN) }
        }
    }

    /**
     * Without [deleteData] the lists stay as device-only ones: removing an
     * account is not an instruction to destroy the tasks it held.
     */
    override suspend fun releaseAccount(accountId: Long, deleteData: Boolean) = withContext(io) {
        val ids = database.taskLists().idsForAccount(accountId)
        if (deleteData) {
            database.taskLists().deleteForAccount(accountId)
            runCatching { settings.forgetDeletedLists(ids, StorageMode.OWN) }
        } else {
            database.runInTransaction { ids.forEach { database.taskLists().setAccount(it, null) } }
        }
        Unit
    }

    internal companion object {
        /** M3 primary-ish blue; the user recolours a list from its own screen. */
        const val DEFAULT_LIST_COLOR = 0xFF4C6FFF.toInt()
    }
}
