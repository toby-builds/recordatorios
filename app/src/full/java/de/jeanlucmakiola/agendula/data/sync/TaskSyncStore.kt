package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.tasks.ical.AlarmCodec
import de.jeanlucmakiola.agendula.data.tasks.ical.VTodoMapper
import de.jeanlucmakiola.agendula.data.tasks.room.DuplicateRows
import de.jeanlucmakiola.agendula.data.tasks.room.TaskAlarmEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.RemoteResource
import de.jeanlucmakiola.floret.ical.ics.IcsComponentWriter
import de.jeanlucmakiola.floret.ical.ics.VTodoResource
import de.jeanlucmakiola.floret.sync.Applied
import de.jeanlucmakiola.floret.sync.LocalCollection
import de.jeanlucmakiola.floret.sync.LocalResource
import de.jeanlucmakiola.floret.sync.RemoteApplier
import de.jeanlucmakiola.floret.sync.SyncStore
import de.jeanlucmakiola.floret.sync.Upload
import kotlinx.coroutines.flow.Flow
import kotlin.time.Clock
import kotlin.time.Instant

/** The task lists the kit's sync attaches, detaches and walks; see [RoomSyncedLists]. */
interface SyncedLists {
    suspend fun collections(accountId: Long): List<LocalCollection>
    fun observeCollections(): Flow<List<LocalCollection>>
    suspend fun attach(accountId: Long, collections: Set<CollectionInfo>): List<Long>
    suspend fun detach(collectionIds: Set<Long>, keepData: Boolean)
    suspend fun releaseAccount(accountId: Long, deleteData: Boolean)
}

/**
 * Agendula's half of the CalDAV sync: VTODOs in Room.
 *
 * The kit's `CollectionSyncer` decides when a resource is read and written;
 * this maps it to task rows — alarms, `RELATED-TO`, overrides, SEQUENCE and the
 * duplicate repair of #213.
 */
