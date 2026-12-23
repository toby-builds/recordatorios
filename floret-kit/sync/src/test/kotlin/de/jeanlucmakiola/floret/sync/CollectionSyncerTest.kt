package de.jeanlucmakiola.floret.sync

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.FetchFailure
import de.jeanlucmakiola.caldav.FetchResult
import de.jeanlucmakiola.caldav.PushSupport
import de.jeanlucmakiola.caldav.PutOutcome
import de.jeanlucmakiola.caldav.RemoteResource
import de.jeanlucmakiola.floret.accounts.SyncNotice
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test

/** The collection sync, driven through an in-memory store and server. */
class CollectionSyncerTest {

    private val store = FakeStore()
    private val remote = FakeRemote()
    private val quarantine = mutableMapOf<String, Int>()
    private val list = LocalCollection(id = 1, accountId = 7, name = "Calendar", href = "http://server/dav/cal/")

    private fun sync(fullDue: Boolean = true) = CollectionSyncer(store).sync(list, remote, quarantine, fullDue)

    private fun item(id: Long, uid: String, title: String? = null) =
        Item(id = id, collectionId = list.id, uid = uid, title = title)

    /** A multiget in which `two.ics` alone comes back refused. */
    private fun refuseTwoIcs(hrefs: List<HttpUrl>, code: Int): Result<FetchResult> {
        val refused = hrefs.filter { it.pathSegments.last() == "two.ics" }
        val rest = hrefs - refused.toSet()
        val served = remote.resources.filterKeys { key -> rest.any { it.toString() == key } }
        return Result.success(
            FetchResult(
                resources = served.map { (href, stored) ->
                    RemoteResource(href = href.toHttpUrl(), eTag = stored.eTag, iCalendar = stored.body)
                },
                missing = emptyList(),
                failed = refused.map { FetchFailure(it, code) },
                unsolicited = emptyList(),
            ),
        )
    }

    @Test fun `push support read from the collection reaches the report`() {
        remote.push = PushSupport(topic = "t1", vapidPublicKey = "key")

        val report = sync()

        assertThat(report.collectionRead).isTrue()
        assertThat(report.pushSupport).isEqualTo(PushSupport(topic = "t1", vapidPublicKey = "key"))
    }

    @Test fun `an unreadable collection says nothing about push`() {
        // Not "no support": a failed PROPFIND must not tear down a working
        // subscription.
        remote.push = PushSupport(topic = "t1", vapidPublicKey = null)
        remote.stateFailure = "503"

        val report = sync()

        assertThat(report.collectionRead).isFalse()
        assertThat(report.pushSupport).isNull()
    }

    @Test fun `a new remote item is downloaded and is not dirty`() {
        remote.put("one.ics", vevent("a", "Buy milk"))

        val report = sync()

        val row = store.items.single()
        assertThat(row.uid).isEqualTo("a")
        assertThat(row.title).isEqualTo("Buy milk")
        assertThat(row.href).isEqualTo("http://server/dav/cal/one.ics")
        assertThat(row.etag).isEqualTo("e-one.ics")
        // ⚠️ Explicit, not defaulted. A downstream write that leaves this set
        // uploads what was just downloaded, and that is how a sync loop starts.
        assertThat(row.isDirty).isFalse()
        assertThat(report.downloaded).isEqualTo(1)
    }

    @Test fun `an unchanged etag is not downloaded again`() {
        remote.put("one.ics", vevent("a", "Buy milk"))
        sync()
        remote.log.clear()

        sync()

        assertThat(remote.log).containsExactly("LIST")
    }

    @Test fun `a changed etag is downloaded`() {
        remote.put("one.ics", vevent("a", "Buy milk"))
        sync()
        remote.put("one.ics", vevent("a", "Buy oat milk"), eTag = "e-2")
        remote.log.clear()

        sync()

        assertThat(store.items.single().title).isEqualTo("Buy oat milk")
        assertThat(remote.log).contains("FETCH one.ics")
    }

    @Test fun `a weak remote etag is never stored`() {
        remote.put("one.ics", vevent("a", "Buy milk"))
        remote.resources.values.single().eTag =
            ETag("weak", weak = true)

        sync()

        // Storing it would make the next conditional write look conditional
        // while silently not being one.
        assertThat(store.items.single().etag).isNull()
    }

