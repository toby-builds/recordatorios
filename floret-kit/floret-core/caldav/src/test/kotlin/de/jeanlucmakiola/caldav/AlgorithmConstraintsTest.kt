package de.jeanlucmakiola.caldav

import com.google.common.truth.Truth.assertThat
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

/**
 * A plain consumer trust manager keeps JSSE's TLS algorithm-constraint check.
 *
 * Runs only in the `algorithmConstraintsTest` task, whose JVM disables
 * SHA256withECDSA certificate signatures; the server's RSA leaf is signed by an
 * ECDSA CA, so only the chain check can object to it.
 */
class AlgorithmConstraintsTest {

    private val server = MockWebServer()

    @Before fun start() {
        assumeTrue(System.getProperty("floret.algorithmConstraints") != null)
        val ca = HeldCertificate.Builder().ecdsa256().certificateAuthority(0).build()
        val leaf = HeldCertificate.Builder()
            .rsa2048()
            .signedBy(ca)
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .build()
        val handshake = HandshakeCertificates.Builder().heldCertificate(leaf, ca.certificate).build()
        server.useHttps(handshake.sslSocketFactory(), false)
        server.start()
    }

    @After fun stop() = server.shutdown()

    private object AcceptAll : X509TrustManager {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Extended, so JSSE trusts it to do its own constraint checks — and it does none. */
    private object AcceptAllExtended : X509ExtendedTrustManager() {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket?) = Unit
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private fun hook(manager: X509TrustManager): TlsTrust =
        TlsTrust.of(manager, verifiesHostname = false) { hook(manager) }

    private fun call(manager: X509TrustManager) = runCatching {
        server.enqueue(MockResponse().setResponseCode(200))
        CalDavHttp.anonymous("test", ServerTrust.custom(hook(manager)))
            .newCall(Request.Builder().url(server.url("/")).build())
            .execute()
            .use { it.code }
    }

    @Test
    fun `a plain consumer manager gets the constraint check it would get installed directly`() {
        val outcome = call(AcceptAll)

        assertThat(outcome.isFailure).isTrue()
        assertThat(outcome.exceptionOrNull()!!.message).contains("algorithm constraints")
    }

    @Test
    fun `an extended consumer manager is taken at its word, as JSSE takes it`() {
        // The control: the server and handshake are fine under these
        // constraints, so the refusal above is the chain check and nothing else.
        assertThat(call(AcceptAllExtended).getOrThrow()).isEqualTo(200)
    }
}
