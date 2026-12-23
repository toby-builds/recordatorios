package de.jeanlucmakiola.agendula.data.sync

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.accounts.SyncNotice
import de.jeanlucmakiola.agendula.data.tasks.room.AlarmReference
import de.jeanlucmakiola.agendula.data.tasks.room.TaskAlarmEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskMove
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test
import kotlin.time.Instant

/** floret-kit's `CollectionSyncer` over [TaskSyncStore]: what the task mapping decides. */
class TaskSyncStoreTest {

    private val store = FakeStore()
    private val remote = FakeRemote()
    private val quarantine = mutableMapOf<String, Int>()
    private val list = TaskListEntity(
        id = 1,
        name = "Tasks",
        color = 0,
        accountId = 7,
        href = "http://server/dav/tasks/",
    )

    private fun sync(fullDue: Boolean = true) =
        taskSyncer(store, NOW).sync(list.toLocalCollection(), remote, quarantine, fullDue)

    // -------------------------------------------------------------- download

    @Test fun `a new remote task is downloaded and is not dirty`() {
        remote.put("one.ics", vtodo("a", "Buy milk"))

        val report = sync()

        val row = store.rows.single()
        assertThat(row.uid).isEqualTo("a")
        assertThat(row.title).isEqualTo("Buy milk")
        assertThat(row.href).isEqualTo("http://server/dav/tasks/one.ics")
        assertThat(row.etag).isEqualTo("e-one.ics")
        // ⚠️ Explicit, not defaulted. A downstream write that leaves this set
        // uploads what was just downloaded, and that is how a sync loop starts.
        assertThat(row.isDirty).isFalse()
        assertThat(report.downloaded).isEqualTo(1)
    }

    @Test fun `local-only columns survive a download`() {
        store.rows += task(id = 5, uid = "a", href = "http://server/dav/tasks/one.ics")
            .copy(etag = "old", sortOrder = 42, color = 0xFF00FF00.toInt())
        remote.put("one.ics", vtodo("a", "Renamed"), eTag = "new")

        sync()

        val row = store.rows.single()
        assertThat(row.title).isEqualTo("Renamed")
        // The server has no opinion about either, so taking the mapper's defaults
        // would silently reset the user's ordering and colour on every sync.
        assertThat(row.sortOrder).isEqualTo(42)
        assertThat(row.color).isEqualTo(0xFF00FF00.toInt())
        assertThat(row.id).isEqualTo(5)
    }

    @Test fun `RELATED-TO is resolved to a row id once both rows exist`() {
        // The child arrives first, so an eager resolution would lose the link.
        remote.put("child.ics", vtodo("child", "Sub", extra = "RELATED-TO;RELTYPE=PARENT:parent"))
        remote.put("parent.ics", vtodo("parent", "Top"))

        sync()

        val parent = store.rows.single { it.uid == "parent" }
        val child = store.rows.single { it.uid == "child" }
        assertThat(child.parentId).isEqualTo(parent.id)
    }

    // ---------------------------------------------------------------- upload

    @Test fun `a new local task is created and its href recorded`() {
        store.rows += task(id = 1, uid = "a", title = "Write it down").copy(isDirty = true)

        val report = sync()

        assertThat(remote.resources.keys.single()).endsWith("/a.ics")
        val row = store.rows.single()
        assertThat(row.href).isEqualTo("http://server/dav/tasks/a.ics")
        assertThat(row.etag).isEqualTo("e-a.ics")
        assertThat(row.isDirty).isFalse()
        assertThat(report.uploaded).isEqualTo(1)
    }

    @Test fun `an edited task is updated with If-Match`() {
        remote.put("one.ics", vtodo("a", "Old"))
        store.rows += task(id = 1, uid = "a", title = "New")
            .copy(href = "http://server/dav/tasks/one.ics", etag = "e-one.ics", isDirty = true)

        sync()

        assertThat(remote.log).contains("UPDATE one.ics if-match=e-one.ics")
        assertThat(remote.resources.values.single().body).contains("SUMMARY:New")
    }

