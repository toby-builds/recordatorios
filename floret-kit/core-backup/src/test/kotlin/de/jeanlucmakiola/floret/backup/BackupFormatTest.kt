package de.jeanlucmakiola.floret.backup

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class BackupFormatTest {

    private val format = BackupFormat(name = "app-settings", version = 2)

    private fun failure(text: String) = format.decode(text) as BackupResult.Failure

    @Test
    fun `a document round-trips with its sections`() {
        val document = BackupDocument(
            version = 2,
            exportedAtMillis = 1_700_000_000_000,
            appVersion = "1.2.3",
            body = buildJsonObject { put("settings", buildJsonObject { put("a", JsonPrimitive(1)) }) },
        )

        val decoded = format.decode(format.encode(document))

        assertThat(decoded).isEqualTo(BackupResult.Success(document))
    }

    @Test
    fun `an older supported version still decodes`() {
        val text = """{"format":"app-settings","version":1,"exportedAt":5}"""

        val decoded = format.decode(text) as BackupResult.Success

        assertThat(decoded.value.version).isEqualTo(1)
        assertThat(decoded.value.appVersion).isNull()
    }

    @Test
    fun `a byte-order mark and a null app version are tolerated`() {
        val decoded = format.decode("\uFEFF" + """{"format":"app-settings","version":1,"exportedAt":5,"appVersion":null}""")

        assertThat((decoded as BackupResult.Success).value.appVersion).isNull()
    }

    @Test
    fun `a newer version is refused as newer`() {
        val result = failure("""{"format":"app-settings","version":3,"exportedAt":5}""")

        assertThat(result.problem).isEqualTo(BackupProblem.NEWER_VERSION)
    }

    @Test
    fun `a version below the minimum is invalid`() {
        val strict = BackupFormat(name = "app-settings", version = 3, minVersion = 2)

        val result = strict.decode("""{"format":"app-settings","version":1,"exportedAt":5}""") as BackupResult.Failure

        assertThat(result.problem).isEqualTo(BackupProblem.INVALID_DATA)
    }

    @Test
    fun `another app's format is not a backup`() {
        assertThat(failure("""{"format":"other","version":1,"exportedAt":5}""").problem)
            .isEqualTo(BackupProblem.NOT_A_BACKUP)
    }

    @Test
    fun `text that is not json is not a backup`() {
        assertThat(failure("BEGIN:VCALENDAR").problem).isEqualTo(BackupProblem.NOT_A_BACKUP)
        assertThat(failure("[1,2]").problem).isEqualTo(BackupProblem.NOT_A_BACKUP)
    }

    @Test
    fun `a quoted version is malformed`() {
        assertThat(failure("""{"format":"app-settings","version":"1","exportedAt":5}""").problem)
            .isEqualTo(BackupProblem.INVALID_DATA)
    }

    @Test
    fun `a missing export time is malformed`() {
        assertThat(failure("""{"format":"app-settings","version":1}""").problem)
            .isEqualTo(BackupProblem.INVALID_DATA)
    }

    @Test
    fun `an oversized document is refused before parsing`() {
        val tiny = BackupFormat(name = "app-settings", version = 1, maxChars = 10)

        val result = tiny.decode("""{"format":"app-settings"}""") as BackupResult.Failure

        assertThat(result.problem).isEqualTo(BackupProblem.TOO_LARGE)
    }

    @Test
    fun `a body may not shadow the envelope`() {
        val document = BackupDocument(1, 0, body = buildJsonObject { put("version", JsonPrimitive(9)) })

        assertThrows<IllegalArgumentException> { format.encode(document) }
    }

    @Test
    fun `an app's own parse is checked by the same envelope rules`() {
        assertThat(format.checkEnvelope("app-settings", 2)).isNull()
        assertThat(format.checkEnvelope("other", 1)?.problem).isEqualTo(BackupProblem.NOT_A_BACKUP)
        assertThat(format.checkEnvelope("app-settings", 3)?.problem).isEqualTo(BackupProblem.NEWER_VERSION)
        assertThat(format.checkEnvelope("app-settings", 0)?.problem).isEqualTo(BackupProblem.INVALID_DATA)
        assertThat(format.prepare("\uFEFF{}")).isEqualTo(BackupResult.Success("{}"))
    }

    @Test
    fun `readBackup keeps the problem a rejection names`() {
        val result = readBackup<Int> { invalidBackup("x: huge", BackupProblem.TOO_LARGE) }

        assertThat(result).isEqualTo(BackupResult.Failure(BackupProblem.TOO_LARGE, "x: huge"))
    }

    @Test
    fun `readBackup turns a rejected field into invalid data`() {
        val result = readBackup<Int> { invalidBackup("x: bad") }

        assertThat(result).isEqualTo(BackupResult.Failure(BackupProblem.INVALID_DATA, "x: bad"))
    }
}