    @Test fun `an unreadable body quarantines just that resource`() {
        remote.put("bad.ics", "this is not iCalendar")
        remote.put("good.ics", vevent("a", "Fine"))

        val report = sync()

        assertThat(store.items.map { it.uid }).containsExactly("a")
        assertThat(report.quarantined.single().href).endsWith("bad.ics")
        assertThat(quarantine.values.single()).isEqualTo(1)
    }

    @Test fun `a new local item is created and its href recorded`() {
        store.items += item(id = 1, uid = "a", title = "Write it down").copy(isDirty = true)

        val report = sync()

        assertThat(remote.resources.keys.single()).endsWith("/a.ics")
        val row = store.items.single()
        assertThat(row.href).isEqualTo("http://server/dav/cal/a.ics")
        assertThat(row.etag).isEqualTo("e-a.ics")
        assertThat(row.isDirty).isFalse()
        assertThat(report.uploaded).isEqualTo(1)
    }

    @Test fun `an edited item is updated with If-Match`() {
        remote.put("one.ics", vevent("a", "Old"))
        store.items += item(id = 1, uid = "a", title = "New")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-one.ics", isDirty = true)

        sync()

        assertThat(remote.log).contains("UPDATE one.ics if-match=e-one.ics")
        assertThat(remote.resources.values.single().body).contains("SUMMARY:New")
    }

    @Test fun `an edited item goes up with a raised SEQUENCE, which is kept`() {
        remote.put("one.ics", vevent("a", "Old"))
        store.items += item(id = 1, uid = "a", title = "New")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-one.ics", sequence = 2, isDirty = true)

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:3")
        assertThat(store.items.single().sequence).isEqualTo(3)
    }

    @Test fun `a new item goes up at its own SEQUENCE`() {
        store.items += item(id = 1, uid = "a", title = "Write it down").copy(isDirty = true)

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:0")
        assertThat(store.items.single().sequence).isEqualTo(0)
    }

    @Test fun `a failed validator fetch defers the update instead of writing blind`() {
        remote.put("one.ics", vevent("a", "Server"))
        // No local etag: what StoredNeedsRefetch, and any server that serves none,
        // leave behind.
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", isDirty = true)
        var failNext = true
        remote.onFetch = {
            if (failNext) {
                failNext = false
                Result.failure(IllegalStateException("timeout"))
            } else {
                null
            }
        }

        val report = sync()

        // Not knowing the validator is not the same as the server having none.
        assertThat(remote.log.none { it.startsWith("UPDATE") }).isTrue()
        assertThat(remote.resources.values.single().body).contains("SUMMARY:Server")
        assertThat(report.unconditionalWrites).isEqualTo(0)
        val row = store.items.single()
        assertThat(row.title).isEqualTo("Mine")
        assertThat(row.isDirty).isTrue()
        assertThat(quarantine).isEmpty()
        assertThat(report.quarantined.single().failures).isEqualTo(0)
        assertThat(report.quarantined.single().reason).contains("validator fetch failed")

        remote.onFetch = null
        sync()

        assertThat(remote.log).contains("UPDATE one.ics if-match=e-one.ics")
        assertThat(remote.resources.values.single().body).contains("SUMMARY:Mine")
        assertThat(store.items.single().isDirty).isFalse()
        assertThat(quarantine).isEmpty()
    }

    @Test fun `a server with no validator to offer is still written to`() {
        remote.put("one.ics", vevent("a", "Server"), eTag = null)
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", isDirty = true)

        val report = sync()

        // The fetch succeeded and there was simply no validator — the case
        // unconditionalWrites exists to count. Deferring here instead would stop
        // syncing to every etag-less server.
        assertThat(remote.log).contains("UPDATE one.ics if-match=null")
        assertThat(report.unconditionalWrites).isEqualTo(1)
        assertThat(remote.resources.values.single().body).contains("SUMMARY:Mine")
    }

    @Test fun `a PUT that returns no usable etag triggers a refetch`() {
        store.items += item(id = 1, uid = "a", title = "New").copy(isDirty = true)
        remote.onPut = { href -> PutOutcome.StoredNeedsRefetch(href) }

        sync()

        // Not an error: the resource is on the server, but without a usable
        // validator and possibly not as the bytes we sent.
        assertThat(remote.log).contains("FETCH a.ics")
        assertThat(store.items.single().etag).isNull()
    }

