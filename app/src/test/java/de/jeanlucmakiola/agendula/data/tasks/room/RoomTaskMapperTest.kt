package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class RoomTaskMapperTest {

    @Test
    fun `a task in a read-only share says so`() {
        val row = TaskRow(
            task = TaskEntity(id = 1, listId = 2, uid = "u"),
            listName = "Shared",
            listColor = 0,
            accountDisplayName = "me@host",
            listReadOnly = true,
        )

        assertThat(RoomTaskMapper.task(row).isReadOnly).isTrue()
    }

    @Test
    fun `a read-only list does not accept writes`() {
        val list = TaskListRow(
            list = TaskListEntity(id = 2, name = "Shared", color = 0, accountId = 1, isReadOnly = true),
            accountDisplayName = "me@host",
        )

        assertThat(RoomTaskMapper.taskList(list).acceptsWrites).isFalse()
    }

    @Test
    fun `an account's label is shown in place of its stored name`() {
        val list = TaskListRow(
            list = TaskListEntity(id = 2, name = "Work", color = 0, accountId = 1),
            accountDisplayName = "me@host",
            accountLabel = "Work server",
        )

        assertThat(RoomTaskMapper.taskList(list).accountName).isEqualTo("Work server")
        assertThat(RoomTaskMapper.taskList(list.copy(accountLabel = null)).accountName).isEqualTo("me@host")
    }

    @Test
    fun `a list at the account's home set is the account's home (#180)`() {
        val list = TaskListRow(
            list = TaskListEntity(
                id = 2,
                name = "Kalender",
                color = 0,
                accountId = 1,
                href = "https://webmail.example.com/calendars/user/1",
            ),
            accountDisplayName = "user",
            accountHomeSetUrl = "https://webmail.example.com/calendars/user/1/",
        )

        assertThat(RoomTaskMapper.taskList(list).isAccountHome).isTrue()
        assertThat(
            RoomTaskMapper.taskList(
                list.copy(list = list.list.copy(href = "https://webmail.example.com/calendars/user/1/tasks/")),
            ).isAccountHome,
        ).isFalse()
        assertThat(RoomTaskMapper.taskList(list.copy(accountHomeSetUrl = null)).isAccountHome).isFalse()
    }
}
