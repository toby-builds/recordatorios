package de.jeanlucmakiola.caldav

import at.bitfire.dav4jvm.DavCollection
import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.Error
import at.bitfire.dav4jvm.MultiResponseCallback
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.exception.DavException
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.property.GetETag
import at.bitfire.dav4jvm.property.SyncToken
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import java.io.IOException

/**
 * The sync primitives every WebDAV collection shares, whatever it holds:
 * `sync-collection`, the matched multiget, and conditional PUT and DELETE.
 *
 * [CalendarCollection] and the CardDAV address book are thin layers over this:
 * they add the REPORT that fetches their kind of body, and what to make of it.
 * Every rule here was paid for by a real server, so it lives once.
 */
object DavSync {

    /**
     * One page of changes since [token] (RFC 6578).
     *
     * ⚠️ **No `DAV:limit`.** Nextcloud regressed it to a localised HTML error
     * page, so asking for a bounded page is how you get an unparseable response
     * instead of a bounded one. Truncation is the server's decision, signalled
     * back through [ChangeSet.Page.truncated].
     *
     * ⚠️ **A removal is a `404` at `DAV:response` level**, not inside a
     * `propstat`. A client that only reads statuses out of propstats sees every
     * deletion as an unremarkable response with no properties and silently keeps
     * the row.
     */
    fun changes(httpClient: OkHttpClient, url: HttpUrl, token: String?): ChangeSet = try {
        val changed = mutableListOf<RemoteRef>()
        val removed = mutableListOf<HttpUrl>()
        var truncated = false

        val properties = DavCollection(httpClient, url).reportChanges(
            syncToken = token,
            infiniteDepth = false,
            limit = null,
            GetETag.NAME,
        ) { response, relation ->
            val code = response.status?.code
            when {
                relation == Response.HrefRelation.SELF ->
                    // On our own href this is truncation, not a failure.
                    if (code == INSUFFICIENT_STORAGE) truncated = true

                code == NOT_FOUND || code == GONE -> removed += response.href

                response.isSuccess() ->
                    changed += RemoteRef(response.href, ETag.from(response[GetETag::class.java]))

                // ⚠️ Neither a success nor a removal — a per-object ACL
                // answering 403, a server failing on its own object with 5xx.
                // Dropping it reports the resource as *unchanged*, so the row
                // keeps whatever it holds until the next full reconciliation
                // notices the ETag differs. Carried as changed with no
                // validator instead: the multiget then produces a real verdict
                // for it, and the fetch already grades one.
                else -> changed += RemoteRef(response.href, eTag = null)
            }
        }

        ChangeSet.Page(
            changed = changed,
            removed = removed,
            token = properties.filterIsInstance<SyncToken>().firstOrNull()?.token,
            truncated = truncated,
        )
    } catch (e: HttpException) {
        when {
            e.code / 100 == 4 && mentionsInvalidToken(e) -> ChangeSet.TokenInvalid
            e.code in UNSUPPORTED -> ChangeSet.Unsupported
            else -> ChangeSet.Failed("HTTP ${e.code}")
        }
    } catch (e: DavException) {
        ChangeSet.Failed(e.toString())
    } catch (e: IOException) {
        ChangeSet.Failed(e.toString())
    }

    /**
     * ⚠️ The body, not the status. Every observed invalidation status is also a
     * legitimate answer to something else, and every server picks a different
     * one — so the element is the signal and the code is noise.
     */
    private fun mentionsInvalidToken(e: HttpException): Boolean =
        Error.VALID_SYNC_TOKEN in e.errors ||
            e.responseBody?.contains(VALID_SYNC_TOKEN_ELEMENT) == true

    /** One body a multiget handed over, with the tag from the same response. */
    data class Fetched(val href: HttpUrl, val eTag: ETag?, val body: String)

    /** What [multiget] returned, before the caller decides what the bodies are. */
    data class Multiget(
        val fetched: List<Fetched>,
        val missing: List<HttpUrl>,
        val failed: List<FetchFailure>,
        val unsolicited: List<HttpUrl>,
        /** Answered with a body the caller's `keep` turned down. */
        val skipped: List<HttpUrl> = emptyList(),
    )

