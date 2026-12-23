package de.jeanlucmakiola.floret.handover

import de.jeanlucmakiola.floret.backup.BackupFormat
import de.jeanlucmakiola.floret.backup.decodeValueMap
import de.jeanlucmakiola.floret.backup.encodeValueMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** One placed widget's own options, by its kind's name, for the next widget of that kind placed in the other edition. */
data class WidgetPreset(val kind: String, val values: Map<String, Any>)

/** What one edition hands the other: its settings backup plus its widgets' options. */
data class Handover(val settings: String, val widgets: List<WidgetPreset> = emptyList())

/**
 * The handover envelope, `{"format": "<name>", "version": 1, "settings": "…", "widgets": […]}`.
 * [settings] is the app's own settings backup as text; [maxBytes] caps the
 * UTF-8 bytes the receiving side reads, by default a backup of
 * [BackupFormat.DEFAULT_MAX_CHARS] characters at their widest plus room for widgets.
 */
class HandoverFormat(
    val name: String,
    val version: Int = 1,
    val maxBytes: Int = DEFAULT_MAX_BYTES,
) {
    init {
        require(version >= 1) { "version must be at least 1" }
    }

    fun encode(handover: Handover): String = buildJsonObject {
        put(KEY_FORMAT, name)
        put(KEY_VERSION, version)
        put(KEY_SETTINGS, handover.settings)
        put(KEY_WIDGETS, encodePresets(handover.widgets))
    }.toString()

    /** Null for anything that is not a handover this build can read; an unreadable widget is dropped. */
    fun decode(text: String): Handover? {
        val root = runCatching { Json.parseToJsonElement(text.removePrefix("\uFEFF")) as? JsonObject }.getOrNull()
            ?: return null
        if (root.string(KEY_FORMAT) != name) return null
        val version = (root[KEY_VERSION] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return null
        if (version !in 1..this.version) return null
        val settings = root.string(KEY_SETTINGS) ?: return null
        return Handover(settings, decodePresets(root[KEY_WIDGETS]))
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Int = 4 * BackupFormat.DEFAULT_MAX_CHARS + 1024 * 1024

        private const val KEY_FORMAT = "format"
        private const val KEY_VERSION = "version"
        private const val KEY_SETTINGS = "settings"
        private const val KEY_WIDGETS = "widgets"
    }
}

/** [presets] for keeping in a string pref until widgets take them; null when there are none. */
fun encodeWidgetPresets(presets: List<WidgetPreset>): String? =
    presets.takeIf { it.isNotEmpty() }?.let { encodePresets(it).toString() }

fun decodeWidgetPresets(text: String?): List<WidgetPreset> =
    text?.let { runCatching { decodePresets(Json.parseToJsonElement(it)) }.getOrNull() }.orEmpty()

private fun encodePresets(presets: List<WidgetPreset>): JsonArray = buildJsonArray {
    presets.forEach { preset ->
        add(
            buildJsonObject {
                put("kind", preset.kind)
                put("values", encodeValueMap(preset.values))
            },
        )
    }
}

private fun decodePresets(element: JsonElement?): List<WidgetPreset> =
    (element as? JsonArray).orEmpty().mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val kind = obj.string("kind") ?: return@mapNotNull null
        WidgetPreset(kind, decodeValueMap(obj["values"]))
    }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