    @Test fun `an all-day override of a timed series goes up with the series' RECURRENCE-ID type`() {
        store.rows += task(id = 1, uid = "a", title = "Weekly")
            .copy(dtstart = NOW, timezone = "Europe/Berlin", rrule = "FREQ=WEEKLY", isDirty = true)
        store.rows += task(id = 2, uid = "a", title = "Weekly")
            .copy(masterId = 1, recurrenceId = NOW, dtstart = NOW, isAllDay = true, isDirty = true)

        sync()

        val body = remote.resources.values.single().body
        assertThat(body).contains("RECURRENCE-ID;TZID=Europe/Berlin:20260301T130000")
        assertThat(body).doesNotContain("RECURRENCE-ID;VALUE=DATE")
    }

    @Test fun `an edited task goes up with a raised SEQUENCE, which is kept`() {
        remote.put("one.ics", vtodo("a", "Old"))
        store.rows += task(id = 1, uid = "a", title = "New")
            .copy(href = "http://server/dav/tasks/one.ics", etag = "e-one.ics", sequence = 2, isDirty = true)

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:3")
        assertThat(store.rows.single().sequence).isEqualTo(3)
    }

    @Test fun `a new task goes up at its own SEQUENCE`() {
        store.rows += task(id = 1, uid = "a", title = "Write it down").copy(isDirty = true)

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:0")
        assertThat(store.rows.single().sequence).isEqualTo(0)
    }

    @Test fun `a scheduled task leaves SEQUENCE to its organiser`() {
        remote.put("one.ics", vtodo("a", "Old"))
        store.rows += task(id = 1, uid = "a", title = "New").copy(
            href = "http://server/dav/tasks/one.ics",
            etag = "e-one.ics",
            sequence = 2,
            isDirty = true,
            unknownProperties = "ORGANIZER:mailto:boss@example.com",
        )

        sync()

        assertThat(remote.resources.values.single().body).contains("SEQUENCE:2")
    }

    // -------------------------------------------------------------- conflict

    @Test fun `an edit to a task deleted on the server loses`() {
        store.rows += task(id = 1, uid = "a", title = "Mine")
            .copy(href = "http://server/dav/tasks/gone.ics", etag = "e", isDirty = true)

        val report = sync()

        assertThat(store.rows).isEmpty()
        assertThat(report.discardedEdits.single().cause)
            .isEqualTo(SyncNotice.Cause.DELETED_ON_SERVER)
    }

    // -------------------------------------------------------------- deletion

    @Test fun `a task deleted before it was ever uploaded is never DELETEd`() {
        store.rows += task(id = 1, uid = "a").copy(isDeleted = true, isDirty = true)

        sync()

        // A DELETE here would 404 on every sync, forever.
        assertThat(remote.log).containsExactly("LIST")
        assertThat(store.rows).isEmpty()
    }

    @Test fun `a deleted occurrence is dropped from the store once the PUT lands`() {
        remote.put("one.ics", vtodo("a", "Weekly"))
        store.rows += task(id = 1, uid = "a", title = "Weekly")
            .copy(
                href = "http://server/dav/tasks/one.ics",
                etag = "e-one.ics",
                rrule = "FREQ=WEEKLY",
            )
        store.rows += task(id = 2, uid = "a", title = "Weekly")
            .copy(
                href = "http://server/dav/tasks/one.ics",
                etag = "e-one.ics",
                masterId = 1,
                recurrenceId = NOW,
                isDeleted = true,
                isDirty = true,
            )

        sync()

        // The occurrence left the body, so the PUT is its deletion. Marking the
        // tombstone synced instead strands is_deleted = 1 with is_dirty = 0,
        // which no phase can reach and which the unique index on
        // (list_id, uid, recurrence_id) turns into a permanent failure to re-add.
        assertThat(remote.log.any { it.startsWith("UPDATE one.ics") }).isTrue()
        assertThat(remote.log.none { it.startsWith("DELETE") }).isTrue()
        assertThat(store.rows.none { it.isDeleted }).isTrue()
        assertThat(store.rows.map { it.id }).containsExactly(1L)
        // FakeStore models neither the unique index on (list_id, uid,
        // recurrence_id) nor the master_id cascade, so the permanent-failure-to-
        // re-add consequence is reasoned about, not asserted here.
        assertThat(store.rows.single().isDirty).isFalse()
    }

