package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class DuplicateRowsTest {

    private fun row(id: Long, dirty: Boolean = false, deleted: Boolean = false, modified: Long? = null, etag: String? = null) =
        TaskEntity(id = id, listId = 1, uid = "u", title = "t", isDirty = dirty, isDeleted = deleted, etag = etag,
            lastModified = modified?.let { Instant.fromEpochSeconds(it) })

    @Test
    fun `the latest edit wins between two dirty rows (#213)`() {
        assertThat(DuplicateRows.survivor(listOf(row(1, dirty = true, modified = 200), row(2, dirty = true, modified = 100))).id).isEqualTo(1)
    }

    @Test
    fun `a dirty row beats a newer clean one, a live row a tombstone`() {
        assertThat(DuplicateRows.survivor(listOf(row(1, dirty = true), row(2))).id).isEqualTo(1)
        assertThat(DuplicateRows.survivor(listOf(row(1), row(2, deleted = true, dirty = true))).id).isEqualTo(1)
    }

    @Test
    fun `the row holding the arriving ETag wins, otherwise the newest`() {
        assertThat(DuplicateRows.survivor(listOf(row(1, etag = "b"), row(2, etag = "a")), eTag = "b").id).isEqualTo(1)
        assertThat(DuplicateRows.survivor(listOf(row(1), row(2))).id).isEqualTo(2)
    }
}
