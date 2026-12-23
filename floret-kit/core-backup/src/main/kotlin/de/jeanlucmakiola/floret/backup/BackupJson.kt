package de.jeanlucmakiola.floret.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

// Strict field readers for a backup's own sections. Absent or `null` reads as
// `null`; a present value of the wrong type calls [invalidBackup], so a
// [readBackup] around the parse turns it into INVALID_DATA. Unknown keys are
// never looked at, which is what keeps older builds reading newer files.

fun JsonObject.optObject(key: String): JsonObject? = when (val value = present(key)) {
    null -> null
    is JsonObject -> value
    else -> invalidBackup("$key: expected an object")
}

fun JsonObject.optArray(key: String): JsonArray? = when (val value = present(key)) {
    null -> null
    is JsonArray -> value
    else -> invalidBackup("$key: expected an array")
}

fun JsonObject.optString(key: String): String? = present(key)?.let { value ->
    (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalidBackup("$key: expected a string")
}

fun JsonObject.requireString(key: String): String = optString(key) ?: invalidBackup("$key: missing")

fun JsonObject.optBoolean(key: String): Boolean? = present(key)?.let { value ->
    value.strictPrimitive()?.booleanOrNull ?: invalidBackup("$key: expected a boolean")
}

fun JsonObject.optInt(key: String): Int? = present(key)?.let { value ->
    value.strictPrimitive()?.intOrNull ?: invalidBackup("$key: expected an integer")
}

fun JsonObject.optLong(key: String): Long? = present(key)?.let { value ->
    value.strictPrimitive()?.longOrNull ?: invalidBackup("$key: expected an integer")
}

fun JsonObject.optIntList(key: String): List<Int>? = optArray(key)?.map { element ->
    element.strictPrimitive()?.intOrNull ?: invalidBackup("$key: expected integers")
}

fun JsonObject.optStringList(key: String): List<String>? = optArray(key)?.map { element ->
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalidBackup("$key: expected strings")
}

/** Every element of [key] as an object; anything else in the array rejects the file. */
fun JsonObject.optObjectList(key: String): List<JsonObject>? = optArray(key)?.map { element ->
    element as? JsonObject ?: invalidBackup("$key: expected objects")
}

private fun JsonObject.present(key: String): JsonElement? = this[key]?.takeUnless { it is JsonNull }
