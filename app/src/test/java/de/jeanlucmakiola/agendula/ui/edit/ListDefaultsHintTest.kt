package de.jeanlucmakiola.agendula.ui.edit

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.tasks.StoredReminders
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.floret.reminders.ReminderLead
import java.time.ZoneId
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import org.junit.jupiter.api.Test

class ListDefaultsHintTest {

    private val zone = ZoneId.of("Europe/Berlin")
    private val now = Instant.parse("2026-10-01T10:00:00Z")
    private val atDue = TaskReminder(0)
    private val hourBeforeStart = TaskReminder(60, fromStart = true)

    /** List 1 ("Prywatny") keeps only "At due", list 3 sets none, list 2 follows the general default. */
    private val settings = Settings(
        defaultReminders = listOf(ReminderLead(60, fromStart = true), ReminderLead(0)),
        perListReminderOverride = mapOf(1L to listOf(ReminderLead(0)), 3L to emptyList()),
        perListAllDayReminderOverride = mapOf(2L to emptyList()),
    )

    /** What the editor does for a new task: apply the defaults, then derive the hint. */
    private fun hintForNew(form: TaskForm, name: String = "Prywatny"): Pair<List<TaskReminder>, ListDefaultsHint?> {
        val millis = now.toEpochMilliseconds()
        val result = StoredReminders.withDefaults(form, null, null, form.isAllDay, settings, millis, zone)
        val applied = StoredReminders.freshAnchors(form, null, null, form.isAllDay, settings, millis, zone).isNotEmpty()
        val hint = listDefaultsHint(name, settings.hasOwnReminders(form.listId, form.isAllDay), applied, emptyList(), result)
        return result to hint
    }

    @Test
    fun `a due date in a list with its own defaults names the list`() {
        val (reminders, hint) = hintForNew(TaskForm(title = "t", listId = 1, due = now + 2.days))
        assertThat(reminders).containsExactly(atDue)
        assertThat(hint).isEqualTo(ListDefaultsHint("Prywatny", none = false))
    }

    @Test
    fun `the #121 case - only At due, a start-only task - takes it from the start (#178)`() {
        val (reminders, hint) = hintForNew(TaskForm(title = "t", listId = 1, start = now + 2.days))
        assertThat(reminders).containsExactly(TaskReminder(0, fromStart = true))
        assertThat(hint).isEqualTo(ListDefaultsHint("Prywatny", none = false))
    }

    @Test
    fun `an override of no reminder says so`() {
        assertThat(hintForNew(TaskForm(title = "t", listId = 3, due = now + 2.days), "Quiet").second)
            .isEqualTo(ListDefaultsHint("Quiet", none = true))
    }

    @Test
    fun `a list following the general default gets no hint`() {
        val (reminders, hint) = hintForNew(TaskForm(title = "t", listId = 2, start = now + 2.days), "Work")
        assertThat(reminders).containsExactly(hourBeforeStart)
        assertThat(hint).isNull()
    }

    @Test
    fun `no hint when the defaults played no part`() {
        assertThat(hintForNew(TaskForm(title = "t", listId = 1)).second).isNull()
        assertThat(listDefaultsHint("Prywatny", ownDefaults = true, applied = false, emptyList(), emptyList())).isNull()
    }

    @Test
    fun `no hint when the gained date's defaults added nothing to reminders already there`() {
        val wanted = listOf(TaskReminder(30))
        assertThat(listDefaultsHint("Prywatny", ownDefaults = true, applied = true, wanted, wanted)).isNull()
        assertThat(listDefaultsHint("Prywatny", ownDefaults = true, applied = true, wanted, wanted + atDue))
            .isEqualTo(ListDefaultsHint("Prywatny", none = false))
    }

    @Test
    fun `hasOwnReminders covers either kind`() {
        assertThat(settings.hasOwnReminders(1)).isTrue()
        assertThat(settings.hasOwnReminders(2)).isTrue()
        assertThat(settings.hasOwnReminders(2, allDay = false)).isFalse()
        assertThat(settings.hasOwnReminders(4)).isFalse()
    }

    @Test
    fun `an all-day switch of exactly the defaults swaps them in`() {
        val form = TaskForm(title = "t", listId = 2, due = now + 2.days, isAllDay = true)
        val timedDefaults = settings.defaultRemindersFor(2, allDay = false)
        assertThat(StoredReminders.keptAcrossSwitch(timedDefaults, form, settings)).isNull()
        assertThat(StoredReminders.keptAcrossSwitch(listOf(TaskReminder(1_440)), form, settings)).isNotNull()
        assertThat(StoredReminders.keptAcrossSwitch(listOf(atDue), form, settings)).isNull()
    }
}
