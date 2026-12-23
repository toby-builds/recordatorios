package de.jeanlucmakiola.floret.handover

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import de.jeanlucmakiola.floret.android.DocumentTooLargeException
import de.jeanlucmakiola.floret.android.readDocumentBytes
import de.jeanlucmakiola.floret.backup.BackupProblem
import de.jeanlucmakiola.floret.backup.BackupResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How taking settings over from the other edition, or from a settings file, ended. */
sealed interface HandoverResult<out T> {
    /** Applied; [value] is what the app's import reported, e.g. what it had to skip. */
    data class Success<T>(val value: T) : HandoverResult<T>

    /** The other edition is signed with another key, so it won't hand its settings over. */
    data object Refused : HandoverResult<Nothing>

    /** The other edition is gone, too old, or its settings could not be put together or applied. */
    data object Unavailable : HandoverResult<Nothing>

    /** The picked file could not be read or applied. */
    data class Failed(val problem: BackupProblem) : HandoverResult<Nothing>
}

/**
 * The receiving side of a handover: finds the other edition
 * ([siblingApplicationId]) and reads its [HandoverProvider]. The app's own
 * import applies what comes; the client only maps how it went. Its manifest
 * needs the sibling under `<queries>` for [siblingLabel] to see it.
 */
class HandoverClient(
    private val context: Context,
    val siblingApplicationId: String,
    private val format: HandoverFormat,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {

    /** The other edition's name if it is installed, otherwise null. */
    suspend fun siblingLabel(): String? = withContext(io) {
        val pm = context.packageManager
        try {
            pm.getApplicationInfo(siblingApplicationId, 0).loadLabel(pm).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }

    /**
     * Reads the other edition's handover and hands it to [apply]. Anything
     * short of a success is [HandoverResult.Refused] or
     * [HandoverResult.Unavailable]: the settings-file route says why.
     */
    suspend fun <T> takeOver(apply: suspend (Handover) -> BackupResult<T>): HandoverResult<T> = withContext(io) {
        takeOverFrom(format, read = {
            context.contentResolver.readDocumentBytes(HandoverProvider.uri(siblingApplicationId), format.maxBytes)
                .toString(Charsets.UTF_8)
        }, apply)
    }

    /** The fallback where the editions don't share a key: a settings backup exported there, read up to [maxBytes]. */
    suspend fun <T> importFile(uri: Uri, maxBytes: Int, import: suspend (String) -> BackupResult<T>): HandoverResult<T> =
        importDocument(uri, maxBytes) { bytes -> import(bytes.toString(Charsets.UTF_8)) }

    /** [importFile] for a file that isn't text, such as a zip. */
    suspend fun <T> importDocument(uri: Uri, maxBytes: Int, import: suspend (ByteArray) -> BackupResult<T>): HandoverResult<T> =
        withContext(io) {
            importFrom(read = { context.contentResolver.readDocumentBytes(uri, maxBytes) }, import)
        }
}

internal suspend fun <T> takeOverFrom(
    format: HandoverFormat,
    read: () -> String,
    apply: suspend (Handover) -> BackupResult<T>,
): HandoverResult<T> {
    val text = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: SecurityException) {
        Log.w(TAG, "The other edition refused the handover", e)
        return HandoverResult.Refused
    } catch (e: Exception) {
        Log.w(TAG, "The other edition's settings could not be read", e)
        return HandoverResult.Unavailable
    }
    val handover = format.decode(text) ?: return HandoverResult.Unavailable
    return when (val result = applyCaught { apply(handover) }) {
        is HandoverResult.Success -> result
        else -> HandoverResult.Unavailable
    }
}

internal suspend fun <D, T> importFrom(read: () -> D, import: suspend (D) -> BackupResult<T>): HandoverResult<T> {
    val text = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: DocumentTooLargeException) {
        return HandoverResult.Failed(BackupProblem.TOO_LARGE)
    } catch (_: Exception) {
        return HandoverResult.Failed(BackupProblem.UNREADABLE)
    }
    return applyCaught { import(text) }
}

private suspend fun <T> applyCaught(apply: suspend () -> BackupResult<T>): HandoverResult<T> = try {
    when (val result = apply()) {
        is BackupResult.Success -> HandoverResult.Success(result.value)
        is BackupResult.Failure -> HandoverResult.Failed(result.problem)
    }
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w(TAG, "Handed-over settings could not be applied", e)
    HandoverResult.Failed(BackupProblem.NOT_APPLIED)
}

private const val TAG = "Handover"
