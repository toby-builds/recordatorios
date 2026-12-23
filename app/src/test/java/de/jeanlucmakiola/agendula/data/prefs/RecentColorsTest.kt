package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class RecentColorsTest {

    @TempDir lateinit var directory: File

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private val dataStore: DataStore<Preferences> by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { File(directory, "recent.preferences_pb") }
    }

    @AfterEach fun tearDown() = scope.cancel()

    @Test
    fun `a recent colour goes to the front, once, made opaque`() {
        val recents = listOf(0xFF111111.toInt(), 0xFF222222.toInt())
        assertThat(withRecentColor(recents, 0x00222222))
            .containsExactly(0xFF222222.toInt(), 0xFF111111.toInt()).inOrder()
    }

    @Test
    fun `recent colours are capped, dropping the oldest`() {
        val full = (1..RecentColors.MAX).map { (0xFF shl 24) or it }
        val next = withRecentColor(full, 0xFFABCDEF.toInt())
        assertThat(next).hasSize(RecentColors.MAX)
        assertThat(next.first()).isEqualTo(0xFFABCDEF.toInt())
        assertThat(next).doesNotContain(full.last())
    }

    @Test
    fun `recent colours round-trip most recent first`() = runTest {
        val recents = RecentColors(dataStore)
        assertThat(recents.colors.first()).isEmpty()
        recents.add(0xFF112233.toInt())
        recents.add(0xFFAABBCC.toInt())
        recents.add(0xFF112233.toInt())
        assertThat(recents.colors.first())
            .containsExactly(0xFF112233.toInt(), 0xFFAABBCC.toInt()).inOrder()
    }

    @Test
    fun `unreadable stored entries are dropped`() = runTest {
        dataStore.edit { it[stringPreferencesKey("recent_custom_colors")] = "112233,zz,ABCD,445566" }
        assertThat(RecentColors(dataStore).colors.first())
            .containsExactly(0xFF112233.toInt(), 0xFF445566.toInt()).inOrder()
    }

    @Test
    fun `stored as hex digits`() {
        assertThat(encodeRecentColors(listOf(0xFF0A0B0C.toInt(), 0x80FFFFFF.toInt()))).isEqualTo("0A0B0C,FFFFFF")
    }
}
