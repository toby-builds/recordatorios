package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.UpcomingRange
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.ZoneId
import kotlin.time.Instant

class SettingsVisibilityTest {

    private val tasks = listOf(testTask(id = 1, listId = 1), testTask(id = 2, listId = 2))
    private val settings = Settings(hiddenFromSmartLists = setOf(2L))

    @Test
    fun `a smart list leaves out a hidden list`() {
        assertThat(settings.visibleIn(TaskFilter.Smart(SmartList.ALL), tasks).map { it.taskId }).containsExactly(1L)
    }

    @Test
    fun `a day of the week strip leaves out a hidden list, as its dots do`() {
        val day = TaskFilter.DueOn(java.time.LocalDate.of(2026, 11, 26))
        assertThat(settings.visibleIn(day, tasks).map { it.taskId }).containsExactly(1L)
    }

    @Test
    fun `the hidden list still shows its own tasks`() {
        assertThat(settings.visibleIn(TaskFilter.OfList(2), tasks)).isEqualTo(tasks)
    }

    @Test
    fun `upcoming leaves out what is due past its range`() {
        val zone = ZoneId.of("UTC")
        val dayMs = 86_400_000L
        val now = Instant.fromEpochMilliseconds(1000 * dayMs)
        val near = testTask(id = 1, due = Instant.fromEpochMilliseconds(1005 * dayMs))
        val far = testTask(id = 2, due = Instant.fromEpochMilliseconds(1100 * dayMs))
        val limited = Settings(upcomingRange = UpcomingRange.TWO_WEEKS)
        val upcoming = limited.visibleIn(TaskFilter.Smart(SmartList.UPCOMING), listOf(near, far), now, zone)
        assertThat(upcoming.map { it.taskId }).containsExactly(1L)
        assertThat(limited.visibleIn(TaskFilter.Smart(SmartList.ALL), listOf(near, far), now, zone)).hasSize(2)
        assertThat(limited.viewOf(TaskFilter.Smart(SmartList.UPCOMING), listOf(near, far), now, zone).hiddenByRange).isTrue()
        assertThat(limited.viewOf(TaskFilter.Smart(SmartList.UPCOMING), listOf(near), now, zone).hiddenByRange).isFalse()
    }

    @Test
    fun `a hidden list is not counted as kept out by the range`() {
        val zone = ZoneId.of("UTC")
        val now = Instant.fromEpochMilliseconds(1000 * 86_400_000L)
        val hiddenFar = testTask(id = 2, listId = 2, due = Instant.fromEpochMilliseconds(1100 * 86_400_000L))
        val limited = settings.copy(upcomingRange = UpcomingRange.WEEK)
        val view = limited.viewOf(TaskFilter.Smart(SmartList.UPCOMING), listOf(hiddenFar), now, zone)
        assertThat(view.tasks).isEmpty()
        assertThat(view.hiddenByRange).isFalse()
    }
}
