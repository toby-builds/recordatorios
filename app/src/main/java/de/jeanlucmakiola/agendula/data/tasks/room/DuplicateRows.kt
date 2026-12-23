package de.jeanlucmakiola.agendula.data.tasks.room

/**
 * Which of several rows claiming the same (list, UID, `RECURRENCE-ID`) stays (#213).
 *
 * The row holding [eTag] when one is known, since that is the body just
 * received; then a live row over a tombstone, so collapsing never deletes a task
 * on the server; then a dirty one, so a pending edit is not dropped, the latest
 * edited when several are; then the newest, which is the one downloads kept
 * updating. [TasksDatabase.MIGRATION_7_8]
 * applies the same order in SQL.
 */
object DuplicateRows {

    fun survivor(rows: List<TaskEntity>, eTag: String? = null): TaskEntity =
        rows.maxWith(
            compareBy<TaskEntity> { eTag != null && it.etag == eTag }
                .thenBy { !it.isDeleted }
                .thenBy { it.isDirty }
                .thenBy { if (it.isDirty) it.lastModified else null }
                .thenBy { it.id },
        )

    /** SQL `ORDER BY` for the first row being [survivor] without an ETag. */
    const val SURVIVOR_ORDER = "is_deleted ASC, is_dirty DESC, CASE WHEN is_dirty THEN last_modified END DESC, id DESC"
}
