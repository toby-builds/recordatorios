package de.jeanlucmakiola.floret.backup

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import de.jeanlucmakiola.floret.prefs.Pref
import de.jeanlucmakiola.floret.prefs.PrefKind
import de.jeanlucmakiola.floret.prefs.accepts
import de.jeanlucmakiola.floret.prefs.rawValue
import de.jeanlucmakiola.floret.prefs.setRawValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * A chosen set of [Pref]s carried in their stored form, one JSON member per
 * on-disk key name: `{ "theme_mode": "DARK", "multi_day_count": 4, … }`.
 *
 * Only keys that are set are written; an absent key means "the default". So
 * an import *replaces*: [apply] stores every value it is given and removes
 * every other key of the section. Values go back exactly as stored, through
 * no codec, and the prefs' own reads (clamps, enum fallbacks) handle what a
 * newer build might have written. A value of the wrong JSON type for its kind
 * rejects the file; names the section does not know are ignored.
 */
class PrefsSection(prefs: Collection<Pref<*>>) {

    val prefs: List<Pref<*>> = prefs.toList()

    init {
        val duplicates = this.prefs.groupBy { it.name }.filterValues { it.size > 1 }.keys
        require(duplicates.isEmpty()) { "duplicate pref names: $duplicates" }
    }

    /** The section's set keys in [preferences], in their stored form; one stored as another kind reads as unset. */
    fun snapshot(preferences: Preferences): Map<Pref<*>, Any> = buildMap {
        prefs.forEach { pref -> preferences.rawValue(pref)?.takeIf { pref.kind.accepts(it) }?.let { put(pref, it) } }
    }

    /**
     * [values] as the section's JSON; prefs outside the section, `null`s and
     * non-finite floats (which JSON can't carry) are left out. A value of the
     * wrong kind throws, rather than writing a file [read] would refuse.
     */
    fun encode(values: Map<Pref<*>, Any?>): JsonObject = buildJsonObject {
        prefs.forEach { pref ->
            val value = values[pref] ?: return@forEach
            require(pref.kind.accepts(value)) { "${pref.name}: ${value::class.simpleName} is not a ${pref.kind}" }
            if (value is Float && !value.isFinite()) return@forEach
            put(pref.name, value.toJson())
        }
    }

    fun export(preferences: Preferences): JsonObject = encode(snapshot(preferences))

    /** The stored values [section] carries, by pref; call inside [readBackup]. */
    fun read(section: JsonObject): Map<Pref<*>, Any> = buildMap {
        prefs.forEach { pref ->
            val element = section[pref.name]?.takeUnless { it is JsonNull } ?: return@forEach
            put(pref, element.toRaw(pref))
        }
    }

    /** Stores [values] and removes every other key of the section; a `null` value removes it too. */
    fun apply(target: MutablePreferences, values: Map<Pref<*>, Any?>) {
        prefs.forEach { pref -> target.setRawValue(pref, values[pref]) }
    }
}

private fun Any.toJson(): JsonElement = when (this) {
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is String -> JsonPrimitive(this)
    is Set<*> -> JsonArray(map { JsonPrimitive(it as String) })
    else -> error("unsupported stored type ${this::class.simpleName}")
}

private fun JsonElement.toRaw(pref: Pref<*>): Any {
    fun bad(): Nothing = invalidBackup("${pref.name}: expected ${pref.kind}")
    if (pref.kind == PrefKind.STRING_SET) {
        val array = this as? JsonArray ?: bad()
        return array.mapTo(mutableSetOf()) { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: bad()
        }
    }
    val primitive = this as? JsonPrimitive ?: bad()
    if (pref.kind == PrefKind.STRING) return primitive.takeIf { it.isString }?.content ?: bad()
    if (primitive.isString) bad()
    return when (pref.kind) {
        PrefKind.BOOLEAN -> primitive.booleanOrNull
        PrefKind.INT -> primitive.intOrNull
        PrefKind.LONG -> primitive.longOrNull
        PrefKind.FLOAT -> primitive.floatOrNull?.takeIf { it.isFinite() }
        PrefKind.STRING, PrefKind.STRING_SET -> null
    } ?: bad()
}
