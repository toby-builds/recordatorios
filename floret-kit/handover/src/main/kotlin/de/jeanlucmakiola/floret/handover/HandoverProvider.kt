package de.jeanlucmakiola.floret.handover

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.runBlocking
import java.io.FileNotFoundException
import kotlin.concurrent.thread

/**
 * Serves this edition's handover to the other one as one read-only stream at
 * `content://<applicationId>.handover/settings`. The app subclasses it,
 * declares it in its manifest at that authority guarded by a
 * `protectionLevel="signature"` permission, and asks for the sibling's
 * permission in turn (see the module README). On top of the permission, only
 * [siblingApplicationId] gets an answer.
 */
abstract class HandoverProvider : ContentProvider() {

    /** The other edition's application id. */
    protected abstract val siblingApplicationId: String

    /** The encoded handover, usually [HandoverFormat.encode]. Runs off the main thread. */
    protected abstract suspend fun export(): String

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkRequest(mode, uri.pathSegments, callingPackage, siblingApplicationId)
        val (read, write) = ParcelFileDescriptor.createReliablePipe()
        thread(name = TAG) {
            try {
                val bytes = runBlocking { export() }.toByteArray(Charsets.UTF_8)
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(bytes) }
            } catch (e: Exception) {
                Log.w(TAG, "Settings could not be handed over", e)
                runCatching { write.closeWithError(e.message ?: "Export failed") }
            }
        }
        return read
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        /** Only a read of [PATH], and only by the sibling. */
        internal fun checkRequest(mode: String, path: List<String>, caller: String?, sibling: String) {
            if (mode != "r" || path != listOf(PATH)) throw FileNotFoundException(path.joinToString("/"))
            if (caller != sibling) throw SecurityException("Not the other edition")
        }

        private const val TAG = "Handover"
        const val AUTHORITY_SUFFIX = ".handover"
        const val PATH = "settings"

        /** Where the edition [applicationId] serves its handover. */
        fun uri(applicationId: String): Uri = Uri.parse("content://$applicationId$AUTHORITY_SUFFIX/$PATH")
    }
}
