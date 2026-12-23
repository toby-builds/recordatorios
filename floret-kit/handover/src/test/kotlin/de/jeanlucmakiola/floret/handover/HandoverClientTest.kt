package de.jeanlucmakiola.floret.handover

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.android.DocumentTooLargeException
import de.jeanlucmakiola.floret.backup.BackupProblem
import de.jeanlucmakiola.floret.backup.BackupResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

class HandoverClientTest {

    private val format = HandoverFormat("app-handover")
    private val payload = format.encode(Handover("settings", listOf(WidgetPreset("agenda", mapOf("k" to 1)))))

    @Test
    fun `a readable handover is applied`() = runTest {
        var applied: Handover? = null

        val result = takeOverFrom(format, read = { payload }) { handover ->
            applied = handover
            BackupResult.Success("ok")
        }

        assertThat(result).isEqualTo(HandoverResult.Success("ok"))
        assertThat(applied?.widgets?.single()?.kind).isEqualTo("agenda")
    }

    @Test
    fun `another signing key is refused`() = runTest {
        val result = takeOverFrom<Unit>(format, read = { throw SecurityException("no") }) { error("not applied") }

        assertThat(result).isEqualTo(HandoverResult.Refused)
    }

    @Test
    fun `no answer, a foreign payload, or one that does not apply is unavailable`() = runTest {
        val unreadable = takeOverFrom<Unit>(format, read = { throw IOException("gone") }) { error("not applied") }
        val foreign = takeOverFrom<Unit>(HandoverFormat("other"), read = { payload }) { error("not applied") }
        val rejected = takeOverFrom<Unit>(format, read = { payload }) {
            BackupResult.Failure(BackupProblem.NEWER_VERSION, "newer")
        }
        val thrown = takeOverFrom<Unit>(format, read = { payload }) { throw IllegalStateException("boom") }

        assertThat(listOf(unreadable, foreign, rejected, thrown)).containsExactly(
            HandoverResult.Unavailable,
            HandoverResult.Unavailable,
            HandoverResult.Unavailable,
            HandoverResult.Unavailable,
        )
    }

    @Test
    fun `a file says why it failed`() = runTest {
        val tooLarge = importFrom<String, Unit>(read = { throw DocumentTooLargeException(1) }) { error("not imported") }
        val unreadable = importFrom<String, Unit>(read = { throw IOException("x") }) { error("not imported") }
        val invalid = importFrom<String, Unit>(read = { "x" }) { BackupResult.Failure(BackupProblem.NOT_A_BACKUP, "no") }
        val thrown = importFrom<String, Unit>(read = { "x" }) { throw IllegalStateException("boom") }
        val imported = importFrom(read = { "x" }) { text -> BackupResult.Success(text.length) }

        assertThat(tooLarge).isEqualTo(HandoverResult.Failed(BackupProblem.TOO_LARGE))
        assertThat(unreadable).isEqualTo(HandoverResult.Failed(BackupProblem.UNREADABLE))
        assertThat(invalid).isEqualTo(HandoverResult.Failed(BackupProblem.NOT_A_BACKUP))
        assertThat(thrown).isEqualTo(HandoverResult.Failed(BackupProblem.NOT_APPLIED))
        assertThat(imported).isEqualTo(HandoverResult.Success(1))
    }

    @Test
    fun `cancellation is not swallowed`() = runTest {
        assertThrows<CancellationException> {
            takeOverFrom<Unit>(format, read = { throw CancellationException("stop") }) { error("not applied") }
        }
        assertThrows<CancellationException> {
            importFrom<String, Unit>(read = { "x" }) { throw CancellationException("stop") }
        }
    }
}
