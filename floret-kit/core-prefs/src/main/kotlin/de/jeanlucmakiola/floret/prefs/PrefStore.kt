package de.jeanlucmakiola.floret.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The typed view over a DataStore. The store's *name* and its construction stay
 * with the app; this owns only the typed read/write vocabulary.
 */
class PrefStore(private val dataStore: DataStore<Preferences>) {

    /** The raw snapshot stream — the escape hatch for composing several keys in one map. */
    val data: Flow<Preferences> get() = dataStore.data

    /** [pref]'s value, distinct-until-changed, so an unrelated key's write doesn't re-emit. */
    fun <T> flow(pref: Pref<T>): Flow<T> = dataStore.data.map(pref.read).distinctUntilChanged()

    suspend fun <T> get(pref: Pref<T>): T = pref.read(dataStore.data.first())

    suspend fun <T> set(pref: Pref<T>, value: T) {
        dataStore.edit { pref.write(it, value) }
    }

    /** Atomic read-modify-write; returns the stored value after the edit. */
    suspend fun <T> update(pref: Pref<T>, transform: (T) -> T): T =
        pref.read(dataStore.edit { pref.write(it, transform(pref.read(it))) })

    /** Removes [pref]'s key, so it reads back as its default. */
    suspend fun <T> clear(pref: Pref<T>) {
        dataStore.edit { it.remove(pref.key) }
    }

    /** Removes every key in the store. */
    suspend fun clearAll() {
        dataStore.edit { it.clear() }
    }

    /** Raw multi-key edit, for the cases the typed API can't express. */
    suspend fun edit(transform: suspend (MutablePreferences) -> Unit) {
        dataStore.edit { transform(it) }
    }
}
