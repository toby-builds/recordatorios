package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.tasks.room.TaskAlarmEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import de.jeanlucmakiola.agendula.data.tasks.room.recurrenceAnchor
import de.jeanlucmakiola.agendula.data.tasks.wholeSecond
import kotlin.time.Duration.Companion.seconds
import javax.inject.Inject

/**
 * A list's task rows, as [TaskSyncStore] needs them.
 *
 * A seam: the reconciliation above this interface is where local edits are
 * discarded, tombstones swept and conflicts resolved, and every one of those is
 * a decision that should be provable without a device. Room's test double is
 * Robolectric plus an in-memory database; this is a dozen methods.
 */
interface TaskRowStore {

    /** Every row in a list, **tombstones included**. */
    fun rowsIn(listId: Long): List<TaskEntity>

    fun update(row: TaskEntity)

    /** The reminders of [taskIds] — one resource's rows — by task id, for the body that uploads them. */
    fun alarmsFor(taskIds: List<Long>): Map<Long, List<TaskAlarmEntity>>

    /**
     * Writes a downloaded row — inserted when its id is 0 — and makes its
     * reminders exactly [alarms], in one transaction.
     *
     * ⚠️ One transaction, not an [update] and a second call. The row lands clean
     * with the server's ETag, so if the process died between the two, nothing
     * would ever download it again and the reminders would stay stale for good.
     *
     * A row that is gone by the time it is written — deleted on the device
     * while the sync ran — stays gone, reminders and all.
     *
     * @return the row's id.
     */
    fun upsertWithAlarms(row: TaskEntity, alarms: List<TaskAlarmEntity>): Long

    fun deleteAll(taskIds: List<Long>)

    /**
     * Deletes [losers], duplicates of [keep], after moving their overrides and
     * subtasks to [keep] so the cascade does not take them along (#213).
     */
    fun collapseInto(keep: Long, losers: List<Long>)

    /**
     * Forgets how ticking occurrences moved [masterId]'s series, and deletes the
     * copies that left: the server's version replaced the moved series, and its
     * own overrides stand for those occurrences again. A row given a life of its
     * own since stays.
     */
    fun dropAdvances(masterId: Long) = Unit

    /**
     * Records href and ETag on a resource's [rows], as they were serialised,
     * clearing `is_dirty` on those that did not change since.
     *
     * The caller excludes any row it left out of the body — that row is deleted,
     * not marked synced.
     */
    fun markSynced(rows: List<TaskEntity>, href: String?, eTag: String?)

    fun setParent(taskId: Long, parentId: Long?)

    /** The master row for a UID — the one with no `RECURRENCE-ID`. */
    fun masterByUid(listId: Long, uid: String): TaskEntity?

    fun row(taskId: Long): TaskEntity?

    /**
     * One column, deliberately. A whole-entity update would carry the row as it
     * looked when the sync started and revert anything the user changed while it
     * ran.
     */
    fun setListReadOnly(listId: Long, readOnly: Boolean)

    /** The RFC 6578 cursor. Null resets the collection to a full reconciliation. */
    fun setSyncToken(listId: Long, token: String?)
}

