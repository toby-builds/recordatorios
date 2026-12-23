package de.jeanlucmakiola.floret.sync

import de.jeanlucmakiola.caldav.CalendarCollection
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.caldav.ChangeSet
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.DeleteOutcome
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.FetchResult
import de.jeanlucmakiola.caldav.PushSupport
import de.jeanlucmakiola.caldav.PutOutcome
import de.jeanlucmakiola.caldav.RemoteCalendar
import de.jeanlucmakiola.caldav.RemoteRef
import de.jeanlucmakiola.caldav.RemoteResource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/** One stored item: a single VEVENT per UID, with a local-only column. */
data class Item(
    val id: Long = 0,
    val collectionId: Long = 1,
    val uid: String,
    val title: String? = null,
    val href: String? = null,
    val etag: String? = null,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val confidential: Boolean = false,
    val sequence: Int = 0,
    /** The server has no opinion about it, so a download must keep it. */
    val sortOrder: Int = 0,
)

data class ItemResource(val item: Item) : LocalResource {
    override val uid get() = item.uid
    override val href get() = item.href
    override val eTag get() = item.etag
    override val isDirty get() = item.isDirty
    override val isDeleted get() = item.isDeleted
    override val title get() = item.title
    override val confidential get() = item.confidential
}

/** An in-memory [SyncStore] over [Item]s, standing in for an app's database. */
class FakeStore(items: List<Item> = emptyList()) : SyncStore<ItemResource> {

    val items = items.toMutableList()
    val collections = MutableStateFlow<List<LocalCollection>>(emptyList())
    val readOnlyWrites = mutableListOf<Pair<Long, Boolean>>()

    /** In order, so a test can prove the token was stored *after* its bodies. */
    val tokenWrites = mutableListOf<String?>()
    private var nextId = 1L

    fun insert(item: Item): Long {
        nextId = maxOf(nextId, (items.maxOfOrNull { it.id } ?: 0L) + 1)
        val id = nextId++
        items += item.copy(id = id)
        return id
    }

    private fun replace(item: Item) {
        val index = items.indexOfFirst { it.id == item.id }
        if (index >= 0) items[index] = item
    }

    override suspend fun collections(accountId: Long) = collections.value.filter { it.accountId == accountId }

    override fun observeCollections(): Flow<List<LocalCollection>> = collections

    override suspend fun attach(accountId: Long, collections: Set<de.jeanlucmakiola.caldav.CollectionInfo>) =
        emptyList<Long>()

    override suspend fun detach(collectionIds: Set<Long>, keepData: Boolean) = Unit

    override suspend fun releaseAccount(accountId: Long, deleteData: Boolean) = Unit

    override fun setReadOnly(collectionId: Long, readOnly: Boolean) {
        readOnlyWrites += collectionId to readOnly
    }

    override fun setSyncToken(collectionId: Long, token: String?) {
        tokenWrites += token
    }

    override fun resources(collectionId: Long) =
        items.filter { it.collectionId == collectionId }.map(::ItemResource)

    override fun serialize(resource: ItemResource, revise: Boolean): Upload<ItemResource> {
        val item = resource.item
        if (item.title == INVALID) return Upload.Rejected("has no valid body")
        val sent = if (revise) item.copy(sequence = item.sequence + 1) else item
        return Upload.Body(vevent(sent.uid, sent.title.orEmpty(), sequence = sent.sequence), ItemResource(sent))
    }

    override fun markSynced(resource: ItemResource, href: String, eTag: String?) {
        val current = items.firstOrNull { it.id == resource.item.id } ?: return
        replace(
            current.copy(
                href = href,
                etag = eTag,
                isDirty = false,
                sequence = maxOf(current.sequence, resource.item.sequence),
            ),
        )
    }

    override fun delete(resource: ItemResource) {
        items.removeAll { it.id == resource.item.id }
    }

    override fun restore(resource: ItemResource) {
        replace(resource.item.copy(isDeleted = false, isDirty = false))
    }

    override fun applier(collection: LocalCollection) = object : RemoteApplier {
        override fun apply(resource: RemoteResource, eTag: String?, discarding: Boolean): Applied {
            val href = resource.href.toString()
            if (!resource.iCalendar.startsWith("BEGIN:VCALENDAR")) return Applied.Rejected("unreadable iCalendar")
            val uids = uidsIn(resource.iCalendar)
            val uid = when (uids.size) {
                0 -> return Applied.Rejected("contains no VEVENT")
                1 -> uids.single()
                else -> return Applied.Rejected("holds more than one UID")
            }
            val existing = items.firstOrNull { it.collectionId == collection.id && it.uid == uid }
            val displaced = items.filter { it.collectionId == collection.id && it.href == href && it.uid != uid }
            val incoming = Item(
                id = existing?.id ?: 0,
                collectionId = collection.id,
                uid = uid,
                title = summaryOf(resource.iCalendar),
                href = href,
                etag = eTag,
                sequence = existing?.sequence ?: 0,
                sortOrder = existing?.sortOrder ?: 0,
            )
            if (existing == null) insert(incoming) else replace(incoming)
            items.removeAll { it in displaced }
            return Applied.Stored(
                uid = uid,
                replacedTitle = existing?.takeIf { it.isDirty }?.title,
                displaced = displaced.isNotEmpty(),
            )
        }
    }

    override fun uidOf(iCalendar: String): String? = uidsIn(iCalendar).firstOrNull()

