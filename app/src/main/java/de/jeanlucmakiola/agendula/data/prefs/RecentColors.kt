package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import de.jeanlucmakiola.agendula.data.di.RecentColorsDataStore
import de.jeanlucmakiola.floret.components.hexDigitsOf
import de.jeanlucmakiola.floret.components.parseHexColor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Custom list colours picked recently, most recent first (#193). Usage history,
 * not a setting, so it lives in its own file that backups leave out.
 */
@Singleton
class RecentColors @Inject constructor(
    @RecentColorsDataStore private val dataStore: DataStore<Preferences>,
) {
    val colors: Flow<List<Int>> = dataStore.data.map { parseRecentColors(it[KEY]) }.distinctUntilChanged()

    /** Moves [argb] to the front. */
    suspend fun add(argb: Int) {
        dataStore.edit { it[KEY] = encodeRecentColors(withRecentColor(parseRecentColors(it[KEY]), argb)) }
    }

    companion object {
        const val MAX = 6
        private val KEY = stringPreferencesKey("recent_custom_colors")
    }
}

/** `RRGGBB` entries joined by commas; unreadable ones are dropped. */
internal fun parseRecentColors(stored: String?): List<Int> =
    stored?.split(',').orEmpty()
        .mapNotNull { parseHexColor(it.trim()) }
        .distinct()
        .take(RecentColors.MAX)

internal fun encodeRecentColors(colors: List<Int>): String =
    colors.take(RecentColors.MAX).joinToString(",", transform = ::hexDigitsOf)

/** [recents] with [argb], made opaque, at the front once, capped at [RecentColors.MAX]. */
internal fun withRecentColor(recents: List<Int>, argb: Int): List<Int> {
    val opaque = argb or OPAQUE
    return (listOf(opaque) + recents.filter { (it or OPAQUE) != opaque }).take(RecentColors.MAX)
}

private const val OPAQUE = 0xFF shl 24
