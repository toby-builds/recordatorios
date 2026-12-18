package de.jeanlucmakiola.agendula.data.backup

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The rules of the automatic backup that need no Android: how a backup file is
 * named, which ones rotation removes, and the bounds of the user's choices.
 *
 * Names carry UTC, so a time-zone change or the DST fall-back can never make a
 * new backup sort before an older one and get rotated out. Rotation only ever
 * touches files matching [fileName]'s pattern (or their [partialName]), so
 * anything else the user keeps in the same folder is safe.
 */
object AutoBackupPolicy {

    const val DEFAULT_INTERVAL_MINUTES = 1_440
    const val MIN_INTERVAL_MINUTES = 60
    const val MAX_INTERVAL_MINUTES = 999 * 10_080

    /** Every 6 and 12 hours, daily, weekly. */
    val INTERVAL_PRESETS = listOf(360, 720, 1_440, 10_080)

    const val DEFAULT_KEEP = 7
    const val MAX_KEEP = 999
    val KEEP_PRESETS = listOf(3, 7, 14, 30)

    private const val PREFIX = "agendula-backup-"
    private const val EXTENSION = ".zip"
    private const val PARTIAL_SUFFIX = ".partial"
    private val STAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmmss'Z'", Locale.ROOT)
    private val NAME = Regex("""agendula-backup-(\d{4}-\d{2}-\d{2}-\d{6}Z)(?:-([1-9]\d{0,5}))?\.zip""")

    /**
     * `agendula-backup-2026-11-17-143005Z.zip`: sortable, and readable in a
     * file manager. The [n]th backup taken in one second gets `-n`.
     */
    fun fileName(at: Instant, n: Int = 0): String =
        PREFIX + STAMP.format(at.atOffset(ZoneOffset.UTC)) + (if (n > 0) "-$n" else "") + EXTENSION

    /** The first name for a backup taken [at] that neither it nor its [partialName] has in [taken]. */
    fun freeName(at: Instant, taken: Set<String>): String =
        generateSequence(0) { it + 1 }.map { fileName(at, it) }.first { it !in taken && partialName(it) !in taken }

    /** The name a backup is written under until it is complete. */
    fun partialName(fileName: String): String = fileName + PARTIAL_SUFFIX

    /** When the backup named [name] was taken, or null when it is not one of ours. */
    fun timestampOf(name: String): Instant? = rankOf(name)?.first

    private fun rankOf(name: String): Pair<Instant, Int>? =
        NAME.matchEntire(name)?.let { match ->
            val at = runCatching { LocalDateTime.parse(match.groupValues[1], STAMP).toInstant(ZoneOffset.UTC) }.getOrNull()
            at?.let { it to (match.groupValues[2].toIntOrNull() ?: 0) }
        }

    /**
     * The backups in [names] beyond the newest [keep], newest first. [current],
     * the backup just written, always ranks first, so one dated ahead by a
     * skewed clock can never rotate it away. Any other of the same second goes:
     * it may be one a run never finished, and must not take a good one's place.
     */
    fun staleBackups(names: Collection<String>, keep: Int, current: String): List<String> {
        val at = timestampOf(current)
        val (sameSecond, others) = names.filter { it != current }
            .mapNotNull { name -> rankOf(name)?.let { name to it } }
            .partition { it.second.first == at }
        val older = others
            .sortedWith(compareByDescending<Pair<String, Pair<Instant, Int>>> { it.second.first }.thenByDescending { it.second.second })
            .map { it.first }
            .drop(clampKeep(keep) - 1)
        return sameSecond.map { it.first } + older
    }

    /** Backups a run never finished, e.g. because the process was killed mid-write. */
    fun abandonedPartials(names: Collection<String>): List<String> =
        names.filter { it.endsWith(PARTIAL_SUFFIX) && timestampOf(it.removeSuffix(PARTIAL_SUFFIX)) != null }

    /** Whole hours, within bounds. */
    fun clampInterval(minutes: Int): Int = (minutes / 60 * 60).coerceIn(MIN_INTERVAL_MINUTES, MAX_INTERVAL_MINUTES)

    fun clampKeep(count: Int): Int = count.coerceIn(1, MAX_KEEP)
}
