package de.jeanlucmakiola.floret.sync

import de.jeanlucmakiola.caldav.CalDavHttp
import de.jeanlucmakiola.caldav.CalendarCollection
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.caldav.RemoteCalendar
import de.jeanlucmakiola.floret.accounts.SyncNotice
import de.jeanlucmakiola.floret.sync.push.PushRegistrar
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.time.Clock

/**
 * Syncs one account: every collection it owns, against the one each points at.
 *
 * ⚠️ **A failed collection must not fail the account.** One revoked share, one
 * calendar the server 500s on, must not stop the other four from syncing — so
 * every collection's outcome is a [SyncReport] rather than an exception, and the
 * account's own result is the list of them.
 */
class SyncEngine(
    private val accounts: AccountStore,
    private val store: SyncStore<*>,
    private val credentials: CredentialStore,
    private val quarantine: QuarantineStore,
    private val cadence: SyncCadenceStore,
    private val accountState: AccountStateStore,
    private val notices: SyncNoticeStore,
    private val availability: SyncAvailability,
    private val push: PushRegistrar?,
    private val trust: ServerTrustStore,
    /** Names the app to the server, as the account-add flow signed in with. */
    private val userAgent: String,
    private val components: Set<CalendarComponent>,
    private val io: CoroutineDispatcher,
) {

    /** Why an account could not be synced at all, as opposed to one of its collections. */
    sealed interface Result {
        data class Synced(
            val reports: List<SyncReport>,
            /**
             * What this run destroyed or gave up on that was not already on
             * record — the caller's cue to say so out loud.
             */
            val notices: List<SyncNotice> = emptyList(),
        ) : Result

        /** The credential is gone or undecryptable: only re-authentication helps. */
        data class NeedsSignIn(val accountId: Long, val reason: String) : Result

        data class Misconfigured(val reason: String) : Result

        /** [SyncAvailability] says no: nothing reads what a sync would write, so none runs. */
        data object Paused : Result
    }

    /**
     * One run per account at a time. The one-time and the periodic worker have
     * different unique names, so WorkManager happily runs both at once — and two
     * runs downloading the same new resource insert it twice.
     */
    private val running = KeyedMutex<String>()

    suspend fun sync(accountName: String): Result = running.withLock(accountName) { syncLocked(accountName) }

    private suspend fun syncLocked(accountName: String): Result = withContext(io) {
        if (!availability.accountsUsable()) return@withContext Result.Paused
        val account = accounts.all().firstOrNull { it.displayName == accountName }
            ?: return@withContext Result.Misconfigured("no such account: $accountName")

        // ⚠️ Before anything reaches the network. A periodic request that outlives
        // the stop — or a manual trigger on a stopped account — must not spend a
        // request on a credential we already know the server rejects: Nextcloud
        // throttles then 429s per source IP, and that lands on the user's other
        // clients rather than on us.
        if (accountState.needsSignIn(account.id)) {
            return@withContext Result.NeedsSignIn(account.id, "waiting for you to sign in again")
        }

        val username = account.username
            ?: return@withContext fatal(account.id, Result.Misconfigured("account has no username"))
        val origin = account.principalUrl?.toHttpUrlOrNull()
            ?: return@withContext fatal(
                account.id,
                Result.Misconfigured("account has no principal URL"),
            )

        val password = when (val secret = credentials.get(account.id)) {
            is CredentialStore.Secret.Present -> secret.value
            CredentialStore.Secret.Absent -> {
                stopForSignIn(account.id, "no stored password")
                return@withContext Result.NeedsSignIn(account.id, "no stored password")
            }
            is CredentialStore.Secret.Unrecoverable -> {
                stopForSignIn(account.id, secret.reason)
                return@withContext Result.NeedsSignIn(account.id, secret.reason)
            }
        }

        val client = CalDavHttp.authenticated(userAgent, username, password, origin, trust.get(account.id))
        val subscriptions = push?.subscriptionsByHref(account.id).orEmpty()
        val reports = syncCollections(account) { url ->
            CalendarCollection(client, url, components, pushRegistration = subscriptions[url.toString()])
        }

        // ⚠️ Before the auth check, not after it. A 401 on one collection does
        // not un-discard an edit another collection already destroyed, and
        // returning NeedsSignIn past this point would drop the record of it.
        // Outside `syncCollections` because that is driven without a network by
        // the reconciliation tests, which have nothing to say about notices.
        val fresh = notices.record(
            accountId = account.id,
            at = Clock.System.now(),
            reports = reports,
            titles = quarantinedTitles(reports),
        )

        if (reports.any { it.authFailure }) {
            // ⚠️ Stop the account rather than let the schedule keep trying.
            // Nextcloud throttles and then 429s **per source IP**, so a timer on a
            // dead app password degrades every other Nextcloud client on the
            // user's network — and there is nothing here to retry: the fix is a
            // sign-in only the user can perform.
            stopForSignIn(account.id, "the server rejected the credentials")
            return@withContext Result.NeedsSignIn(account.id, "the server rejected the credentials")
        }

        accountState.setNeedsSignIn(account.id, false)
        // Never fails the sync: push is an optimisation on top of the schedule.
        runCatching { push?.onSynced(account, reports) }
        Result.Synced(reports, fresh)
    }

    /**
     * The local title of each quarantined resource, by href.
     *
     * ⚠️ Without it the user is told "an item has stopped syncing" over a row
     * reading `a1f9c3e2-….ics` — the opaque blob `SyncNoticeStore` refuses to
     * show for a discarded edit, and unactionable for exactly the same reason.
     * A resource we have never stored has no title to find, and its filename is
     * then genuinely all there is.
     */
    private fun quarantinedTitles(reports: List<SyncReport>): Map<String, String> =
        reports.filter { it.quarantined.isNotEmpty() }
            .flatMap { report ->
                val wanted = report.quarantined.mapTo(mutableSetOf()) { it.href }
                store.resources(report.collectionId)
                    .filter { it.href in wanted && !it.title.isNullOrBlank() }
                    .map { it.href!! to it.title!! }
            }
            .toMap()

    /**
     * Marks an account as stopped until the user signs in again, and records why.
     *
     * ⚠️ Without the record the account keeps its old `lastSyncAt`, and the
     * accounts screen goes on reporting "synced 5 minutes ago" for an account
     * whose credential can no longer be decrypted.
     *
     * ⚠️ It does **not** cancel the work, even though stopping the timer is the
     * whole point — because this runs *inside* `SyncWorker`, and one of the two
     * unique names it would cancel is the WorkSpec currently executing us.
     * WorkManager would interrupt the coroutine, so `Result.NeedsSignIn` would
     * never be returned and the adapter would see CANCELLED rather than FAILED.
     *
     * The flag does the work instead: [sync] refuses before touching the network,
     * so a firing that survives costs nothing, and `SyncAccounts.rescheduleAll`
     * cancels the schedule from outside any worker.
     */
    private suspend fun stopForSignIn(accountId: Long, reason: String) {
        accountState.setNeedsSignIn(accountId, true)
        accounts.recordSync(accountId, at = null, error = reason)
    }

    private suspend fun fatal(accountId: Long, result: Result): Result {
        val reason = when (result) {
            is Result.NeedsSignIn -> result.reason
            is Result.Misconfigured -> result.reason
            is Result.Synced, Result.Paused -> return result
        }
        accounts.recordSync(accountId, at = null, error = reason)
        return result
    }

    /** Split out from [sync] so the reconciliation can be driven without a network. */
    internal suspend fun syncCollections(
        account: SyncAccount,
        remoteFor: (HttpUrl) -> RemoteCalendar,
    ): List<SyncReport> {
        // Collections owing a DELETE first: an item moved between two of this
        // account's collections then leaves the old one before it arrives in the
        // new one, which a server that keeps UIDs unique per account needs.
        val collections = store.collections(account.id).sortedBy { !it.owesDeletes }
        val ids = collections.map { it.id }.toSet()

        // ⚠️ Only this account's keys are written back. The counts are global
        // while the worker's uniqueness is only per account, so replacing the
        // whole map would discard a concurrently syncing account's increments and
        // resurrect the counters it had cleared.
        val before = quarantine.counts()
        val counts = before.toMutableMap()
        val syncer = CollectionSyncer(store)

        val now = Clock.System.now()
        val lastFull = cadence.lastFullSync()

        // Never reconciled, or the token has been trusted long enough.
        val due = collections.associate { collection ->
            val since = lastFull[collection.id]
            collection.id to (since == null || now - since >= SyncCadenceStore.FULL_RECONCILIATION_INTERVAL)
        }

        val reports = collections.map { collection ->
            val url = collection.href?.toHttpUrlOrNull()
                ?: return@map SyncReport(collection.id, collection.name, failure = "list has no collection URL")
            syncer.sync(
                list = collection,
                remote = remoteFor(url),
                quarantine = counts,
                fullReconciliationDue = due[collection.id] == true,
            )
        }

        // ⚠️ Only the runs that were *due*. A server without `sync-collection`
        // reconciles in full every single time, so recording each one kept the
        // clock permanently fresh and `fullReconciliationDue` permanently false
        // — which costs nothing on that path, since the cursor is null anyway,
        // but silently disables everything else hung off the periodic mark. The
        // download-side quarantine probe is the one that matters: for exactly
        // those servers it would never have fired.
        cadence.record(
            reports.filter { it.reconciledInFull && it.failure == null && due[it.collectionId] == true }
                .associate { it.collectionId to now },
        )

        fun mine(key: String) = key.substringBefore('|').toLongOrNull() in ids
        quarantine.merge(
            updates = counts.filterKeys(::mine),
            cleared = before.keys.filter(::mine).filterNot { it in counts }.toSet(),
        )
        accounts.recordSync(
            id = account.id,
            at = now,
            error = reports.mapNotNull { it.failure }.firstOrNull(),
        )
        return reports
    }
}
