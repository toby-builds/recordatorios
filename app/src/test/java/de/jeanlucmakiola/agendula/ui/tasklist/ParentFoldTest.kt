package de.jeanlucmakiola.agendula.ui.tasklist

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test

/** A task picked "Add subtask" on expands into its add row, setting or not (#218). */
class ParentFoldTest {

    @Test
    fun `a task without subtasks has nothing to expand`() {
        assertThat(parentFold(testTask(), showAddRow = true, adding = false))
            .isEqualTo(ParentFold(canExpand = false, showAdd = true))
    }

    @Test
    fun `adding to a task without subtasks expands it into the add row`() {
        assertThat(parentFold(testTask(), showAddRow = false, adding = true))
            .isEqualTo(ParentFold(canExpand = true, showAdd = true))
    }

    @Test
    fun `the setting alone decides the add row of a task with subtasks`() {
        val parent = testTask().copy(subtaskTotal = 2)
        assertThat(parentFold(parent, showAddRow = false, adding = false))
            .isEqualTo(ParentFold(canExpand = true, showAdd = false))
    }

    @Test
    fun `read-only tasks and subtasks take no subtask`() {
        val readOnly = testTask().copy(isReadOnly = true)
        val sub = testTask(id = 2, parentId = 1)
        assertThat(canAddSubtask(readOnly)).isFalse()
        assertThat(canAddSubtask(sub)).isFalse()
        assertThat(parentFold(readOnly, showAddRow = true, adding = true))
            .isEqualTo(ParentFold(canExpand = false, showAdd = false))
    }
}
