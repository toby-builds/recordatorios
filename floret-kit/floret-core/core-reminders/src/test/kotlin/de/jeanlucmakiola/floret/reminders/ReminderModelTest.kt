package de.jeanlucmakiola.floret.reminders

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ReminderModelTest {

    @Test
    fun `decompose picks the largest whole unit`() {
        assertThat(decomposeReminderMinutes(120)).isEqualTo(ReminderAmount(2, ReminderUnit.Hours))
        assertThat(decomposeReminderMinutes(1_440)).isEqualTo(ReminderAmount(1, ReminderUnit.Days))
        assertThat(decomposeReminderMinutes(10_080)).isEqualTo(ReminderAmount(1, ReminderUnit.Weeks))
        assertThat(decomposeReminderMinutes(90)).isEqualTo(ReminderAmount(90, ReminderUnit.Minutes))
    }

    @Test
    fun `decompose of null or non-positive has no amount`() {
        assertThat(decomposeReminderMinutes(null)).isEqualTo(ReminderAmount(null, ReminderUnit.Minutes))
        assertThat(decomposeReminderMinutes(0)).isEqualTo(ReminderAmount(null, ReminderUnit.Minutes))
        assertThat(decomposeReminderMinutes(-5)).isEqualTo(ReminderAmount(null, ReminderUnit.Minutes))
    }

    @Test
    fun `normalize dedupes and sorts`() {
        assertThat(listOf(60, 10, 60, 0).normalizeReminders()).containsExactly(0, 10, 60).inOrder()
    }

    @Test
    fun `reminderLeadsFor distinguishes absent, explicit-none and a value`() {
        val map = mapOf(1L to listOf(30, 60), 2L to emptyList())
        assertThat(map.reminderLeadsFor(1L, default = listOf(10))).containsExactly(30, 60).inOrder()
        assertThat(map.reminderLeadsFor(2L, default = listOf(10))).isEmpty() // explicit no-reminder
        assertThat(map.reminderLeadsFor(3L, default = listOf(10))).containsExactly(10) // inherits default
    }

    @Test
    fun `reminderOverrideFor maps absent, empty and value to the choice types`() {
        val map = mapOf(1L to listOf(30, 60), 2L to emptyList())
        assertThat(map.reminderOverrideFor(1L)).isEqualTo(ReminderOverride.Minutes(listOf(30, 60)))
        assertThat(map.reminderOverrideFor(2L)).isEqualTo(ReminderOverride.None)
        assertThat(map.reminderOverrideFor(3L)).isEqualTo(ReminderOverride.Inherit)
    }

    @Test
    fun `applyReminderOverride writes normalized, clears and removes entries`() {
        val map = mutableMapOf<Long, List<Int>>()
        map.applyReminderOverride(1L, ReminderOverride.Minutes(listOf(60, 45, 45)))
        assertThat(map.getValue(1L)).containsExactly(45, 60).inOrder() // deduped + sorted

        map.applyReminderOverride(1L, ReminderOverride.None)
        assertThat(map.getValue(1L)).isEmpty()
        assertThat(map).containsKey(1L)

        map.applyReminderOverride(1L, ReminderOverride.Inherit)
        assertThat(map).doesNotContainKey(1L)
    }

    @Test
    fun `reminderOverrideForMinutes maps an empty set to inherit or none by allowInherit`() {
        assertThat(reminderOverrideForMinutes(listOf(60, 10, 10), allowInherit = true))
            .isEqualTo(ReminderOverride.Minutes(listOf(10, 60)))
        assertThat(reminderOverrideForMinutes(emptyList(), allowInherit = true))
            .isEqualTo(ReminderOverride.Inherit)
        assertThat(reminderOverrideForMinutes(emptyList(), allowInherit = false))
            .isEqualTo(ReminderOverride.None)
    }

    @Test
    fun `minutesOrEmpty reads the lead times and is empty otherwise`() {
        assertThat(ReminderOverride.Minutes(listOf(10, 60)).minutesOrEmpty()).containsExactly(10, 60).inOrder()
        assertThat(ReminderOverride.Inherit.minutesOrEmpty()).isEmpty()
        assertThat(ReminderOverride.None.minutesOrEmpty()).isEmpty()
    }

    @Test
    fun `a minutes map refuses leads from the start instead of storing none`() {
        val map = mutableMapOf<Long, List<Int>>()
        assertThrows<IllegalArgumentException> {
            map.applyReminderOverride(1L, ReminderOverride.Minutes.of(listOf(ReminderLead(60, fromStart = true))))
        }
        assertThat(map).isEmpty()
    }
}
