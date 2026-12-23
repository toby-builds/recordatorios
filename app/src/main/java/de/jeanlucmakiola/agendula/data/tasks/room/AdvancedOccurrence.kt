package de.jeanlucmakiola.agendula.data.tasks.room

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import de.jeanlucmakiola.agendula.data.tasks.ical.VTodoMapper
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.floret.ical.ics.IcsComponentParser
import de.jeanlucmakiola.floret.ical.ics.IcsComponentWriter
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.time.Instant

/**
 * How a series was moved past one of its occurrences (#137). It maps the
 * occurrence to its completed copy for as long as the copy lives, and while
 * [undoable] it also holds what reopening the copy needs to move the series
 * back: the change, not the old series, so edits made since are kept. Local
 * only: never part of a `VTODO`.
 */
@Entity(
    tableName = "advanced_occurrences",
    foreignKeys = [
        ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["copy_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["master_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["master_id", "anchor"])],
)
data class AdvancedOccurrenceEntity(
    /** The completed copy of the occurrence. */
    @PrimaryKey @ColumnInfo(name = "copy_id") val copyId: Long,
    @ColumnInfo(name = "master_id") val masterId: Long,
    @ColumnInfo(name = "anchor") val anchor: Instant,
    /** The anchor the series moved to; it is only moved back while it still has it. */
    @ColumnInfo(name = "advanced_to") val advancedTo: Instant,
    @ColumnInfo(name = "prior_dtstart") val priorDtstart: Instant?,
    @ColumnInfo(name = "prior_due") val priorDue: Instant?,
    @ColumnInfo(name = "prior_status") val priorStatus: TaskStatus,
    @ColumnInfo(name = "prior_percent_complete") val priorPercentComplete: Int?,
    @ColumnInfo(name = "prior_completed_at") val priorCompletedAt: Instant?,
    /** Occurrences `COUNT` lost to the move. */
    @ColumnInfo(name = "spent") val spent: Int,
    /** The `RRULE` the move left; once it differs, the series was reshaped and is not moved back. */
    @ColumnInfo(name = "rule_after") val ruleAfter: String?,
    /** The `EXDATE` occurrences the move dropped, as epoch millis, comma-separated. */
    @ColumnInfo(name = "dropped_exdates", defaultValue = "") val droppedExdates: String = "",
    /** The copy was an override before, and goes back to being one. */
    @ColumnInfo(name = "from_override") val fromOverride: Boolean,
    /** Cleared once the copy is edited, moved or reopened on its own: it is then a task of its own. */
    @ColumnInfo(name = "undoable", defaultValue = "1") val undoable: Boolean = true,
    /** Set once the moved series reached the server, which then holds the move itself. */
    @ColumnInfo(name = "settled", defaultValue = "0") val settled: Boolean = false,
    /** The series' sub-tasks the move reset, with their state before, as [de.jeanlucmakiola.agendula.data.tasks.SubtaskReset.encode] writes them. */
    @ColumnInfo(name = "reset_subtasks", defaultValue = "") val resetSubtasks: String = "",
) {
    val dropped: List<Instant>
        get() = droppedExdates.split(',').mapNotNull { it.toLongOrNull()?.let(Instant::fromEpochMilliseconds) }

    companion object {
        fun encode(instants: List<Instant>) = instants.joinToString(",") { it.toEpochMilliseconds().toString() }
    }
}

/** A closed override detached along with an advance; [taskId] is null once that row is gone. */
@Entity(
    tableName = "advanced_detached",
    foreignKeys = [
        ForeignKey(
            entity = AdvancedOccurrenceEntity::class,
            parentColumns = ["copy_id"],
            childColumns = ["copy_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["task_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index(value = ["copy_id"]), Index(value = ["task_id"])],
)
data class AdvancedDetachedEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "copy_id") val copyId: Long,
    @ColumnInfo(name = "anchor") val anchor: Instant,
    @ColumnInfo(name = "task_id") val taskId: Long?,
)

/**
 * An open override a tick repeating from completion deleted (#79), as it stood:
 * the row and its alarms, so undoing the tick brings it back. The row is kept
 * as the `VTODO` a sync would upload, beside the few columns that never reach
 * one, so a new task column needs no column here.
 */