    /**
     * Downloads [hrefs] in batches of [batchSize] through [report] — a
     * `calendar-multiget` or an `addressbook-multiget` — reading each body with
     * [bodyOf].
     *
     * ⚠️ Responses are **matched against the request**. Real servers reply with
     * responses for URLs that were never asked for — a collection's own href, a
     * sibling, occasionally something from another collection entirely — and a
     * client that indexes the response by position or trusts it wholesale will
     * apply one resource's body to another's row.
     *
     * @param collection where the REPORT is sent; its post-redirect location
     *   counts as a host the answers may come from
     * @param report runs one multiget for a batch against [collection],
     *   calling back for every response
     * @param keep whether a body is the caller's to store; one that is not
     *   lands in [Multiget.skipped] and counts as neither fetched nor failed
     */
    fun <C : DavResource> multiget(
        hrefs: List<HttpUrl>,
        batchSize: Int,
        collection: () -> C,
        report: (C, List<HttpUrl>, MultiResponseCallback) -> Unit,
        bodyOf: (Response) -> String?,
        keep: (String) -> Boolean = { true },
    ): Result<Multiget> {
        val fetched = mutableListOf<Fetched>()
        val skipped = mutableListOf<HttpUrl>()
        val unsolicited = mutableListOf<HttpUrl>()
        val failed = mutableListOf<FetchFailure>()
        val seen = mutableSetOf<HttpUrl>()

        // ⚠️ Per batch, not around the whole loop. A 500 on batch seven of ten
        // used to discard the two hundred resources already parsed and answer
        // `Result.failure`, so the caller recorded a collection failure and
        // re-downloaded everything next run — on a flaky link, for ever. A batch
        // that could not be asked is exactly what `missing` means, and the
        // per-resource verdicts the engine already applies say the rest.
        for (batch in hrefs.chunked(batchSize)) {
            val attempt = runCatching {
                val byExactPath = batch.associateBy { it.encodedPath }
                // ⚠️ Only identities that name exactly one request href. Two
                // spellings of one path — `/my%40dav.ics` and `/my@dav.ics` —
                // decode alike but are separate rows here, and silently keeping
                // the last would report the other as missing and eventually
                // quarantine it. Where we cannot tell them apart, the exact
                // spelling is the only honest match.
                val byPath = batch.groupBy { identityOf(it) }
                    .filterValues { it.size == 1 }
                    .mapValues { (_, matches) -> matches.single() }
                val target = collection()
                report(target, batch, MultiResponseCallback { response, relation ->
                    if (relation == Response.HrefRelation.SELF) return@MultiResponseCallback
                    val candidate = byExactPath[response.href.encodedPath]
                        ?: byPath[identityOf(response.href)]
                    val asked = candidate
                        ?.takeIf { answersFor(response.href, it, target.location) }
                    if (asked == null) {
                        unsolicited += response.href
                        return@MultiResponseCallback
                    }
                    // Before the checks below, and deliberately: the server did
                    // mention this href, so whatever it said, the href is not
                    // one the server omitted.
                    seen += asked
                    if (!response.isSuccess()) {
                        failed += FetchFailure(asked, response.status?.code ?: 0)
                        return@MultiResponseCallback
                    }
                    val body = bodyOf(response)
                    if (body == null) {
                        // Success at the response level, no body. The usual shape
                        // is a per-property refusal — a `propstat` carrying 403
                        // around the data property — and `Response.properties`
                        // drops non-2xx propstats silently, so the verdict has to
                        // be read back out of them or a deterministic refusal
                        // arrives looking like a transient blank.
                        val refusal = response.propstat.firstOrNull { !it.isSuccess() }
                        failed += FetchFailure(asked, refusal?.status?.code ?: 0)
                        return@MultiResponseCallback
                    }
                    if (!keep(body)) {
                        skipped += asked
                        return@MultiResponseCallback
                    }
                    // The tag from *this* response, paired with *this* body.
                    fetched += Fetched(asked, ETag.from(response[GetETag::class.java]), body)
                })
            }
            // ⚠️ The first batch to fail ends the fetch, but keeps what came
            // before it. Carrying on would re-ask a server that has just said it
            // cannot answer, and the hrefs left unasked fall out as `missing` —
            // which the engine grades as "listed but not returned" and counts,
            // rather than acting on as a deletion. A whole run that fails on the
            // first batch still answers `failure`.
            if (attempt.isFailure) {
                if (fetched.isEmpty() && failed.isEmpty()) {
                    return Result.failure(attempt.exceptionOrNull()!!)
                }
                break
            }
        }

        return Result.success(
            Multiget(
                fetched = fetched,
                missing = hrefs.filterNot { it in seen },
                // A server that repeats a response element must not spend two
                // thirds of the quarantine threshold in one run — nor count
                // against a resource it also answered properly.
                failed = failed
                    .filterNot { failure -> fetched.any { it.href == failure.href } }
                    .distinctBy { it.href },
                unsolicited = unsolicited,
                skipped = skipped.distinct(),
            ),
        )
    }

