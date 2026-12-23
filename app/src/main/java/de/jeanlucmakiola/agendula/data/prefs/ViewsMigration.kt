package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import de.jeanlucmakiola.agendula.domain.View

/**
 * Stores the [View.home] layout once, when there are no views yet: on the
 * upgrade from 1.4 and on a fresh install alike.
 */
internal object ViewsMigration : DataMigration<Preferences> {

    val KEY = stringPreferencesKey("views")

    // Home names no list, so the store its ids would be qualified by doesn't matter.
    private const val ANY_STORE = "OWN"

    override suspend fun shouldMigrate(currentData: Preferences): Boolean = currentData[KEY] == null

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply { this[KEY] = ViewCodec.encode(listOf(View.home()), ANY_STORE) }

    override suspend fun cleanUp() = Unit
}
