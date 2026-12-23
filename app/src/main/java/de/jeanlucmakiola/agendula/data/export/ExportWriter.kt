package de.jeanlucmakiola.agendula.data.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.domain.export.ExportDocument
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Where an export ended up, for the UI to report. */
data class ExportResult(val fileCount: Int, val taskListNames: List<String>)

/**
 * Why an export failed, as a value rather than a message: the UI is translated
 * (see `res/xml/locales_config.xml`), so the wording has to come from a string
 * resource rather than being built here.
 */
enum class ExportFailure {
    FOLDER_UNAVAILABLE,
    FOLDER_NOT_WRITABLE,
    CANNOT_CREATE_FILE,
    LOST_ACCESS,
    WRITE_FAILED,
}

/** The export could not be written. */
class ExportFailedException(
    val failure: ExportFailure,
    cause: Throwable? = null,
) : IOException(failure.name, cause)

/**
 * Writes [ExportDocument]s to a user-chosen location through the Storage Access
 * Framework.
 *
 * No storage permission anywhere: SAF hands us a `Uri` the user picked
 * themselves, which is both the modern approach and the only one that still works
 * on scoped storage. The caller owns launching `ACTION_CREATE_DOCUMENT` (for
 * [writeZip]) or `ACTION_OPEN_DOCUMENT_TREE` (for [writeToTree]) and passes the
 * result here.
 *
 * floret-kit material — the plumbing is
 * not task-domain and Calendula will want the same thing. Kept app-local for now
 * on the kit's own stated principle of not extracting until a second consumer
 * actually exists; the seam is here, so moving it later is a file move.
 */
@Singleton
class ExportWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {

    /**
     * Writes every document into [treeUri], a directory the user picked.
     *
     * A same-named file is truncated and rewritten in place rather than deleted
     * and recreated: SAF would otherwise append " (1)" and turn the folder into
     * an unusable pile of snapshots, and a delete that is not followed by a
     * successful create loses the previous export outright.
     *
     * The directory is listed once. `DocumentFile.findFile` queries the whole
     * tree per call, so looking each name up in the loop is one full
     * cross-process directory scan per list.
     */
    suspend fun writeToTree(treeUri: Uri, documents: List<ExportDocument>): ExportResult =
        withContext(io) {
            val tree = openTree(treeUri)
            runCatching {
                val existing = tree.listFiles().associateBy { it.name }

                documents.forEach { document ->
                    val file = existing[document.fileName]
                        ?: tree.createFile(MIME_ICALENDAR, document.fileName)
                        ?: throw ExportFailedException(ExportFailure.CANNOT_CREATE_FILE)
                    write(file.uri, document.content)
                }
            }.getOrElse { throw failureIn(tree, it) }
            ExportResult(documents.size, documents.map { it.fileName })
        }

    /**
     * Writes every document into a single zip at [target].
     *
     * The one-file form, for sharing or for a backup the user filed somewhere
     * themselves — one attachment rather than one per list.
     */
    suspend fun writeZip(target: Uri, documents: List<ExportDocument>): ExportResult =
        withContext(io) {
            runCatching { zipInto(target, documents) }.getOrElse { throw asExportFailure(it) }
            ExportResult(documents.size, documents.map { it.fileName })
        }

    /**
     * Writes every document into a new zip inside [treeUri], under the [name]
     * it picks given the folder's names, then deletes the files [prune] picks
     * from those names and the one written (best effort: a file that will not
     * go is left, and the write still counts). Only a file the folder held
     * before the write can be pruned.
     *
     * Where the provider can rename, the zip is written under its [partialName]
     * and renamed once complete, so a run that fails — or a process killed
     * mid-write — never leaves a truncated file under a finished name.
     * Elsewhere it is written under its name directly.
     */
    suspend fun writeZipToTree(
        treeUri: Uri,
        documents: List<ExportDocument>,
        name: (taken: Set<String>) -> String,
        partialName: (String) -> String,
        prune: (names: Set<String>, written: String) -> Collection<String> = { _, _ -> emptyList() },
    ): ExportResult = withContext(io) {
        val tree = openTree(treeUri)
        val (children, written) = runCatching {
            val children = childDocuments(treeUri)
            val fileName = name(children.keys)
            check(fileName !in children) { "The name picked is taken" }
            children to writeViaPartial(tree, fileName, partialName(fileName), documents)
        }.getOrElse { throw failureIn(tree, it) }
        prune(children.keys + written, written).forEach { pruned ->
            val uri = children[pruned] ?: return@forEach
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        }
        ExportResult(documents.size, documents.map { it.fileName })
    }

