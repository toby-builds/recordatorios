package de.jeanlucmakiola.floret.backup

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Why a restore failed, in categories an app can put into words. */
enum class BackupProblem {
    /** Not JSON, or not this app's [BackupFormat.name]. */
    NOT_A_BACKUP,

    /** Written by a newer schema than this build reads. */
    NEWER_VERSION,

    /** The right format, but a field this schema defines is malformed. */
    INVALID_DATA,

    /** Over the format's size limit. */
    TOO_LARGE,

    /** The document could not be read at all. */
    UNREADABLE,

    /** Valid, but applying it failed. */
    NOT_APPLIED,
}

/** A decoded value, or why not: [problem] for the user, [reason] in English for tests and logs. */
sealed interface BackupResult<out T> {
    data class Success<T>(val value: T) : BackupResult<T>
    data class Failure(val problem: BackupProblem, val reason: String) : BackupResult<Nothing>
}

/** Thrown by the strict readers when a field the schema defines is malformed; see [readBackup]. */
class InvalidBackupException(
    val reason: String,
    val problem: BackupProblem = BackupProblem.INVALID_DATA,
) : Exception(reason)

/** Rejects the document being read with [reason], as [problem] (by default malformed data). */
fun invalidBackup(reason: String, problem: BackupProblem = BackupProblem.INVALID_DATA): Nothing =
    throw InvalidBackupException(reason, problem)

/** Runs a strict parse, turning [invalidBackup] into a [BackupResult.Failure]. */
inline fun <T> readBackup(parse: () -> T): BackupResult<T> = try {
    BackupResult.Success(parse())
} catch (e: InvalidBackupException) {
    BackupResult.Failure(e.problem, e.reason)
}

/**
 * One backup document as written: the envelope fields plus the app's own
 * top-level sections in [body].
 */
data class BackupDocument(
    val version: Int,
    val exportedAtMillis: Long,
    val appVersion: String? = null,
    val body: JsonObject = JsonObject(emptyMap()),
)

/**
 * A versioned JSON backup format. The envelope sits at the top level next to
 * the app's sections:
 *
 * ```json
 * { "format": "<name>", "version": 2, "exportedAt": 1700000000000, "appVersion": "2.25.0", … }
 * ```
 *
 * Decoding rejects a foreign `format`, a `version` above [version]
 * ([BackupProblem.NEWER_VERSION]) or below [minVersion], and anything over
 * [maxChars]. Unknown top-level keys are kept in [BackupDocument.body] for the
 * app to ignore, so an older build reads a newer file of the same version.
 */
class BackupFormat(
    val name: String,
    val version: Int,
    val minVersion: Int = 1,
    val maxChars: Int = DEFAULT_MAX_CHARS,
) {
    init {
        require(minVersion in 1..version) { "minVersion must be in 1..version" }
    }

    fun encode(document: BackupDocument): String {
        val reserved = document.body.keys.intersect(RESERVED_KEYS)
        require(reserved.isEmpty()) { "body uses envelope keys: $reserved" }
        val root = buildJsonObject {
            put(KEY_FORMAT, JsonPrimitive(name))
            put(KEY_VERSION, JsonPrimitive(document.version))
            put(KEY_EXPORTED_AT, JsonPrimitive(document.exportedAtMillis))
            document.appVersion?.let { put(KEY_APP_VERSION, JsonPrimitive(it)) }
            document.body.forEach { (key, value) -> put(key, value) }
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /**
     * [input] without a leading byte-order mark (editors that re-save the file
     * add one), or [BackupProblem.TOO_LARGE] past [maxChars]. The first step of
     * [decode], for an app that parses the text itself.
     */
    fun prepare(input: String): BackupResult<String> {
        val text = input.removePrefix("\uFEFF")
        if (text.length > maxChars) {
            return BackupResult.Failure(BackupProblem.TOO_LARGE, "backup exceeds $maxChars characters")
        }
        return BackupResult.Success(text)
    }

    /**
     * The envelope rules for a [format] name and [version] an app decoded
     * itself, e.g. in one streaming pass into its own typed document: null when
     * they pass, otherwise why not.
     */
    fun checkEnvelope(format: String?, version: Int): BackupResult.Failure? = when {
        format != name -> BackupResult.Failure(BackupProblem.NOT_A_BACKUP, "unknown format: '$format'")
        version > this.version -> BackupResult.Failure(BackupProblem.NEWER_VERSION, "unsupported backup version: $version")
        version < minVersion -> BackupResult.Failure(BackupProblem.INVALID_DATA, "unsupported backup version: $version")
        else -> null
    }

    /**
     * Parses [input] into a tree. Fine for small documents like settings; an app
     * reading large, untrusted files into typed classes should stream-decode them
     * itself after [prepare] and check them with [checkEnvelope].
     */
    fun decode(input: String): BackupResult<BackupDocument> {
        val text = when (val prepared = prepare(input)) {
            is BackupResult.Failure -> return prepared
            is BackupResult.Success -> prepared.value
        }
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            return BackupResult.Failure(BackupProblem.NOT_A_BACKUP, "not JSON: ${e.message}")
        }
        if (root !is JsonObject) return BackupResult.Failure(BackupProblem.NOT_A_BACKUP, "not a JSON object")
        val format = (root[KEY_FORMAT] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (format != name) return BackupResult.Failure(BackupProblem.NOT_A_BACKUP, "unknown format: '$format'")
        val version = root[KEY_VERSION].strictPrimitive()?.intOrNull
            ?: return BackupResult.Failure(BackupProblem.INVALID_DATA, "missing or malformed version")
        checkEnvelope(format, version)?.let { return it }
        val exportedAt = root[KEY_EXPORTED_AT].strictPrimitive()?.longOrNull
            ?: return BackupResult.Failure(BackupProblem.INVALID_DATA, "missing or malformed exportedAt")
        val appVersion = root[KEY_APP_VERSION]?.takeUnless { it is JsonNull }?.let { element ->
            (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                ?: return BackupResult.Failure(BackupProblem.INVALID_DATA, "malformed appVersion")
        }
        return BackupResult.Success(
            BackupDocument(
                version = version,
                exportedAtMillis = exportedAt,
                appVersion = appVersion,
                body = JsonObject(root.filterKeys { it !in RESERVED_KEYS }),
            ),
        )
    }

    companion object {
        /** 8 MiB of text: far beyond any settings file, small enough to hold in memory. */
        const val DEFAULT_MAX_CHARS: Int = 8 * 1024 * 1024

        const val KEY_FORMAT = "format"
        const val KEY_VERSION = "version"
        const val KEY_EXPORTED_AT = "exportedAt"
        const val KEY_APP_VERSION = "appVersion"
        private val RESERVED_KEYS = setOf(KEY_FORMAT, KEY_VERSION, KEY_EXPORTED_AT, KEY_APP_VERSION)

        private val json = Json { prettyPrint = true }
    }
}

/** A number or boolean primitive; a quoted string does not count. */
internal fun JsonElement?.strictPrimitive(): JsonPrimitive? = (this as? JsonPrimitive)?.takeUnless { it.isString }