    @Test fun `a tombstoned master with a live override keeps its row`() {
        remote.put("one.ics", vtodo("a", "Series"))
        store.rows += task(id = 1, uid = "a", title = "Series").copy(
            href = "http://server/dav/tasks/one.ics",
            etag = "e-one.ics",
            isDeleted = true,
            isDirty = true,
        )
        store.rows += task(id = 2, uid = "a", title = "Series").copy(
            href = "http://server/dav/tasks/one.ics",
            etag = "e-one.ics",
            masterId = 1,
            recurrenceId = NOW,
        )

        sync()

        // ⚠️ The shape an older version of markDeleted left behind: the master
        // tombstoned, its overrides live. Read as rows.all it was "partly
        // deleted", so it went to the upload phase, no DELETE was ever sent, and
        // it ended is_deleted = 1, is_dirty = 0 with a matching ETag — beyond
        // every phase's reach, gone here and still there for everyone else. The
        // master's tombstone is the resource's, so the next sync finishes what
        // the user asked for.
        assertThat(remote.log).contains("DELETE one.ics if-match=e-one.ics")
        assertThat(store.rows).isEmpty()
    }

    @Test fun `a task recreated under a new href is repointed, not swept`() {
        // Another client deleted one.ics and recreated the same UID as two.ics.
        remote.put("two.ics", vtodo("a", "Buy milk"))
        store.rows += task(id = 5, uid = "a", title = "Buy milk")
            .copy(
                href = "http://server/dav/tasks/one.ics",
                etag = "e-one.ics",
                sortOrder = 42,
                color = 0xFF0000,
            )

        val report = sync()

        // The download re-points row 5; a sweep reading the pre-download list
        // would purge it by id and lose the local-only columns for good.
        val row = store.rows.single()
        assertThat(row.id).isEqualTo(5)
        assertThat(row.href).isEqualTo("http://server/dav/tasks/two.ics")
        assertThat(row.sortOrder).isEqualTo(42)
        assertThat(row.color).isEqualTo(0xFF0000)
        assertThat(report.deletedLocally).isEqualTo(0)
        assertThat(report.downloaded).isEqualTo(1)
    }

    @Test fun `a RELATED-TO removed on the server unparents the task`() {
        remote.put("parent.ics", vtodo("parent", "Top"))
        remote.put("child.ics", vtodo("child", "Sub", extra = "RELATED-TO;RELTYPE=PARENT:parent"))
        sync()
        assertThat(store.rows.single { it.uid == "child" }.parentId).isNotNull()

        remote.put("child.ics", vtodo("child", "Sub"), eTag = "e-2")
        sync()

        // Carrying the old parent_id forward would re-upload, on the next local
        // edit, the relationship the user deleted elsewhere.
        assertThat(store.rows.single { it.uid == "child" }.parentId).isNull()
    }

    // ---------------------------------------------------------- name clashes

    @Test fun `a name taken by another task gets a fresh one`() {
        remote.put("a.ics", vtodo("somebody-else", "Not ours"))
        store.rows += task(id = 1, uid = "a", title = "Ours").copy(isDirty = true)

        sync()

        val ours = store.rows.single { it.uid == "a" }
        assertThat(ours.href).isNotEqualTo("http://server/dav/tasks/a.ics")
        assertThat(ours.href).endsWith(".ics")
        assertThat(ours.isDirty).isFalse()
    }

    @Test fun `a name taken by the same task is adopted`() {
        // A previous run's PUT whose answer we never saw.
        remote.put("a.ics", vtodo("a", "Uploaded last time"))
        store.rows += task(id = 1, uid = "a", title = "Ours").copy(isDirty = true)

        sync()

        assertThat(remote.resources).hasSize(1)
        assertThat(store.rows.single().href).isEqualTo("http://server/dav/tasks/a.ics")
    }

    // ------------------------------------------------------------ protection