    @Test fun `a rejected upload quarantines and leaves the row dirty`() {
        store.items += item(id = 1, uid = "a", title = "Bad").copy(isDirty = true)
        remote.onPut = { PutOutcome.Rejected(415, "Unsupported Media Type") }

        val report = sync()

        assertThat(report.quarantined.single().reason).contains("415")
        // Retrying identical bytes cannot help, but the edit is not thrown away.
        assertThat(store.items.single().isDirty).isTrue()
    }

    @Test fun `a quarantined resource is skipped once it hits the threshold`() {
        remote.put("one.ics", vevent("a", "Server"))
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-one.ics", isDirty = true)
        remote.onPut = { PutOutcome.Rejected(400, "Bad Request") }

        repeat(QuarantineStore.THRESHOLD) { sync() }
        remote.log.clear()
        sync()

        // ⚠️ A single 400 on one resource has halted all calendar sync in DAVx5
        // for weeks. After the threshold this one is left alone and the rest of
        // the collection still runs.
        assertThat(remote.log).containsExactly("LIST")
    }

    @Test fun `an invalid body never leaves the device`() {
        store.items += item(id = 1, uid = "a", title = FakeStore.INVALID).copy(isDirty = true)

        val report = sync()

        assertThat(remote.log).containsExactly("LIST")
        assertThat(report.quarantined.single().reason).contains("has no valid body")
    }

    @Test fun `a 412 on update discards the local edit and reports it`() {
        remote.put("one.ics", vevent("a", "Server won"), eTag = "newer")
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", etag = "stale", isDirty = true)

        val report = sync()

        // Decision 2: server wins. The report is the other half of that policy —
        // without it this is indistinguishable from data loss.
        assertThat(report.discardedEdits.single().cause)
            .isEqualTo(SyncNotice.Cause.SERVER_NEWER)
        assertThat(report.discardedEdits.single().title).isEqualTo("Mine")
        assertThat(store.items.single().title).isEqualTo("Server won")
        assertThat(store.items.single().isDirty).isFalse()
    }

    @Test fun `a lost 412 conflict keeps the edit when the replacement never arrives`() {
        remote.put("one.ics", vevent("a", "Server won"), eTag = "newer")
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", etag = "stale", isDirty = true)
        // The 412 lands, then the replacement download dies.
        remote.resources["http://server/dav/cal/one.ics"]!!.body = "not iCalendar"

        val report = sync()

        // Nothing was replaced, so nothing was discarded — and the edit is still
        // there to try again with.
        assertThat(report.discardedEdits).isEmpty()
        assertThat(store.items.single().title).isEqualTo("Mine")
        assertThat(store.items.single().isDirty).isTrue()
    }

    @Test fun `an edit to a item deleted on the server loses`() {
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/gone.ics", etag = "e", isDirty = true)

        val report = sync()

        assertThat(store.items).isEmpty()
        assertThat(report.discardedEdits.single().cause)
            .isEqualTo(SyncNotice.Cause.DELETED_ON_SERVER)
    }

    @Test fun `a delete that loses to a server edit is undone`() {
        remote.put("one.ics", vevent("a", "Server changed it"), eTag = "newer")
        store.items += item(id = 1, uid = "a", title = "Mine").copy(
            href = "http://server/dav/cal/one.ics",
            etag = "stale",
            isDeleted = true,
            isDirty = true,
        )

        val report = sync()

        assertThat(report.discardedEdits.single().cause)
            .isEqualTo(SyncNotice.Cause.DELETE_LOST)
        val row = store.items.single()
        assertThat(row.isDeleted).isFalse()
        assertThat(row.title).isEqualTo("Server changed it")
    }

    @Test fun `a tombstone with an href is deleted on the server`() {
        remote.put("one.ics", vevent("a", "Gone"))
        store.items += item(id = 1, uid = "a")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-one.ics", isDeleted = true)

        val report = sync()

        assertThat(remote.resources).isEmpty()
        assertThat(store.items).isEmpty()
        assertThat(report.deletedRemotely).isEqualTo(1)
    }

    @Test fun `a item deleted before it was ever uploaded is never DELETEd`() {
        store.items += item(id = 1, uid = "a").copy(isDeleted = true, isDirty = true)

        sync()

        // A DELETE here would 404 on every sync, forever.
        assertThat(remote.log).containsExactly("LIST")
        assertThat(store.items).isEmpty()
    }

