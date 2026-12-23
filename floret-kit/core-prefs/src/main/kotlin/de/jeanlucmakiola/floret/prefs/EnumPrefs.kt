package de.jeanlucmakiola.floret.prefs

import androidx.datastore.preferences.core.stringPreferencesKey

/** Stored [Enum.name] -> entry; `null`, unknown and wrong-case fall back to [default]. */
fun <E : Enum<E>> String?.toEnum(entries: Collection<E>, default: E): E =
    entries.firstOrNull { it.name == this } ?: default

/** Stored [Enum.name] -> entry; `null`, unknown and wrong-case fall back to [default]. */
inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
    toEnum(enumValues<E>().toList(), default)

/** An enum stored by [Enum.name]; an unreadable value degrades to [default] rather than throwing. */
fun <E : Enum<E>> enumPref(name: String, default: E, entries: Collection<E>): Pref<E> {
    val key = stringPreferencesKey(name)
    return Pref(
        name = name,
        default = default,
        kind = PrefKind.STRING,
        key = key,
        read = { it[key].toEnum(entries, default) },
        write = { preferences, value -> preferences[key] = value.name },
    )
}

/** An enum stored by [Enum.name]; an unreadable value degrades to [default] rather than throwing. */
inline fun <reified E : Enum<E>> enumPref(name: String, default: E): Pref<E> =
    enumPref(name, default, enumValues<E>().toList())
