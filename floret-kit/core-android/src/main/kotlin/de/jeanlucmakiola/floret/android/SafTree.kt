package de.jeanlucmakiola.floret.android

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.IOException

/**
 * The files directly inside a SAF tree, by display name. A cloud provider may
 * still be loading ([complete] false), so a name missing from [files] isn't
 * proof the file is gone.
 */
data class TreeListing(val files: Map<String, Uri>, val complete: Boolean)

/** The files in the persisted SAF [tree], in one provider query. Throws when it can't be listed. */
fun ContentResolver.listTreeFiles(tree: Uri): TreeListing {
    val treeId = DocumentsContract.getTreeDocumentId(tree)
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId)
    val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    val cursor = query(children, columns, null, null, null) ?: throw IOException("Folder can't be listed")
    return cursor.use { c ->
        val files = buildMap {
            while (c.moveToNext()) {
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = c.getString(1) ?: continue
                put(name, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
            }
        }
        TreeListing(files, complete = !c.extras.getBoolean(DocumentsContract.EXTRA_LOADING, false))
    }
}

/**
 * Write [bytes] to the file [name] in [tree], replacing (truncating) it when
 * [listing] has one, else creating it. Returns the name the file ended up with,
 * as a provider may de-duplicate it. A file created here is removed again if
 * the write fails. Throws on failure.
 */
fun ContentResolver.writeTreeFile(
    tree: Uri,
    listing: TreeListing,
    name: String,
    mimeType: String,
    bytes: ByteArray,
): String {
    listing.files[name]?.let { uri ->
        // "wt": plain "w" doesn't truncate on every provider.
        writeBytes(uri, bytes, mode = "wt")
        return name
    }
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val uri = DocumentsContract.createDocument(this, parent, mimeType, name)
        ?: throw IOException("Could not create a file in the folder")
    try {
        writeBytes(uri, bytes, mode = "w")
    } catch (e: Exception) {
        runCatching { DocumentsContract.deleteDocument(this, uri) }
        throw e
    }
    return query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        ?: name
}

/** Delete the files [names] of [listing]; returns the ones that didn't go, or weren't listed. */
fun ContentResolver.deleteTreeFiles(listing: TreeListing, names: Collection<String>): Set<String> =
    names.filterTo(mutableSetOf()) { name ->
        val uri = listing.files[name] ?: return@filterTo true
        !runCatching { DocumentsContract.deleteDocument(this, uri) }.getOrDefault(false)
    }

private fun ContentResolver.writeBytes(uri: Uri, bytes: ByteArray, mode: String) {
    openOutputStream(uri, mode)?.use { it.write(bytes) }
        ?: throw IOException("Could not open the file for writing")
}
