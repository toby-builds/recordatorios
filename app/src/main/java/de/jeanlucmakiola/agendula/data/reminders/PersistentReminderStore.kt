package de.jeanlucmakiola.agendula.data.reminders

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A persistent reminder that is up: its store and task, the occurrence and due
 * it was shown for, when it was first shown, and since when its task can't be
 * found (0 while it can).
 */
data class PersistentRecord(
    val store: String,
    val taskId: Long,
    val occurrence: Long,
    val due: Long?,
    val postedAt: Long,
    val missingSince: Long = 0L,
) {
    fun encode(): String = "$store|$taskId|$occurrence|${due ?: ""}|$postedAt|$missingSince"

    companion object {
        fun decode(value: String): PersistentRecord? {
            val parts = value.split('|').takeIf { it.size == 6 } ?: return null
            return PersistentRecord(
                store = parts[0].ifEmpty { return null },
                taskId = parts[1].toLongOrNull() ?: return null,
                occurrence = parts[2].toLongOrNull() ?: return null,
                due = if (parts[3].isEmpty()) null else parts[3].toLongOrNull() ?: return null,
                postedAt = parts[4].toLongOrNull() ?: return null,
                missingSince = parts[5].toLongOrNull() ?: return null,
            )
        }
    }
}

/**
 * The persistent reminders on screen, so a reboot or a re-post that couldn't
 * read its task can bring them back. One per task and store.
 */
@Singleton
class PersistentReminderStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    suspend fun all(): List<PersistentRecord> = dataStore.data.first()[KEY].orEmpty().mapNotNull(PersistentRecord::decode)

    suspend fun find(store: String, taskId: Long, occurrence: Long): PersistentRecord? =
        all().firstOrNull { it.store == store && it.taskId == taskId && it.occurrence == occurrence }

    suspend fun put(record: PersistentRecord) = edit { records ->
        records.filterNot { it.store == record.store && it.taskId == record.taskId } + record
    }

    suspend fun removeIf(predicate: (PersistentRecord) -> Boolean) {
        if (all().any(predicate)) edit { records -> records.filterNot(predicate) }
    }

    /**
     * Notes that [taskId]'s occurrence wasn't found at [now]; one missing for
     * longer than [MISSING_GRACE_MS] is dropped. Time, not a count, as a sync
     * can run several times in a second.
     */
    suspend fun missed(store: String, taskId: Long, occurrence: Long, now: Long) {
        find(store, taskId, occurrence) ?: return
        edit { records ->
            records.mapNotNull { record ->
                when {
                    record.store != store || record.taskId != taskId || record.occurrence != occurrence -> record
                    record.missingSince == 0L -> record.copy(missingSince = now)
                    now - record.missingSince >= MISSING_GRACE_MS -> null
                    else -> record
                }
            }
        }
    }

    /** Notes that [taskId]'s occurrence was found again: an earlier miss no longer counts toward dropping it. */
    suspend fun found(store: String, taskId: Long, occurrence: Long) {
        val missing = { record: PersistentRecord ->
            record.store == store && record.taskId == taskId && record.occurrence == occurrence && record.missingSince != 0L
        }
        if (all().none(missing)) return
        edit { records -> records.map { if (missing(it)) it.copy(missingSince = 0L) else it } }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(KEY) }
    }

    private suspend fun edit(transform: (List<PersistentRecord>) -> List<PersistentRecord>) {
        dataStore.edit { p ->
            p[KEY] = transform(p[KEY].orEmpty().mapNotNull(PersistentRecord::decode)).mapTo(HashSet()) { it.encode() }
        }
    }

    private companion object {
        /** Not `persistent_reminders`: that is the setting's key in the same file. */
        val KEY = stringSetPreferencesKey("persistent_reminder_records")
        const val MISSING_GRACE_MS = 24 * 60 * 60 * 1000L
    }
}
