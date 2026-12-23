package de.jeanlucmakiola.agendula.data.sync

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.caldav.ChangeSet
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.RemoteRef
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test
import kotlin.time.Instant

/** RFC 6578, where the task mapping decides the outcome; the rest is floret-kit's. */
class IncrementalSyncTest {

    private val store = FakeStore()
    private val remote = FakeRemote()
    private val quarantine = mutableMapOf<String, Int>()
    private val list = TaskListEntity(
        id = 1,
        name = "Tasks",
        color = 0,
        accountId = 7,
        href = "http://server/dav/tasks/",
        syncToken = "urn:x:1",
    )

    init {
        remote.supportsSyncCollection = true
        remote.syncToken = "urn:x:from-propfind"
    }

    private fun sync(fullDue: Boolean = false) =
        taskSyncer(store, NOW).sync(list.toLocalCollection(), remote, quarantine, fullDue)

    // ---------------------------------------------------------- membership

    @Test fun `delete-then-recreate at the same href replaces the old task`() {
        store.rows += task(id = 1, uid = "old")
            .copy(href = "http://server/dav/tasks/one.ics", etag = "e-old")
        remote.put("one.ics", vtodo("new", "A different task"), eTag = "e-new")
        remote.changePages += page(changed = listOf("one.ics"), token = "urn:x:2")

        sync()

        // ⚠️ Reported as a *change*, not as a removal plus an addition — so the
        // UID in the body is the only thing that says the old task is gone.
        assertThat(store.rows.map { it.uid }).containsExactly("new")
    }

    // --------------------------------------------------------------- setup

    private fun page(
        changed: List<String> = emptyList(),
        token: String?,
    ) = ChangeSet.Page(
        changed = changed.map {
            RemoteRef("http://server/dav/tasks/$it".toHttpUrl(), ETag("e-changed", weak = false))
        },
        removed = emptyList(),
        token = token,
        truncated = false,
    )

    private fun task(id: Long, uid: String, title: String? = null) =
        TaskEntity(id = id, listId = list.id, uid = uid, title = title)

    private fun vtodo(uid: String, summary: String) =
        "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nBEGIN:VTODO\r\nUID:$uid\r\n" +
            "SUMMARY:$summary\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"

    private companion object {
        val NOW: Instant = Instant.parse("2026-03-01T12:00:00Z")
    }
}