    @Test fun `the sweep does not remove what this run just created`() {
        store.items += item(id = 1, uid = "a", title = "Fresh").copy(isDirty = true)

        sync()

        // The listing was taken before the upload, so the new href is not in it.
        assertThat(store.items).hasSize(1)
        assertThat(remote.resources).hasSize(1)
    }

    @Test fun `an empty listing never sweeps`() {
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e")
        store.items += item(id = 2, uid = "b", title = "Also mine")
            .copy(href = "http://server/dav/cal/two.ics", etag = "e")

        val report = sync()

        // ⚠️ A server that mishandles the VTODO comp-filter answers with an empty
        // *successful* multistatus, which is indistinguishable from an empty
        // collection. Sweeping on that evidence hard-deletes every task at once.
        assertThat(store.items).hasSize(2)
        assertThat(report.deletedLocally).isEqualTo(0)
        assertThat(report.failure).contains("listed no items")
    }

    @Test fun `a resource missing from a non-empty listing is swept`() {
        remote.put("one.ics", vevent("a", "Still there"))
        store.items += item(id = 1, uid = "a")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-one.ics")
        store.items += item(id = 2, uid = "b")
            .copy(href = "http://server/dav/cal/two.ics", etag = "e")

        val report = sync()

        assertThat(store.items.map { it.uid }).containsExactly("a")
        assertThat(report.deletedLocally).isEqualTo(1)
    }

    @Test fun `a item recreated under a new href is repointed, not swept`() {
        // Another client deleted one.ics and recreated the same UID as two.ics.
        remote.put("two.ics", vevent("a", "Buy milk"))
        store.items += item(id = 5, uid = "a", title = "Buy milk")
            .copy(
                href = "http://server/dav/cal/one.ics",
                etag = "e-one.ics",
                sortOrder = 42,
            )

        val report = sync()

        // The download re-points row 5; a sweep reading the pre-download list
        // would purge it by id and lose the local-only columns for good.
        val row = store.items.single()
        assertThat(row.id).isEqualTo(5)
        assertThat(row.href).isEqualTo("http://server/dav/cal/two.ics")
        assertThat(row.sortOrder).isEqualTo(42)
        assertThat(report.deletedLocally).isEqualTo(0)
        assertThat(report.downloaded).isEqualTo(1)
    }

    @Test fun `the post-download sweep still removes a stale row`() {
        remote.put("one.ics", vevent("a", "New"))
        store.items += item(id = 1, uid = "b")
            .copy(href = "http://server/dav/cal/gone.ics", etag = "e")

        val report = sync()

        // Reading locals after the download widens what the sweep sees; the row
        // just inserted must survive it, the stale one must not.
        assertThat(store.items.map { it.uid }).containsExactly("a")
        assertThat(report.deletedLocally).isEqualTo(1)
    }

    @Test fun `a resource the server refuses is counted, and the batch survives`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.put("two.ics", vevent("b", "Refused"))
        remote.onFetch = { hrefs -> refuseTwoIcs(hrefs, code = 403) }

        val report = sync()

