package de.jeanlucmakiola.floret.sync

import de.jeanlucmakiola.caldav.CalDavDiscovery
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.ServerTrust
import de.jeanlucmakiola.floret.accounts.AccountCreator
import de.jeanlucmakiola.floret.accounts.AccountCreator.Outcome
import de.jeanlucmakiola.floret.accounts.CalDavGateway
import de.jeanlucmakiola.floret.accounts.RemoteCollections
import de.jeanlucmakiola.floret.sync.push.PushRegistrar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException

/**
 * Turns a finished sign-in into an account that exists in all three places it
 * has to: the [AccountStore], the encrypted credential, and the system-visible
 * `AccountManager` entry. And takes it apart again.
 *
 * The order matters. The stored account comes first because its id keys the
 * credential, and the system account comes last because it is the one thing a
 * user can see — an entry in Settings for an account whose credential failed to
 * store would be a sync that silently never works.
 */
class SyncAccounts(
    private val accounts: AccountStore,
    private val store: SyncStore<*>,
    private val credentials: CredentialStore,
    private val systemAccounts: SystemAccounts,
    private val syncTrigger: SyncTrigger,
    private val cadence: SyncCadenceStore,
    private val accountState: AccountStateStore,
    private val quarantine: QuarantineStore,
    private val notices: SyncNoticeStore,
    private val collectionSupport: CollectionSupportStore,
    private val serverTrust: ServerTrustStore,
    private val gateway: CalDavGateway,
    private val availability: SyncAvailability,
    private val settings: SyncSettings,
    private val push: PushRegistrar?,
    private val io: CoroutineDispatcher,
) : AccountCreator {

    private suspend fun syncInterval(): Int = settings.syncIntervalMinutes.first()

    /**
     * Creates an account and the collections the user chose.
     *
     * [selected] is a subset of what discovery found; a collection the user did
     * not tick is simply not attached, and can be added later without touching
     * anything else.
     */
    override suspend fun create(
        displayName: String,
        username: String,
        appPassword: String,
        found: CalDavDiscovery.Outcome.Found,
        selected: Set<CollectionInfo>,
        reauthenticating: Long?,
        trust: ServerTrust,
    ): Outcome = withContext(io) {
        if (!availability.accountsUsable()) return@withContext Outcome.Unavailable
        // "Sign in again" names its account, so a login name the server spells
        // differently from last time still lands on it rather than beside it.
        // Only on the same server: anything else is a different account.
        val target = reauthenticating?.let { accounts.account(it) }
        if (target != null && sameServer(target, found)) {
            return@withContext reauthenticate(target, target.displayName, username, appPassword, found, selected, trust)
        }
        // Both stores, not just one. Nothing makes the display name unique and
        // nothing prunes the store when the system account disappears, so
        // "removed from system Settings, re-added here" would otherwise leave a
        // second account and a duplicate of every collection.
        val systemAccount = systemAccounts.find(displayName)
        val existing = accounts.all().firstOrNull { it.displayName == displayName }

        // ⚠️ Re-authentication, not a duplicate. An account stopped by a 401 has
        // no other way back: `create` is the only path that writes a credential,
        // and refusing it here left the user with "that account is already set
        // up" and no option but to remove the account — discarding the choice to
        // keep its collections attached. Narrow on purpose: a *healthy* account of
        // the same name is still a duplicate, so this can never silently
        // overwrite a working credential.
        if (existing != null && accountState.needsSignIn(existing.id)) {
            return@withContext reauthenticate(existing, displayName, username, appPassword, found, selected, trust)
        }

        if (existing != null) return@withContext Outcome.AlreadyExists

        // ⚠️ In the system, not in the store: an orphan, not a duplicate.
        // `remove()` ignores whether the AccountManager entry actually went (and
        // `find` returns null while the device is locked), so this state is
        // reachable — and refusing here left the user with an account that cannot
        // be removed from inside the app at all, since the accounts screen is
        // driven off the store. Clearing it up is kinder than refusing for ever.
        systemAccount?.let { systemAccounts.remove(it) }

        // ⚠️ Uncancellable as a whole. The account, its collections, the
        // credential and the system entry are four stores that cannot share a
        // transaction, and the caller is a viewModelScope tied to the Settings
        // destination — a back gesture during "Adding the account" would
        // otherwise leave the account and its collections with no credential and
        // no system account: the rollback never runs, `needsSignIn` is false so
        // re-auth will not fire, and every retry answers AlreadyExists.
        // `remove()` documents the same hazard.
        withContext(NonCancellable) {
            val accountId = accounts.insert(
                SyncAccount(
                    displayName = displayName,
                    // Persist where a 301/308 actually put us — dav4jvm#209 exists
                    // precisely so this is knowable, and re-following the redirect
                    // on every sync is what not persisting it costs.
                    principalUrl = (found.movedTo ?: found.principal).toString(),
                    // The principal's own home set, not the first collection's URL,
                    // which may not even be from the account's own home set.
                    homeSetUrl = found.homeSets.firstOrNull()?.toString(),
                    username = username,
                ),
            )
            val inserted = try {
                store.attach(accountId, selected)
            } catch (e: Exception) {
                // Whatever it attached before failing goes with the account.
                runCatching { store.releaseAccount(accountId, deleteData = false) }
                accounts.delete(accountId)
                return@withContext Outcome.CredentialFailed(Outcome.Cause.NOT_SAVED, e.toString())
            }
            // Inside the rollback's reach: a DataStore failure here would otherwise
            // leave the account with no credential, the hazard the comment above names.
            if (!saveTrust(accountId, trust)) {
                rollback(accountId, inserted)
                return@withContext Outcome.CredentialFailed(
                    Outcome.Cause.NOT_SAVED,
                    "the server trust could not be stored",
                )
            }

            if (!credentials.put(accountId, appPassword)) {
                // Never leave a half-made account behind: without a credential it
                // would sit in Settings failing to sync with nothing to explain it.
                rollback(accountId, inserted)
                return@withContext Outcome.CredentialFailed(
                    Outcome.Cause.KEYSTORE_REFUSED,
                    "the device keystore would not store the password",
                )
            }

            if (!systemAccounts.add(displayName, accountId)) {
                credentials.clear(accountId)
                rollback(accountId, inserted)
                return@withContext Outcome.AlreadyExists
            }

            // On the schedule from the moment it exists, and syncing immediately —
            // an account that shows up empty until the first periodic window looks
            // broken.
            syncTrigger.schedule(displayName, syncInterval())
            syncTrigger.enqueue(displayName)

            Outcome.Created(accountId)
        }
    }

    override suspend fun trustFor(accountId: Long): ServerTrust = serverTrust.get(accountId)

    /**
     * Re-runs discovery for [accountId], so collections added on the server
     * after setup can be picked up and ones that are synced can be dropped.
     */
    suspend fun collections(accountId: Long): RemoteCollections = withContext(io) {
        if (accountState.needsSignIn(accountId)) return@withContext RemoteCollections.NeedsSignIn
        val account = accounts.account(accountId)
            ?: return@withContext RemoteCollections.Failed(null)
        val username = account.username ?: return@withContext RemoteCollections.NeedsSignIn
        val principal = account.principalUrl?.toHttpUrlOrNull()
            ?: return@withContext RemoteCollections.Failed(null)
        val password = (credentials.get(accountId) as? CredentialStore.Secret.Present)?.value
            ?: return@withContext RemoteCollections.NeedsSignIn
        val attached = store.collections(accountId).mapNotNull { it.href }.toSet()
        when (
            val outcome = gateway.discover(
                principal.toString(),
                CalDavGateway.Credentials(username, password, principal),
                serverTrust.get(accountId),
            )
        ) {
            is CalDavDiscovery.Outcome.Found -> RemoteCollections.Found(outcome.collections, attached)
            is CalDavDiscovery.Outcome.NeedsAuthentication,
            CalDavDiscovery.Outcome.Unauthenticated,
            -> RemoteCollections.NeedsSignIn
            is CalDavDiscovery.Outcome.NotCalDav -> RemoteCollections.Failed(outcome.cause)
            is CalDavDiscovery.Outcome.Failed -> RemoteCollections.Failed(outcome.cause)
            // A certificate that changed since it was trusted. The account offers
            // "Sign in again" for a certificate failure, and that flow re-asks.
            is CalDavDiscovery.Outcome.UntrustedCertificate ->
                RemoteCollections.Failed(CalDavDiscovery.Outcome.Cause.TLS)
        }
    }

    /**
     * Makes [selected] the synced subset of [offered] for [accountId].
     *
     * Newly ticked collections are attached and synced. Unticked ones that were
     * synced go the way an account removal takes its collections: kept as local
     * data when [keepUnticked], deleted from this device otherwise. Nothing is
     * deleted on the server either way.
     */
    suspend fun setSyncedCollections(
        accountId: Long,
        offered: List<CollectionInfo>,
        selected: Set<HttpUrl>,
        keepUnticked: Boolean,
    ) = withContext(io) {
        val account = accounts.account(accountId) ?: return@withContext
        withContext(NonCancellable) {
            val change = collectionChange(offered, selected, store.collections(accountId))
            store.attach(accountId, change.attach)
            val dropped = change.drop.map { it.id }.toSet()
            if (dropped.isNotEmpty()) store.detach(dropped, keepUnticked)
            runCatching { push?.forgetCollections(accountId, dropped) }
            cadence.forget(dropped)
            quarantine.forget(dropped)
            change.drop.forEach { notices.forgetCollection(accountId, it.name) }
            if (change.attach.isNotEmpty()) syncTrigger.enqueue(account.displayName, expedited = true)
        }
    }

    /**
     * Gives a quarantined resource another go: its failure count is cleared and
     * the account synced. If it fails again it is counted afresh, and the notice
     * comes back once it reaches the threshold again.
     */
    suspend fun retryQuarantined(accountId: Long, key: String) = withContext(io) {
        val account = accounts.account(accountId) ?: return@withContext
        val ids = store.collections(accountId).map { it.id }.toSet()
        quarantine.release(ids, key)
        notices.forgetQuarantined(accountId, key)
        syncTrigger.enqueue(account.displayName, expedited = true)
    }

    /**
     * Replaces the credential of an account the server had stopped accepting.
     *
     * The data stays exactly as it is — the password was the only thing that
     * went stale. Everything the user was asked for on the way here is applied
     * all the same: newly ticked collections are attached, and a moved principal
     * or a corrected username is stored. An account the user deleted in Android
     * Settings — nothing listens for `LOGIN_ACCOUNTS_CHANGED` — is registered
     * with the system again.
     */
    private suspend fun reauthenticate(
        existing: SyncAccount,
        displayName: String,
        username: String,
        appPassword: String,
        found: CalDavDiscovery.Outcome.Found,
        selected: Set<CollectionInfo>,
        trust: ServerTrust,
    ): Outcome {
        val accountId = existing.id
        if (!credentials.put(accountId, appPassword)) {
            return Outcome.CredentialFailed(
                Outcome.Cause.KEYSTORE_REFUSED,
                "the device keystore would not store the password",
            )
        }
        // Before anything else changes, so a failure leaves the account stopped
        // and the sign-in retryable rather than signed in with the old trust.
        if (!withContext(NonCancellable) { saveTrust(accountId, trust) }) {
            return Outcome.CredentialFailed(Outcome.Cause.NOT_SAVED, "the server trust could not be stored")
        }
        withContext(NonCancellable) {
            accounts.update(
                existing.copy(
                    // Where discovery just found it, which is the only way a
                    // principal that has moved can ever be corrected.
                    principalUrl = (found.movedTo ?: found.principal).toString(),
                    homeSetUrl = found.homeSets.firstOrNull()?.toString() ?: existing.homeSetUrl,
                    username = username,
                ),
            )
            // ⚠️ Ticked collections are attached; unticked ones are left alone.
            // The picker pre-ticks everything *writable*, not everything already
            // attached, so detaching what is unticked would silently stop
            // syncing a read-only share the account has synced for months —
            // over a default the user never chose.
            store.attach(accountId, selected)
            // The stored account is the account as far as the app is concerned,
            // so a missing system entry is re-registered rather than left behind.
            if (systemAccounts.find(displayName) == null) systemAccounts.add(displayName, accountId)
            accountState.setNeedsSignIn(accountId, false)
            accounts.recordSync(accountId, at = null, error = null)
            syncTrigger.schedule(displayName, syncInterval())
            syncTrigger.enqueue(displayName)
        }
        return Outcome.Created(accountId)
    }

    /**
     * Undoes a half-made account: the collections this attempt *created*, and
     * only those — one [SyncStore.attach] re-used was already on the device and
     * holds the user's data.
     */
    private suspend fun rollback(accountId: Long, inserted: List<Long>) {
        if (inserted.isNotEmpty()) store.detach(inserted.toSet(), keepData = false)
        store.releaseAccount(accountId, deleteData = false)
        accounts.delete(accountId)
        // Ids are never reused, and a later create overwrites the keys anyway.
        runCatching { serverTrust.forget(accountId) }
    }

    private suspend fun saveTrust(accountId: Long, trust: ServerTrust): Boolean =
        try {
            serverTrust.put(accountId, trust)
            true
        } catch (_: IOException) {
            false
        }

    /**
     * Puts every existing account back on the periodic schedule.
     *
     * Cheap and idempotent — `KEEP` means an already-scheduled account is left
     * exactly as it is — so calling it on app open costs nothing and repairs the
     * one case WorkManager cannot: a schedule lost to "clear app data" or to a
     * restore onto a device that never ran the account-add flow.
     */
    suspend fun rescheduleAll(intervalChanged: Boolean = false) = withContext(io) {
        val stopped = accountState.needingSignIn()
        accounts.all().forEach { account ->
            // ⚠️ A stopped account must not come back on the timer. `KEEP` only
            // keeps work that is unfinished, and CANCELLED counts as finished —
            // so rescheduling would re-enqueue the very request a 401 removed,
            // and the next app open would put a dead app password back on a
            // loop against a server that throttles by IP.
            //
            // This is also where the cancellation happens at all: the engine
            // cannot cancel from inside the worker it is running in.
            if (account.id in stopped) {
                syncTrigger.cancel(account.displayName)
            } else {
                syncTrigger.schedule(account.displayName, syncInterval(), intervalChanged)
            }
        }
    }

    /** The accounts a caller may sync right now — stopped ones excluded. */
    suspend fun syncable(): List<SyncAccount> = withContext(io) {
        val stopped = accountState.needingSignIn()
        accounts.all().filterNot { it.id in stopped }
    }

    /**
     * Removes an account and everything that keys off it.
     *
     * Its collections are **not** deleted unless [deleteLocalData]: removing an
     * account is not an instruction to destroy the data it held.
     */
    suspend fun remove(accountId: Long, displayName: String, deleteLocalData: Boolean = false) =
        withContext(io) {
            syncTrigger.cancel(displayName)
            // Before the revocation: the subscriptions can only be removed with
            // the credential that is about to stop working.
            withContext(NonCancellable) { runCatching { push?.forgetAccount(accountId) } }
            revokeAppPassword(accountId)

            // ⚠️ Uncancellable from here. Everything below is destructive and
            // spread over stores that cannot share a transaction, and the caller
            // is a viewModelScope tied to the Settings destination — the user taps
            // Remove, the screen slides away, and a couple of back gestures kill
            // the scope mid-sequence. Stopping in the middle leaves the app
            // password revoked server-side while the account survives holding it,
            // reading "sign in again" for a credential we ourselves invalidated.
            // The tail is bounded and sub-second, so finishing it is strictly
            // better than stopping anywhere inside it.
            withContext(NonCancellable) {
                // The collections may survive as local data, so their cursors must
                // not: a re-added account would otherwise inherit a "reconciled
                // recently" that was true of a different account's data.
                val ids = store.collections(accountId).map { it.id }.toSet()
                cadence.forget(ids)
                // ⚠️ And the quarantine counts, which are keyed the same way and
                // are just as global. A collection re-attached to a new account
                // would otherwise inherit them, and a resource already at
                // THRESHOLD is skipped for ever — it never succeeds, so it never
                // clears.
                quarantine.forget(ids)
                store.releaseAccount(accountId, deleteLocalData)

                accountState.setNeedsSignIn(accountId, false)
                // Keyed by account id, exactly like the flag above, and just as
                // orphaned once the account goes: ids are never reused, so
                // nothing would ever read or clear these again.
                notices.dismiss(accountId)
                collectionSupport.forget(accountId)
                serverTrust.forget(accountId)
                credentials.clear(accountId)
                accounts.delete(accountId)
                systemAccounts.find(displayName)?.let { systemAccounts.remove(it) }
            }
        }

    /**
     * Best effort, and before the credential is cleared — it is the credential.
     *
     * A failure here is never allowed to stop the removal: the user asked for the
     * account to go, and a server that is unreachable, or was never a Nextcloud,
     * is not a reason to keep it.
     */
    private suspend fun revokeAppPassword(accountId: Long) {
        val account = accounts.account(accountId) ?: return
        val username = account.username ?: return
        val origin = account.principalUrl?.toHttpUrlOrNull() ?: return
        val password = (credentials.get(accountId) as? CredentialStore.Secret.Present)?.value
            ?: return
        // ⚠️ The budget lives on the request itself, in AppPassword.revoke.
        // Wrapping this in withTimeoutOrNull only *looked* bounded: the call
        // parks on a socket read that no cancellation can break, and withContext
        // returns when its block does, so the deadline passed and we waited
        // anyway — minutes, on a multi-homed host that stalls.
        try {
            gateway.revokeAppPassword(
                CalDavGateway.Credentials(username, password, origin),
                serverTrust.get(accountId),
            )
        } catch (_: CancellationException) {
            // Deliberately swallowed. If the caller went away mid-revoke we still
            // want the removal to finish rather than stop half-done; the tail
            // below runs uncancellable for the same reason.
        }
    }

    /** What [setSyncedCollections] has to do: collections to attach, local ones to let go. */
    data class CollectionChange(
        val attach: Set<CollectionInfo>,
        val drop: List<LocalCollection>,
    )

    private fun sameServer(account: SyncAccount, found: CalDavDiscovery.Outcome.Found): Boolean {
        val stored = account.principalUrl?.toHttpUrlOrNull() ?: return true
        return stored.host.equals((found.movedTo ?: found.principal).host, ignoreCase = true)
    }

    companion object {
        /**
         * Only collections the server still offers are judged. A synced
         * collection missing from [offered] — a share revoked a minute ago, a
         * flaky listing — is not the user unticking it, and is left for sync to
         * sort out.
         */
        fun collectionChange(
            offered: List<CollectionInfo>,
            selected: Set<HttpUrl>,
            synced: List<LocalCollection>,
        ): CollectionChange {
            val syncedHrefs = synced.mapNotNull { it.href }.toSet()
            val offeredHrefs = offered.map { it.url.toString() }.toSet()
            val selectedHrefs = selected.map { it.toString() }.toSet()
            return CollectionChange(
                attach = offered.filter {
                    it.url in selected && it.url.toString() !in syncedHrefs
                }.toSet(),
                drop = synced.filter { it.href in offeredHrefs && it.href !in selectedHrefs },
            )
        }
    }
}
