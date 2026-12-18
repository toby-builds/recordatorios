package de.jeanlucmakiola.floret.crash

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.util.Locale

/**
 * The issue title and body are posted to the tracker, not shown in the app, so
 * they must stay English whatever language the device is in — a crash from a
 * French phone once filed a French issue. Pinning them as plain text (rather
 * than string resources) is what guarantees it; these tests hold that line.
 */
class IssueBodyTest {

    @Test
    fun `body is English regardless of the device locale`() {
        val body = withLocale(Locale.FRANCE) { buildIssueBody("Calendula", "boom") }
        assertThat(body).contains("Thanks for reporting a crash in Calendula.")
        assertThat(body).contains("### What happened")
        assertThat(body).contains("### Crash report")
        assertThat(ISSUE_TITLE).isEqualTo("Crash report")
    }

    @Test
    fun `a short report rides along in a fenced block`() {
        val body = buildIssueBody("Agendula", "stack trace here")
        assertThat(body).contains("```\nstack trace here\n```")
    }

    @Test
    fun `an over-long report is replaced by the clipboard placeholder`() {
        val body = buildIssueBody("Clockula", "x".repeat(7_000))
        assertThat(body).doesNotContain("xxxx")
        assertThat(body).contains("paste it from your clipboard here")
    }

    private fun <T> withLocale(locale: Locale, block: () -> T): T {
        val previous = Locale.getDefault()
        Locale.setDefault(locale)
        return try {
            block()
        } finally {
            Locale.setDefault(previous)
        }
    }
}
