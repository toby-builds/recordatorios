package de.jeanlucmakiola.caldav

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager

/**
 * What the user has agreed to accept from one account's server beyond the
 * platform's defaults.
 *
 * Two ways to decide TLS trust, and an account uses exactly one:
 *
 * - **Built in** (the default): the platform's trust store, with
 *   [pinnedCertificates] as the only exception to it. A pinned leaf is also
 *   accepted for a host name it does not carry.
 * - **The consumer's own** ([tls]): an app that already owns its trust
 *   decisions — Pigeon's `ServerTrust`, shared with its IMAP and SMTP
 *   connections — plugs them in here, and they replace the built-in ones
 *   entirely. See [TlsTrust].
 *
 * Either way a refused certificate surfaces the same: as an
 * [UntrustedCertificateException] or [UntrustedHostException] in the failure's
 * cause chain, which [untrustedCertificateIn] finds and discovery reports as
 * [CalDavDiscovery.Outcome.UntrustedCertificate].
 *
 * @property pinnedCertificates SHA-256 fingerprints of leaf certificates the
 *   user trusted on first use, lowercase hex without separators. Must be empty
 *   when [tls] is set.
 * @property allowCleartext whether plain `http://` may be spoken at all.
 * @property tls the consumer's trust decision, replacing the built-in one.
 */
data class ServerTrust(
    val pinnedCertificates: Set<String> = emptySet(),
    val allowCleartext: Boolean = false,
    val tls: TlsTrust? = null,
) {
    init {
        require(tls == null || pinnedCertificates.isEmpty()) {
            "pinnedCertificates belong to the built-in trust decision; a custom TlsTrust owns its own pins"
        }
    }

    /**
     * This trust, plus the certificate the user just accepted.
     *
     * Built in, the fingerprint joins [pinnedCertificates]. With [tls], the
     * consumer decides what accepting means through [TlsTrust.withCertificate]
     * — so one "trust this certificate" path works for every account, whichever
     * decision it runs on.
     */
    fun withCertificate(fingerprint: String): ServerTrust {
        val normalised = fingerprint.lowercase()
        val custom = tls ?: return copy(pinnedCertificates = pinnedCertificates + normalised)
        return copy(tls = custom.withCertificate(normalised))
    }

    /** Whether [certificate] is pinned under the built-in decision. Always false with [tls]. */
    fun trusts(certificate: X509Certificate): Boolean =
        pinnedCertificates.isNotEmpty() && fingerprintOf(certificate) in pinnedCertificates

    companion object {
        val DEFAULT = ServerTrust()

        /** Trust decided by [tls] alone. */
        fun custom(tls: TlsTrust, allowCleartext: Boolean = false) =
            ServerTrust(allowCleartext = allowCleartext, tls = tls)
    }
}

/**
 * The certificate-pinning hook: a consumer's own TLS trust decision for one
 * account's server, used by every client [CalDavHttp] builds for it.
 *
 * Shaped after the one thing a JVM app's trust code can always produce — an
 * [X509TrustManager] — plus whether the certificate must also name the host.
 * Pigeon's `PinnedTrust` maps onto it directly:
 *
 * ```
 * fun tlsFor(trust: ServerTrust): TlsTrust = TlsTrust.of(
 *     PinnedTrust.trustManager(trust),
 *     verifiesHostname = PinnedTrust.verifiesHostname(trust),
 * ) { fingerprint -> tlsFor(ServerTrust.Pinned(CertificateFingerprint.parse(fingerprint))) }
 * val tls = tlsFor(serverTrust)
 * val client = CalDavHttp.authenticated(agent, user, password, origin, ServerTrust.custom(tls))
 * ```
 *
 * What the hook guarantees:
 *
 * - [trustManager] alone decides every server chain. A `CertificateException`
 *   it throws refuses the connection; floret-core wraps it in an
 *   [UntrustedCertificateException] carrying the leaf, so discovery can offer
 *   the certificate, and keeps the consumer's exception as its cause, so the
 *   consumer can still find its own rejection in the chain.
 * - [withCertificate] is how [ServerTrust.withCertificate] reaches the
 *   consumer: after the user accepts a refused certificate, it returns the
 *   hook that trusts it (for Pigeon, one built from `ServerTrust.Pinned`).
 * - With [verifiesHostname] the certificate must also name the host (OkHttp's
 *   verifier, RFC 2818 rules); a mismatch fails with [UntrustedHostException].
 *   Without it, any host name is accepted — right for a pinned leaf, which is
 *   routinely issued for a name other than the one dialled.
 *
 * ⚠️ **Keep one instance per account and pass it to every client.** OkHttp
 * pools connections only between clients that share a socket factory, and
 * [CalDavHttp] builds one per [TlsTrust] *instance*; a fresh instance per call
 * reopens TLS for every request.
 */