    /** Writes the zip as [writeZipToTree] describes and returns the name the provider gave it. */
    private fun writeViaPartial(
        tree: DocumentFile,
        fileName: String,
        partialName: String,
        documents: List<ExportDocument>,
    ): String {
        val partial = tree.createFile(MIME_PARTIAL, partialName)
        if (partial == null || !partial.supportsRename()) {
            partial?.let { runCatching { it.delete() } }
            return createAndZip(tree, MIME_ZIP, fileName, documents).name ?: fileName
        }
        zipOrDelete(partial, documents)
        if (!runCatching { partial.renameTo(fileName) }.getOrDefault(false)) {
            runCatching { partial.delete() }
            return createAndZip(tree, MIME_ZIP, fileName, documents).name ?: fileName
        }
        return partial.name ?: fileName
    }

    private fun DocumentFile.supportsRename(): Boolean = runCatching {
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)
            ?.use { cursor ->
                cursor.moveToFirst() &&
                    cursor.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_RENAME != 0
            } ?: false
    }.getOrDefault(false)

    private fun createAndZip(
        tree: DocumentFile,
        mime: String,
        name: String,
        documents: List<ExportDocument>,
    ): DocumentFile {
        val file = tree.createFile(mime, name) ?: throw ExportFailedException(ExportFailure.CANNOT_CREATE_FILE)
        zipOrDelete(file, documents)
        return file
    }

    private fun zipOrDelete(file: DocumentFile, documents: List<ExportDocument>) {
        try {
            zipInto(file.uri, documents)
        } catch (error: Exception) {
            runCatching { file.delete() }
            throw error
        }
    }

    /** The folder's files by name, in one provider query rather than one per file. */
    private fun childDocuments(treeUri: Uri): Map<String, Uri> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        return context.contentResolver.query(children, projection, null, null, null)?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1) ?: continue
                    put(name, DocumentsContract.buildDocumentUriUsingTree(treeUri, cursor.getString(0)))
                }
            }
        }.orEmpty()
    }

    /** [treeUri]'s folder; one that names no tree is as unavailable as a folder that is gone. */
    private fun openTree(treeUri: Uri): DocumentFile {
        val tree = try {
            DocumentFile.fromTreeUri(context, treeUri)
        } catch (e: IllegalArgumentException) {
            throw ExportFailedException(ExportFailure.FOLDER_UNAVAILABLE, e)
        }
        return tree ?: throw ExportFailedException(ExportFailure.FOLDER_UNAVAILABLE)
    }

    /**
     * [cause], a write into [tree] that failed, told apart by asking the folder
     * only now: some providers answer no query on the folder itself yet take its
     * files. An unmounted volume or a dead provider answers none.
     */
    private fun failureIn(tree: DocumentFile, cause: Throwable): Throwable {
        val failure = asExportFailure(cause)
        // A revoked grant answers no query either, and stays lost access.
        val exists = tree.exists()
        return when {
            exists && !tree.canWrite() -> ExportFailedException(ExportFailure.FOLDER_NOT_WRITABLE, cause)
            failure is ExportFailedException && failure.failure == ExportFailure.LOST_ACCESS -> failure
            !exists -> ExportFailedException(ExportFailure.FOLDER_UNAVAILABLE, cause)
            else -> failure
        }
    }

    private fun zipInto(target: Uri, documents: List<ExportDocument>) {
        context.contentResolver.openOutputStream(target, "wt")?.use { raw ->
            ZipOutputStream(raw.buffered()).use { zip ->
                documents.forEach { document ->
                    zip.putNextEntry(ZipEntry(document.fileName))
                    zip.write(document.content)
                    zip.closeEntry()
                }
            }
        } ?: throw ExportFailedException(ExportFailure.WRITE_FAILED)
    }

    private fun write(target: Uri, bytes: ByteArray) {
        runCatching {
            // "wt" truncates. Without it a shorter export leaves the tail of the
            // previous, longer one behind and produces a corrupt file.
            context.contentResolver.openOutputStream(target, "wt")?.use { it.write(bytes) }
                ?: throw ExportFailedException(ExportFailure.WRITE_FAILED)
        }.getOrElse { throw asExportFailure(it) }
    }

    private fun asExportFailure(cause: Throwable): Throwable = when (cause) {
        is ExportFailedException -> cause
        // A SAF grant can be revoked between the picker and the write (the volume
        // was unmounted, the provider's process died, the user cleared the grant).
        is SecurityException -> ExportFailedException(ExportFailure.LOST_ACCESS, cause)
        is IOException -> ExportFailedException(ExportFailure.WRITE_FAILED, cause)
        else -> cause
    }

    private companion object {
        const val MIME_ICALENDAR = "text/calendar"
        const val MIME_ZIP = "application/zip"

        // Not a zip MIME type, so the provider keeps the suffix rather than adding ".zip".
        const val MIME_PARTIAL = "application/octet-stream"
    }
}