    @Test fun `a confidential task in a shared collection is not written back`() {
        remote.shared = true
        remote.put("one.ics", vtodo("a", "Secret"))
        store.rows += task(id = 1, uid = "a", title = "Secret").copy(
            href = "http://server/dav/tasks/one.ics",
            etag = "e-one.ics",
            classification = 2,
            isDirty = true,
        )

        val report = sync()

        // ⚠️ Nextcloud's CalendarObject::get() serves a whitelist-reduced copy of
        // a confidential object from a share while leaving the ETag untouched.
        // Writing that back destroys the owner's task, and the ETag matches.
        assertThat(remote.log).containsExactly("LIST")
        assertThat(report.quarantined.single().reason).contains("reduced copy")
    }

    @Test fun `a confidential task the user owns is written normally`() {
        remote.shared = false
        remote.put("one.ics", vtodo("a", "Secret"))
        store.rows += task(id = 1, uid = "a", title = "Secret").copy(
            href = "http://server/dav/tasks/one.ics",
            etag = "e-one.ics",
            classification = 2,
            isDirty = true,
        )

        sync()

        assertThat(remote.log).contains("UPDATE one.ics if-match=e-one.ics")
    }

    // -------------------------------------------------------------- failures

    @Test fun `a rename into a name another task took keeps both rows`() {
        store.rows += task(id = 1, uid = "a", title = "Moved")
            .copy(href = "http://server/dav/tasks/one.ics", etag = "e-old")
        // Fetched in insertion order, so the rename is applied first and leaves
        // the index entry for `one.ics` behind.
        remote.put("two.ics", vtodo("a", "Moved"))
        remote.put("one.ics", vtodo("b", "A different task at the old name"))

        sync()

        // ⚠️ `one.ics` now holds somebody else, and row 1 no longer lives there
        // — reading it out of a stale index entry deletes the task the rename
        // just repaired.
        assertThat(store.rows.map { it.uid }).containsExactly("a", "b")
    }

    // ------------------------------------------------------------------ move

    @Test fun `a task moved to another collection leaves the old one and is created in the new`() {
        remote.put("one.ics", vtodo("a", "Milk"))
        sync()
        val row = store.rows.single()
        val other = TaskListEntity(id = 2, name = "Other", color = 0, accountId = 7, href = "http://server/dav/other/")
        val otherRemote = FakeRemote("http://server/dav/other/".toHttpUrl())

        val plan = TaskMove.plan(row.copy(listId = other.id), row, emptyList(), true, null)
        plan.update.forEach(store::update)
        plan.tombstone?.let(store::insert)

        val syncer = taskSyncer(store, NOW)
        syncer.sync(list.toLocalCollection(), remote, quarantine)
        syncer.sync(other.toLocalCollection(), otherRemote, quarantine)

        // ⚠️ Keeping the href would have PUT the edit back into the old
        // collection, and the new one would never have heard of it.
        assertThat(remote.log).contains("DELETE one.ics if-match=e-one.ics")
        assertThat(remote.resources).isEmpty()
        assertThat(otherRemote.resources).hasSize(1)
        val moved = store.rows.single()
        assertThat(moved.id).isEqualTo(row.id)
        assertThat(moved.listId).isEqualTo(other.id)
        assertThat(moved.href).startsWith("http://server/dav/other/")
        assertThat(moved.isDirty).isFalse()
    }

    @Test fun `a move that lost to a server edit brings the server's copy back`() {
        remote.put("one.ics", vtodo("a", "Milk"))
        sync()
        val row = store.rows.single()
        val plan = TaskMove.plan(row.copy(listId = 2), row, emptyList(), true, null)
        plan.update.forEach(store::update)
        plan.tombstone?.let(store::insert)
        remote.put("one.ics", vtodo("a", "Oat milk"), eTag = "e-2")

        val report = sync()

        // The DELETE is conditional, so a newer copy on the server survives and
        // is downloaded again rather than destroyed.
        assertThat(remote.resources).hasSize(1)
        assertThat(store.rowsIn(list.id).single().title).isEqualTo("Oat milk")
        assertThat(report.discardedEdits.single().cause).isEqualTo(SyncNotice.Cause.DELETE_LOST)
    }

