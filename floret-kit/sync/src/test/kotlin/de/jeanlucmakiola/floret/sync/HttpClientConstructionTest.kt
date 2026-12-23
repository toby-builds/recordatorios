package de.jeanlucmakiola.floret.sync

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.File

/**
 * An app may permit cleartext app-wide, and the per-account opt-in is enforced
 * only by the clients `CalDavHttp` builds. Any HTTP client built elsewhere would
 * speak plain http without asking.
 */
class HttpClientConstructionTest {

    private val forbidden = listOf(
        "OkHttpClient()",
        "OkHttpClient.Builder()",
        "HttpURLConnection",
        "HttpsURLConnection",
        ".openConnection(",
        ".openStream(",
    )

    @Test
    fun `every HTTP client is built through CalDavHttp`() {
        val roots = listOf(File("src/main"), File("../accounts/src/main"))
        assertThat(roots.all { it.isDirectory }).isTrue()

        val offenders = roots
            .flatMap { root -> root.walk().filter { it.isFile && it.extension in setOf("kt", "java") }.toList() }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    forbidden.firstOrNull { it in line }?.let { "${file.path}:${index + 1}: $it" }
                }
            }

        assertThat(offenders).isEmpty()
    }
}
