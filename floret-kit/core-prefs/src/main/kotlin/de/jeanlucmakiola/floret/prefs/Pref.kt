package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey

/**
 * One typed preference: its on-disk key name, its default, and the pair of
 * functions that read it out of / write it into a [Preferences] snapshot.
 * Instances come from the factory functions below or from [map]; the
 * constructor is internal so the stored representation stays this module's.
 */
class Pref<T> internal constructor(
    val name: String,
    val default: T,
    /** How the value is stored on disk, whatever [T] it is mapped to. */
    val kind: PrefKind,
    internal val key: Preferences.Key<*>,
    internal val read: (Preferences) -> T,
    internal val write: (MutablePreferences, T) -> Unit,
) {
    /** A view of this preference as [R]; shares the key, derives the default through [decode]. */
    fun <R> map(decode: (T) -> R, encode: (R) -> T): Pref<R> = Pref(
        name = name,
        default = decode(default),
        kind = kind,
        key = key,
        read = { decode(read(it)) },
        write = { preferences, value -> write(preferences, encode(value)) },
    )
}

/** The on-disk value type of a [Pref], as DataStore stores it. */
enum class PrefKind { BOOLEAN, INT, LONG, FLOAT, STRING, STRING_SET }

fun booleanPref(name: String, default: Boolean): Pref<Boolean> =
    scalarPref(booleanPreferencesKey(name), name, PrefKind.BOOLEAN, default)

fun intPref(name: String, default: Int): Pref<Int> =
    scalarPref(intPreferencesKey(name), name, PrefKind.INT, default)

fun longPref(name: String, default: Long): Pref<Long> =
    scalarPref(longPreferencesKey(name), name, PrefKind.LONG, default)

fun floatPref(name: String, default: Float): Pref<Float> =
    scalarPref(floatPreferencesKey(name), name, PrefKind.FLOAT, default)

fun stringPref(name: String, default: String): Pref<String> =
    scalarPref(stringPreferencesKey(name), name, PrefKind.STRING, default)

fun stringSetPref(name: String, default: Set<String> = emptySet()): Pref<Set<String>> =
    scalarPref(stringSetPreferencesKey(name), name, PrefKind.STRING_SET, default)

/** Absent reads back as `null`; writing `null` removes the key. */
fun nullableStringPref(name: String): Pref<String?> =
    nullablePref(stringPreferencesKey(name), name, PrefKind.STRING)

/** Absent reads back as `null`; writing `null` removes the key. */
fun nullableBooleanPref(name: String): Pref<Boolean?> =
    nullablePref(booleanPreferencesKey(name), name, PrefKind.BOOLEAN)

/** Absent reads back as `null`; writing `null` removes the key. */
fun nullableLongPref(name: String): Pref<Long?> =
    nullablePref(longPreferencesKey(name), name, PrefKind.LONG)

/** [pref]'s value in this snapshot, for reading several prefs in one `PrefStore.data` map. */
operator fun <T> Preferences.get(pref: Pref<T>): T = pref.read(this)

/** Writes [pref] inside a multi-key `PrefStore.edit`, with the same encoding as `PrefStore.set`. */
operator fun <T> MutablePreferences.set(pref: Pref<T>, value: T) = pref.write(this, value)

/** An absent key reads back as [default]; the value is stored under [key] verbatim. */
private fun <T : Any> scalarPref(key: Preferences.Key<T>, name: String, kind: PrefKind, default: T): Pref<T> =
    Pref(
        name = name,
        default = default,
        kind = kind,
        key = key,
        read = { it[key] ?: default },
        write = { preferences, value -> preferences[key] = value },
    )

/**
 * Absence *is* the value here, so there is no default to fall back to and
 * writing `null` removes the key rather than storing a sentinel for it.
 */
private fun <T : Any> nullablePref(key: Preferences.Key<T>, name: String, kind: PrefKind): Pref<T?> =
    Pref(
        name = name,
        default = null,
        kind = kind,
        key = key,
        read = { it[key] },
        write = { preferences, value ->
            if (value == null) preferences.remove(key) else preferences[key] = value
        },
    )
