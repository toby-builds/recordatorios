package de.jeanlucmakiola.agendula.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import de.jeanlucmakiola.agendula.data.export.ExportFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** What the automatic backup does: [folderUri] is a persisted SAF tree grant. */
data class AutoBackupConfig(
    val enabled: Boolean = false,
    val folderUri: String? = null,
    val intervalMinutes: Int = AutoBackupPolicy.DEFAULT_INTERVAL_MINUTES,
    val keepCount: Int = AutoBackupPolicy.DEFAULT_KEEP,
) {
    /** Whether there is anything to schedule. */
    val active: Boolean get() = enabled && folderUri != null
}

/**
 * Why an automatic backup failed: the export's write failures ([export]), plus
 * the two that happen before anything is written. [transient] ones are retried.
 */
enum class BackupFailure(val export: ExportFailure?, val transient: Boolean) {
    FOLDER_UNAVAILABLE(ExportFailure.FOLDER_UNAVAILABLE, transient = true),
    FOLDER_NOT_WRITABLE(ExportFailure.FOLDER_NOT_WRITABLE, transient = false),
    CANNOT_CREATE_FILE(ExportFailure.CANNOT_CREATE_FILE, transient = true),
    LOST_ACCESS(ExportFailure.LOST_ACCESS, transient = false),
    WRITE_FAILED(ExportFailure.WRITE_FAILED, transient = true),
    READ_FAILED(null, transient = true),
    NO_LISTS(null, transient = false),
    ;

    companion object {
        fun of(failure: ExportFailure): BackupFailure = entries.firstOrNull { it.export == failure } ?: WRITE_FAILED
    }
}

/**
 * How the automatic backup has gone: [lastRunMillis] 0 = never ran, [failure]
 * null = the last run worked, [lastSuccessMillis] 0 = none has yet.
 */
data class AutoBackupStatus(
    val lastRunMillis: Long = 0L,
    val failure: BackupFailure? = null,
    val lastSuccessMillis: Long = 0L,
)

/** The automatic backup's settings and last outcome, in the app's DataStore. */
@Singleton
class AutoBackupPrefs @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val config: Flow<AutoBackupConfig> = dataStore.data.map { p ->
        AutoBackupConfig(
            enabled = p[ENABLED] ?: false,
            folderUri = p[FOLDER],
            intervalMinutes = p[INTERVAL]?.let(AutoBackupPolicy::clampInterval)
                ?: AutoBackupPolicy.DEFAULT_INTERVAL_MINUTES,
            keepCount = p[KEEP]?.let(AutoBackupPolicy::clampKeep) ?: AutoBackupPolicy.DEFAULT_KEEP,
        )
    }.distinctUntilChanged()

    val status: Flow<AutoBackupStatus> = dataStore.data.map { p ->
        AutoBackupStatus(
            lastRunMillis = p[LAST_RUN] ?: 0L,
            lastSuccessMillis = p[LAST_SUCCESS_AT] ?: 0L,
            failure = p[FAILURE_REASON]?.let {
                runCatching { BackupFailure.valueOf(it) }.getOrDefault(BackupFailure.WRITE_FAILED)
            },
        )
    }.distinctUntilChanged()

    /** A fresh start, on or off, also restarts the count towards the failure notification. */
    suspend fun setEnabled(enabled: Boolean) = dataStore.edit {
        it[ENABLED] = enabled
        it.remove(FAILURES)
    }

    /** Points the backup at [uri] and turns it on; the caller has taken the grant. */
    suspend fun setFolder(uri: String) = dataStore.edit {
        it[FOLDER] = uri
        it[ENABLED] = true
        it.remove(FAILURES)
    }

    /** Forgets a folder this install holds no grant for, e.g. settings restored onto a new device. */
    suspend fun forgetFolder(uri: String) = dataStore.edit {
        if (it[FOLDER] != uri) return@edit
        it.remove(FOLDER)
        it[ENABLED] = false
        listOf(LAST_RUN, LAST_SUCCESS_AT, FAILURES, FAILURE_REASON).forEach { key -> it.remove(key) }
    }

    suspend fun setIntervalMinutes(minutes: Int) =
        dataStore.edit { it[INTERVAL] = AutoBackupPolicy.clampInterval(minutes) }

    suspend fun setKeepCount(count: Int) = dataStore.edit { it[KEEP] = AutoBackupPolicy.clampKeep(count) }

    suspend fun recordSuccess(atMillis: Long) = dataStore.edit {
        it[LAST_RUN] = atMillis
        it[LAST_SUCCESS_AT] = atMillis
        it[FAILURES] = 0
        it.remove(FAILURE_REASON)
    }

    /**
     * Records a failed attempt. Only [final] attempts — no retry left — count
     * towards the failure notification; returns how many runs in a row have failed.
     */
    suspend fun recordFailure(atMillis: Long, reason: BackupFailure, final: Boolean): Int {
        var failures = 0
        dataStore.edit {
            failures = (it[FAILURES] ?: 0) + if (final) 1 else 0
            it[LAST_RUN] = atMillis
            it[FAILURES] = failures
            it[FAILURE_REASON] = reason.name
        }
        return failures
    }

    private companion object {
        val ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val FOLDER = stringPreferencesKey("auto_backup_folder")
        val INTERVAL = intPreferencesKey("auto_backup_interval_minutes")
        val KEEP = intPreferencesKey("auto_backup_keep")
        val LAST_RUN = longPreferencesKey("auto_backup_last_run")
        val LAST_SUCCESS_AT = longPreferencesKey("auto_backup_last_success_at")
        val FAILURES = intPreferencesKey("auto_backup_failures")
        val FAILURE_REASON = stringPreferencesKey("auto_backup_failure_reason")
    }
}
