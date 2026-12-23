package de.jeanlucmakiola.floret.reminders

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ReminderLeadTest {

    private val codec = ReminderOverrideCodec.DEFAULT

    @Test
    fun `round-trips leads that name their date`() {
        val map = mapOf(
            12L to listOf(ReminderLead(1_440, fromStart = true), ReminderLead(30)),
            7L to emptyList(),
            3L to listOf(ReminderLead(-540, fromStart = true)),
        )
        assertThat(codec.parseLeads(codec.serializeLeads(map))).isEqualTo(map)
    }

    @Test
    fun `a value written as plain minutes reads as leads before due`() {
        val stored = codec.serialize(mapOf(12L to listOf(30, 60)))
        assertThat(codec.parseLeads(stored)).isEqualTo(mapOf(12L to listOf(ReminderLead(30), ReminderLead(60))))
    }

    @Test
    fun `an override splits its leads by date`() {
        val override = ReminderOverride.Minutes.of(listOf(ReminderLead(60), ReminderLead(10, fromStart = true), ReminderLead(0)))
        assertThat(override).isEqualTo(ReminderOverride.Minutes(minutes = listOf(0, 60), fromStart = listOf(10)))
        assertThat(override.leads).containsExactly(ReminderLead(10, fromStart = true), ReminderLead(0), ReminderLead(60)).inOrder()
    }

    @Test
    fun `an override map of leads applies and reads back`() {
        val map = mutableMapOf<Long, List<ReminderLead>>()
        map.applyReminderOverride(1L, ReminderOverride.Minutes(listOf(30), fromStart = listOf(5)))
        assertThat(map.reminderOverrideFor(1L)).isEqualTo(ReminderOverride.Minutes(listOf(30), fromStart = listOf(5)))
        map.applyReminderOverride(1L, ReminderOverride.None)
        assertThat(map.reminderOverrideFor(1L)).isEqualTo(ReminderOverride.None)
    }

    @Test
    fun `an empty choice of leads falls back as the minutes one does`() {
        assertThat(reminderOverrideForLeads(emptyList(), allowInherit = true)).isEqualTo(ReminderOverride.Inherit)
        assertThat(reminderOverrideForLeads(emptyList(), allowInherit = false)).isEqualTo(ReminderOverride.None)
    }
}
