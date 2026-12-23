package de.jeanlucmakiola.floret.sync

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Pushes a local edit to its account soon after it is made.
 *
 * The app calls it from its own write paths rather than from an observer of its
 * data: sync writes the same rows, and an observer cannot tell its own
 * downloads from the user's edits.
 */
class SyncOnEdit(
    private val accounts: AccountStore,
    private val store: SyncStore<*>,
    private val trigger: SyncTrigger,
    private val scope: CoroutineScope,
) {

    /** The user changed something in [collectionIds]. */
    fun onWritten(collectionIds: Set<Long>) {
        if (collectionIds.isEmpty()) return
        scope.launch {
            try {
                accounts.all()
                    .filter { account -> store.collections(account.id).any { it.id in collectionIds } }
                    .forEach { trigger.pushSoon(it.displayName) }
            } catch (e: Exception) {
                // The edit is saved either way; the schedule picks it up later.
                Log.w(TAG, "could not schedule a push", e)
            }
        }
    }

    private companion object {
        const val TAG = "SyncOnEdit"
    }
}
