package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskGrouping
import org.junit.jupiter.api.Test
import java.time.LocalDate

class TaskGroupingPrefsTest {

    @Test
    fun `groupings decode per view and keep only the current store's lists`() {
        val decoded = decodeGroupings(
            setOf("DAY|smart:UPCOMING", "PRIORITY|list:OWN:5", "LIST|list:PROVIDER:5", "DAY|tag:work", "BOGUS|saved:1", "DAY|"),
            mode = "OWN",
        )
        assertThat(decoded).containsExactly(
            "smart:UPCOMING", TaskGrouping.DAY,
            "list:5", TaskGrouping.PRIORITY,
            "tag:work", TaskGrouping.DAY,
        )
    }

    @Test
    fun `a view without a stored grouping groups by due date`() {
        val settings = Settings(groupings = mapOf("list:5" to TaskGrouping.PRIORITY))
        assertThat(settings.groupingFor(TaskFilter.OfList(5))).isEqualTo(TaskGrouping.PRIORITY)
        assertThat(settings.groupingFor(TaskFilter.OfList(6))).isEqualTo(TaskGrouping.DUE)
        assertThat(settings.groupingFor(TaskFilter.Smart(SmartList.ALL))).isEqualTo(TaskGrouping.DUE)
    }

    @Test
    fun `stored list keys only read back in their own store`() {
        assertThat(unscopeListKey("list:OWN:5", "OWN")).isEqualTo("list:5")
        assertThat(unscopeListKey("list:PROVIDER:5", "OWN")).isNull()
        assertThat(unscopeListKey("COMPLETED", "OWN")).isEqualTo("COMPLETED")
        assertThat(unscopeListKey("priority:HIGH", "OWN")).isEqualTo("priority:HIGH")
    }

    @Test
    fun `collapsed day groups that have passed are dropped`() {
        val today = LocalDate.of(2026, 11, 17)
        val kept = dropPastDays(
            setOf("COMPLETED", "priority:LOW", "day:2026-11-16", "day:2026-11-18", "day:garbage"),
            today,
        )
        assertThat(kept).containsExactly("COMPLETED", "priority:LOW", "day:2026-11-18")
    }
}
