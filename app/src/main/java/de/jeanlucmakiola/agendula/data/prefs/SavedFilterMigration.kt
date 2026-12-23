package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey

/** Rewrites the saved filters of 1.4 and earlier as rules, in place and once (see [SavedFilterCodec.migrate]). */
internal object SavedFilterMigration : DataMigration<Preferences> {

    val KEY = stringPreferencesKey("saved_filters")

    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        SavedFilterCodec.needsMigration(currentData[KEY])

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply { this[KEY] = SavedFilterCodec.migrate(this[KEY]) }

    override suspend fun cleanUp() = Unit
}