class TaskSyncStore(
    private val rows: TaskRowStore,
    private val lists: SyncedLists,
    private val now: () -> Instant = { Clock.System.now() },
) : SyncStore<TaskResource> {

    override suspend fun collections(accountId: Long) = lists.collections(accountId)

    override fun observeCollections() = lists.observeCollections()

    override suspend fun attach(accountId: Long, collections: Set<CollectionInfo>) =
        lists.attach(accountId, collections)

    override suspend fun detach(collectionIds: Set<Long>, keepData: Boolean) =
        lists.detach(collectionIds, keepData)

    override suspend fun releaseAccount(accountId: Long, deleteData: Boolean) =
        lists.releaseAccount(accountId, deleteData)

    /**
     * One column, not the whole row. The collection was read before the sync
     * started, so writing it back would silently revert a rename, a recolour or
     * a visibility toggle the user made while it ran.
     */
    override fun setReadOnly(collectionId: Long, readOnly: Boolean) =
        rows.setListReadOnly(collectionId, readOnly)

    override fun setSyncToken(collectionId: Long, token: String?) =
        rows.setSyncToken(collectionId, token)

    /**
     * Before anything reads the rows as resources: a duplicate master hands the
     * write phase a stale ETag, and a DELETE sent with it loses and brings the
     * task back (#213).
     */
    override fun prepare(collection: LocalCollection) {
        collapseDuplicates(rows.rowsIn(collection.id))
    }

    override fun resources(collectionId: Long): List<TaskResource> =
        rows.rowsIn(collectionId)
            .groupBy { it.uid }
            .map { (uid, rows) -> TaskResource(uid, rows) }

    override fun serialize(resource: TaskResource, revise: Boolean): Upload<TaskResource> {
        val local = if (revise) resource.revised() else resource
        val alarms = rows.alarmsFor(local.live.map { it.id })
        val series = local.master.takeIf { it.recurrenceId == null }
        val todos = local.live.map { row ->
            VTodoMapper.write(row, parentUidOf(row), now(), alarms[row.id].orEmpty(), series.takeIf { row.recurrenceId != null })
        }
        val calendar = VTodoResource.build(VTodoMapper.PRODUCT_ID, todos)
        VTodoResource.rejection(calendar)?.let { return Upload.Rejected(it) }
        return Upload.Body(IcsComponentWriter.write(calendar), local)
    }

    /**
     * ⚠️ Only the rows that were in the body. [serialize] writes `live`, so a
     * tombstoned override was left out — the PUT *is* its deletion, and the row
     * has no job left. Marking it synced instead strands `is_deleted = 1` behind
     * a cleared `is_dirty`, where no phase can reach it, and the unique index on
     * (list_id, uid, recurrence_id) then makes re-adding that occurrence throw
     * for good.
     *
     * Overrides only: hard-deleting a master tombstoned by an older version of
     * the app would cascade its live overrides away via `master_id`.
     */
    override fun markSynced(resource: TaskResource, href: String, eTag: String?) {
        val (buried, kept) = resource.rows.partition { it.isDeleted && it.recurrenceId != null }
        if (buried.isNotEmpty()) rows.deleteAll(buried.map { it.id })
        rows.markSynced(kept, href, eTag)
    }

    override fun delete(resource: TaskResource) {
        rows.deleteAll(resource.rows.map { it.id })
    }

    override fun restore(resource: TaskResource) {
        resource.rows.forEach { rows.update(it.copy(isDeleted = false, isDirty = false)) }
    }

    override fun applier(collection: LocalCollection): RemoteApplier = Applier(collection.id)

    override fun uidOf(iCalendar: String): String? = runCatching {
        VTodoResource.todosIn(VTodoResource.parse(iCalendar))
            .firstNotNullOfOrNull { it.property("UID")?.value?.trim() }
    }.getOrNull()

    private fun parentUidOf(row: TaskEntity): String? =
        row.parentId?.let { rows.row(it)?.uid }

    /**
     * Collapses rows claiming the same occurrence of one UID into the one
     * [DuplicateRows.survivor] picks (#213).
     *
     * @return each deleted row's id, mapped to the row that replaced it.
     */
    private fun collapseDuplicates(rows: List<TaskEntity>, eTag: String? = null): Map<Long, Long> {
        val replaced = mutableMapOf<Long, Long>()
        rows.groupBy { it.uid to it.recurrenceId }.values.filter { it.size > 1 }.forEach { group ->
            val keep = DuplicateRows.survivor(group, eTag).id
            val losers = group.map { it.id } - keep
            this.rows.collapseInto(keep, losers)
            losers.forEach { replaced[it] = keep }
        }
        return replaced
    }

    /** Writes one collection's downloads. */
    private inner class Applier(private val listId: Long) : RemoteApplier {

        private var index = RowIndex(mutableMapOf(), mutableMapOf())

        /**
         * `uid -> parent uid`, resolved to row ids once every row exists.
         *
         * The value is nullable and every downloaded resource records one: a
         * *removed* `RELATED-TO` must clear the link, and a map that only holds
         * present parents leaves the stale `parent_id` in place — which
         * [parentUidOf] then resolves back into a `RELATED-TO` and re-uploads.
         */
        private val parents = mutableMapOf<String, String?>()

        /**
         * Both indexes built once per download. Re-reading the whole list per
         * resource turns a first sync of a large collection into a quadratic
         * scan on the sync thread.
         */
        override fun begin() {
            val all = rows.rowsIn(listId)
            index = RowIndex(
                byUid = all.groupBy { it.uid }.toMutableMap(),
                byHref = all.filter { it.href != null }.groupBy { it.href!! }.toMutableMap(),
            )
        }

        override fun apply(resource: RemoteResource, eTag: String?, discarding: Boolean): Applied {
            val href = resource.href.toString()
            val todos = runCatching {
                VTodoResource.todosIn(VTodoResource.parse(resource.iCalendar))
            }.getOrElse { return Applied.Rejected("unreadable iCalendar: $it") }
            if (todos.isEmpty()) return Applied.Rejected("contains no VTODO")

            val mapped = todos.map { VTodoMapper.read(it, listId) }
            if (mapped.any { it.uidWasMissing }) return Applied.Rejected("a component has no UID")
            // RFC 4791 §4.1: one resource, one UID. More than one is unmappable
            // to rows without inventing an identity the server does not share.
            val uid = mapped.map { it.entity.uid }.distinct().singleOrNull()
                ?: return Applied.Rejected("holds more than one UID")
            // Two components for one occurrence would each become a row, and
            // two masters for one UID never converge again (#213).
            if (mapped.groupingBy { it.entity.recurrenceId }.eachCount().any { it.value > 1 }) {
                return Applied.Rejected("holds the same occurrence more than once")
            }

            // ⚠️ Before the lookup below, which keeps one row per occurrence and
            // would leave any duplicate behind with its old fields and ETag.
            val replaced = collapseDuplicates(index.byUid[uid].orEmpty(), eTag)
            if (replaced.isNotEmpty()) index.collapse(replaced)

            val existing = index.byUid[uid].orEmpty().associateBy { it.recurrenceId }

            // ⚠️ Delete-then-recreate at the same URI is reported as a *change*,
            // so the identity in the body is the only thing that says the old
            // task is gone. Rows still holding this href under a different UID
            // are that old task. Read before the writes below, which re-point
            // this href's index entry at the rows we are about to create.
            val displaced = index.byHref[href].orEmpty().filter { it.uid != uid }

            // Captured before the overwrite: the version the user is losing.
            val losing = existing.values.firstOrNull { it.isDirty }

            val master = mapped.firstOrNull { it.entity.recurrenceId == null } ?: mapped.first()
            val masterRow = upsert(master, existing[master.entity.recurrenceId], null, href, eTag)
            val masterId = masterRow.id
            parents[uid] = master.parentUid

            val written = mutableListOf(masterRow)
            mapped.filter { it !== master }.forEach { override ->
                // ⚠️ An override's alarms are its own: RFC 5545 has an override
                // replace the component, so one the server sends without a
                // VALARM has none, whatever its master carries.
                written += upsert(override, existing[override.entity.recurrenceId], masterId, href, eTag)
            }
            val kept = written.map { it.recurrenceId }.toSet()

            // Overrides the server no longer has. Cascade would take them with
            // the master, but the master is still here.
            rows.deleteAll(existing.filterKeys { it !in kept }.values.map { it.id })

            index.byUid[uid] = written
            index.byHref[href] = written
            // ⚠️ Including the href these rows just left. A delete-and-recreate
            // keeps the UID and changes the filename, so the old entry still
            // names rows that now live here — and a later resource in the same
            // batch reading that entry as `displaced` deletes them.
            val moved = written.map { it.id }.toSet()
            existing.values.mapNotNull { it.href }.toSet().minus(href).forEach { vacated ->
                val left = index.byHref[vacated].orEmpty().filterNot { it.id in moved }
                if (left.isEmpty()) index.byHref.remove(vacated) else index.byHref[vacated] = left
            }

            if (displaced.isNotEmpty()) {
                val ids = displaced.map { it.id }
                rows.deleteAll(ids)
                displaced.map { it.uid }.distinct().forEach { other ->
                    index.byUid[other] = index.byUid[other].orEmpty().filterNot { it.id in ids }
                }
            }

            if (discarding) rows.dropAdvances(masterId)

            return Applied.Stored(uid, replacedTitle = losing?.title, displaced = displaced.isNotEmpty())
        }

        /**
         * Turns the `RELATED-TO` UIDs collected during the download into row ids.
         *
         * Deferred to the end because a parent may arrive in a later batch than
         * its child, and a forward reference resolved eagerly is a lost
         * hierarchy.
         */
        override fun finish() {
            parents.forEach { (uid, parentUid) ->
                val child = rows.masterByUid(listId, uid) ?: return@forEach
                val parent = parentUid?.let { rows.masterByUid(listId, it) }
                if (child.parentId != parent?.id) rows.setParent(child.id, parent?.id)
            }
        }

        /** @return the row as it now stands, so the caller can index it. */
        private fun upsert(
            mapped: VTodoMapper.Mapped,
            existing: TaskEntity?,
            masterId: Long?,
            href: String,
            eTag: String?,
        ): TaskEntity {
            // Local-only columns the server has no opinion about. Taking the
            // mapper's defaults here would silently reset the user's ordering and
            // per-task colour on every download.
            val row = mapped.entity.copy(
                id = existing?.id ?: 0L,
                listId = listId,
                masterId = masterId,
                parentId = existing?.parentId,
                sortOrder = existing?.sortOrder ?: 0,
                color = existing?.color,
                href = href,
                etag = eTag,
                // Explicit, not defaulted: a downstream write that leaves this
                // set uploads what was just downloaded.
                isDirty = false,
                isDeleted = false,
                // The store's to change, from what the alarms do.
                remindersOff = existing?.remindersOff ?: false,
            )
            // The server's alarms replace ours, as every other field does: a
            // dirty row is never downloaded except to discard its edit.
            val alarms = existing?.let { keepLocalPrecision(mapped.alarms, it, row) } ?: mapped.alarms
            return row.copy(id = rows.upsertWithAlarms(row, alarms))
        }

        /**
         * [incoming] with each alarm we uploaded ourselves put back to the lead
         * we hold for it.
         *
         * ⚠️ The wire is coarser than the row: a lead past the end of its anchor
         * is clamped, and a before-start reminder on a task without a start goes
         * out before-due. An alarm that comes back as exactly what we would have
         * sent has not been changed, so the row's own lead stands.
         */
        private fun keepLocalPrecision(
            incoming: List<TaskAlarmEntity>,
            existing: TaskEntity,
            task: TaskEntity,
        ): List<TaskAlarmEntity> {
            val local = rows.alarmsFor(listOf(existing.id))[existing.id].orEmpty()
            if (local.isEmpty()) return incoming
            return incoming.map { alarm ->
                val mine = local.firstOrNull { it.uid == alarm.uid } ?: return@map alarm
                val sent = AlarmCodec.wireLead(mine, task)
                if (sent == AlarmCodec.Lead(alarm.minutesBefore, alarm.reference)) {
                    alarm.copy(minutesBefore = mine.minutesBefore, reference = mine.reference)
                } else {
                    alarm
                }
            }
        }
    }

    /**
     * The list's rows, indexed both ways [Applier.apply] needs them: one lookup
     * to find the rows this UID already has, one to find rows that hold this
     * href under a *different* UID.
     */
    private class RowIndex(
        val byUid: MutableMap<String, List<TaskEntity>>,
        val byHref: MutableMap<String, List<TaskEntity>>,
    ) {
        /** Mirrors [TaskRowStore.collapseInto]: [replaced] maps each deleted id to its survivor. */
        fun collapse(replaced: Map<Long, Long>) {
            fun fix(rows: List<TaskEntity>) = rows.filterNot { it.id in replaced }.map { row ->
                row.copy(
                    masterId = row.masterId?.let { replaced[it] ?: it },
                    parentId = row.parentId?.let { replaced[it] ?: it },
                )
            }
            byUid.replaceAll { _, rows -> fix(rows) }
            byHref.replaceAll { _, rows -> fix(rows) }
        }
    }
}