@Entity(
    tableName = "advanced_deleted",
    foreignKeys = [
        ForeignKey(
            entity = AdvancedOccurrenceEntity::class,
            parentColumns = ["copy_id"],
            childColumns = ["copy_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["copy_id"])],
)
data class AdvancedDeletedEntity(
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "copy_id") val copyId: Long,
    @ColumnInfo(name = "anchor") val anchor: Instant,
    /** The row as [VTodoMapper.write] serialises it, without its alarms. */
    @ColumnInfo(name = "vtodo") val vtodo: String,
    @ColumnInfo(name = "color") val color: Int?,
    @ColumnInfo(name = "sort_order", defaultValue = "0") val sortOrder: Int = 0,
    @ColumnInfo(name = "reminders_off", defaultValue = "0") val remindersOff: Boolean = false,
    /** The override's alarms, as [encodeAlarms] writes them. */
    @ColumnInfo(name = "alarms", defaultValue = "") val alarms: String = "",
) {
    /** The row [of] stored, its identity and sync state left to the caller; null when it cannot be read. */
    fun read(): VTodoMapper.Mapped? = runCatching { VTodoMapper.read(IcsComponentParser.parse(vtodo)) }.getOrNull()
        ?.let { it.copy(entity = it.entity.copy(color = color, sortOrder = sortOrder, remindersOff = remindersOff)) }

    companion object {
        fun of(copyId: Long, anchor: Instant, row: TaskEntity, alarms: List<TaskAlarmEntity>) = AdvancedDeletedEntity(
            copyId = copyId,
            anchor = anchor,
            vtodo = IcsComponentWriter.write(VTodoMapper.write(row)),
            color = row.color,
            sortOrder = row.sortOrder,
            remindersOff = row.remindersOff,
            alarms = encodeAlarms(alarms),
        )

        private const val NULL = "-"
        private const val VALUE = "+"

        fun encodeAlarms(alarms: List<TaskAlarmEntity>): String = alarms.joinToString(";") { alarm ->
            listOf(alarm.minutesBefore.toString(), alarm.reference.name, alarm.message, alarm.uid, alarm.raw)
                .joinToString(",") { value -> value?.let { VALUE + URLEncoder.encode(it, Charsets.UTF_8.name()) } ?: NULL }
        }

        /** The alarms [encodeAlarms] wrote, for [taskId]; an entry it cannot read is skipped. */
        fun decodeAlarms(raw: String, taskId: Long): List<TaskAlarmEntity> = raw.split(';').mapNotNull { entry ->
            val parts = entry.split(',').map { part ->
                if (part.startsWith(VALUE)) URLDecoder.decode(part.substring(1), Charsets.UTF_8.name()) else null
            }
            if (parts.size != 5) return@mapNotNull null
            val minutes = parts[0]?.toIntOrNull() ?: return@mapNotNull null
            val reference = AlarmReference.entries.firstOrNull { it.name == parts[1] } ?: return@mapNotNull null
            TaskAlarmEntity(
                taskId = taskId,
                minutesBefore = minutes,
                reference = reference,
                message = parts[2],
                uid = parts[3] ?: return@mapNotNull null,
                raw = parts[4],
            )
        }
    }
}

@Dao
interface AdvancedOccurrenceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(row: AdvancedOccurrenceEntity)

    @Insert
    fun insertDetached(rows: List<AdvancedDetachedEntity>)

    @Query("SELECT * FROM advanced_occurrences WHERE copy_id = :copyId")
    fun forCopy(copyId: Long): AdvancedOccurrenceEntity?

    @Query("SELECT * FROM advanced_detached WHERE copy_id = :copyId")
    fun detachedFor(copyId: Long): List<AdvancedDetachedEntity>

    @Insert
    fun insertDeleted(rows: List<AdvancedDeletedEntity>)

    @Query("SELECT * FROM advanced_deleted WHERE copy_id = :copyId")
    fun deletedFor(copyId: Long): List<AdvancedDeletedEntity>

    @Query("SELECT * FROM advanced_occurrences WHERE master_id = :masterId")
    fun forMaster(masterId: Long): List<AdvancedOccurrenceEntity>

    /** The record for [masterId]'s occurrence within the second starting at [secondStart]. */
    @Query(
        "SELECT * FROM advanced_occurrences WHERE master_id = :masterId " +
            "AND anchor >= :secondStart AND anchor < :secondStart + 1000",
    )
    fun at(masterId: Long, secondStart: Instant): AdvancedOccurrenceEntity?

    @Query("DELETE FROM advanced_occurrences WHERE copy_id = :copyId")
    fun delete(copyId: Long)

    @Query("UPDATE advanced_occurrences SET undoable = 0 WHERE copy_id = :copyId")
    fun keepAsOwnTask(copyId: Long)

    @Query("UPDATE advanced_occurrences SET settled = 1 WHERE master_id IN (:masterIds)")
    fun settle(masterIds: List<Long>)

    /** Settles [masterId]'s moves to before [until], the anchor the server now holds. */
    @Query("UPDATE advanced_occurrences SET settled = 1 WHERE master_id = :masterId AND advanced_to < :until")
    fun settleUpTo(masterId: Long, until: Instant)

    /** Records of ticks made before [before]: too old to undo. Counted from the tick, not the occurrence, which may be long overdue. */
    @Query(
        "DELETE FROM advanced_occurrences WHERE master_id = :masterId " +
            "AND copy_id IN (SELECT id FROM tasks WHERE created_at < :before)",
    )
    fun pruneTickedBefore(masterId: Long, before: Instant)

    /** [taskId], once detached with a tick, has a life of its own and no longer returns to the series. */
    @Query("UPDATE advanced_detached SET task_id = NULL WHERE task_id = :taskId")
    fun unlinkDetached(taskId: Long)
}
