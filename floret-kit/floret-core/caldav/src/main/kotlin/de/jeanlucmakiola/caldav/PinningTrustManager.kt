package de.jeanlucmakiola.caldav

import okhttp3.internal.tls.OkHostnameVerifier
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSession
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * The platform's trust decision, with the user's pinned certificates as the
 * only exception to it.
 *
 * On Android the platform manager is the network security config's, so system
 * and user-installed CAs keep working exactly as before. A certificate it
 * rejects is accepted only if its leaf is pinned in [trust]; otherwise the
 * failure carries the certificate so the user can be asked about it.
 */
internal class PinningTrustManager(
    private val trust: ServerTrust,
    private val platform: X509TrustManager = platformTrustManager,
) : X509ExtendedTrustManager() {

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) =
        pinnedOr(chain) { platform.checkServerTrusted(chain, authType) }

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) =
        pinnedOr(chain) {
            if (platform is X509ExtendedTrustManager) {
                platform.checkServerTrusted(chain, authType, socket)
            } else {
                platform.checkServerTrusted(chain, authType)
            }
        }

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
        pinnedOr(chain) {
            if (platform is X509ExtendedTrustManager) {
                platform.checkServerTrusted(chain, authType, engine)
            } else {
                platform.checkServerTrusted(chain, authType)
            }
        }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        platform.checkClientTrusted(chain, authType)

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) =
        if (platform is X509ExtendedTrustManager) {
            platform.checkClientTrusted(chain, authType, socket)
        } else {
            platform.checkClientTrusted(chain, authType)
        }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) =
        if (platform is X509ExtendedTrustManager) {
            platform.checkClientTrusted(chain, authType, engine)
        } else {
            platform.checkClientTrusted(chain, authType)
        }

    override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers

    private inline fun pinnedOr(chain: Array<out X509Certificate>, check: () -> Unit) {
        try {
            check()
        } catch (error: CertificateException) {
            val leaf = chain.firstOrNull() ?: throw error
            if (trust.trusts(leaf)) return
            throw UntrustedCertificateException(leaf, error)
        }
    }

    companion object {
        /** The platform default, honouring Android's network security config. */
        val platformTrustManager: X509TrustManager by lazy {
            val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            factory.init(null as KeyStore?)
            factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        }
    }
}

/**
 * A consumer's plain [X509TrustManager], reporting its refusals the way
 * [PinningTrustManager] does — and deliberately **not** an
 * [X509ExtendedTrustManager].
 *
 * ⚠️ JSSE wraps a plain trust manager in its own adapter, which adds the
 * TLS-specific algorithm-constraint check (`jdk.tls.disabledAlgorithms`)
 * on the peer's chain; it takes an extended one at its word. Wrapping a plain
 * consumer manager in an extended class therefore silently dropped that
 * check, and a chain the consumer's own IMAP connection refuses would be
 * accepted over CalDAV. Staying plain keeps JSSE's adapter in the path, so the
 * consumer's manager gets exactly the checks it would get installed directly.
 * An extended consumer manager goes through [PinningTrustManager] instead,
 * which calls its socket- and engine-aware methods as JSSE would.
 */
internal class RefusalReportingTrustManager(
    private val consumer: X509TrustManager,
) : X509TrustManager {

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        try {
            consumer.checkServerTrusted(chain, authType)
        } catch (error: CertificateException) {
            val leaf = chain.firstOrNull() ?: throw error
            throw UntrustedCertificateException(leaf, error)
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        consumer.checkClientTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = consumer.acceptedIssuers
}

/**
 * OkHttp's hostname check, waived for a pinned leaf: a self-signed certificate
 * is routinely issued for a name other than the one the phone dials.
 */
internal class PinningHostnameVerifier(private val trust: ServerTrust) : HostnameVerifier {

    override fun verify(host: String, session: SSLSession): Boolean {
        if (OkHostnameVerifier.verify(host, session)) return true
        val leaf = runCatching { session.peerCertificates.firstOrNull() as? X509Certificate }
            .getOrNull() ?: return false
        if (trust.trusts(leaf)) return true
        throw UntrustedHostException(leaf, host)
    }
}