    // ------------------------------------------------------------- reminders

    private val due = Instant.parse("2026-03-05T09:00:00Z")
    private val alarm15 = "BEGIN:VALARM\r\nACTION:DISPLAY\r\nX-WR-ALARMUID:srv-1\r\n" +
        "TRIGGER;RELATED=END:-PT15M\r\nEND:VALARM"

    private fun alarm(taskId: Long, minutes: Int, uid: String = "a-$minutes") =
        TaskAlarmEntity(taskId = taskId, minutesBefore = minutes, uid = uid)

    @Test fun `an upload carries the task's reminders as VALARMs`() {
        store.rows += task(id = 1, uid = "a", title = "Pay rent").copy(due = due, isDirty = true)
        store.alarms += alarm(1, 15, uid = "a-1")

        sync()

        val body = remote.resources.values.single().body
        assertThat(body).contains("BEGIN:VALARM")
        assertThat(body).contains("TRIGGER;RELATED=END:-PT15M")
        assertThat(body).contains("X-WR-ALARMUID:a-1")
    }

    @Test fun `the alarm keeps its identity across uploads`() {
        store.rows += task(id = 1, uid = "a", title = "Pay rent").copy(due = due, isDirty = true)
        store.alarms += alarm(1, 15, uid = "a-1")
        sync()
        val first = remote.resources.values.single().body
        store.rows[0] = store.rows[0].copy(title = "Pay the rent", isDirty = true)

        sync()

        val second = remote.resources.values.single().body
        assertThat(second).isNotEqualTo(first)
        assertThat(second).contains("X-WR-ALARMUID:a-1")
    }

    @Test fun `a downloaded alarm becomes a reminder and leaves the residue`() {
        remote.put("one.ics", vtodo("a", "Pay rent", extra = "DUE:20260305T090000Z\r\n$alarm15"))

        sync()

        val row = store.rows.single()
        val reminder = store.alarms.single()
        assertThat(reminder.taskId).isEqualTo(row.id)
        assertThat(reminder.minutesBefore).isEqualTo(15)
        assertThat(reminder.uid).isEqualTo("srv-1")
        assertThat(row.unknownProperties.orEmpty()).doesNotContain("VALARM")
        assertThat(row.isDirty).isFalse()
    }

    @Test fun `a re-download keeps the reminder's row, and a removal on the server clears it`() {
        remote.put("one.ics", vtodo("a", "Pay rent", extra = "DUE:20260305T090000Z\r\n$alarm15"))
        sync()
        val id = store.alarms.single().id
        remote.put("one.ics", vtodo("a", "Pay the rent", extra = "DUE:20260305T090000Z\r\n$alarm15"), eTag = "e-2")

        sync()

        // Matched by identity, so the row is updated in place rather than churned.
        assertThat(store.alarms.single().id).isEqualTo(id)

        remote.put("one.ics", vtodo("a", "Pay the rent", extra = "DUE:20260305T090000Z"), eTag = "e-3")
        sync()

        assertThat(store.alarms).isEmpty()
        // Turned off elsewhere: "none", so the device default does not take over.
        assertThat(store.rows.single().remindersOff).isTrue()
    }

    @Test fun `a task that never had alarms still takes the default`() {
        remote.put("one.ics", vtodo("a", "Pay rent", extra = "DUE:20260305T090000Z"))

        sync()

        assertThat(store.rows.single().remindersOff).isFalse()
    }

    @Test fun `an all-day reminder at a time of its own round-trips from midnight`() {
        // 09:00 on the day.
        store.rows += task(id = 1, uid = "a", title = "Pay rent")
            .copy(due = Instant.parse("2026-03-05T00:00:00Z"), isAllDay = true, isDirty = true)
        store.alarms += alarm(1, -9 * 60, uid = "a-1")
        sync()
        val sent = remote.resources.values.single()
        assertThat(sent.body).contains("TRIGGER;RELATED=END:PT9H")

        sent.eTag = de.jeanlucmakiola.caldav.ETag("e-2", weak = false)
        sync()

        assertThat(store.alarms.single().minutesBefore).isEqualTo(-9 * 60)
    }