    /**
     * What makes two hrefs the same resource.
     *
     * ⚠️ Not the raw `encodedPath`. The request href is *ours*, written into the
     * REPORT body verbatim, and the response href is the server's own spelling
     * of it — a server that answers `/my@dav.ics` for a requested `/my%40dav.ics`
     * is the reason `UrlUtils.equals` exists at all. Compared raw, that resource
     * lands in `unsolicited` *and* in `missing`, its intact body is dropped, and
     * three such runs quarantine it out of the download for good, since nothing
     * on this side can refund the count.
     *
     * `pathSegments` is decoded, so both spellings agree. Keeping it a list, not
     * a joined string, stops `/a%2Fb` colliding with `/a/b`. The trailing slash
     * still distinguishes, exactly as `UrlUtils.equals` refuses to normalise it.
     *
     * ⚠️ The origin is deliberately *not* part of this key, and is checked
     * separately by [answersFor]. The two sides do not share one by
     * construction: the REPORT body carries only our paths, so the reply's href
     * resolves against the collection's *post-redirect* location, while our
     * stored hrefs still carry the origin we had before the redirect. Keying on
     * the origin would put every resource of a redirected collection into both
     * `unsolicited` and `missing`.
     */
    private fun identityOf(url: HttpUrl): List<String> = url.pathSegments

    /**
     * Whether a reply about [answered] can be the resource we asked for at
     * [asked].
     *
     * Same host as the href we asked for, or as the collection we asked it of —
     * the latter covering a redirect we followed. Anything else is a body from
     * somewhere we never spoke to, and applying it would write one host's
     * content into another host's row.
     */
    private fun answersFor(answered: HttpUrl, asked: HttpUrl, collection: HttpUrl): Boolean =
        answered.host.equals(asked.host, ignoreCase = true) ||
            answered.host.equals(collection.host, ignoreCase = true)

    /**
     * PUTs [body] to [href]: with `If-None-Match: *` when [ifNoneMatch] (a
     * create, safe to retry), conditional on [ifETag] otherwise.
     */
    fun put(
        httpClient: OkHttpClient,
        href: HttpUrl,
        body: RequestBody,
        ifETag: String?,
        ifNoneMatch: Boolean,
    ): PutOutcome = try {
        var outcome: PutOutcome = PutOutcome.StoredNeedsRefetch(href)
        DavResource(httpClient, href).put(
            body = body,
            ifETag = ifETag,
            ifNoneMatch = ifNoneMatch,
        ) { response ->
            // The server may have stored the resource somewhere else entirely.
            val location = response.header("Location")
                ?.let { href.resolve(it) }
                ?: href
            val eTag = ETag.parse(response.header("ETag"))
            outcome = if (eTag != null && eTag.usable) {
                PutOutcome.Stored(location, eTag)
            } else {
                PutOutcome.StoredNeedsRefetch(location)
            }
        }
        outcome
    } catch (e: HttpException) {
        classifyPutFailure(httpClient, href, e, ifNoneMatch)
    } catch (e: DavException) {
        // Not an IOException: a refused HTTPS->HTTP redirect arrives here, and
        // it is a configuration problem rather than a transient one.
        PutOutcome.Rejected(0, e.toString())
    } catch (e: IOException) {
        PutOutcome.Failed(e.toString())
    }

    /**
     * ⚠️ **412 means three different things** and merging any two of them is a
     * data-loss bug.
     */
    private fun classifyPutFailure(
        httpClient: OkHttpClient,
        href: HttpUrl,
        e: HttpException,
        wasCreate: Boolean,
    ): PutOutcome = when {
        e.code != PRECONDITION_FAILED -> PutOutcome.Rejected(e.code, refusal(e))

        // On create the precondition was `If-None-Match: *`, so 412 says only
        // that the name is occupied. It says nothing about by what — the engine
        // re-fetches and adopts the resource if the UID matches.
        wasCreate -> PutOutcome.NameTaken(href)

        // On update the precondition was `If-Match`, and a resource that is gone
        // fails it just as one that changed does. RFC 9110 §13.1.1 requires 412
        // rather than 404 once the precondition is evaluated, so the two are
        // indistinguishable without asking again.
        !exists(httpClient, href) -> PutOutcome.Vanished

        else -> PutOutcome.ServerNewer
    }