        // A refusal on one member says nothing about the others.
        assertThat(store.items.map { it.uid }).containsExactly("a")
        assertThat(quarantine.values.single()).isEqualTo(1)
        assertThat(report.quarantined.single().failures).isEqualTo(1)
        assertThat(report.quarantined.single().reason).contains("403")
    }

    @Test fun `a resource the server says is gone is not counted`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.put("two.ics", vevent("b", "Gone"))
        remote.onFetch = { hrefs -> refuseTwoIcs(hrefs, code = 404) }

        val report = sync()

        // Counting it would quarantine the resource out of the sweep that is
        // about to clean it up once the listing drops it.
        assertThat(quarantine).isEmpty()
        assertThat(report.quarantined.single().failures).isEqualTo(0)
    }

    @Test fun `a resource the server fails on is not counted`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.put("two.ics", vevent("b", "Broken"))
        remote.onFetch = { hrefs -> refuseTwoIcs(hrefs, code = 500) }

        val report = sync()

        // A multiget carries no body of ours, so there is nothing here a server
        // could be permanently right to reject.
        assertThat(quarantine).isEmpty()
        assertThat(report.quarantined.single().failures).isEqualTo(0)
    }

    @Test fun `a missing href is not counted when the server also sent strays`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.onFetch = { hrefs ->
            Result.success(
                FetchResult(
                    resources = emptyList(),
                    missing = hrefs,
                    failed = emptyList(),
                    // The shape an href we failed to recognise takes: the same
                    // path, in both buckets.
                    unsolicited = listOf("http://elsewhere/dav/cal/one.ics".toHttpUrl()),
                ),
            )
        }

        val report = sync()

        // ⚠️ Counting here is irreversible — at THRESHOLD the href is stripped
        // before the fetch, so nothing can ever clear it again.
        assertThat(quarantine).isEmpty()
        assertThat(report.quarantined.single().failures).isEqualTo(0)
    }

    @Test fun `a stray for another path does not excuse a missing one`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.onFetch = { hrefs ->
            Result.success(
                FetchResult(
                    resources = emptyList(),
                    missing = hrefs,
                    failed = emptyList(),
                    // Servers volunteer siblings routinely. Excusing every
                    // missing href on that basis would mean nothing is ever
                    // counted, and the loop never breaks.
                    unsolicited = listOf("http://server/dav/cal/somebody-else.ics".toHttpUrl()),
                ),
            )
        }

        val report = sync()

        assertThat(quarantine.values.single()).isEqualTo(1)
        assertThat(report.quarantined.single().failures).isEqualTo(1)
    }

    @Test fun `a missing href is still counted when nothing was unmatched`() {
        remote.put("one.ics", vevent("a", "Fine"))
        remote.onFetch = { hrefs ->
            Result.success(
                FetchResult(
                    resources = emptyList(),
                    missing = hrefs,
                    failed = emptyList(),
                    unsolicited = emptyList(),
                ),
            )
        }

        val report = sync()

        // A plain omission repeats identically every run and nothing else breaks
        // the loop, which is what the counter is for.
        assertThat(quarantine.values.single()).isEqualTo(1)
        assertThat(report.quarantined.single().failures).isEqualTo(1)
    }

    @Test fun `a resource the server keeps refusing stops being requested`() {
        remote.put("two.ics", vevent("b", "Refused"))
        remote.onFetch = { hrefs -> refuseTwoIcs(hrefs, code = 403) }

        repeat(QuarantineStore.THRESHOLD) { sync() }
        remote.log.clear()
        sync(fullDue = false)

        // The whole point. It is in the listing, so the sweep leaves it alone,
        // and it never reaches apply, so without a count it is re-requested on
        // every sync for ever. The daily reconciliation still probes it once —
        // otherwise nothing on this side could ever clear the count.
        assertThat(remote.log).containsExactly("LIST")
    }

    @Test fun `a create the server keeps refusing is eventually quarantined`() {
        store.items += item(id = 1, uid = "a", title = "Never acceptable").copy(isDirty = true)
        remote.onPut = { PutOutcome.Rejected(415, "Unsupported Media Type") }

        repeat(QuarantineStore.THRESHOLD) { sync() }
        remote.log.clear()
        sync()

        // A resource with no href yet still has to be countable, or it is re-PUT
        // on every sync forever.
        assertThat(remote.log).containsExactly("LIST")
        assertThat(quarantine.keys.single()).isEqualTo("${list.id}|uid:a")
    }

    @Test fun `a successful create clears the counter it accrued as a uid`() {
        store.items += item(id = 1, uid = "a", title = "Flaky").copy(isDirty = true)
        remote.onPut = { PutOutcome.Failed("network") }
        sync()
        assertThat(quarantine).isNotEmpty()

        remote.onPut = null
        sync()

        // Both keys, or the uid-keyed one leaks into the store forever.
        assertThat(quarantine).isEmpty()
    }

    @Test fun `a name taken by another item gets a fresh one`() {
        remote.put("a.ics", vevent("somebody-else", "Not ours"))
        store.items += item(id = 1, uid = "a", title = "Ours").copy(isDirty = true)

        sync()

        val ours = store.items.single { it.uid == "a" }
        assertThat(ours.href).isNotEqualTo("http://server/dav/cal/a.ics")
        assertThat(ours.href).endsWith(".ics")
        assertThat(ours.isDirty).isFalse()
    }

    @Test fun `a name taken by the same item is adopted`() {
        // A previous run's PUT whose answer we never saw.
        remote.put("a.ics", vevent("a", "Uploaded last time"))
        store.items += item(id = 1, uid = "a", title = "Ours").copy(isDirty = true)

        sync()

        assertThat(remote.resources).hasSize(1)
        assertThat(store.items.single().href).isEqualTo("http://server/dav/cal/a.ics")
    }

    @Test fun `an adopted name goes up with a raised SEQUENCE`() {
        remote.put("a.ics", vevent("a", "Uploaded last time"))
        store.items += item(id = 1, uid = "a", title = "Ours").copy(sequence = 2, isDirty = true)

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:3")
        assertThat(store.items.single().sequence).isEqualTo(3)
    }

    @Test fun `a create whose verification fetch fails is not duplicated`() {
        // Our own PUT from a run whose answer never arrived, and an edit the user
        // made afterwards that only exists here.
        remote.put("a.ics", vevent("a", "Uploaded last time"))
        store.items += item(id = 1, uid = "a", title = "Edited after the lost PUT")
            .copy(isDirty = true)
        // Only the verification fetch fails. A blanket failure would take the
        // download phase's multiget with it and pass for the wrong reason.
        var failNext = true
        remote.onFetch = {
            if (failNext) {
                failNext = false
                Result.failure(IllegalStateException("timeout"))
            } else {
                null
            }
        }

        val report = sync()

        // Renaming on a failed fetch would put one UID in two resources, which
        // RFC 4791 §4.1 forbids and which no later sync can clean up.
        assertThat(remote.resources).hasSize(1)
        assertThat(remote.log.count { it.startsWith("CREATE") }).isEqualTo(1)
        // Deferring the write is only worth anything if the read defers too: the
        // row has no href, so downloadPhase cannot match it and would otherwise
        // overwrite the edit by UID with nothing in discardedEdits.
        val row = store.items.single()
        assertThat(row.title).isEqualTo("Edited after the lost PUT")
        assertThat(row.isDirty).isTrue()
        assertThat(row.href).isNull()
        // Deferred, not charged: nothing can refund a UID-keyed count once the
        // resource is quarantined out of uploadPhase.
        assertThat(quarantine).isEmpty()
        assertThat(report.quarantined.single().reason).contains("verification failed")
        assertThat(report.quarantined.single().failures).isEqualTo(0)

        // And the next run adopts the resource.
        remote.onFetch = null
        sync()

        assertThat(remote.resources).hasSize(1)
        val adopted = store.items.single()
        assertThat(adopted.href).isEqualTo("http://server/dav/cal/a.ics")
        assertThat(adopted.title).isEqualTo("Edited after the lost PUT")
        assertThat(quarantine).isEmpty()
    }

    @Test fun `an adoption whose validator fetch fails keeps the local edit`() {
        // Create 412s, the first fetch proves the resource is ours, and the
        // validator fetch inside the adoption then fails.
        remote.put("a.ics", vevent("a", "Uploaded last time"))
        store.items += item(id = 1, uid = "a", title = "Edited after the lost PUT")
            .copy(isDirty = true)
        var fetches = 0
        remote.onFetch = {
            fetches += 1
            if (fetches == 2) Result.failure(IllegalStateException("timeout")) else null
        }

        sync()

        // The row still has no href here, so downloadPhase cannot match it and
        // only `deferred` keeps apply from overwriting the edit by UID. This is
        // the call site that makes updateResource's `deferred` load-bearing.
        assertThat(remote.resources).hasSize(1)
        val row = store.items.single()
        assertThat(row.title).isEqualTo("Edited after the lost PUT")
        assertThat(row.isDirty).isTrue()
        assertThat(row.href).isNull()
    }

    @Test fun `a refused verification fetch does not rename the create`() {
        remote.put("a.ics", vevent("a", "Uploaded last time"))
        store.items += item(id = 1, uid = "a", title = "Edited after the lost PUT")
            .copy(isDirty = true)
        // A per-resource refusal is a *successful* multiget. Without inspecting
        // `failed`, the empty resources list reads as somebody else's resource.
        remote.onFetch = { hrefs ->
            Result.success(
                FetchResult(
                    resources = emptyList(),
                    missing = emptyList(),
                    failed = hrefs.map { FetchFailure(it, 403) },
                    unsolicited = emptyList(),
                ),
            )
        }

        sync()

        assertThat(remote.resources).hasSize(1)
        assertThat(remote.log.count { it.startsWith("CREATE") }).isEqualTo(1)
        val row = store.items.single()
        assertThat(row.title).isEqualTo("Edited after the lost PUT")
        assertThat(row.isDirty).isTrue()
    }

    @Test fun `a refused validator fetch does not write unconditionally`() {
        remote.put("one.ics", vevent("a", "Server"))
        store.items += item(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/cal/one.ics", isDirty = true)
        remote.onFetch = { hrefs ->
            Result.success(
                FetchResult(
                    resources = emptyList(),
                    missing = emptyList(),
                    failed = hrefs.map { FetchFailure(it, 500) },
                    unsolicited = emptyList(),
                ),
            )
        }

        val report = sync()

        assertThat(remote.log.none { it.startsWith("UPDATE") }).isTrue()
        assertThat(report.unconditionalWrites).isEqualTo(0)
        assertThat(remote.resources.values.single().body).contains("SUMMARY:Server")
        assertThat(store.items.single().isDirty).isTrue()
    }

    @Test fun `a read-only collection is never written to`() {
        remote.readOnly = true
        store.items += item(id = 1, uid = "a", title = "Mine").copy(isDirty = true)

        val report = sync()

        assertThat(remote.log).containsExactly("LIST")
        assertThat(report.quarantined.single().reason).contains("read-only")
        // ⚠️ ACL churn is silent, so the refreshed flag is written back.
        assertThat(store.readOnlyWrites.single()).isEqualTo(list.id to true)
    }

    @Test fun `a confidential item in a shared collection is not written back`() {
        remote.shared = true
        remote.put("one.ics", vevent("a", "Secret"))
        store.items += item(id = 1, uid = "a", title = "Secret").copy(
            href = "http://server/dav/cal/one.ics",
            etag = "e-one.ics",
            confidential = true,
            isDirty = true,
        )

        val report = sync()

        // ⚠️ Nextcloud's CalendarObject::get() serves a whitelist-reduced copy of
        // a confidential object from a share while leaving the ETag untouched.
        // Writing that back destroys the owner's task, and the ETag matches.
        assertThat(remote.log).containsExactly("LIST")
        assertThat(report.quarantined.single().reason).contains("reduced copy")
    }

    @Test fun `a confidential item the user owns is written normally`() {
        remote.shared = false
        remote.put("one.ics", vevent("a", "Secret"))
        store.items += item(id = 1, uid = "a", title = "Secret").copy(
            href = "http://server/dav/cal/one.ics",
            etag = "e-one.ics",
            confidential = true,
            isDirty = true,
        )

        sync()

        assertThat(remote.log).contains("UPDATE one.ics if-match=e-one.ics")
    }

    @Test fun `a collection that cannot be listed reports rather than throws`() {
        remote.listFailure = "boom"
        val report = sync()
        assertThat(report.failure).contains("boom")
    }

    @Test fun `a collection that is no longer readable reports rather than throws`() {
        remote.stateFailure = "revoked"
        val report = sync()
        assertThat(report.failure).contains("revoked")
    }

    @Test fun `a rename into a name another item took keeps both rows`() {
        store.items += item(id = 1, uid = "a", title = "Moved")
            .copy(href = "http://server/dav/cal/one.ics", etag = "e-old")
        // Fetched in insertion order, so the rename is applied first and leaves
        // the index entry for `one.ics` behind.
        remote.put("two.ics", vevent("a", "Moved"))
        remote.put("one.ics", vevent("b", "A different task at the old name"))

        sync()

        // ⚠️ `one.ics` now holds somebody else, and row 1 no longer lives there
        // — reading it out of a stale index entry deletes the task the rename
        // just repaired.
        assertThat(store.items.map { it.uid }).containsExactly("a", "b")
    }

    @Test fun `a full reconciliation probes a resource the download gave up on`() {
        remote.put("one.ics", vevent("a", "Buy milk"))
        quarantine[QuarantineStore.key(list.id, "http://server/dav/cal/one.ics")] =
            QuarantineStore.THRESHOLD

        sync()

        // ⚠️ The download side has no refund — at THRESHOLD the href is stripped
        // before the fetch, so nothing can ever clear the count again. One probe
        // per periodic reconciliation is the expiry.
        assertThat(store.items.single().uid).isEqualTo("a")
        assertThat(quarantine).isEmpty()
    }
}
