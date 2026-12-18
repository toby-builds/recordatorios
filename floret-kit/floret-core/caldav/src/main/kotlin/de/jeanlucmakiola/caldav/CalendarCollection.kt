package de.jeanlucmakiola.caldav

import at.bitfire.dav4jvm.DavCalendar
import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.property.CalendarData
import at.bitfire.dav4jvm.property.GetCTag
import at.bitfire.dav4jvm.property.GetETag
import at.bitfire.dav4jvm.property.SyncToken
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * One remote calendar collection, as a set of operations rather than a set of
 * HTTP calls. Every method here returns an outcome; none of them throw for
 * anything a server can legitimately answer.
 *
 * This class holds **no domain type and no Android type**, per the module
 * boundary — it deals in `String` bodies of `text/calendar`. Deciding what those
 * bodies mean is the engine's job, one module up.
 *
 * It works on the [components] the caller syncs: an events app passes
 * [CalendarComponent.EVENTS], a tasks app [CalendarComponent.TASKS], and a
 * suite that shows both from one mixed collection passes both. [list] returns
 * only resources of those components. [changes] cannot filter — a
 * `sync-collection` REPORT has no component filter — so it reports every
 * resource, and [fetch] sets the others apart in [FetchResult.otherComponents]
 * once their bodies say what they are.
 */
