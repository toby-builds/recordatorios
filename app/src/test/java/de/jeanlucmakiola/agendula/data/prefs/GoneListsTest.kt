package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import org.junit.jupiter.api.Test

class GoneListsTest {

    private val present = setOf(1L, 2L)

    @Test
    fun `a gone list's persistence goes, another store's stays`() {
        val entries = setOf("OWN:1=ALWAYS", "OWN:3=NEVER", "EXTERNAL:3=ALWAYS", "junk")
        assertThat(withoutGoneLists(entries, ListEntry.PERSISTENCE, "OWN", present))
            .containsExactly("OWN:1=ALWAYS", "EXTERNAL:3=ALWAYS", "junk")
    }

    @Test
    fun `a gone list is no longer hidden from smart lists`() {
        assertThat(withoutGoneLists(setOf("OWN:2", "OWN:9", "EXTERNAL:9"), ListEntry.HIDDEN, "OWN", present))
            .containsExactly("OWN:2", "EXTERNAL:9")
    }

    @Test
    fun `a gone list's grouping goes, other views' stay`() {
        val entries = setOf("DAY|list:OWN:1", "PRIORITY|list:OWN:7", "LIST|list:EXTERNAL:7", "DAY|smart:UPCOMING", "DAY|tag:7")
        assertThat(withoutGoneLists(entries, ListEntry.GROUPING, "OWN", present))
            .containsExactly("DAY|list:OWN:1", "LIST|list:EXTERNAL:7", "DAY|smart:UPCOMING", "DAY|tag:7")
    }

    @Test
    fun `a gone list's folded group goes, other groups stay`() {
        val entries = setOf("list:OWN:2", "list:OWN:5", "list:EXTERNAL:5", "COMPLETED", "day:2026-11-20")
        assertThat(withoutGoneLists(entries, ListEntry.COLLAPSED, "OWN", present))
            .containsExactly("list:OWN:2", "list:EXTERNAL:5", "COMPLETED", "day:2026-11-20")
    }

    @Test
    fun `another external provider's lists are kept apart, the first one's stay where they were`() {
        assertThat(listScope(StorageMode.OWN, null, "org.dmfs.tasks")).isEqualTo("OWN")
        assertThat(listScope(StorageMode.EXTERNAL, "org.dmfs.tasks", null)).isEqualTo("EXTERNAL")
        assertThat(listScope(StorageMode.EXTERNAL, "org.dmfs.tasks", "org.dmfs.tasks")).isEqualTo("EXTERNAL")
        val other = listScope(StorageMode.EXTERNAL, "org.tasks.opentasks", "org.dmfs.tasks")
        assertThat(other).isEqualTo("EXTERNAL@org.tasks.opentasks")

        val entries = setOf("EXTERNAL:3=ALWAYS", "$other:3=NEVER", "$other:4=ALWAYS")
        assertThat(withoutGoneLists(entries, ListEntry.PERSISTENCE, other, setOf(3L)))
            .containsExactly("EXTERNAL:3=ALWAYS", "$other:3=NEVER")
        assertThat(withoutGoneLists(entries, ListEntry.PERSISTENCE, "EXTERNAL", setOf(9L)))
            .containsExactly("$other:3=NEVER", "$other:4=ALWAYS")
        assertThat(parseListPersistence(entries, "EXTERNAL")).containsExactly(3L, ListPersistence.ALWAYS)
    }
}