    private fun uidsIn(iCalendar: String) =
        iCalendar.lines().filter { it.startsWith("UID:") }.map { it.removePrefix("UID:").trim() }.distinct()

    private fun summaryOf(iCalendar: String) =
        iCalendar.lines().firstOrNull { it.startsWith("SUMMARY:") }?.removePrefix("SUMMARY:")?.trim()

    companion object {
        /** A title [serialize] refuses, standing in for a body the app's validator rejects. */
        const val INVALID = "INVALID"
    }
}

fun vevent(uid: String, summary: String, sequence: Int = 0) =
    "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VEVENT\r\nUID:$uid\r\n" +
        "SUMMARY:$summary\r\nSEQUENCE:$sequence\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"

/** An in-memory CalDAV collection that answers like a server rather than a mock. */
class FakeRemote(override val url: HttpUrl = "http://server/dav/cal/".toHttpUrl()) :
    RemoteCalendar {

    data class Stored(var eTag: ETag?, var body: String)

    val resources = linkedMapOf<String, Stored>()
    val log = mutableListOf<String>()

    var readOnly = false
    var shared = false
    var supportsSyncCollection = false
    var syncToken: String? = null
    var push: PushSupport? = null

    /** Pages the next `changes()` calls will return, in order. */
    val changePages = ArrayDeque<ChangeSet>()
    var stateFailure: String? = null
    var listFailure: String? = null
    var fetchFailure: String? = null

    /** Returns non-null to pre-empt the default behaviour for that href. */
    var onPut: ((HttpUrl) -> PutOutcome?)? = null
    var onDelete: ((HttpUrl) -> DeleteOutcome?)? = null

    /**
     * Returns non-null to pre-empt the default behaviour for that fetch.
     *
     * Unlike [fetchFailure], which breaks every fetch in the run, this can fail
     * one and leave the rest working — the difference between "the server is
     * down" and "this one request timed out".
     */
    var onFetch: ((List<HttpUrl>) -> Result<FetchResult>?)? = null

    fun put(name: String, body: String, eTag: String? = "e-$name") {
        resources[url.newBuilder().addPathSegment(name).build().toString()] =
            Stored(eTag?.let { ETag(it, weak = false) }, body)
    }

    override fun state(): Result<CalendarCollection.State> {
        stateFailure?.let { return Result.failure(IllegalStateException(it)) }
        return Result.success(
            CalendarCollection.State(
                collection = CollectionInfo(
                    url = url,
                    displayName = "Calendar",
                    color = null,
                    components = CalendarComponent.EVENTS,
                    readOnly = readOnly,
                    isShared = shared,
                    supportsSyncCollection = supportsSyncCollection,
                    maxResourceSize = null,
                    push = push,
                ),
                ctag = "ctag",
                syncToken = syncToken,
            ),
        )
    }

    override fun changes(token: String?): ChangeSet {
        log += "CHANGES $token"
        return changePages.removeFirstOrNull()
            ?: ChangeSet.Failed("the test queued no page for token $token")
    }

    override fun list(): Result<List<RemoteRef>> {
        listFailure?.let { return Result.failure(IllegalStateException(it)) }
        log += "LIST"
        return Result.success(
            resources.map { (href, stored) -> RemoteRef(href.toHttpUrl(), stored.eTag) },
        )
    }

    override fun fetch(hrefs: List<HttpUrl>): Result<FetchResult> {
        log += "FETCH ${hrefs.joinToString(",") { it.pathSegments.last() }}"
        onFetch?.invoke(hrefs)?.let { return it }
        fetchFailure?.let { return Result.failure(IllegalStateException(it)) }
        val found = hrefs.mapNotNull { href ->
            resources[href.toString()]?.let { RemoteResource(href, it.eTag, it.body) }
        }
        return Result.success(
            FetchResult(
                resources = found,
                missing = hrefs.filterNot { it.toString() in resources },
                failed = emptyList(),
                unsolicited = emptyList(),
            ),
        )
    }

    override fun create(name: String, iCalendar: String): PutOutcome {
        val href = url.newBuilder().addPathSegment(name).build()
        log += "CREATE $name"
        onPut?.invoke(href)?.let { return it }
        if (href.toString() in resources) return PutOutcome.NameTaken(href)
        val eTag = ETag("e-$name", weak = false)
        resources[href.toString()] = Stored(eTag, iCalendar)
        return PutOutcome.Stored(href, eTag)
    }

    override fun update(href: HttpUrl, eTag: String?, iCalendar: String): PutOutcome {
        log += "UPDATE ${href.pathSegments.last()} if-match=$eTag"
        onPut?.invoke(href)?.let { return it }
        val stored = resources[href.toString()] ?: return PutOutcome.Vanished
        if (eTag != null && stored.eTag?.value != eTag) return PutOutcome.ServerNewer
        val fresh = ETag("e-${resources.size}-${iCalendar.hashCode()}", weak = false)
        stored.eTag = fresh
        stored.body = iCalendar
        return PutOutcome.Stored(href, fresh)
    }

    override fun delete(href: HttpUrl, eTag: String?): DeleteOutcome {
        log += "DELETE ${href.pathSegments.last()} if-match=$eTag"
        onDelete?.invoke(href)?.let { return it }
        val stored = resources[href.toString()] ?: return DeleteOutcome.Deleted
        if (eTag != null && stored.eTag?.value != eTag) return DeleteOutcome.ServerNewer
        resources.remove(href.toString())
        return DeleteOutcome.Deleted
    }
}