    /**
     * What a refusal says: the status line and, when the server gives one,
     * its reason. sabre (Nextcloud, Baïkal) puts it in `<s:message>` of a
     * `DAV:error` body, e.g. `Validation error in vCard: …`; a plain-text
     * body is taken as it is. Without it a refusal cannot be told apart.
     */
    internal fun refusal(e: HttpException): String {
        val body = e.responseBody?.trim().orEmpty()
        val said = SABRE_MESSAGE.find(body)?.groupValues?.get(1)?.let(::unescapeXml)?.trim()
            ?: body.takeIf { it.isNotEmpty() && !it.startsWith("<") }
        return listOfNotNull(e.message, said?.takeIf { it.isNotEmpty() }?.take(REFUSAL_MAX)).joinToString(": ")
    }

    private val SABRE_MESSAGE = Regex("<(?:[A-Za-z][\\w.-]*:)?message>(.*?)</(?:[A-Za-z][\\w.-]*:)?message>", RegexOption.DOT_MATCHES_ALL)
    private const val REFUSAL_MAX = 500

    private fun unescapeXml(text: String) =
        text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    /**
     * Deletes [href], conditional on [eTag] when we hold a usable one.
     *
     * ⚠️ 404 and 410 are **success**. The purpose of a DELETE is for the
     * resource to be absent, and it is; treating "already gone" as a failure
     * leaves a tombstone that is retried on every sync forever.
     */
    fun delete(httpClient: OkHttpClient, href: HttpUrl, eTag: String?): DeleteOutcome = try {
        DavResource(httpClient, href).delete(ifETag = eTag) { }
        DeleteOutcome.Deleted
    } catch (e: HttpException) {
        when (e.code) {
            NOT_FOUND, GONE -> DeleteOutcome.Deleted
            PRECONDITION_FAILED -> if (exists(httpClient, href)) {
                DeleteOutcome.ServerNewer
            } else {
                DeleteOutcome.Deleted
            }
            else -> DeleteOutcome.Rejected(e.code, refusal(e))
        }
    } catch (e: DavException) {
        DeleteOutcome.Rejected(0, e.toString())
    } catch (e: IOException) {
        DeleteOutcome.Failed(e.toString())
    }

    /** A HEAD, used only to tell "changed" from "gone" apart after a 412. */
    private fun exists(httpClient: OkHttpClient, href: HttpUrl): Boolean = try {
        DavResource(httpClient, href).head { }
        true
    } catch (e: HttpException) {
        e.code != NOT_FOUND && e.code != GONE
    } catch (_: DavException) {
        true
    } catch (_: IOException) {
        // Unknown. Treat as still present: discarding a local edit is
        // irreversible, and giving up on this resource until the next run is not.
        true
    }

    /**
     * [client] with `Push-Dont-Notify` naming [registration] on every write, so
     * our own changes do not wake us through WebDAV-Push. [client] as it is
     * when there is no registration.
     */
    fun withoutSelfNotify(client: OkHttpClient, registration: HttpUrl?): OkHttpClient {
        registration ?: return client
        val header = WebDavPush.dontNotifyHeader(registration)
        return client.newBuilder()
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(
                    if (request.method in NOTIFYING_METHODS) {
                        request.newBuilder().header("Push-Dont-Notify", header).build()
                    } else {
                        request
                    },
                )
            }
            .build()
    }

    private val NOTIFYING_METHODS = setOf("PUT", "DELETE")

    private const val NOT_FOUND = 404
    private const val GONE = 410
    private const val PRECONDITION_FAILED = 412
    private const val INSUFFICIENT_STORAGE = 507

    /** Matched as a local name, so a server's own namespace prefix is irrelevant. */
    private const val VALID_SYNC_TOKEN_ELEMENT = "valid-sync-token"

    /**
     * The server does not implement the report. Deliberately narrow: 400,
     * 403, 409 and 412 are all *invalidation* codes on some server, so
     * treating them as "unsupported" would abandon `sync-collection` on a
     * collection that merely needs a fresh token.
     */
    private val UNSUPPORTED = setOf(405, 415, 501)
}
