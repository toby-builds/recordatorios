package de.jeanlucmakiola.floret.carddav

import at.bitfire.dav4jvm.DavAddressBook
import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.property.AddressData
import at.bitfire.dav4jvm.property.GetCTag
import at.bitfire.dav4jvm.property.GetETag
import at.bitfire.dav4jvm.property.ResourceType
import at.bitfire.dav4jvm.property.SyncToken
import de.jeanlucmakiola.caldav.ChangeSet
import de.jeanlucmakiola.caldav.DavSync
import de.jeanlucmakiola.caldav.DeleteOutcome
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.PutOutcome
import de.jeanlucmakiola.caldav.RemoteRef
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * The remote side of one address book, as the sync engine needs it.
 *
 * A seam: reconciliation above it should be testable without a server.
 * [AddressBookCollection] is the production implementation.
 */
interface RemoteAddressBook {

    val url: HttpUrl

    fun state(): Result<AddressBookCollection.State>

    fun list(): Result<List<RemoteRef>>

    /** One page of changes since [token], or null for a first run. Never throws. */
    fun changes(token: String?): ChangeSet

    fun fetch(hrefs: List<HttpUrl>): Result<CardFetchResult>

    fun create(name: String, vCard: String): PutOutcome

    /** Replaces [href]. A null [eTag] writes **unconditionally**. */
    fun update(href: HttpUrl, eTag: String?, vCard: String): PutOutcome

    fun delete(href: HttpUrl, eTag: String?): DeleteOutcome
}

/**
 * One remote address book, as a set of operations. Every method returns an
 * outcome; none throws for anything a server can legitimately answer.
 *
 * The rules shared with calendars — `sync-collection`, the matched multiget,
 * the three meanings of a 412 — live in [DavSync]; this class adds only what is
 * about vCards.
 */
class AddressBookCollection(
    client: OkHttpClient,
    override val url: HttpUrl,
    /**
     * Ask for cards as vCard 4.0: [AddressBookInfo.supportsVCard4]. Otherwise
     * nothing is asked for, and the server picks.
     */
    private val vCard4: Boolean = false,
    /** Our WebDAV-Push subscription here, named in `Push-Dont-Notify` on writes. */
    pushRegistration: HttpUrl? = null,
) : RemoteAddressBook {

    private val httpClient: OkHttpClient = DavSync.withoutSelfNotify(client, pushRegistration)

    private val dav get() = DavAddressBook(httpClient, url)

    /** What a Depth-0 PROPFIND says about the address book right now. */
    data class State(
        val addressBook: AddressBookInfo,
        val ctag: String?,
        val syncToken: String?,
    )

    /**
     * Re-reads the address book's own properties, on every sync: a share can be
     * revoked or made read-only with no notification of any kind.
     */
    override fun state(): Result<State> = runCatching {
        var found: State? = null
        var fromSelf = false
        DavResource(httpClient, url).propfind(
            0,
            *AddressBookClassifier.PROPERTIES,
            GetCTag.NAME,
            SyncToken.NAME,
        ) { response, relation ->
            val isSelf = relation == Response.HrefRelation.SELF
            // SELF wins outright; another href is accepted only when no SELF
            // came, for a server whose href differs from ours by a slash.
            if (!isSelf && (fromSelf || found != null)) return@propfind
            val addressBook = AddressBookClassifier.classify(response) ?: return@propfind
            found = State(
                addressBook = addressBook,
                ctag = response[GetCTag::class.java]?.cTag,
                syncToken = response[SyncToken::class.java]?.token,
            )
            if (isSelf) fromSelf = true
        }
        found ?: throw IOException("$url is no longer an address book")
    }

    /**
     * Every card in the address book, as href + ETag, from a Depth-1 PROPFIND.
     *
     * Not an `addressbook-query`: with no filter it is optional for a server to
     * answer (RFC 6352 §8.6 lets it refuse an unbounded query), where a PROPFIND
     * always works. Members that are collections themselves are skipped.
     */
    override fun list(): Result<List<RemoteRef>> = runCatching {
        val refs = linkedMapOf<HttpUrl, RemoteRef>()
        DavResource(httpClient, url).propfind(1, GetETag.NAME, ResourceType.NAME) { response, relation ->
            if (relation != Response.HrefRelation.MEMBER) return@propfind
            if (!response.isSuccess()) return@propfind
            val type = response[ResourceType::class.java]
            if (type != null && ResourceType.COLLECTION in type.types) return@propfind
            refs.putIfAbsent(response.href, RemoteRef(response.href, ETag.from(response[GetETag::class.java])))
        }
        refs.values.toList()
    }

    override fun changes(token: String?): ChangeSet = DavSync.changes(httpClient, url, token)

    /** Downloads [hrefs] with `addressbook-multiget`, matched against the request. */
    override fun fetch(hrefs: List<HttpUrl>): Result<CardFetchResult> = fetch(hrefs, MULTIGET_BATCH)

    /** [batchSize] is a seam for tests; production always uses [MULTIGET_BATCH]. */
    internal fun fetch(hrefs: List<HttpUrl>, batchSize: Int): Result<CardFetchResult> =
        DavSync.multiget(
            hrefs = hrefs,
            batchSize = batchSize,
            collection = { dav },
            // ⚠️ 4.0 where the server offers it. sabre answers a request that
            // names no version with 3.0, converting every 4.0 card down, and
            // writing that conversion back loses what 3.0 cannot carry. A
            // server that stores 3.0 converts up, which loses nothing.
            report = { addressBook, batch, callback ->
                if (vCard4) {
                    addressBook.multiget(batch, MIME_VCARD, VCARD4, callback)
                } else {
                    addressBook.multiget(batch, null, null, callback)
                }
            },
            bodyOf = { it[AddressData::class.java]?.card },
        ).map { result ->
            CardFetchResult(
                cards = result.fetched.map { RemoteCard(it.href, it.eTag, it.body) },
                missing = result.missing,
                failed = result.failed,
                unsolicited = result.unsolicited,
            )
        }

    /** Creates a card at [name] with `If-None-Match: *`, so a retry never overwrites. */
    override fun create(name: String, vCard: String): PutOutcome {
        val href = url.newBuilder().addPathSegment(name).build()
        return DavSync.put(httpClient, href, vCard.toRequestBody(DavAddressBook.MIME_VCARD3_UTF8), null, true)
    }

    override fun update(href: HttpUrl, eTag: String?, vCard: String): PutOutcome =
        DavSync.put(httpClient, href, vCard.toRequestBody(DavAddressBook.MIME_VCARD3_UTF8), eTag, false)

    override fun delete(href: HttpUrl, eTag: String?): DeleteOutcome = DavSync.delete(httpClient, href, eTag)

    companion object {
        /** Cards per `addressbook-multiget`; cards with photos are large. */
        const val MULTIGET_BATCH = 30

        private const val MIME_VCARD = "text/vcard"
        private const val VCARD4 = "4.0"
    }
}
