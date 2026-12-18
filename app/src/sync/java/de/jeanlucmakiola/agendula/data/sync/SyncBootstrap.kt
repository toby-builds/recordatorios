package de.jeanlucmakiola.agendula.data.sync

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * The sync flavor's process entry point. A content provider runs before the
 * first screen, which is early enough that a task created on the server is in
 * the store by the time the list is drawn, and late enough that Hilt is ready.
 */
class SyncBootstrap : ContentProvider() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SyncEntryPoint {
        fun sync(): RecordatoriosSync
    }

    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        runCatching { EntryPointAccessors.fromApplication(app, SyncEntryPoint::class.java).sync().start() }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
