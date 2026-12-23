package de.jeanlucmakiola.floret.accounts.add

import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Why a sign-in or discovery failed, for logcat.
 *
 * ⚠️ The details are the server's and the HTTP stack's own words, which can
 * carry full URLs (a login flow's URL holds its token), the address the user
 * typed, or an excerpt of a JSON body that held an app password. [redact] keeps
 * the host and the error and drops the rest.
 */
internal object AddAccountLog {
    private const val TAG = "FloretAddAccount"
    private const val MAX_LENGTH = 300

    private val url = Regex("""\bhttps?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val email = Regex("""[^\s"'<>@/:]+@(?=[A-Za-z0-9-])""")

    fun failure(what: String, host: String?, detail: String) {
        Log.w(TAG, "$what (${host ?: "unknown host"}): ${redact(detail)}")
    }

    internal fun redact(detail: String): String {
        // kotlinx.serialization appends the input it choked on.
        val head = detail.substringBefore("JSON input:").trim()
        val hosts = url.replace(head) { match ->
            match.value.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}" } ?: "<url>"
        }
        return email.replace(hosts, "…@").take(MAX_LENGTH)
    }
}
