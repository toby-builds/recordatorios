package de.jeanlucmakiola.floret.carddav

import at.bitfire.dav4jvm.DavResource
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.exception.HttpException
import at.bitfire.dav4jvm.exception.UnauthorizedException
import at.bitfire.dav4jvm.property.AddressbookHomeSet
import at.bitfire.dav4jvm.property.CurrentUserPrincipal
import de.jeanlucmakiola.caldav.DnsResolver
import de.jeanlucmakiola.caldav.ServerCertificate
import de.jeanlucmakiola.caldav.ServiceDiscovery
import de.jeanlucmakiola.caldav.untrustedCertificateIn
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import javax.net.ssl.SSLException

/**
 * RFC 6764 discovery for CardDAV: from what the user typed to the address
 * books of the account.
 *
 * The same ladder and the same rules as `CalDavDiscovery`, which documents why
 * each of them exists; the differences are the SRV label and well-known path
 * (`_carddavs._tcp`, `/.well-known/carddav`), the `addressbook` capability in
 * OPTIONS, and `addressbook-home-set` (RFC 6352 §7.1.1).
 */
class CardDavDiscovery(
    private val httpClient: OkHttpClient,
    private val dns: DnsResolver = DnsResolver.None,
    /** Whether a typed `http://` base URL may be probed. Off by default; see `CalDavDiscovery`. */
    private val allowCleartext: Boolean = false,
) {

    /** A home set that could not be listed. One failing must not hide the others. */
    data class HomeSetFailure(
        val url: HttpUrl,
        val reason: String,
        val needsAuthentication: Boolean,
        val certificate: ServerCertificate? = null,
    )

    sealed interface Outcome {
        data class Found(
            val principal: HttpUrl,
            val addressBooks: List<AddressBookInfo>,
            /** Every `addressbook-home-set` href, in the order the principal listed them. */
            val homeSets: List<HttpUrl>,
            /** Set when a 301/308 moved us; the caller must persist it. */
            val movedTo: HttpUrl?,
            val crossHostHomeSets: List<HttpUrl>,
            val failedHomeSets: List<HomeSetFailure> = emptyList(),
        ) : Outcome

        /** The server wants credentials. Authenticate and retry. */
        data class NeedsAuthentication(val hosts: List<String>) : Outcome

        /** A 200 whose body says the credentials were not accepted (RFC 5397 §3). */
        data object Unauthenticated : Outcome

        data class NotCardDav(val cause: Cause, val detail: String) : Outcome

        data class Failed(val cause: Cause, val detail: String) : Outcome

        /** The certificate is not trusted by the platform; the user may trust it and retry. */
        data class UntrustedCertificate(val certificate: ServerCertificate) : Outcome

        /** Why discovery ended, for the UI to translate. [Failed.detail] is for logs only. */
        enum class Cause {
            NOT_AN_ADDRESS,
            NOT_A_DAV_SERVER,
            /** Speaks WebDAV but not CardDAV. */
            NO_CONTACTS_SUPPORT,
            UNREACHABLE,
            TLS,
            INSECURE,
            /** Signed in, but the account exposes no address book home. */
            NO_ADDRESS_BOOKS,
            SERVER_ERROR,
        }
    }

    internal fun causeOf(error: Throwable): Outcome.Cause = when {
        error is HttpException -> when (error.code) {
            METHOD_NOT_ALLOWED, NOT_IMPLEMENTED, NOT_FOUND -> Outcome.Cause.NOT_A_DAV_SERVER
            else -> Outcome.Cause.SERVER_ERROR
        }
        error is SSLException -> Outcome.Cause.TLS
        error is IOException -> Outcome.Cause.UNREACHABLE
        else -> Outcome.Cause.SERVER_ERROR
    }

    /**
     * Walks every candidate for [input] and returns the first real result. A
     * 401 stops the walk; an untrusted certificate is only offered once the
     * ladder is spent, and never for a guessed host.
     */
    fun discover(input: String): Outcome {
        ServiceDiscovery.asBaseUrl(input.trim())?.let { typed ->
            if (!typed.isHttps && !allowCleartext) {
                return Outcome.Failed(Outcome.Cause.INSECURE, "\"$input\" is an unencrypted http:// address")
            }
        }

        val candidates = ServiceDiscovery.candidatesFor(input, dns, ServiceDiscovery.Service.CARDDAV)
        if (candidates.isEmpty()) {
            return Outcome.Failed(Outcome.Cause.NOT_AN_ADDRESS, "no candidates for \"$input\"")
        }

        var lastFailure: Outcome = Outcome.Failed(Outcome.Cause.UNREACHABLE, "no candidate answered")
        var untrusted: Outcome.UntrustedCertificate? = null
        val refusedOrigins = mutableSetOf<String>()
        for (candidate in candidates) {
            if (candidate.url.originKey() in refusedOrigins) continue
            when (val outcome = probe(candidate.url)) {
                is Outcome.Found,
                is Outcome.NeedsAuthentication,
                Outcome.Unauthenticated,
                -> return outcome
                is Outcome.UntrustedCertificate -> {
                    refusedOrigins += candidate.url.originKey()
                    if (candidate.guessed) {
                        lastFailure = Outcome.Failed(
                            Outcome.Cause.TLS,
                            "untrusted certificate on guessed host ${candidate.url.host}",
                        )
                    } else if (untrusted == null) {
                        untrusted = outcome
                    }
                }
                else -> lastFailure = outcome
            }
        }
        return untrusted ?: lastFailure
    }

    internal fun probe(base: HttpUrl): Outcome {
        val resource = DavResource(httpClient, base)

        // `DAV: addressbook` is what tells a CardDAV server from any other
        // WebDAV host (RFC 6352 §6.1).
        var davCapabilities: Set<String> = emptySet()
        runCatching { resource.options { capabilities, _ -> davCapabilities = capabilities } }

        var principalHref: String? = null
        var unauthenticated = false
        val propfindResult = runCatching {
            resource.propfind(0, CurrentUserPrincipal.NAME) { response, _ ->
                response[CurrentUserPrincipal::class.java]?.let {
                    principalHref = it.href
                    unauthenticated = unauthenticated || it.unauthenticated
                }
            }
        }

        propfindResult.exceptionOrNull()?.let { error ->
            if (error is UnauthorizedException) return Outcome.NeedsAuthentication(listOf(base.host))
            return failure(error)
        }

        // RFC 5397 §3: a 200 carrying <D:unauthenticated/> is a rejected login.
        if (unauthenticated) return Outcome.Unauthenticated

        val href = principalHref
            ?: return if (ADDRESSBOOK in davCapabilities) {
                Outcome.Failed(Outcome.Cause.NO_CONTACTS_SUPPORT, "advertises addressbook but returned no principal")
            } else {
                Outcome.NotCardDav(
                    Outcome.Cause.NOT_A_DAV_SERVER,
                    "no DAV:current-user-principal, and no addressbook in OPTIONS",
                )
            }

        if (davCapabilities.isNotEmpty() && ADDRESSBOOK !in davCapabilities) {
            return Outcome.NotCardDav(
                Outcome.Cause.NO_CONTACTS_SUPPORT,
                "OPTIONS advertises ${davCapabilities.joinToString()} but not addressbook",
            )
        }

        val principal = resource.location.resolve(href)
            ?: return Outcome.Failed(Outcome.Cause.SERVER_ERROR, "principal href \"$href\" is not a usable URL")

        return fromPrincipal(principal, movedTo = resource.permanentLocation)
    }

    /** From a known principal on: the home sets and the address books in them. */
    fun fromPrincipal(principal: HttpUrl, movedTo: HttpUrl? = null): Outcome {
        val homeSets = mutableListOf<HttpUrl>()
        val listing = DavResource(httpClient, principal)
        runCatching {
            listing.propfind(0, AddressbookHomeSet.NAME) { response, _ ->
                // ⚠️ Every href, and against where the PROPFIND *landed*: a
                // moved principal answers relative hrefs.
                response[AddressbookHomeSet::class.java]?.hrefs?.forEach { raw ->
                    listing.location.resolve(raw)?.let(homeSets::add)
                }
            }
        }.onFailure { error ->
            if (error is UnauthorizedException) return Outcome.NeedsAuthentication(listOf(principal.host))
            return failure(error)
        }

        if (homeSets.isEmpty()) {
            return Outcome.Failed(Outcome.Cause.NO_ADDRESS_BOOKS, "principal has no addressbook-home-set")
        }
        // Never downgrade to HTTP: the credentials follow the home set.
        homeSets.firstOrNull { principal.isHttps && !it.isHttps }?.let {
            return Outcome.Failed(Outcome.Cause.INSECURE, "addressbook-home-set downgrades to HTTP: $it")
        }
        val crossHost = homeSets.filter { it.host != listing.location.host }

        val addressBooks = linkedMapOf<HttpUrl, AddressBookInfo>()
        val failures = mutableListOf<HomeSetFailure>()
        var anySucceeded = false
        for (homeSet in homeSets.distinct()) {
            var self: AddressBookInfo? = null
            var hasMembers = false
            runCatching {
                DavResource(httpClient, homeSet).propfind(1, *AddressBookClassifier.PROPERTIES) { response, relation ->
                    if (relation == Response.HrefRelation.SELF) {
                        self = self ?: AddressBookClassifier.classify(response)
                        return@propfind
                    }
                    AddressBookClassifier.classify(response)?.let {
                        addressBooks[it.url] = it
                        hasMembers = true
                    }
                }
                // A home set that is itself the one address book, with none
                // inside it — the shape some single-book servers use.
                self?.takeIf { !hasMembers }?.let { addressBooks.putIfAbsent(it.url, it) }
            }.fold(
                onSuccess = { anySucceeded = true },
                onFailure = {
                    failures += HomeSetFailure(
                        url = homeSet,
                        reason = it.message ?: it.toString(),
                        needsAuthentication = it is UnauthorizedException,
                        certificate = untrustedCertificateIn(it)?.let(ServerCertificate::of),
                    )
                },
            )
        }

        if (!anySucceeded) {
            val needAuth = failures.filter { it.needsAuthentication }
            val certificate = failures.firstNotNullOfOrNull { it.certificate }
            return when {
                needAuth.isNotEmpty() && needAuth.size == failures.size ->
                    Outcome.NeedsAuthentication(needAuth.map { it.url.host }.distinct())
                certificate != null -> Outcome.UntrustedCertificate(certificate)
                else -> Outcome.Failed(
                    Outcome.Cause.NO_ADDRESS_BOOKS,
                    failures.firstOrNull()?.reason ?: "no addressbook-home-set could be listed",
                )
            }
        }

        return Outcome.Found(
            principal = principal,
            addressBooks = addressBooks.values.toList(),
            homeSets = homeSets.distinct(),
            movedTo = movedTo,
            crossHostHomeSets = crossHost,
            failedHomeSets = failures,
        )
    }

    private fun failure(error: Throwable): Outcome =
        untrustedCertificateIn(error)?.let { Outcome.UntrustedCertificate(ServerCertificate.of(it)) }
            ?: Outcome.Failed(causeOf(error), error.message ?: error.toString())

    private fun HttpUrl.originKey() = "$scheme://$host:$port"

    private companion object {
        const val ADDRESSBOOK = "addressbook"
        const val NOT_FOUND = 404
        const val METHOD_NOT_ALLOWED = 405
        const val NOT_IMPLEMENTED = 501
    }
}
