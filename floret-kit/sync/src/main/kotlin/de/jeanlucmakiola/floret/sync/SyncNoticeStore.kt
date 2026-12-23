package de.jeanlucmakiola.floret.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import de.jeanlucmakiola.floret.accounts.SyncNotice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Base64
import kotlin.time.Instant

/**
 * What the last syncs destroyed or gave up on, per account, until it is read.
 *
 * The two kinds keep different company, which is why they are written
 * differently:
 *
 * - A **discarded edit** is news. It happened once, it cannot be undone, and a
 *   later clean sync does not make it untrue — so it accumulates and is cleared
 *   only by the user acknowledging it. Replacing the set every run would let a
 *   quiet sync an hour later erase the one thing worth saying.
 * - A **quarantined resource** is a standing condition: one task has stopped
 *   syncing while the rest of its list is fine. It is re-reported on every run
 *   for as long as it holds, so the account's set of them is *replaced* each
 *   time — which is also how it clears itself the moment the resource starts
 *   working again.
 *
 * Lives with the other per-device sync state, and is therefore excluded from
 * backup by the app. Correct on its own terms too: a restored
 * device has not discarded anything.
 */
class SyncNoticeStore(
    private val dataStore: DataStore<Preferences>,
) {

    /**
     * A notice and when the sync that raised it ran.
     *
     * [SyncNotice.key] tells two notices apart that would otherwise encode
     * identically: two discarded edits from one run share an account, a
     * collection, a cause and a timestamp, so two *untitled* items, or two both
     * called "Milk", would collapse into one. It is the item's UID, which is never
     * shown.
     */
    data class Entry(val notice: SyncNotice, val at: Instant)

    /** Newest first; observed, so a background sync's news reaches a screen that is already open. */
    fun observeAll(): Flow<List<SyncNotice>> = dataStore.data.map { prefs ->
        prefs[KEY].orEmpty().mapNotNull(::decode).sortedByDescending { it.at }.map { it.notice }
    }

    /**
     * Folds one account's run into the store.
     *
     * @return only what is **new**, which is what a notification may be posted
     *   for. A quarantine already on record is a condition the user has already
     *   been told about, and re-announcing it on every four-hour run would train
     *   them to ignore the one that matters.
     */
    /**
     * @param titles the local title of each quarantined resource, by href.
     *   ⚠️ Not optional decoration. Without it the row read
     *   `a1f9c3e2-….ics`, which is the opaque blob this file refuses to show
     *   for a discarded edit — and "a task has stopped syncing" that does not
     *   say which task is the very failure the feature exists to fix. Absent
     *   only for a resource we never stored, where the filename is genuinely
     *   all there is.
     */
    suspend fun record(
        accountId: Long,
        at: Instant,
        reports: List<SyncReport>,
        titles: Map<String, String> = emptyMap(),
    ): List<SyncNotice> {
        val discarded = reports.flatMap { report ->
            report.discardedEdits.map { edit ->
                Entry(
                    SyncNotice(
                        accountId = accountId,
                        collectionName = report.collectionName,
                        kind = SyncNotice.Kind.DISCARDED_EDIT,
                        // The UID is not shown to anyone: it is opaque text chosen by
                        // whoever created the item, routinely a bare hex blob.
                        subject = edit.title.orEmpty(),
                        key = edit.uid,
                        cause = edit.cause,
                    ),
                    at,
                )
            }
        }
        // ⚠️ Only the ones that have actually stopped. Below the threshold the
        // resource is still being retried, and "one of your tasks has stopped
        // syncing" would be untrue of a single 502 from a proxy mid-restart.
        val quarantined = reports.flatMap { report ->
            report.quarantined
                .filter { it.failures >= QuarantineStore.THRESHOLD }
                .map { resource ->
                    Entry(
                        SyncNotice(
                            accountId = accountId,
                            collectionName = report.collectionName,
                            kind = SyncNotice.Kind.QUARANTINED,
                            subject = titles[resource.href] ?: resource.href.substringAfterLast('/'),
                            key = resource.href,
                            cause = null,
                        ),
                        at,
                    )
                }
        }

        // ⚠️ Nothing to say is the overwhelmingly common case — most syncs
        // discard nothing and quarantine nothing — and a DataStore edit rewrites
        // and fsyncs the whole file. Skipped only when there is also nothing on
        // record to clear, or a recovered resource would keep its notice for ever.
        if (discarded.isEmpty() && quarantined.isEmpty() && !hasRecord(accountId)) {
            return emptyList()
        }

        var added = emptyList<Entry>()
        dataStore.edit { prefs ->
            // ⚠️ Re-read inside `edit`, which DataStore serialises. The set is
            // global while `SyncWorker`'s uniqueness is only per account, so two
            // accounts can be folding in at once and a snapshot taken outside
            // would discard the other's.
            val current = prefs[KEY].orEmpty().mapNotNull(::decode)
            val others = current.filter { it.notice.accountId != accountId }
            val keptDiscards = current.filter {
                it.notice.accountId == accountId && it.notice.kind == SyncNotice.Kind.DISCARDED_EDIT
            }
            val standing = current.filter {
                it.notice.accountId == accountId && it.notice.kind == SyncNotice.Kind.QUARANTINED
            }
            added = discarded + quarantined.filterNot { fresh ->
                standing.any { it.notice.key == fresh.notice.key }
            }
            // Newest first, then capped: an account that has been failing for a
            // week must not grow this without bound, and the oldest news is the
            // least actionable.
            val kept = (discarded + keptDiscards).sortedByDescending { it.at }.take(MAX_PER_ACCOUNT)
            // ⚠️ Capped as well, and the class doc used to claim it did not need
            // to be. "Bounded by the collection" is only true of a healthy one:
            // a server answering 415 to four hundred resources puts four hundred
            // entries in one preference key, rewritten on every run — and the
            // account screen renders them into a plain scrolling column.
            val standingNow = quarantined.take(MAX_PER_ACCOUNT)
            val updated = (others + kept + standingNow).map(::encode).toSet()
            // ⚠️ Only when it differs. A DataStore edit rewrites and fsyncs the
            // whole file, and an account holding one un-dismissed notice would
            // otherwise pay that on every four-hour sync until the user tapped
            // "Got it" — which is the cost the fast path above claims to avoid.
            if (updated != prefs[KEY]) prefs[KEY] = updated
        }
        return added.map { it.notice }
    }

    private suspend fun hasRecord(accountId: Long): Boolean =
        dataStore.data.first().let { prefs ->
            prefs[KEY].orEmpty().mapNotNull(::decode).any { it.notice.accountId == accountId }
        }

    /**
     * Forgets one collection's notices, for a collection that has just been deleted.
     *
     * By name, because that is how they are keyed — there is no collection id
     * in a notice, and by the time this is called the row it would have named is
     * already gone.
     */
    suspend fun forgetCollection(accountId: Long, collectionName: String) {
        dataStore.edit { prefs ->
            val kept = prefs[KEY].orEmpty()
                .mapNotNull(::decode)
                .filterNot { it.notice.accountId == accountId && it.notice.collectionName == collectionName }
                .map(::encode)
                .toSet()
            if (kept != prefs[KEY]) prefs[KEY] = kept
        }
    }

    /** Drops one quarantine notice, for a resource the user has asked to retry. */
    suspend fun forgetQuarantined(accountId: Long, key: String) {
        dataStore.edit { prefs ->
            val kept = prefs[KEY].orEmpty()
                .mapNotNull(::decode)
                .filterNot {
                    it.notice.accountId == accountId && it.notice.kind == SyncNotice.Kind.QUARANTINED &&
                        it.notice.key == key
                }
                .map(::encode)
                .toSet()
            if (kept != prefs[KEY]) prefs[KEY] = kept
        }
    }

    /** The user has read them. */
    suspend fun dismiss(accountId: Long) {
        dataStore.edit { prefs ->
            prefs[KEY] = prefs[KEY].orEmpty()
                .mapNotNull(::decode)
                .filterNot { it.notice.accountId == accountId }
                .map(::encode)
                .toSet()
        }
    }

    /**
     * ⚠️ Base64 around the free text, not a delimiter and a hope. A list is
     * named by its owner and an item is titled by its author, so both can hold
     * any character at all — including whatever separator looked safe.
     */
    private fun encode(entry: Entry): String = listOf(
        entry.notice.accountId.toString(),
        entry.notice.kind.name,
        entry.notice.cause?.name.orEmpty(),
        entry.at.toEpochMilliseconds().toString(),
        base64(entry.notice.collectionName),
        base64(entry.notice.subject),
        base64(entry.notice.key),
    ).joinToString(SEPARATOR)

    private fun decode(entry: String): Entry? {
        val parts = entry.split(SEPARATOR)
        if (parts.size != FIELDS) return null
        val accountId = parts[0].toLongOrNull() ?: return null
        val kind = SyncNotice.Kind.entries.firstOrNull { it.name == parts[1] } ?: return null
        val at = parts[3].toLongOrNull() ?: return null
        return Entry(
            SyncNotice(
                accountId = accountId,
                collectionName = unBase64(parts[4]) ?: return null,
                kind = kind,
                subject = unBase64(parts[5]) ?: return null,
                key = unBase64(parts[6]) ?: return null,
                cause = SyncNotice.Cause.entries.firstOrNull { it.name == parts[2] },
            ),
            Instant.fromEpochMilliseconds(at),
        )
    }

    private fun base64(value: String): String =
        Base64.getUrlEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun unBase64(value: String): String? = runCatching {
        String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        val KEY = stringSetPreferencesKey("sync_notices")

        /** Not present in URL-safe Base64, nor in a decimal or an enum name. */
        const val SEPARATOR = "|"
        const val FIELDS = 7

        /** Discarded edits, per account. Quarantines are bounded by the collection. */
        const val MAX_PER_ACCOUNT = 50
    }
}