class CalendarCollection(
    client: OkHttpClient,
    override val url: HttpUrl,
    /** The components this collection is synced for. Never empty. */
    val components: Set<CalendarComponent>,
    /** Our WebDAV-Push subscription here, named in `Push-Dont-Notify` on writes. */
    pushRegistration: HttpUrl? = null,
) : RemoteCalendar {

    private val httpClient: OkHttpClient = DavSync.withoutSelfNotify(client, pushRegistration)

    init {
        require(components.isNotEmpty()) { "components must name at least one component" }
    }

    private val dav get() = DavCalendar(httpClient, url)

    /** What a Depth-0 PROPFIND says about the collection right now. */
    data class State(
        val collection: CollectionInfo,
        val ctag: String?,
        val syncToken: String?,
    )

    /**
     * Re-reads the collection's own properties.
     *
     * Worth doing on every sync rather than trusting what account-add recorded:
     * ⚠️ ACL churn is real — a calendar shared with the user can be revoked, or
     * demoted from read-write to read-only, with no notification of any kind. A
     * stale "writable" flag turns every upload into a 403 the user cannot act on,
     * and a stale "not shared" flag disarms the guard that keeps us from writing
     * a mutilated body back over the owner's event or task.
     */
    override fun state(): Result<State> = runCatching {
        var found: State? = null
        var fromSelf = false
        DavResource(httpClient, url).propfind(
            0,
            *CollectionClassifier.PROPERTIES,
            GetCTag.NAME,
            SyncToken.NAME,
        ) { response, relation ->
            val isSelf = relation == Response.HrefRelation.SELF
            // ⚠️ SELF wins outright and nothing overwrites it. A Depth-0 PROPFIND
            // that also reports a member — which some servers send — would
            // otherwise have that member classified as the collection's own
            // state. The non-SELF branch exists only because a server whose href
            // differs from ours by a trailing slash is classified OTHER, and
            // refusing those outright breaks it against real deployments.
            if (!isSelf && (fromSelf || found != null)) return@propfind

            val collection = CollectionClassifier.classify(response, components) ?: return@propfind
            found = State(
                collection = collection,
                ctag = response[GetCTag::class.java]?.cTag,
                syncToken = response[SyncToken::class.java]?.token,
            )
            if (isSelf) fromSelf = true
        }
        found ?: throw IOException(
            "$url is no longer a calendar collection for ${components.joinToString { it.icalName }}",
        )
    }

    /**
     * Every resource of one of [components] in the collection, as href + ETag.
     * One `calendar-query` per component; a resource that matches several (a
     * VCALENDAR carrying both a VEVENT and a VTODO) is listed once.
     *
     * ⚠️ **No time-range filter.** DAVx5 omits it for the same reason: some
     * servers return nothing at all for a `VTODO` comp-filter that carries one,
     * and a task without `DTSTART` or `DUE` is outside every range by
     * construction — which is most tasks. An events app that wants a window
     * filters what [fetch] returns; listing stays complete.
     *
     * ⚠️ **No `calendar-data` in this REPORT.** A `calendar-query` that asks for
     * bodies downloads the whole collection on every listing; worse, the bodies
     * would arrive without a matched ETag from the same response. Bodies come
     * from [fetch] only.
     */
    override fun list(): Result<List<RemoteRef>> = runCatching {
        val refs = linkedMapOf<HttpUrl, RemoteRef>()
        for (component in CalendarComponent.entries.filter { it in components }) {
            dav.calendarQuery(component.icalName, null, null) { response, relation ->
                if (relation != Response.HrefRelation.MEMBER) return@calendarQuery
                if (!response.isSuccess()) return@calendarQuery
                refs.putIfAbsent(response.href, RemoteRef(response.href, ETag.from(response[GetETag::class.java])))
            }
        }
        refs.values.toList()
    }

    /**
     * One page of changes since [token] (RFC 6578).
     *
     * ⚠️ **No `DAV:limit`.** Nextcloud regressed it to a localised HTML error
     * page, so asking for a bounded page is how you get an unparseable response
     * instead of a bounded one. Truncation is the server's decision, signalled
     * back through [ChangeSet.Page.truncated].
     *
     * ⚠️ **Every component, not only [components].** The report has no
     * component filter, so a mixed calendar's other resources appear here too;
     * [fetch] reports them in [FetchResult.otherComponents] rather than as
     * resources, and the caller drops them.
     *
     * ⚠️ **A removal is a `404` at `DAV:response` level**, not inside a
     * `propstat`. A client that only reads statuses out of propstats sees every
     * deletion as an unremarkable response with no properties and silently keeps
     * the row.
     */
    override fun changes(token: String?): ChangeSet = DavSync.changes(httpClient, url, token)

    /**
     * Downloads [hrefs] with `calendar-multiget`, in batches.
     *
     * ⚠️ Responses are **matched against the request**. Real servers reply with
     * responses for URLs that were never asked for — a collection's own href, a
     * sibling, occasionally something from another collection entirely — and a
     * client that indexes the response by position or trusts it wholesale will
     * apply one resource's body to another's row.
     */
    override fun fetch(hrefs: List<HttpUrl>): Result<FetchResult> = fetch(hrefs, MULTIGET_BATCH)

    /** [batchSize] is a seam for tests; production always uses [MULTIGET_BATCH]. */
    internal fun fetch(hrefs: List<HttpUrl>, batchSize: Int): Result<FetchResult> =
        DavSync.multiget(
            hrefs = hrefs,
            batchSize = batchSize,
            collection = { dav },
            report = { calendar, batch, callback ->
                calendar.multiget(batch, MIME_ICALENDAR, ICALENDAR_VERSION, callback)
            },
            bodyOf = { it[CalendarData::class.java]?.iCalendar },
            // Not ours to store: a mixed calendar's other components, which
            // `changes` cannot filter out. A body naming no component at all
            // still goes through, for the parser to judge as it always has.
            keep = { body ->
                val found = CalendarComponent.foundIn(body)
                found.isEmpty() || found.any { it in components }
            },
        ).map { result ->
            FetchResult(
                resources = result.fetched.map { RemoteResource(it.href, it.eTag, it.body) },
                missing = result.missing,
                failed = result.failed,
                unsolicited = result.unsolicited,
                otherComponents = result.skipped,
            )
        }

    /**
     * Creates a resource at [name] with `If-None-Match: *`.
     *
     * The conditional is what makes creation safe to retry: without it a
     * re-running worker overwrites whatever a previous run put there.
     */
    override fun create(name: String, iCalendar: String): PutOutcome {
        val href = url.newBuilder().addPathSegment(name).build()
        return put(href, iCalendar, ifETag = null, ifNoneMatch = true)
    }

    /**
     * Replaces [href], conditional on [eTag] when one is given.
     *
     * A null [eTag] means the server has never handed us a strong validator for
     * this resource, and a conditional write is therefore impossible rather than
     * merely inconvenient. The engine decides whether writing anyway is
     * acceptable; this class only carries out the decision.
     */
    override fun update(href: HttpUrl, eTag: String?, iCalendar: String): PutOutcome =
        put(href, iCalendar, ifETag = eTag, ifNoneMatch = false)

    private fun put(
        href: HttpUrl,
        iCalendar: String,
        ifETag: String?,
        ifNoneMatch: Boolean,
    ): PutOutcome = DavSync.put(
        httpClient,
        href,
        iCalendar.toRequestBody(DavCalendar.MIME_ICALENDAR_UTF8),
        ifETag,
        ifNoneMatch,
    )

    /**
     * Deletes [href], conditional on [eTag] when we hold a usable one. 404 and
     * 410 count as deleted; see [DavSync.delete].
     */
    override fun delete(href: HttpUrl, eTag: String?): DeleteOutcome = DavSync.delete(httpClient, href, eTag)

    companion object {
        /**
         * Resources per `calendar-multiget`.
         *
         * A whole collection in one REPORT is a request body and a response that
         * a modest server will refuse outright, and a failure mid-way costs the
         * entire batch. DAVx5 settled on the same order of magnitude.
         */
        const val MULTIGET_BATCH = 30

        private const val MIME_ICALENDAR = "text/calendar"
        private const val ICALENDAR_VERSION = "2.0"
    }
}