interface TlsTrust {

    /** Decides whether a server's certificate chain is trusted. */
    val trustManager: X509TrustManager

    /** Whether the certificate must also name the host being dialled. */
    val verifiesHostname: Boolean

    /**
     * The hook that also trusts the leaf certificate with this SHA-256
     * [fingerprint] (lowercase hex, as [ServerCertificate.fingerprint] carries
     * it): what the user accepting a refused certificate turns this one into.
     */
    fun withCertificate(fingerprint: String): TlsTrust

    companion object {
        /**
         * @param withCertificate builds the hook for an accepted certificate;
         *   see [TlsTrust.withCertificate].
         */
        fun of(
            trustManager: X509TrustManager,
            verifiesHostname: Boolean = true,
            withCertificate: (fingerprint: String) -> TlsTrust,
        ): TlsTrust = object : TlsTrust {
            override val trustManager = trustManager
            override val verifiesHostname = verifiesHostname
            override fun withCertificate(fingerprint: String) = withCertificate(fingerprint)
        }
    }
}

/** A certificate the platform does not trust, as the user is shown it. */
data class ServerCertificate(
    /** SHA-256 of the DER encoding, lowercase hex without separators. */
    val fingerprint: String,
    val subject: String,
    val issuer: String,
    val notAfterMillis: Long,
) {
    /** The fingerprint as `AB:CD:…`, the way server tooling prints it. */
    val displayFingerprint: String get() = formatFingerprint(fingerprint)

    companion object {
        fun of(certificate: X509Certificate) = ServerCertificate(
            fingerprint = fingerprintOf(certificate),
            subject = certificate.subjectX500Principal.name,
            issuer = certificate.issuerX500Principal.name,
            notAfterMillis = certificate.notAfter.time,
        )

        fun formatFingerprint(fingerprint: String): String =
            fingerprint.uppercase().chunked(2).joinToString(":")
    }
}

/** SHA-256 of [certificate]'s DER encoding, lowercase hex. */
fun fingerprintOf(certificate: X509Certificate): String =
    MessageDigest.getInstance("SHA-256")
        .digest(certificate.encoded)
        .joinToString("") { "%02x".format(it) }

/** The platform rejected [certificate] and the user has not pinned it. */
class UntrustedCertificateException(
    val certificate: X509Certificate,
    cause: Throwable?,
) : CertificateException("certificate ${fingerprintOf(certificate)} is not trusted", cause)

/** [certificate] does not name [host], and the user has not pinned it. */
class UntrustedHostException(
    val certificate: X509Certificate,
    host: String,
) : SSLPeerUnverifiedException("certificate ${fingerprintOf(certificate)} does not name $host")

/** The certificate the user could choose to trust, if [error] was caused by one. */
fun untrustedCertificateIn(error: Throwable): X509Certificate? {
    var current: Throwable? = error
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        when (current) {
            is UntrustedCertificateException -> return current.certificate
            is UntrustedHostException -> return current.certificate
        }
        current = current.cause
    }
    return null
}
