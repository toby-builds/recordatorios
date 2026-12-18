package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class ReminderIsStaleTest {

    private val none = ScheduledReminder.NO_OCCURRENCE
    private val anchor = Instant.fromEpochMilliseconds(1_800_000_000_000)

    @Test
    fun `a deleted task's reminder comes down`() {
        assertThat(reminderIsStale(none, null, missingMeansGone = true)).isTrue()
    }

    @Test
    fun `a completed task's reminder comes down`() {
        val done = testTask(status = TaskStatus.COMPLETED, completedAt = anchor)
        assertThat(reminderIsStale(none, done, missingMeansGone = true)).isTrue()
    }

    @Test
    fun `an open task's reminder stays`() {
        assertThat(reminderIsStale(none, testTask(), missingMeansGone = true)).isFalse()
    }

    @Test
    fun `a completed occurrence's reminder comes down`() {
        val done = testTask(status = TaskStatus.COMPLETED, completedAt = anchor).copy(occurrenceStart = anchor)
        assertThat(reminderIsStale(anchor.toEpochMilliseconds(), done, missingMeansGone = true)).isTrue()
    }

    @Test
    fun `a lookup that fell back to another occurrence leaves the reminder up`() {
        val other = testTask(status = TaskStatus.COMPLETED, completedAt = anchor)
            .copy(occurrenceStart = Instant.fromEpochMilliseconds(anchor.toEpochMilliseconds() + 86_400_000))
        assertThat(reminderIsStale(anchor.toEpochMilliseconds(), other, missingMeansGone = true)).isFalse()
    }

    @Test
    fun `a failed provider read leaves the reminder up`() {
        assertThat(reminderIsStale(none, null, missingMeansGone = false)).isFalse()
    }

    @Test
    fun `a reminder from before occurrences were recorded comes down only for a task that does not recur`() {
        val done = testTask(status = TaskStatus.COMPLETED, completedAt = anchor)
        assertThat(reminderIsStale(null, done, missingMeansGone = true)).isTrue()
        assertThat(reminderIsStale(null, done.copy(occurrenceStart = anchor), missingMeansGone = true)).isFalse()
    }
}
