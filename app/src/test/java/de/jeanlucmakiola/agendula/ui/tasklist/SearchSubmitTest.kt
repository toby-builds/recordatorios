package de.jeanlucmakiola.agendula.ui.tasklist

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskSearch
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test

class SearchSubmitTest {

    private val completed = testTask(id = 1, title = "Bread", status = TaskStatus.COMPLETED)

    @Test
    fun `submitting a completed title reopens it`() {
        val result = TaskSearch.inList(listOf(completed), "bread")

        assertThat(result.submitAction(canCreate = true)).isEqualTo(SearchSubmit.Reopen(completed))
    }

    @Test
    fun `submitting a new title creates it, trimmed`() {
        val result = TaskSearch.inList(listOf(completed), " Milk ")

        assertThat(result.submitAction(canCreate = true)).isEqualTo(SearchSubmit.Create("Milk"))
        assertThat(result.submitAction(canCreate = false)).isNull()
    }

    @Test
    fun `submitting an open title or a read-only one does nothing`() {
        val open = testTask(id = 2, title = "Milk")
        assertThat(TaskSearch.inList(listOf(open), "milk").submitAction(canCreate = true)).isNull()

        val readOnly = completed.copy(isReadOnly = true)
        assertThat(TaskSearch.inList(listOf(readOnly), "bread").submitAction(canCreate = true)).isNull()
    }
}