    @Test fun `an alarm coming back as we sent it keeps the lead the wire could not carry`() {
        // A lead past due is clamped to "at due" on the way out.
        store.rows += task(id = 1, uid = "a", title = "Pay rent").copy(due = due, isDirty = true)
        store.alarms += alarm(1, -15, uid = "a-1")
        sync()
        val sent = remote.resources.values.single()
        assertThat(sent.body).contains("TRIGGER;RELATED=END:PT0S")

        sent.eTag = de.jeanlucmakiola.caldav.ETag("e-2", weak = false)
        sync()

        assertThat(store.alarms.single().minutesBefore).isEqualTo(-15)
    }

    @Test fun `a before-start reminder on a task without a start survives the round trip`() {
        store.rows += task(id = 1, uid = "a", title = "Pay rent").copy(due = due, isDirty = true)
        store.alarms += alarm(1, 10, uid = "s-1").copy(reference = AlarmReference.START)
        sync()
        val sent = remote.resources.values.single()
        // Sent from DUE, which is what the planner fires it from.
        assertThat(sent.body).contains("TRIGGER;RELATED=END:-PT10M")

        sent.eTag = de.jeanlucmakiola.caldav.ETag("e-2", weak = false)
        sync()

        assertThat(store.alarms.single().reference).isEqualTo(AlarmReference.START)
    }

    @Test fun `an override without alarms has none, whatever its master carries`() {
        val body = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" +
            "BEGIN:VTODO\r\nUID:s\r\nSUMMARY:Water\r\nDUE:20260305T090000Z\r\nRRULE:FREQ=DAILY\r\n" +
            "$alarm15\r\nEND:VTODO\r\n" +
            "BEGIN:VTODO\r\nUID:s\r\nSUMMARY:Water (late)\r\nRECURRENCE-ID:20260306T090000Z\r\n" +
            "DUE:20260306T120000Z\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        remote.put("s.ics", body)

        sync()

        val master = store.rows.single { it.recurrenceId == null }
        assertThat(store.alarms.map { it.taskId }).containsExactly(master.id)
    }

    @Test fun `a 412 discards a local reminder edit along with the rest`() {
        remote.put("one.ics", vtodo("a", "Pay rent", extra = "DUE:20260305T090000Z\r\n$alarm15"), eTag = "newer")
        store.rows += task(id = 1, uid = "a", title = "Pay rent")
            .copy(href = "http://server/dav/tasks/one.ics", etag = "stale", due = due, isDirty = true)
        store.alarms += alarm(1, 60)

        sync()

        assertThat(store.alarms.map { it.minutesBefore }).containsExactly(15)
    }

    // ------------------------------------------------------- duplicates (#213)

    private val oneIcs = "http://server/dav/tasks/one.ics"

    @Test fun `two masters for one task heal into one row with the server's body`() {
        store.rows += task(id = 1, uid = "a", title = "Old", href = oneIcs).copy(etag = "E1")
        store.rows += task(id = 2, uid = "a", title = "Old", href = oneIcs).copy(etag = "E1")
        remote.put("one.ics", vtodo("a", "New", extra = "PERCENT-COMPLETE:50"), eTag = "E2")

        sync()

        val row = store.rows.single()
        assertThat(row.title).isEqualTo("New")
        assertThat(row.percentComplete).isEqualTo(50)
        assertThat(row.etag).isEqualTo("E2")

        remote.log.clear()
        sync()
        // Healed for good: the next run has nothing to fetch.
        assertThat(remote.log).containsExactly("LIST")
    }

