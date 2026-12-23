package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SqlChunksTest {

    @Test
    fun `ids are split so no query binds more than the limit`() {
        val ids = (1L..2_100L).toList()
        val chunks = inSelections("_id", ids, filter = "deleted = ?", filterArgs = listOf("0"))

        assertThat(chunks.map { it.second.size }).containsExactly(999, 999, 105).inOrder()
        assertThat(chunks.flatMap { (_, args) -> args.dropLast(1) }).isEqualTo(ids.map(Long::toString))
        assertThat(chunks.all { (_, args) -> args.last() == "0" }).isTrue()
        assertThat(chunks.first().first).endsWith("?) AND (deleted = ?)")
    }

    @Test
    fun `repeated ids are bound once, and none give no query`() {
        assertThat(inSelections("_id", listOf(3L, 3L, 4L)).single().second).asList().containsExactly("3", "4")
        assertThat(inSelections("_id", emptyList())).isEmpty()
    }
}
