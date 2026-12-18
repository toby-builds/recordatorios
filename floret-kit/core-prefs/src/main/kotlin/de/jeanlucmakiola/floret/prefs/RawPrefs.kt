package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences

/**
 * The value stored under [pref]'s key exactly as DataStore holds it (a
 * `Boolean`, `Int`, `Long`, `Float`, `String` or `Set<String>`, per
 * [Pref.kind]), or `null` when the key is absent. Skips the pref's codec, so
 * a backup can carry the stored form without knowing what it means.
 */
fun Preferences.rawValue(pref: Pref<*>): Any? = this[pref.key]

/**
 * Stores [value] under [pref]'s key verbatim, or removes the key for `null`.
 * Throws [IllegalArgumentException] when [value] is not of [Pref.kind]'s type.
 */
fun MutablePreferences.setRawValue(pref: Pref<*>, value: Any?) {
    if (value == null) {
        remove(pref.key)
        return
    }
    require(pref.kind.accepts(value)) { "${pref.name}: ${value::class.simpleName} is not a ${pref.kind}" }
    @Suppress("UNCHECKED_CAST")
    this[pref.key as Preferences.Key<Any>] = value
}

/** Whether [value] is the type DataStore stores for this kind. */
fun PrefKind.accepts(value: Any): Boolean = when (this) {
    PrefKind.BOOLEAN -> value is Boolean
    PrefKind.INT -> value is Int
    PrefKind.LONG -> value is Long
    PrefKind.FLOAT -> value is Float
    PrefKind.STRING -> value is String
    PrefKind.STRING_SET -> value is Set<*> && value.all { it is String }
}
