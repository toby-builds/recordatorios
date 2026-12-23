package de.jeanlucmakiola.floret.sync

import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.RemoteResource
import kotlinx.coroutines.flow.Flow

/**
 * What the app keeps for a CalDAV account: its collections and their items.
 *
 * The kit runs the sync — the order of the phases, conflicts, quarantine, the
 * change log — and calls this to read and write the app's own data. An events
 * app maps VEVENTs into `CalendarContract`, a tasks app VTODOs into its
 * database; nothing above this interface knows which.
 *
 * The collection-level calls suspend. The item-level ones block and run on the
 * sync thread, one collection at a time.
 */
interface SyncStore<R : LocalResource> {

    /** The collections [accountId] syncs. */
    suspend fun collections(accountId: Long): List<LocalCollection>

    /** Every synced collection, observed. */
    fun observeCollections(): Flow<List<LocalCollection>>

    /**
     * Makes [collections] sync with [accountId], re-using what the device
     * already holds for one of them rather than adding a second copy.
     *
     * @return the ids of the collections this call created, the only ones a
     *   failed account creation may delete again.
     */
    suspend fun attach(accountId: Long, collections: Set<CollectionInfo>): List<Long>

    /** Stops [collectionIds] syncing: kept as local data when [keepData], deleted otherwise. */
    suspend fun detach(collectionIds: Set<Long>, keepData: Boolean)

    /**
     * [accountId] is being removed: its collections are deleted when [deleteData],
     * and otherwise left on the device without an account.
     */
    suspend fun releaseAccount(accountId: Long, deleteData: Boolean)

    /**
     * Records a changed access level. One column: the collection was read before
     * the sync started, and writing it back whole would revert a rename made since.
     */
    fun setReadOnly(collectionId: Long, readOnly: Boolean)

    /** The RFC 6578 cursor. Null resets the collection to a full reconciliation. */
    fun setSyncToken(collectionId: Long, token: String?)

    /** Repairs the collection's local state before anything reads it as resources. */
    fun prepare(collection: LocalCollection) = Unit

    /** Every resource in the collection, deleted ones included. */
    fun resources(collectionId: Long): List<R>

    /**
     * The body to upload for [resource].
     *
     * @param revise an update rather than a create: raise what has to move for
     *   other clients to take the new version (`SEQUENCE`), and return the
     *   resource as it was serialised.
     */
    fun serialize(resource: R, revise: Boolean): Upload<R>

    /**
     * [resource] is on the server as [href] with [eTag]: record both and clear
     * the dirty state of whatever did not change since it was serialised.
     *
     * ⚠️ What the body left out — a deleted occurrence — is removed, not marked
     * synced: the PUT was its deletion, and a tombstone that is no longer dirty
     * is beyond the reach of every later phase.
     */
    fun markSynced(resource: R, href: String, eTag: String?)

    /** Removes [resource] from the device. */
    fun delete(resource: R)

    /** Undoes a local deletion that lost to a server edit. */
    fun restore(resource: R)

    /** Writes downloaded resources into [collection]; one per sync of it. */
    fun applier(collection: LocalCollection): RemoteApplier

    /** The UID of the item an iCalendar body holds, or null if it holds none. */
    fun uidOf(iCalendar: String): String?
}

/** One local collection, as the sync reads it. */
data class LocalCollection(
    val id: Long,
    val accountId: Long,
    val name: String,
    /** Where it lives on the server; null for one that never got a URL. */
    val href: String?,
    val syncToken: String? = null,
    val readOnly: Boolean = false,
    /** Holds a deletion the server has not been told about yet. */
    val owesDeletes: Boolean = false,
)

/**
 * The local side of one calendar resource: everything stored under one UID.
 *
 * A recurring item and its `RECURRENCE-ID` overrides are one resource (RFC 4791
 * §4.1), so href and ETag belong to the resource, never to a row of it.
 */
interface LocalResource {
    val uid: String
    val href: String?
    val eTag: String?
    val isDirty: Boolean

    /** The resource as a whole is deleted, not only one occurrence of it. */
    val isDeleted: Boolean

    /** What the user calls it, for a notice; null or blank when untitled. */
    val title: String?

    /** RFC 5545 `CLASS:CONFIDENTIAL`. */
    val confidential: Boolean

    /**
     * What quarantine counts this resource under: the href once it has one, and
     * the UID before that, so a body the server refuses forever is not retried
     * forever.
     */
    val key: String get() = href ?: "uid:$uid"
}

sealed interface Upload<out R> {
    /** @param resource the resource as [body] serialised it. */
    data class Body<R>(val body: String, val resource: R) : Upload<R>

    /** Never leaves the device: the same bytes would be refused again. */
    data class Rejected(val reason: String) : Upload<Nothing>
}

/**
 * Writes downloaded resources into one collection.
 *
 * [begin] opens each download, so anything cached from the store is re-read
 * after the writes in between; [finish] runs once, after the last.
 */
interface RemoteApplier {

    fun begin() = Unit

    /** @param discarding the local edit is being given up for this copy. */
    fun apply(resource: RemoteResource, eTag: String?, discarding: Boolean): Applied

    /** Resolves what links across resources, e.g. `RELATED-TO`. */
    fun finish() = Unit
}

sealed interface Applied {
    /**
     * @param replacedTitle the title of the dirty local version this replaced, if any.
     * @param displaced the href held an item of another UID, which is now gone.
     */
    data class Stored(
        val uid: String,
        val replacedTitle: String? = null,
        val displaced: Boolean = false,
    ) : Applied

    /** The resource cannot be stored; it counts towards quarantine. */
    data class Rejected(val reason: String) : Applied
}
