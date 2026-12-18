package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class ReminderActionStoreTest {

    private val current: suspend (String) -> Boolean = { store -> store == "own" }

    @Test
    fun `a reminder from the current store acts on its task`() = runBlocking {
        assertThat(ReminderActionReceiver.actsHere("own", current)).isTrue()
    }

    @Test
    fun `a reminder from another store leaves the task with its id alone`() = runBlocking {
        assertThat(ReminderActionReceiver.actsHere("provider", current)).isFalse()
    }

    @Test
    fun `a reminder posted before the store was recorded still acts`() = runBlocking {
        assertThat(ReminderActionReceiver.actsHere(null, current)).isTrue()
    }

    @Test
    fun `a snooze drops the persistent record, then arms, before the store check waits on startup`() = runBlocking {
        val steps = mutableListOf<String>()
        ReminderActionReceiver.snoozeArmedFirst(
            forget = { steps += "forget" },
            arm = { steps += "arm" },
            actsHere = { steps += "check"; true },
            disarm = { steps += "disarm" },
        )
        assertThat(steps).containsExactly("forget", "arm", "check").inOrder()
    }

    @Test
    fun `a snooze of another store's reminder is disarmed again`() = runBlocking {
        val steps = mutableListOf<String>()
        ReminderActionReceiver.snoozeArmedFirst(
            forget = { steps += "forget" },
            arm = { steps += "arm" },
            actsHere = { steps += "check"; false },
            disarm = { steps += "disarm" },
        )
        assertThat(steps).containsExactly("forget", "arm", "check", "disarm").inOrder()
    }
}
