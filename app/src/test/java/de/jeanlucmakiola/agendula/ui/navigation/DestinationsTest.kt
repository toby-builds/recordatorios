package de.jeanlucmakiola.agendula.ui.navigation

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskFilter
import org.junit.jupiter.api.Test

class DestinationsTest {

    @Test
    fun `task detail carries the occurrence only when there is one`() {
        assertThat(Dest.TaskDetail.build(7)).isEqualTo("taskDetail/7")
        assertThat(Dest.TaskDetail.build(7, 1_700_000_000_000)).isEqualTo("taskDetail/7?occ=1700000000000")
        assertThat(Dest.TaskDetail.route).isEqualTo("taskDetail/{taskId}?occ={occ}")
    }

    @Test
    fun `settings opens on the hub unless a section is named`() {
        assertThat(Dest.Settings.build()).isEqualTo(Dest.SETTINGS)
        assertThat(Dest.Settings.build(Dest.Settings.SECTION_ACCOUNTS)).isEqualTo("settings?section=Accounts")
    }

    @Test
    fun `a saved filter routes by id and comes back from its arguments`() {
        assertThat(Dest.TaskList.build(TaskFilter.Saved(5))).isEqualTo("taskList?filterId=5")
        assertThat(Dest.TaskList.filterOf(smart = null, listId = Dest.NO_ID, filterId = 5)).isEqualTo(TaskFilter.Saved(5))
        assertThat(Dest.FilterEdit.build()).isEqualTo("filterEdit")
        assertThat(Dest.FilterEdit.build(5)).isEqualTo("filterEdit?filterId=5")
        assertThat(Dest.TaskEdit.buildNew(filterId = 5)).isEqualTo("taskEdit?filterId=5")
    }

    @Test
    fun `a list opened from a scoped view carries the view`() {
        assertThat(Dest.TaskList.build(TaskFilter.OfList(3), scopeViewId = 2)).isEqualTo("taskList?listId=3&view=2")
        assertThat(Dest.TaskList.build(TaskFilter.OfList(3))).isEqualTo("taskList?listId=3")
        assertThat(Dest.EditView.build(4)).isEqualTo("views/4")
    }

    @Test
    fun `a new task's tags come back one by one, and the quick-add mark and time with them`() {
        assertThat(Dest.TaskEdit.tagsOf("work\nurgent")).containsExactly("work", "urgent").inOrder()
        assertThat(Dest.TaskEdit.tagsOf(null)).isEmpty()
        assertThat(Dest.TaskEdit.tagsOf("")).isEmpty()
        val route = Dest.TaskEdit.buildNew(due = java.time.LocalDate.of(2026, 12, 4), dueTime = java.time.LocalTime.of(14, 30), fromQuickAdd = true)
        assertThat(route).isEqualTo("taskEdit?due=2026-12-04&dueTime=14:30&fromQuickAdd=true")
    }

    @Test
    fun `a typed range and the typed-date mark ride along`() {
        val day = java.time.LocalDate.of(2026, 12, 4)
        val route = Dest.TaskEdit.buildNew(
            due = day, dueTime = java.time.LocalTime.of(14, 0), endTime = java.time.LocalTime.of(15, 0), quickDate = true,
        )
        assertThat(route).isEqualTo("taskEdit?due=2026-12-04&dueTime=14:00&endTime=15:00&quickDate=true")
        // An end without a time, or a mark without a date, means nothing.
        assertThat(Dest.TaskEdit.buildNew(due = day, endTime = java.time.LocalTime.of(15, 0))).isEqualTo("taskEdit?due=2026-12-04")
        assertThat(Dest.TaskEdit.buildNew(quickDate = true)).isEqualTo("taskEdit")
    }
}
