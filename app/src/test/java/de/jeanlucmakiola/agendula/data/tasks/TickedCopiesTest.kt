package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class TickedCopiesTest {

    private val now = 100L * 24 * 60 * 60 * 1000

    private fun tick(copy: Long, daysAgo: Long, parentUid: String? = "routine") =
        Tick(copy, seriesId = 1, before = null, after = null, at = now - daysAgo * 24 * 60 * 60 * 1000, parentUid = parentUid)

    @Test
    fun `a tick past the horizon goes, and its sub-task copy stays known with its parent`() {
        val ticks = mapOf(
            "org.dmfs.tasks|1|10" to tick(copy = 7, daysAgo = 31),
            "org.dmfs.tasks|1|20" to tick(copy = 8, daysAgo = 2),
            "org.dmfs.tasks|2|10" to tick(copy = 10, daysAgo = 35, parentUid = null),
            "org.tasks.opentasks|5|10" to tick(copy = 9, daysAgo = 40, parentUid = "other"),
            "garbage" to null,
        )

        val (stale, known) = TickedCopies.expire(ticks, now)

        assertThat(stale).containsExactly("org.dmfs.tasks|1|10", "org.dmfs.tasks|2|10", "org.tasks.opentasks|5|10", "garbage")
        // A top-level routine's copy (no parent) is not kept.
        assertThat(known).containsExactly("org.dmfs.tasks", mapOf(7L to "routine"), "org.tasks.opentasks", mapOf(9L to "other"))
    }

    @Test
    fun `nothing expires inside the horizon`() {
        val (stale, known) = TickedCopies.expire(mapOf("a|1|1" to tick(copy = 3, daysAgo = 29)), now)
        assertThat(stale).isEmpty()
        assertThat(known).isEmpty()
    }
}
