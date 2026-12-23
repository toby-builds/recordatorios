package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ListPersistenceTest {

    private val overrides = mapOf(1L to ListPersistence.ALWAYS, 2L to ListPersistence.NEVER)

    @Test
    fun `a list without an override follows the app setting`() {
        assertThat(Settings(persistentReminders = true, perListPersistentReminders = overrides).persistentRemindersFor(3)).isTrue()
        assertThat(Settings(persistentReminders = false, perListPersistentReminders = overrides).persistentRemindersFor(3)).isFalse()
    }

    @Test
    fun `a list override wins over the app setting`() {
        val off = Settings(persistentReminders = false, perListPersistentReminders = overrides)
        val on = Settings(persistentReminders = true, perListPersistentReminders = overrides)
        assertThat(off.persistentRemindersFor(1)).isTrue()
        assertThat(on.persistentRemindersFor(2)).isFalse()
    }

    @Test
    fun `nothing is persistent with reminders off`() {
        val settings = Settings(remindersEnabled = false, persistentReminders = true, perListPersistentReminders = overrides)
        assertThat(settings.persistentRemindersFor(1)).isFalse()
        assertThat(settings.persistentRemindersFor(3)).isFalse()
        assertThat(settings.anyPersistentReminders).isFalse()
    }

    @Test
    fun `any persistent counts an always list with the app setting off`() {
        assertThat(Settings(perListPersistentReminders = mapOf(1L to ListPersistence.ALWAYS)).anyPersistentReminders).isTrue()
        assertThat(Settings(perListPersistentReminders = mapOf(2L to ListPersistence.NEVER)).anyPersistentReminders).isFalse()
        assertThat(Settings(persistentReminders = true, perListPersistentReminders = mapOf(2L to ListPersistence.NEVER)).anyPersistentReminders).isTrue()
    }

    @Test
    fun `an always list that is gone does not keep reminders persistent`() {
        val stale = Settings(perListPersistentReminders = mapOf(1L to ListPersistence.ALWAYS))
        assertThat(stale.anyPersistentReminders(setOf(2L))).isFalse()
        assertThat(stale.anyPersistentReminders(setOf(1L, 2L))).isTrue()
        assertThat(stale.copy(persistentReminders = true).anyPersistentReminders(setOf(2L))).isTrue()
    }

    @Test
    fun `persistence names the override`() {
        val settings = Settings(perListPersistentReminders = overrides)
        assertThat(settings.persistenceFor(1)).isEqualTo(ListPersistence.ALWAYS)
        assertThat(settings.persistenceFor(2)).isEqualTo(ListPersistence.NEVER)
        assertThat(settings.persistenceFor(3)).isEqualTo(ListPersistence.INHERIT)
    }

    @Test
    fun `stored overrides are read for the current store only`() {
        val stored = setOf("OWN:1=ALWAYS", "OWN:2=NEVER", "EXTERNAL:1=NEVER", "EXTERNAL:5=ALWAYS")
        assertThat(parseListPersistence(stored, "OWN")).isEqualTo(overrides)
        assertThat(parseListPersistence(stored, "EXTERNAL")).isEqualTo(mapOf(1L to ListPersistence.NEVER, 5L to ListPersistence.ALWAYS))
    }

    @Test
    fun `malformed entries are skipped`() {
        val stored = setOf("OWN:x=ALWAYS", "OWN:3=MAYBE", "OWN:4", "OWN4=ALWAYS", "OWNER:6=ALWAYS", "OWN:7=ALWAYS")
        assertThat(parseListPersistence(stored, "OWN")).isEqualTo(mapOf(7L to ListPersistence.ALWAYS))
    }
}
