package de.jeanlucmakiola.floret.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * An untyped value map with no `Pref` schema behind it (a Glance widget's
 * state, say) as JSON that keeps each value's type:
 * `{"key": {"type": "int", "value": 3}}`. Carries [String], [Boolean], [Int],
 * [Long], finite [Float] and [Double] and string sets; anything else is left out.
 */
fun encodeValueMap(values: Map<String, Any>): JsonObject = buildJsonObject {
    values.forEach { (key, value) -> encodeTypedValue(value)?.let { put(key, it) } }
}

/** The values of [encodeValueMap]; an entry of an unknown type or the wrong shape is dropped. */
fun decodeValueMap(element: JsonElement?): Map<String, Any> =
    (element as? JsonObject).orEmpty()
        .mapNotNull { (key, value) -> decodeTypedValue(value)?.let { key to it } }
        .toMap()

private fun encodeTypedValue(value: Any): JsonObject? {
    val (type, json) = when (value) {
        is String -> TYPE_STRING to JsonPrimitive(value)
        is Boolean -> TYPE_BOOLEAN to JsonPrimitive(value)
        is Int -> TYPE_INT to JsonPrimitive(value)
        is Long -> TYPE_LONG to JsonPrimitive(value)
        is Float -> if (value.isFinite()) TYPE_FLOAT to JsonPrimitive(value) else return null
        is Double -> if (value.isFinite()) TYPE_DOUBLE to JsonPrimitive(value) else return null
        is Set<*> -> TYPE_STRINGS to JsonArray(value.filterIsInstance<String>().map(::JsonPrimitive))
        else -> return null
    }
    return buildJsonObject {
        put(KEY_TYPE, JsonPrimitive(type))
        put(KEY_VALUE, json)
    }
}

private fun decodeTypedValue(element: JsonElement): Any? {
    val obj = element as? JsonObject ?: return null
    val value = obj[KEY_VALUE] ?: return null
    val type = (obj[KEY_TYPE] as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (type == TYPE_STRINGS) {
        return (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }?.toSet()
    }
    val primitive = value as? JsonPrimitive ?: return null
    if (type == TYPE_STRING) return primitive.takeIf { it.isString }?.content
    val number = primitive.strictPrimitive() ?: return null
    return when (type) {
        TYPE_BOOLEAN -> number.booleanOrNull
        TYPE_INT -> number.intOrNull
        TYPE_LONG -> number.longOrNull
        TYPE_FLOAT -> number.floatOrNull
        TYPE_DOUBLE -> number.doubleOrNull
        else -> null
    }
}

private const val KEY_TYPE = "type"
private const val KEY_VALUE = "value"
private const val TYPE_STRING = "string"
private const val TYPE_BOOLEAN = "boolean"
private const val TYPE_INT = "int"
private const val TYPE_LONG = "long"
private const val TYPE_FLOAT = "float"
private const val TYPE_DOUBLE = "double"
private const val TYPE_STRINGS = "strings"
