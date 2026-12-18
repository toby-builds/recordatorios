package de.jeanlucmakiola.floret.android

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException

/** A document was bigger than the reader was willing to hold. */
class DocumentTooLargeException(val maxBytes: Int) : IOException("document exceeds $maxBytes bytes")

/**
 * The whole content of the single SAF document [uri] (an `ACTION_OPEN_DOCUMENT`
 * pick), stopping with [DocumentTooLargeException] past [maxBytes] rather than
 * reading an arbitrary file into memory. Blocking; throws [IOException] when it
 * can't be opened, or [SecurityException] without a grant for [uri].
 */
fun ContentResolver.readDocumentBytes(uri: Uri, maxBytes: Int): ByteArray {
    val stream = openInputStream(uri) ?: throw IOException("Could not open the file for reading")
    return stream.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > maxBytes) throw DocumentTooLargeException(maxBytes)
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    }
}

/**
 * Replace the content of the single SAF document [uri] (an
 * `ACTION_CREATE_DOCUMENT` pick) with [bytes]. With [truncate] it opens with
 * `"wt"`, as plain `"w"` doesn't truncate on every provider, and falls back to
 * `"w"` where a provider refuses `"wt"`; a freshly created, empty document
 * can skip that with `truncate = false`. Blocking; throws [IOException] on failure.
 */
fun ContentResolver.writeDocumentBytes(uri: Uri, bytes: ByteArray, truncate: Boolean = true) {
    val stream = if (!truncate) {
        openOutputStream(uri, "w")
    } else {
        try {
            openOutputStream(uri, "wt")
        } catch (e: Exception) {
            if (e !is IllegalArgumentException && e !is FileNotFoundException && e !is UnsupportedOperationException) throw e
            try {
                openOutputStream(uri, "w")
            } catch (fallback: Exception) {
                fallback.addSuppressed(e)
                throw fallback
            }
        }
    }
    stream?.use { it.write(bytes) } ?: throw IOException("Could not open the file for writing")
}
