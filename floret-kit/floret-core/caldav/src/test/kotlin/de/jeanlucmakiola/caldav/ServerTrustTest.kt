package de.jeanlucmakiola.caldav

import com.google.common.truth.Truth.assertThat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLHandshakeException

/** Trust on first use for self-signed servers, and the per-account cleartext opt-in. */
class ServerTrustTest {

    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() = server.shutdown()

    private fun selfSigned(host: String = server.hostName): HeldCertificate =
        HeldCertificate.Builder()
            .commonName(host)
            .addSubjectAlternativeName(host)
            .build()

    private fun serveTls(certificate: HeldCertificate) {
        val handshake = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server.useHttps(handshake.sslSocketFactory(), false)
    }

    private fun options() = MockResponse().setResponseCode(200).setHeader("DAV", "1, 2, calendar-access")

    @Test
    fun `a fingerprint is shown as colon-separated uppercase pairs`() {
        assertThat(ServerCertificate.formatFingerprint("ab01cd")).isEqualTo("AB:01:CD")
    }

    @Test
    fun `the certificate is found anywhere in the cause chain`() {
        val certificate = selfSigned().certificate
        val wrapped = IOException(SSLHandshakeException("handshake").apply {
            initCause(UntrustedCertificateException(certificate, CertificateException("path")))
        })

        assertThat(untrustedCertificateIn(wrapped)).isEqualTo(certificate)
        assertThat(untrustedCertificateIn(SSLHandshakeException("plain"))).isNull()
    }

    @Test
    fun `a self-signed server is reported with its fingerprint, not as unreachable`() {
        val certificate = selfSigned()
        serveTls(certificate)
        server.enqueue(options())

        val outcome = CalDavDiscovery(CalDavHttp.anonymous("test"), CalendarComponent.TASKS).probe(server.url("/dav/"))

        assertThat(outcome).isInstanceOf(CalDavDiscovery.Outcome.UntrustedCertificate::class.java)
        assertThat((outcome as CalDavDiscovery.Outcome.UntrustedCertificate).certificate.fingerprint)
            .isEqualTo(fingerprintOf(certificate.certificate))
    }

    @Test
    fun `a pinned certificate is accepted`() {
        val certificate = selfSigned()
        serveTls(certificate)
        server.enqueue(options())
        server.enqueue(MockResponse().setResponseCode(401))

        val trust = ServerTrust.DEFAULT.withCertificate(fingerprintOf(certificate.certificate))
        val outcome = CalDavDiscovery(CalDavHttp.anonymous("test", trust), CalendarComponent.TASKS).probe(server.url("/dav/"))

        assertThat(outcome).isInstanceOf(CalDavDiscovery.Outcome.NeedsAuthentication::class.java)
    }

    @Test
    fun `a pinned certificate is accepted for a name it does not carry`() {
        val certificate = selfSigned(host = "nas.home.arpa")
        serveTls(certificate)
        server.enqueue(MockResponse().setResponseCode(200))

        val trust = ServerTrust.DEFAULT.withCertificate(fingerprintOf(certificate.certificate))
        CalDavHttp.anonymous("test", trust)
            .newCall(Request.Builder().url(server.url("/")).build())
            .execute()
            .use { assertThat(it.code).isEqualTo(200) }
    }

    @Test
    fun `a trusted certificate for another name can be pinned too`() {
        // Platform-trusted chain, wrong host: the hostname check is what fails,
        // and it has to carry the certificate just the same.
        val root = HeldCertificate.Builder().certificateAuthority(0).build()
        val leaf = HeldCertificate.Builder().commonName("elsewhere.example")
            .addSubjectAlternativeName("elsewhere.example").signedBy(root).build()
        server.useHttps(
            HandshakeCertificates.Builder().heldCertificate(leaf, root.certificate).build().sslSocketFactory(),
            false,
        )
        val platform = HandshakeCertificates.Builder().addTrustedCertificate(root.certificate).build()

        fun client(trust: ServerTrust): OkHttpClient {
            val trustManager = PinningTrustManager(trust, platform.trustManager)
            val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
            return OkHttpClient.Builder()
                .sslSocketFactory(context.socketFactory, trustManager)
                .hostnameVerifier(PinningHostnameVerifier(trust))
                .build()
        }

        server.enqueue(MockResponse().setResponseCode(200))
        val refused = runCatching {
            client(ServerTrust.DEFAULT).newCall(Request.Builder().url(server.url("/")).build()).execute()
        }.exceptionOrNull()
        assertThat(refused).isNotNull()
        assertThat(untrustedCertificateIn(refused!!)).isEqualTo(leaf.certificate)

        val trust = ServerTrust.DEFAULT.withCertificate(fingerprintOf(leaf.certificate))
        client(trust).newCall(Request.Builder().url(server.url("/")).build()).execute()
            .use { assertThat(it.code).isEqualTo(200) }
    }

