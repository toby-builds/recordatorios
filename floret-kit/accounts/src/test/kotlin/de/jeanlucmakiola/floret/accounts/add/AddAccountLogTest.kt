package de.jeanlucmakiola.floret.accounts.add

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AddAccountLogTest {

    @Test
    fun `a URL is cut to its scheme and host`() {
        val redacted = AddAccountLog.redact(
            "Failed to connect to https://user:secret@cloud.example.com:8443/login/v2/flow/abc123token?x=1",
        )
        assertThat(redacted).isEqualTo("Failed to connect to https://cloud.example.com")
    }

    @Test
    fun `a status line is kept as it is`() {
        assertThat(AddAccountLog.redact("unexpected HTTP 500")).isEqualTo("unexpected HTTP 500")
    }

    @Test
    fun `the JSON a parser choked on is dropped`() {
        val redacted = AddAccountLog.redact(
            "Unexpected JSON token at offset 80: Expected end of the object. " +
                "JSON input: {\"loginName\":\"alice\",\"appPassword\":\"hunter2",
        )
        assertThat(redacted).isEqualTo("Unexpected JSON token at offset 80: Expected end of the object.")
        assertThat(redacted).doesNotContain("hunter2")
    }

    @Test
    fun `an email address keeps only its domain`() {
        assertThat(AddAccountLog.redact("no candidates for \"alice@example.com\""))
            .isEqualTo("no candidates for \"…@example.com\"")
        assertThat(AddAccountLog.redact("alice@nextcloud")).isEqualTo("…@nextcloud")
    }

    @Test
    fun `a long detail is capped`() {
        assertThat(AddAccountLog.redact("x".repeat(1_000))).hasLength(300)
    }
}