    @Test fun `a duplicate appearing mid-run is collapsed when its resource is applied`() {
        store.rows += task(id = 1, uid = "a", title = "Old", href = oneIcs).copy(etag = "E1")
        remote.put("one.ics", vtodo("a", "New"), eTag = "E2")
        // Another writer inserting the same master after this run's start-of-run repair.
        val racing = object : de.jeanlucmakiola.caldav.RemoteCalendar by remote {
            override fun list() = remote.list().also {
                store.rows += task(id = 2, uid = "a", title = "Old", href = oneIcs).copy(etag = "E1")
            }
        }

        taskSyncer(store, NOW).sync(list.toLocalCollection(), racing, quarantine, true)

        val row = store.rows.single()
        assertThat(row.title).isEqualTo("New")
        assertThat(row.etag).isEqualTo("E2")
    }

    @Test fun `deleting a duplicated task sends the current etag and does not come back`() {
        // The older row kept the ETag of the first download; the newer one was
        // updated by every download since.
        store.rows += task(id = 1, uid = "a", title = "Old", href = oneIcs)
            .copy(etag = "E1", isDeleted = true, isDirty = true)
        store.rows += task(id = 2, uid = "a", title = "New", href = oneIcs)
            .copy(etag = "E2", isDeleted = true, isDirty = true)
        remote.put("one.ics", vtodo("a", "New"), eTag = "E2")

        val report = sync()

        assertThat(remote.log).contains("DELETE one.ics if-match=E2")
        assertThat(remote.resources).isEmpty()
        assertThat(store.rows).isEmpty()
        assertThat(report.deletedRemotely).isEqualTo(1)

        sync()
        assertThat(store.rows).isEmpty()
    }

    @Test fun `a delete takes its etag from the master, not from an override listed first`() {
        store.rows += task(id = 1, uid = "a", href = oneIcs)
            .copy(etag = "E1", recurrenceId = NOW, masterId = 2, isDeleted = true, isDirty = true)
        store.rows += task(id = 2, uid = "a", href = oneIcs).copy(etag = "E2", isDeleted = true, isDirty = true)
        remote.put("one.ics", vtodo("a", "Series"), eTag = "E2")

        sync()

        assertThat(remote.log).contains("DELETE one.ics if-match=E2")
        assertThat(store.rows).isEmpty()
    }

    @Test fun `collapsing keeps a live row over a tombstone and moves its overrides`() {
        store.rows += task(id = 1, uid = "a", href = oneIcs).copy(etag = "E2")
        store.rows += task(id = 2, uid = "a", href = oneIcs).copy(etag = "E2", isDeleted = true, isDirty = true)
        store.rows += task(id = 3, uid = "a", href = oneIcs).copy(etag = "E2", recurrenceId = NOW, masterId = 2)
        store.rows += task(id = 4, uid = "child").copy(parentId = 2)
        remote.put("one.ics", vtodo("a", "Kept"), eTag = "E2")

        sync()

        assertThat(store.collapses).containsExactly(1L to listOf(2L))
        assertThat(remote.log.none { it.startsWith("DELETE") }).isTrue()
        assertThat(store.rows.single { it.id == 4L }.parentId).isEqualTo(1)
        assertThat(store.rows.map { it.id }).doesNotContain(2L)
    }

    @Test fun `a resource holding the same occurrence twice is quarantined, not inserted twice`() {
        val body = "BEGIN:VCALENDAR\r\nVERSION:2.0\r\n" +
            "BEGIN:VTODO\r\nUID:a\r\nSUMMARY:First\r\nEND:VTODO\r\n" +
            "BEGIN:VTODO\r\nUID:a\r\nSUMMARY:Second\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        remote.put("one.ics", body)

        val report = sync()

        assertThat(store.rows).isEmpty()
        assertThat(report.quarantined.single().href).isEqualTo(oneIcs)
        assertThat(report.quarantined.single().failures).isEqualTo(1)
    }

    private fun task(
        id: Long,
        uid: String,
        title: String? = null,
        href: String? = null,
    ) = TaskEntity(id = id, listId = list.id, uid = uid, title = title, href = href)

    private fun vtodo(uid: String, summary: String, extra: String? = null) = buildString {
        append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VTODO\r\n")
        append("UID:$uid\r\nSUMMARY:$summary\r\n")
        extra?.let { append("$it\r\n") }
        append("END:VTODO\r\nEND:VCALENDAR\r\n")
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-03-01T12:00:00Z")
    }
}
