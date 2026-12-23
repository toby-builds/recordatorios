package de.jeanlucmakiola.floret.sync.push

import android.util.Log
import de.jeanlucmakiola.floret.sync.floretSync
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/**
 * Where the UnifiedPush distributor reaches us; the instance is the account id.
 * Work runs in the application scope, since the connector unbinds after a second.
 *
 * For an app with [de.jeanlucmakiola.floret.sync.SyncConfig.push] on: it declares a
 * subclass in its manifest with the connector's `PUSH_EVENT` intent filter.
 */
abstract class SyncPushService : PushService() {

    private val sync get() = applicationContext.floretSync

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val accountId = instance.toLongOrNull() ?: return
        sync.scope.launch { runCatching { sync.push?.onNewEndpoint(accountId, endpoint) }.onFailure(::log) }
    }

    override fun onMessage(message: PushMessage, instance: String) {
        // Encryption is mandatory in the draft.
        if (!message.decrypted) {
            Log.w(TAG, "dropped a push message that did not decrypt")
            return
        }
        val content = message.content.toString(Charsets.UTF_8)
        sync.scope.launch { runCatching { sync.pushMessages?.handle(content, instance) }.onFailure(::log) }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.w(TAG, "distributor refused registration for $instance: $reason")
        // A transient failure leaves the last endpoint valid; the next renewal retries.
        if (reason == FailedReason.NETWORK || reason == FailedReason.INTERNAL_ERROR) return
        val accountId = instance.toLongOrNull() ?: return
        sync.scope.launch { runCatching { sync.push?.onUnregistered(accountId) }.onFailure(::log) }
    }

    override fun onUnregistered(instance: String) {
        val accountId = instance.toLongOrNull() ?: return
        sync.scope.launch { runCatching { sync.push?.onUnregistered(accountId) }.onFailure(::log) }
    }

    private fun log(error: Throwable) = Log.w(TAG, "push handling failed", error)

    private companion object {
        const val TAG = "SyncPushService"
    }
}
