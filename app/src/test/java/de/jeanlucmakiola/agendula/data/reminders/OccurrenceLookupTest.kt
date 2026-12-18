package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import kotlin.time.Instant

class OccurrenceLookupTest {

    private val yesterday = Instant.fromEpochMilliseconds(1_800_000_000_000)
    private val today = Instant.fromEpochMilliseconds(1_800_000_000_000 + 86_400_000)
    private val current = testTask(id = 10).copy(seriesId = 10, occurrenceStart = today)

    /** Answers only the two lookups [occurrence] makes. */
    private fun source(byAnchor: (Instant?) -> Task?, list: List<Task> = emptyList()): TasksDataSource =
        Proxy.newProxyInstance(TasksDataSource::class.java.classLoader, arrayOf(TasksDataSource::class.java)) { _, method, args ->
            when {
                method.name == "task" && args?.size == 2 -> byAnchor(args[1] as Instant?)
                method.name == "tasks" -> list
                else -> throw UnsupportedOperationException(method.name)
            }
        } as TasksDataSource

    @Test
    fun `a ticked occurrence is found although it is a row of its own`() {
        val ticked = testTask(id = 57, status = TaskStatus.COMPLETED, completedAt = today)
            .copy(seriesId = 10, occurrenceStart = yesterday)
        val found = source({ if (it == yesterday) ticked else current }).occurrence(10, yesterday.toEpochMilliseconds())
        assertThat(found).isEqualTo(ticked)
        assertThat(reminderIsStale(yesterday.toEpochMilliseconds(), found, missingMeansGone = true)).isTrue()
    }

    @Test
    fun `an exception row the anchored lookup misses is found in the list`() {
        val exception = testTask(id = 99, status = TaskStatus.COMPLETED, completedAt = today)
            .copy(seriesId = 10, occurrenceStart = yesterday)
        val found = source({ current }, listOf(current, exception)).occurrence(10, yesterday.toEpochMilliseconds())
        assertThat(found).isEqualTo(exception)
    }
}
