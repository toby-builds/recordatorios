package de.jeanlucmakiola.floret.sync.push

import android.util.Log
import de.jeanlucmakiola.caldav.WebDavPush
import de.jeanlucmakiola.floret.sync.AccountStore
import de.jeanlucmakiola.floret.sync.SyncStore
import de.jeanlucmakiola.floret.sync.SyncTrigger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Turns a WebDAV-Push message into a sync of the account it is about. */
class PushMessageHandler(
    private val accounts: AccountStore,
    private val collections: SyncStore<*>,
    private val store: PushStore,
    private val trigger: SyncTrigger,
    private val io: CoroutineDispatcher,
) {

    /**
     * @param content the decrypted message body.
     * @param instance the UnifiedPush instance, which is the account id.
     */
    suspend fun handle(content: String, instance: String) = withContext(io) {
        val accountId = instance.toLongOrNull() ?: return@withContext
        val account = accounts.account(accountId) ?: return@withContext
        val message = WebDavPush.parse(content)

        val topic = message?.topic
        if (topic != null) {
            // Within this account: a shared calendar has one topic across accounts.
            val mine = collections.collections(accountId).associateBy { it.id }
            val collection = store.all().values
                .filter { it.support?.topic == topic }
                .firstNotNullOfOrNull { push -> mine[push.collectionId] }
            if (collection == null) {
                Log.i(TAG, "push for a topic no synced collection has")
                return@withContext
            }
            // Already at that state, e.g. our own write echoed back.
            if (message.syncToken != null && message.syncToken == collection.syncToken) return@withContext
        }
        // Without a topic (key rotation, unreadable): a sync re-reads the VAPID key.
        trigger.enqueueFromPush(account.displayName)
    }

    private companion object {
        const val TAG = "PushMessageHandler"
    }
}
