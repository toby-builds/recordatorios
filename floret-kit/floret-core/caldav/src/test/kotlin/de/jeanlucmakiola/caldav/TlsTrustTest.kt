package de.jeanlucmakiola.caldav

import com.google.common.truth.Truth.assertThat
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * The certificate-pinning hook: a consumer's own trust decision replaces the
 * built-in one, and its refusals still surface the way built-in ones do.
 */
class TlsTrustTest {

    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun selfSigned(host: String): HeldCertificate =
        HeldCertificate.Builder().commonName(host).addSubjectAlternativeName(host).build()

    private fun serveTls(certificate: HeldCertificate) {
        val handshake = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server.useHttps(handshake.sslSocketFactory(), false)
    }

    /** The consumer's own exception type, as Pigeon's `RejectedCertificateException` is. */
    private class ConsumerRejection(val fingerprint: String) : CertificateException("rejected $fingerprint")

    /**
     * A consumer's trust manager in the shape Pigeon's `PinnedTrust` builds:
     * exactly one leaf, whatever signed it.
     */
    private class PinnedTo(private val fingerprint: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            val leaf = chain.first()
            if (fingerprintOf(leaf) != fingerprint) throw ConsumerRejection(fingerprintOf(leaf))
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            throw CertificateException("no client certificates")

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** A hook in the shape Pigeon builds: one pin, and accepting swaps it. */
    private fun pinnedHook(fingerprint: String, verifiesHostname: Boolean = true): TlsTrust =
        TlsTrust.of(PinnedTo(fingerprint), verifiesHostname) { accepted -> pinnedHook(accepted, verifiesHostname) }

    private fun get(trust: ServerTrust) = CalDavHttp.anonymous("test", trust)
        .newCall(Request.Builder().url(server.url("/")).build())
        .execute()

    @Test
    fun `the consumer's pin is accepted, for a name the certificate does not carry`() {
        val certificate = selfSigned("bridge.local")
        serveTls(certificate)
        server.enqueue(MockResponse().setResponseCode(200))

        val tls = pinnedHook(fingerprintOf(certificate.certificate), verifiesHostname = false)

        get(ServerTrust.custom(tls)).use { assertThat(it.code).isEqualTo(200) }
    }

    @Test
    fun `a consumer refusal carries the certificate and keeps the consumer's own exception`() {
        val certificate = selfSigned(server.hostName)
        serveTls(certificate)
        val tls = pinnedHook("00".repeat(32), verifiesHostname = false)

        val error = runCatching { get(ServerTrust.custom(tls)) }.exceptionOrNull()!!

        assertThat(untrustedCertificateIn(error)).isEqualTo(certificate.certificate)
        val chain = generateSequence(error) { it.cause }.toList()
        val consumer = chain.filterIsInstance<ConsumerRejection>().single()
        assertThat(consumer.fingerprint).isEqualTo(fingerprintOf(certificate.certificate))
    }

    @Test
    fun `discovery offers a certificate the consumer refused`() {
        val certificate = selfSigned(server.hostName)
        serveTls(certificate)
        val tls = pinnedHook("00".repeat(32))

        val outcome = CalDavDiscovery(CalDavHttp.anonymous("test", ServerTrust.custom(tls)), CalendarComponent.EVENTS)
            .probe(server.url("/dav/"))

        assertThat(outcome).isInstanceOf(CalDavDiscovery.Outcome.UntrustedCertificate::class.java)
        assertThat((outcome as CalDavDiscovery.Outcome.UntrustedCertificate).certificate.fingerprint)
            .isEqualTo(fingerprintOf(certificate.certificate))
    }

    @Test
    fun `with hostname verification a trusted certificate must still name the host`() {
        val certificate = selfSigned("nas.home.arpa")
        serveTls(certificate)
        val tls = pinnedHook(fingerprintOf(certificate.certificate), verifiesHostname = true)

        val error = runCatching { get(ServerTrust.custom(tls)) }.exceptionOrNull()!!

        assertThat(generateSequence(error) { it.cause }.any { it is UntrustedHostException }).isTrue()
        assertThat(untrustedCertificateIn(error)).isEqualTo(certificate.certificate)
    }

    @Test
    fun `the consumer's decision replaces the platform's, it does not add to it`() {
        // The built-in decision would refuse a self-signed certificate it has no
        // pin for; the consumer accepting it is the whole of the decision.
        val certificate = selfSigned(server.hostName)
        serveTls(certificate)
        server.enqueue(MockResponse().setResponseCode(200))

        val refused = runCatching { get(ServerTrust.DEFAULT) }.exceptionOrNull()
        assertThat(refused).isNotNull()

        val tls = pinnedHook(fingerprintOf(certificate.certificate))
        get(ServerTrust.custom(tls)).use { assertThat(it.code).isEqualTo(200) }
    }

    @Test
    fun `one hook instance shares one socket factory, so connections pool`() {
        val tls = pinnedHook("00".repeat(32))
        val a = CalDavHttp.anonymous("test", ServerTrust.custom(tls))
        val b = CalDavHttp.authenticated("test", "u", "p", server.url("/"), ServerTrust.custom(tls))
        val other = CalDavHttp.anonymous("test", ServerTrust.custom(pinnedHook("00".repeat(32))))

        assertThat(a.sslSocketFactory).isSameInstanceAs(b.sslSocketFactory)
        assertThat(a.sslSocketFactory).isNotSameInstanceAs(other.sslSocketFactory)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `built-in pins and a custom hook do not mix`() {
        ServerTrust(pinnedCertificates = setOf("ab"), tls = pinnedHook("ab"))
    }

    @Test
    fun `accepting a certificate the consumer refused goes through the consumer`() {
        val certificate = selfSigned("bridge.local")
        serveTls(certificate)
        server.enqueue(MockResponse().setResponseCode(200))
        val refusing = ServerTrust.custom(pinnedHook("00".repeat(32), verifiesHostname = false))

        val offered = untrustedCertificateIn(runCatching { get(refusing) }.exceptionOrNull()!!)!!
        // The flow a built-in account uses, unchanged: no crash, and the
        // consumer's own hook now trusts the certificate.
        val accepted = refusing.withCertificate(ServerCertificate.of(offered).fingerprint.uppercase())

        assertThat(accepted.pinnedCertificates).isEmpty()
        assertThat(accepted.tls).isNotSameInstanceAs(refusing.tls)
        get(accepted).use { assertThat(it.code).isEqualTo(200) }
    }
}
