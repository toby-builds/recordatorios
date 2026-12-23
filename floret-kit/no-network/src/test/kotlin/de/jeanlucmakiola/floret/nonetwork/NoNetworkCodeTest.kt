package de.jeanlucmakiola.floret.nonetwork

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class NoNetworkCodeTest {

    @TempDir
    lateinit var dir: File

    private fun source(path: String, text: String) = File(dir, path).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    private val main get() = File(dir, "main")

    @Test
    fun `the pattern catches network APIs`() {
        listOf(
            "import java.net.URL",
            "import java.net.HttpURLConnection",
            "import java.net.Socket",
            "import java.net.*",
            "val c = java.net.URL(s).openConnection()",
            "import java.nio.channels.SocketChannel",
            "import javax.net.ssl.SSLSocketFactory",
            "import okhttp3.OkHttpClient",
            "import io.ktor.client.HttpClient",
            "import retrofit2.Retrofit",
            "val a = java.net.InetAddress.getByName(host)",
            "import java.net.http.HttpClient",
            "import org.xbill.DNS.Lookup",
            "import org.chromium.net.CronetEngine",
            "import android.net.http.HttpResponseCache",
            "import org.apache.http.client.HttpClient",
            "import com.android.volley.RequestQueue",
        ).forEach { assertWithMessage(it).that(NETWORK_APIS.containsMatchIn(it)).isTrue() }
    }

    @Test
    fun `the pattern leaves look-alikes alone`() {
        listOf(
            "import java.net.URI",
            "import java.net.URLEncoder",
            "import java.net.SocketTimeoutException",
            "import java.nio.channels.FileChannel",
            "val okhttp3x = 1",
            "import android.net.Uri",
        ).forEach { assertWithMessage(it).that(NETWORK_APIS.containsMatchIn(it)).isFalse() }
    }

    @Test
    fun `the floret pattern adds the kit's network packages`() {
        listOf(
            "import de.jeanlucmakiola.floret.sync.FloretSync",
            "import de.jeanlucmakiola.floret.accounts.AccountsScreen",
            "import de.jeanlucmakiola.caldav.CalDavClient",
            "import de.jeanlucmakiola.floret.carddav.CardDavSyncer",
            "import at.bitfire.dav4jvm.DavResource",
            "import okhttp3.OkHttpClient",
        ).forEach {
            assertWithMessage(it).that(FLORET_NETWORK_APIS.containsMatchIn(it)).isTrue()
            if (!it.startsWith("import okhttp3")) assertWithMessage(it).that(NETWORK_APIS.containsMatchIn(it)).isFalse()
        }
        listOf(
            "import de.jeanlucmakiola.floret.components.GroupedRow",
            "import de.jeanlucmakiola.floret.syncfoo.X",
            "import de.jeanlucmakiola.caldavish.X",
        ).forEach { assertWithMessage(it).that(FLORET_NETWORK_APIS.containsMatchIn(it)).isFalse() }
    }

    @Test
    fun `a custom pattern replaces the default`() {
        val file = source("main/java/a/Sync.kt", "import de.jeanlucmakiola.floret.sync.FloretSync")

        assertNoNetworkCode(listOf(main))
        assertThat(findNetworkCode(listOf(main), apis = FLORET_NETWORK_APIS)).containsExactly(file.path)
    }

    @Test
    fun `clean source sets pass`() {
        source("main/java/a/A.kt", "import java.net.URI")
        source("offline/java/a/B.java", "class B {}")

        assertNoNetworkCode(listOf(main, File(dir, "offline")))
    }

    @Test
    fun `network code fails and is named`() {
        source("main/java/a/Clean.kt", "class Clean")
        val bad = source("main/java/a/Fetch.kt", "import okhttp3.OkHttpClient")

        assertThat(findNetworkCode(listOf(main))).containsExactly(bad.path)
        val error = assertThrows<AssertionError> { assertNoNetworkCode(listOf(main)) }
        assertThat(error).hasMessageThat().contains(bad.path)
    }

    @Test
    fun `only kt and java files count`() {
        source("main/res/raw/notes.txt", "okhttp3")
        source("main/java/a/Fetch.kts", "import okhttp3.OkHttpClient")

        assertNoNetworkCode(listOf(main))
    }

    @Test
    fun `an allowed directory lets its files through`() {
        source("main/java/a/sync/Fetch.kt", "import okhttp3.OkHttpClient")
        source("main/java/a/sync/deep/Push.kt", "import java.net.URL")

        assertNoNetworkCode(listOf(main), allowed = listOf("java/a/sync/"))
    }

    @Test
    fun `an allowed file lets only itself through`() {
        source("main/java/a/Fetch.kt", "import okhttp3.OkHttpClient")
        val other = source("main/java/a/Other.kt", "import okhttp3.OkHttpClient")

        assertThat(findNetworkCode(listOf(main), allowed = listOf("java/a/Fetch.kt"))).containsExactly(other.path)
    }

    @Test
    fun `an allowed entry matches whole path segments`() {
        val bad = source("main/java/a/syncing/Fetch.kt", "import okhttp3.OkHttpClient")
        source("main/java/a/sync/Fetch.kt", "import okhttp3.OkHttpClient")

        assertThat(findNetworkCode(listOf(main), allowed = listOf("java/a/sync"))).containsExactly(bad.path)
    }

    @Test
    fun `an allowed entry with no network code under it fails`() {
        source("main/java/a/sync/Clean.kt", "class Clean")

        val error = assertThrows<AssertionError> { assertNoNetworkCode(listOf(main), allowed = listOf("java/a/sync")) }
        assertThat(error).hasMessageThat().contains("java/a/sync")
    }

    @Test
    fun `a missing source set fails`() {
        source("main/java/a/A.kt", "class A")

        val error = assertThrows<AssertionError> { assertNoNetworkCode(listOf(main, File(dir, "ofline"))) }
        assertThat(error).hasMessageThat().contains("ofline")
        assertThrows<AssertionError> { assertNoNetworkCode(emptyList()) }
    }

    @Test
    fun `a blank allowed entry fails`() {
        source("main/java/a/A.kt", "class A")

        assertThrows<AssertionError> { assertNoNetworkCode(listOf(main), allowed = listOf("/")) }
    }

    @Test
    fun `kit sources fall through to floret-core`() {
        File(dir, "components/src/main").mkdirs()
        File(dir, "core-time").mkdirs()
        File(dir, "floret-core/core-time/src/main").mkdirs()

        assertThat(floretKitSources(dir, listOf("components", "core-time"))).containsExactly(
            File(dir, "components/src/main"),
            File(dir, "floret-core/core-time/src/main"),
        )
        assertThrows<AssertionError> { floretKitSources(dir, listOf("nope")) }
    }
}