    @Test
    fun `a TLS failure that is not about a certificate is its own cause`() {
        val discovery = CalDavDiscovery(OkHttpClient(), CalendarComponent.TASKS)

        assertThat(discovery.causeOf(SSLHandshakeException("no shared cipher")))
            .isEqualTo(CalDavDiscovery.Outcome.Cause.TLS)
        assertThat(discovery.causeOf(ConnectException("refused")))
            .isEqualTo(CalDavDiscovery.Outcome.Cause.UNREACHABLE)
    }

    @Test
    fun `plain http is refused unless the account opted in`() {
        server.enqueue(MockResponse().setResponseCode(200))
        val request = Request.Builder().url(server.url("/")).build()

        val refused = runCatching { CalDavHttp.anonymous("test").newCall(request).execute() }
        assertThat(refused.exceptionOrNull()).isInstanceOf(UnknownServiceException::class.java)

        CalDavHttp.anonymous("test", ServerTrust(allowCleartext = true)).newCall(request).execute()
            .use { assertThat(it.code).isEqualTo(200) }
    }

    @Test
    fun `an opted-in account may discover over http`() {
        server.enqueue(options())
        server.enqueue(MockResponse().setResponseCode(401))
        val trust = ServerTrust(allowCleartext = true)
        val discovery = CalDavDiscovery(CalDavHttp.anonymous("test", trust), CalendarComponent.TASKS, allowCleartext = true)

        assertThat(discovery.probe(server.url("/dav/")))
            .isInstanceOf(CalDavDiscovery.Outcome.NeedsAuthentication::class.java)
    }

    @Test
    fun `an untrusted SRV target does not stop the ladder before one that answers`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        fun tlsServer(certificate: HeldCertificate) = MockWebServer().apply {
            useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
            start(loopback, 0)
        }
        val untrusted = tlsServer(selfSigned("127.0.0.1"))
        val pinned = selfSigned("127.0.0.1")
        val answering = tlsServer(pinned).apply {
            enqueue(options())
            enqueue(MockResponse().setResponseCode(401))
        }
        val dns = object : DnsResolver {
            override fun lookup(name: String) = DnsRecords(
                srv = listOf(
                    SrvRecord(priority = 0, weight = 0, port = untrusted.port, target = "127.0.0.1."),
                    SrvRecord(priority = 10, weight = 0, port = answering.port, target = "127.0.0.1."),
                ),
                txt = emptyList(),
            )
        }
        val trust = ServerTrust.DEFAULT.withCertificate(fingerprintOf(pinned.certificate))

        try {
            val outcome = CalDavDiscovery(CalDavHttp.anonymous("test", trust), CalendarComponent.TASKS, dns).discover("me@127.0.0.1")
            assertThat(outcome).isInstanceOf(CalDavDiscovery.Outcome.NeedsAuthentication::class.java)
        } finally {
            untrusted.shutdown()
            answering.shutdown()
        }
    }

    @Test
    fun `the email's own domain is a guess, and an SRV target is not`() {
        assertThat(ServiceDiscovery.candidatesFor("me@example.com").all { it.guessed }).isTrue()

        val dns = object : DnsResolver {
            override fun lookup(name: String) = DnsRecords(
                srv = listOf(SrvRecord(priority = 0, weight = 0, port = 443, target = "dav.example.com.")),
                txt = emptyList(),
            )
        }
        assertThat(ServiceDiscovery.candidatesFor("me@example.com", dns).none { it.guessed }).isTrue()
        assertThat(ServiceDiscovery.candidatesFor("https://example.com").none { it.guessed }).isTrue()
    }
}
