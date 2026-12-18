package de.jeanlucmakiola.agendula.data.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class PersistentReminderStoreTest {

    private class MemoryDataStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            transform(data.value).also { data.value = it }
    }

    private val store = PersistentReminderStore(MemoryDataStore())
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun `a task read again in between is not dropped for an old miss`() = runBlocking<Unit> {
        store.put(PersistentRecord("own", 5, 0, due = null, postedAt = 1))
        store.missed("own", 5, 0, now = 1_000)
        store.found("own", 5, 0)
        assertThat(store.all().single().missingSince).isEqualTo(0L)
        store.missed("own", 5, 0, now = 1_000 + day)
        assertThat(store.all().single().missingSince).isEqualTo(1_000 + day)
    }

    @Test
    fun `a task missing all along is dropped after the grace`() = runBlocking<Unit> {
        store.put(PersistentRecord("own", 5, 0, due = null, postedAt = 1))
        store.missed("own", 5, 0, now = 1_000)
        store.found("external", 5, 0)
        store.missed("own", 5, 0, now = 1_000 + day)
        assertThat(store.all()).isEmpty()
    }
}