class RoomTaskRowStore @Inject constructor(
    private val database: TasksDatabase,
) : TaskRowStore {

    override fun rowsIn(listId: Long) = database.tasks().allIn(listId)

    override fun update(row: TaskEntity) {
        database.tasks().update(row)
    }

    override fun alarmsFor(taskIds: List<Long>) =
        if (taskIds.isEmpty()) emptyMap() else database.alarms().forTasks(taskIds).groupBy { it.taskId }

    override fun upsertWithAlarms(row: TaskEntity, alarms: List<TaskAlarmEntity>): Long =
        database.runInTransaction<Long> {
            if (row.id == 0L) {
                database.tasks().insert(row).also { database.alarms().replaceFromServer(it, alarms) }
            } else {
                // ⚠️ Zero rows means the row was deleted under us. Its alarms
                // would then name a task that does not exist, and the foreign
                // key would fail the whole transaction.
                if (database.tasks().update(row) > 0) database.alarms().replaceFromServer(row.id, alarms)
                row.id
            }
        }

    override fun deleteAll(taskIds: List<Long>) {
        if (taskIds.isNotEmpty()) database.tasks().deleteAll(taskIds)
    }

    override fun collapseInto(keep: Long, losers: List<Long>) {
        if (losers.isEmpty()) return
        database.runInTransaction {
            database.tasks().repointOverrides(losers, keep)
            database.tasks().repointSubtasks(losers, keep)
            database.tasks().deleteAll(losers)
        }
    }

    override fun dropAdvances(masterId: Long) = database.runInTransaction {
        val advanced = database.advancedOccurrences()
        val tasks = database.tasks()
        val master = tasks.entity(masterId)
        // Only moves the server never saw, on copies that are still just that.
        advanced.forMaster(masterId).filter { !it.settled && it.undoable }.forEach { record ->
            // An edited detached row was unlinked already, so only untouched ones are named.
            val rows = advanced.detachedFor(record.copyId).mapNotNull { it.taskId } + record.copyId
            advanced.delete(record.copyId)
            rows.mapNotNull { tasks.entity(it) }
                .filter { row ->
                    !row.isDeleted && tasks.subtasks(row.id).isEmpty() &&
                        (master == null || row.listId == master.listId && row.parentId == master.parentId)
                }
                .forEach { row ->
                    // Never uploaded: nobody to tell. Uploaded: a tombstone the next run deletes.
                    if (row.href == null) tasks.delete(row.id)
                    else tasks.update(row.copy(isDeleted = true, isDirty = true))
                }
        }
        // An edited occurrence split off (#200): the server's series still has it,
        // so the edit goes back on it as an override instead of showing twice.
        advanced.forMaster(masterId).filter { !it.settled && !it.undoable }.forEach { record ->
            advanced.delete(record.copyId)
            val copy = tasks.entity(record.copyId) ?: return@forEach
            if (master == null || master.isDeleted || copy.isDeleted || copy.listId != master.listId) return@forEach
            if (tasks.subtasks(copy.id).isNotEmpty() || tasks.override(master.id, record.anchor) != null) return@forEach
            val id = tasks.insert(
                copy.copy(
                    id = 0,
                    uid = master.uid,
                    masterId = master.id,
                    recurrenceId = record.anchor,
                    parentId = master.parentId,
                    href = null,
                    etag = null,
                    sequence = 0,
                    isDirty = true,
                ),
            )
            database.alarms().copyToTask(copy.id, id, sameResource = false)
            if (copy.href == null) tasks.delete(copy.id) else tasks.update(copy.copy(isDeleted = true, isDirty = true))
        }
    }

    override fun markSynced(rows: List<TaskEntity>, href: String?, eTag: String?) {
        if (rows.isEmpty()) return
        database.runInTransaction {
            database.tasks().markSynced(rows.map { it.id }, href, eTag)
            rows.forEach { database.tasks().raiseSequence(it.id, it.sequence) }
            // Changed while the body was on its way, by a tick or an edit: still owed to the server.
            rows.forEach { database.tasks().dirtyIfChangedSince(it.id, it.lastModified) }
            // The server now holds each series as far as the body moved it; a tick
            // since is still the device's own.
            rows.filter { it.recurrenceId == null }.forEach { row ->
                val anchor = row.recurrenceAnchor
                if (anchor == null) database.advancedOccurrences().settle(listOf(row.id))
                else database.advancedOccurrences().settleUpTo(row.id, wholeSecond(anchor) + 1.seconds)
            }
        }
    }

    override fun setParent(taskId: Long, parentId: Long?) {
        database.tasks().setParent(taskId, parentId)
    }

    override fun masterByUid(listId: Long, uid: String) = database.tasks().byUid(listId, uid)

    override fun row(taskId: Long) = database.tasks().entity(taskId)

    override fun setListReadOnly(listId: Long, readOnly: Boolean) {
        database.taskLists().setReadOnly(listId, readOnly)
    }

    override fun setSyncToken(listId: Long, token: String?) {
        database.taskLists().setSyncToken(listId, token)
    }
}
