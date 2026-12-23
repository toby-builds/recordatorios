package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Instances
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Lists
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Tasks
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.TaskStatus
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class TaskMapperTest {

    @Test
    fun `maps an instance row to a Task`() {
        val reader = MapColumnReader(
            mapOf(
                Tasks.ID to 42L,
                Instances.TASK_ID to 7L,
                Tasks.LIST_ID to 3L,
                Tasks.TITLE to "Buy milk",
                Tasks.DESCRIPTION to "2%",
                Tasks.PRIORITY to 1,
                Tasks.STATUS to TasksContract.STATUS_IN_PROCESS,
                Tasks.PERCENT_COMPLETE to 40,
                Instances.INSTANCE_DUE to 1_000L,
                Instances.INSTANCE_START to 500L,
                Tasks.IS_ALLDAY to 0,
                Tasks.LIST_COLOR to 0x123456,
                Tasks.TASK_COLOR to 0xABCDEF,
                Tasks.LIST_NAME to "Groceries",
                Tasks.PARENT_ID to 7L,
                Instances.IS_RECURRING to 1,
                Instances.DISTANCE_FROM_CURRENT to 0,
            ),
        )

        val task = mapTask(reader)

        assertThat(task.taskId).isEqualTo(7L)
        assertThat(task.listId).isEqualTo(3L)
        assertThat(task.title).isEqualTo("Buy milk")
        assertThat(task.priority).isEqualTo(Priority.HIGH)
        assertThat(task.status).isEqualTo(TaskStatus.IN_PROCESS)
        assertThat(task.percentComplete).isEqualTo(40)
        assertThat(task.due?.toEpochMilliseconds()).isEqualTo(1_000L)
        assertThat(task.start?.toEpochMilliseconds()).isEqualTo(500L)
        assertThat(task.isRecurring).isTrue()
        assertThat(task.effectiveColor).isEqualTo(0xABCDEF)
        assertThat(task.isSubtask).isTrue()
    }

    @Test
    fun `an occurrence is identified by its recurrence-id anchor`() {
        fun occurrence(columns: Map<String, Any?>) =
            mapTask(MapColumnReader(columns), SeriesRule(rrule = "FREQ=DAILY", rdate = null))

        // instance_original_time is the provider's own RECURRENCE-ID and wins.
        val anchored = occurrence(
            mapOf(
                Instances.TASK_ID to 7L,
                Instances.INSTANCE_ORIGINAL_TIME to 500L,
                Instances.INSTANCE_START to 900L,
            ),
        )
        assertThat(anchored.occurrenceStart?.toEpochMilliseconds()).isEqualTo(500L)
        assertThat(anchored.occurrenceKey).isEqualTo("7@500")

        // Older provider schemas omit it; the occurrence's start reconstructs it.
        val byStart = occurrence(mapOf(Instances.TASK_ID to 7L, Instances.INSTANCE_START to 900L))
        assertThat(byStart.occurrenceStart?.toEpochMilliseconds()).isEqualTo(900L)

        // A series carrying only DUE anchors on the due date instead.
        val byDue = occurrence(mapOf(Instances.TASK_ID to 7L, Instances.INSTANCE_DUE to 1_200L))
        assertThat(byDue.occurrenceStart?.toEpochMilliseconds()).isEqualTo(1_200L)
    }

    @Test
    fun `a non-recurring task has no occurrence anchor and keys by task id`() {
        val task = mapTask(
            MapColumnReader(mapOf(Tasks.ID to 4L, Instances.INSTANCE_START to 500L)),
        )
        assertThat(task.occurrenceStart).isNull()
        assertThat(task.occurrenceKey).isEqualTo("4")
    }

    @Test
    fun `a series is detected from its master rule when the view masks it (#135)`() {
        // tasks.org (DB 22): rule masked in the view, no `is_recurring`.
        val task = mapTask(
            MapColumnReader(
                mapOf(
                    Tasks.ID to 90L,
                    Instances.TASK_ID to 9L,
                    Instances.INSTANCE_START to 1_000L,
                    Instances.INSTANCE_ORIGINAL_TIME to 1_000L,
                ),
            ),
            SeriesRule(rrule = "FREQ=DAILY", rdate = null),
        )
        assertThat(task.isRecurring).isTrue()
        assertThat(task.seriesId).isEqualTo(9L)
        assertThat(task.occurrenceStart).isEqualTo(Instant.fromEpochMilliseconds(1_000L))
        assertThat(task.isOccurrence).isTrue()
        assertThat(task.recurrenceRule).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun `the master rule fills the editor even where is_recurring exists`() {
        // OpenTasks (DB 23) flags the row but masks the rule too.
        val task = mapTask(
            MapColumnReader(mapOf(Tasks.ID to 90L, Instances.TASK_ID to 9L, Instances.IS_RECURRING to 1)),
            SeriesRule(rrule = "FREQ=WEEKLY;BYDAY=MO", rdate = null),
        )
        assertThat(task.recurrenceRule).isEqualTo("FREQ=WEEKLY;BYDAY=MO")
    }

    @Test
    fun `a tasks row without a rule is no series`() {
        assertThat(TaskMapper.seriesRule(MapColumnReader(mapOf(Tasks.ID to 1L, Tasks.RRULE to "")))).isNull()
        assertThat(TaskMapper.seriesRule(MapColumnReader(mapOf(Tasks.ID to 1L, Tasks.RDATE to "20260720T090000Z"))))
            .isEqualTo(SeriesRule(rrule = null, rdate = "20260720T090000Z"))
    }

    @Test
    fun `recurrence is detected from rdate alone`() {
        val task = mapTask(
            MapColumnReader(mapOf(Tasks.ID to 1L)),
            SeriesRule(rrule = null, rdate = "20260720T090000Z"),
        )
        assertThat(task.isRecurring).isTrue()
    }

    @Test
    fun `an override belongs to its master's series`() {
        // An edited occurrence is its own task row, without a rule of its own.
        val task = mapTask(
            MapColumnReader(
                mapOf(
                    Tasks.ID to 95L,
                    Instances.TASK_ID to 12L,
                    Tasks.ORIGINAL_INSTANCE_ID to 9L,
                    Instances.INSTANCE_ORIGINAL_TIME to 2_000L,
                ),
            ),
            SeriesRule(rrule = "FREQ=DAILY", rdate = null),
        )
        assertThat(task.taskId).isEqualTo(12L)
        assertThat(task.seriesId).isEqualTo(9L)
        assertThat(task.occurrenceStart).isEqualTo(Instant.fromEpochMilliseconds(2_000L))
        assertThat(task.recurrenceRule).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun `a plain task is not recurring`() {
        val task = mapTask(MapColumnReader(mapOf(Tasks.ID to 1L, Tasks.TITLE to "One-off")))
        assertThat(task.isRecurring).isFalse()
    }

    @Test
    fun `falls back to instance id when task_id missing, and list color when no task color`() {
        val task = mapTask(
            MapColumnReader(mapOf(Tasks.ID to 9L, Tasks.LIST_COLOR to 0x111111)),
        )
        assertThat(task.taskId).isEqualTo(9L)
        assertThat(task.effectiveColor).isEqualTo(0x111111)
        assertThat(task.title).isEmpty()
        assertThat(task.due).isNull()
    }

    @Test
    fun `maps a task list row`() {
        val list = TaskMapper.taskList(
            MapColumnReader(
                mapOf(
                    Lists.ID to 5L,
                    Lists.NAME to "Work",
                    Lists.COLOR to 0x00FF00,
                    Lists.ACCOUNT_NAME to "me@dav",
                    Lists.ACCOUNT_TYPE to "bitfire.at.davdroid",
                    Lists.SYNC_ENABLED to 1,
                    Lists.VISIBLE to 1,
                ),
            ),
        )
        assertThat(list.id).isEqualTo(5L)
        assertThat(list.name).isEqualTo("Work")
        assertThat(list.isSynced).isTrue()
        assertThat(list.isLocal).isFalse()
    }
}

private fun mapTask(r: ColumnReader, rule: SeriesRule? = null) = TaskMapper.withRule(TaskMapper.instance(r), rule)