/**
 * The rows that make up one calendar resource.
 *
 * A recurring task and its `RECURRENCE-ID` overrides are separate rows and one
 * file: RFC 4791 §4.1 requires everything in a resource to share a UID. So href
 * and ETag belong to the group, never to a row — and are read off the master,
 * so a stray row with an older ETag never becomes the `If-Match` (#213).
 */
data class TaskResource(override val uid: String, val rows: List<TaskEntity>) : LocalResource {
    val master: TaskEntity = rows.filter { it.recurrenceId == null }
        .takeIf { it.isNotEmpty() }?.let { DuplicateRows.survivor(it) } ?: rows.first()
    private val anchor: TaskEntity? = master.takeIf { it.href != null } ?: rows.firstOrNull { it.href != null }
    override val href: String? = anchor?.href
    override val eTag: String? = anchor?.etag
    override val isDirty: Boolean = rows.any { it.isDirty }

    /**
     * The master's tombstone is the resource's: an override cannot outlive the
     * series it belongs to. A deleted *override* is an edit.
     *
     * ⚠️ Not `rows.all { … }`. Rows tombstoned by an older version left the
     * master marked and its overrides live — which read as "partly deleted",
     * went to the upload phase, and never sent the DELETE the user asked for.
     */
    override val isDeleted: Boolean = master.isDeleted

    override val title: String? = master.title

    override val confidential: Boolean = master.classification == CLASS_CONFIDENTIAL

    /** What gets serialised: a deleted override is simply absent. */
    val live: List<TaskEntity> = rows.filterNot { it.isDeleted }

    /**
     * With `SEQUENCE` raised on each changed row. Apple's clients keep their
     * cached copy of a task whose `SEQUENCE` did not move (#137).
     */
    fun revised(): TaskResource = copy(
        rows = rows.map { row ->
            if (row.isDirty && !row.isDeleted && VTodoMapper.revisesSequence(row)) row.copy(sequence = row.sequence + 1) else row
        },
    )

    private companion object {
        /** RFC 5545 `CLASS:CONFIDENTIAL`, as `tasks.classification` stores it. */
        const val CLASS_CONFIDENTIAL = 2
    }
}

/** A synced list as the kit's sync reads it. */
fun TaskListEntity.toLocalCollection(owesDeletes: Boolean = false) = LocalCollection(
    id = id,
    accountId = accountId ?: 0L,
    name = name,
    href = href,
    syncToken = syncToken,
    readOnly = isReadOnly,
    owesDeletes = owesDeletes,
)
