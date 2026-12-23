package de.jeanlucmakiola.agendula.data.tasks

import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Tasks
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.isClosed
import de.jeanlucmakiola.agendula.domain.recurrence.ExpansionWindow
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceExpander
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceSpec
import de.jeanlucmakiola.agendula.domain.recurrence.dateZone
import de.jeanlucmakiola.agendula.domain.statusFromInt
import de.jeanlucmakiola.agendula.domain.untimedMoved
import de.jeanlucmakiola.agendula.domain.zoneOr
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private const val MILLIS_PER_SECOND = 1000L
private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000

/** A sub-task's progress, which a routine's next occurrence starts without. */
internal data class SubtaskState(val status: TaskStatus, val percent: Int?, val completedAt: Long?) {
    /** Open with nothing done yet: what a reset leaves. */
    val isFresh: Boolean get() = status == TaskStatus.NEEDS_ACTION && (percent ?: 0) == 0 && completedAt == null

    companion object {
        val FRESH = SubtaskState(TaskStatus.NEEDS_ACTION, null, null)
    }
}

/** A sub-task's own start and due, as epoch millis. */
internal data class SubtaskDates(val start: Long?, val due: Long?) {
    val isEmpty: Boolean get() = start == null && due == null

    /** The same dates as a store keeps them: to the second, or for an all-day task to the day. */
    fun sameAs(other: SubtaskDates, isAllDay: Boolean): Boolean {
        fun unit(at: Long?) = at?.let { Math.floorDiv(it, if (isAllDay) MILLIS_PER_DAY else MILLIS_PER_SECOND) }
        return unit(start) == unit(other.start) && unit(due) == unit(other.due)
    }

    companion object {
        val NONE = SubtaskDates(null, null)
    }
}

/**
 * A sub-task as [SubtaskReset] sees it; [recurring] also covers a copy a tick of
 * a recurring one left. [lastModified] dates progress that has no completion time.
 */
internal class SubtaskNode(
    val id: Long,
    val recurring: Boolean,
    val state: SubtaskState,
    val dates: SubtaskDates = SubtaskDates.NONE,
    val isAllDay: Boolean = false,
    val lastModified: Long? = null,
    val untimed: TaskEnd? = null,
    val timeZone: String? = null,
)

/** A sub-task [SubtaskReset] reset: its state and dates before, and the dates the reset gave it. */
internal data class ResetSubtask(
    val id: Long,
    val prior: SubtaskState,
    val priorDates: SubtaskDates = SubtaskDates.NONE,
    val dates: SubtaskDates = priorDates,
)

/** A reset sub-task as it is now, for [SubtaskReset.toRestore]. */
internal class SubtaskNow(val state: SubtaskState, val dates: SubtaskDates, val isAllDay: Boolean)

/** What moving back writes to one sub-task: its [state] and its [dates], each only where non-null. */
internal data class SubtaskBack(val id: Long, val state: SubtaskState?, val dates: SubtaskDates?)

/** What moving a series back does with its reset sub-tasks, and which ones changed since and keep that. */
internal class SubtaskRestore(val restore: List<SubtaskBack>, val changed: List<Long>)

/**
 * How far a series moved in [seriesZone]. A timed sub-task moves by the series'
 * wall-clock change in [timedZone], so it keeps its offset to the routine across
 * a DST change whatever zone it is stored in; an all-day one moves by the change
 * of the series' calendar date.
 */
internal class SeriesShift(from: Long, to: Long, seriesZone: ZoneId, private val timedZone: ZoneId = seriesZone) {
    private val delta = Duration.between(local(from, seriesZone), local(to, seriesZone))
    private val days = ChronoUnit.DAYS.between(local(from, seriesZone).toLocalDate(), local(to, seriesZone).toLocalDate())

    /** [at] moved along. */
    fun apply(at: Long, isAllDay: Boolean): Long {
        val zone = if (isAllDay) dateZone(isAllDay = true, timeZone = null) else timedZone
        val moved = if (isAllDay) local(at, zone).plusDays(days) else local(at, zone).plus(delta)
        return moved.atZone(zone).toInstant().toEpochMilli()
    }

    /** An untimed [end] at [at], stored in [timeZone], moved by whole days: the series' change of date. */
    fun applyUntimed(end: TaskEnd, at: Long, timeZone: String?): Long =
        untimedMoved(end, Instant.fromEpochMilliseconds(at), days, timeZone, zoneOr(timeZone)).toEpochMilliseconds()

    /** [at] on [end] of a sub-task moved along, by whole days where that end has no time. */
    fun apply(at: Long, end: TaskEnd, node: SubtaskNode): Long =
        if (!node.isAllDay && node.untimed == end) applyUntimed(end, at, node.timeZone) else apply(at, node.isAllDay)

    private fun local(at: Long, zone: ZoneId) = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(at), zone)

    companion object {
        /**
         * The shift of a series read in its own zone ([dateZone]). An all-day
         * series' is UTC, where a timed sub-task would drift across DST, so
         * that one moves in [floating], the device's zone.
         */
        fun of(from: Long, to: Long, isAllDay: Boolean, timeZone: String?, floating: ZoneId): SeriesShift {
            val seriesZone = dateZone(isAllDay, timeZone, floating)
            return SeriesShift(from, to, seriesZone, timedZone = if (isAllDay) floating else seriesZone)
        }
    }
}

/**
 * What a routine's sub-tasks do when its series moves on to the next occurrence
 * (#160): the ones completed or in progress start over, as in tasks.org, dated
 * ones move along with the routine, and moving the series back gives them their
 * state and dates again.
 */
internal object SubtaskReset {

    /** Only bounds the search for a next occurrence. */
    private val LOOKAHEAD = (366 * 1000).days

    /**
     * The `X-` property Agendula puts on the copy a provider tick of a recurring
     * sub-task left, valued with the UID of the parent it sits under, so any
     * device knows it for one while it stays there.
     */
    const val COPY_MARKER = "X-AGENDULA-TICK-COPY"

    /** The provider `properties` mimetype DAVx5 keeps unknown properties under, and round-trips. */
    const val UNKNOWN_PROPERTY_MIMETYPE = "vnd.android.cursor.item/vnd.ical4android.unknown-property"

    private val MARKER_JSON = Regex("""^\s*\[\s*"$COPY_MARKER"\s*,\s*"((?:[^"\\]|\\.)*)"""", RegexOption.IGNORE_CASE)

    /** The marker for a copy under the parent [parentUid], as DAVx5 stores an unknown property: a JSON array of name and value. */
    fun copyMarkerJson(parentUid: String): String =
        "[\"$COPY_MARKER\",\"${parentUid.replace("\\", "\\\\").replace("\"", "\\\"")}\"]"

    /** The parent UID an unknown-property row's JSON marks its task a copy under, or null when it is no marker. */
    fun markerParentFromJson(json: String?): String? =
        json?.let(MARKER_JSON::find)?.groupValues?.get(1)?.replace(Regex("""\\(.)"""), "$1")

    /** The parent UID a stored residue's marker names, as a copy synced in from a provider install carries it. */
    fun markerParentFromResidue(residue: String?): String? = residue?.lines()?.firstNotNullOfOrNull {
        val line = it.trim()
        val next = line.getOrNull(COPY_MARKER.length)
        if (!line.startsWith(COPY_MARKER, ignoreCase = true) || (next != ':' && next != ';')) return@firstNotNullOfOrNull null
        line.substringAfter(':').replace(Regex("""\\([\\;,])"""), "$1")
    }

    /** Whether a record naming [copyParent] makes a task under [parentUid] a copy: only under the parent it came from. */
    fun isCopyOf(copyParent: String?, parentUid: String?): Boolean = copyParent != null && copyParent == parentUid

    /**
     * Whether a provider row under [parentUid] is left alone as recurring: it has
     * a rule, or it is a copy a tick of a recurring sibling left, known by the
     * parent this install recorded for it ([knownParent]) or by its marker
     * ([markerParent]), either only while it sits under that parent.
     */
    fun recursOrCopy(rrule: String?, rdate: String?, knownParent: String?, markerParent: String?, parentUid: String?): Boolean =
        !rrule.isNullOrBlank() || !rdate.isNullOrBlank() || isCopyOf(knownParent, parentUid) || isCopyOf(markerParent, parentUid)

    /**
     * [rows] grown by what [fetch] finds under the ids reached from [root] so
     * far, asked once per id, until nothing new turns up: the sub-tasks filed in
     * other lists than the one [rows] came from.
     */
    fun <R> mergeSubtree(root: Long, rows: List<R>, id: (R) -> Long, parent: (R) -> Long?, fetch: (Set<Long>) -> List<R>): List<R> {
        val all = LinkedHashMap<Long, R>().apply { rows.forEach { put(id(it), it) } }
        val asked = HashSet<Long>()
        while (true) {
            val children = all.values.groupBy(parent)
            val reached = linkedSetOf(root)
            val queue = ArrayDeque(listOf(root))
            while (queue.isNotEmpty()) {
                children[queue.removeFirst()].orEmpty().map(id).filter(reached::add).forEach(queue::addLast)
            }
            val toAsk = reached - asked
            if (toAsk.isEmpty()) return all.values.toList()
            asked += toAsk
            fetch(toAsk).forEach { all.putIfAbsent(id(it), it) }
        }
    }

    /**
     * Where the occurrence a move closes began, for [toReset]'s `since`: one
     * step of the move before its old anchor [from], [to] being the new one.
     */
    fun cycleStart(from: Long, to: Long): Long = from - (to - from)

    /**
     * The sub-tasks under [parentId], all the way down, to reset: started ones,
     * and with a [shift], dated ones too. A recurring one has a series of its
     * own and is left alone with everything under it; a cancelled one stays as
     * it is.
     *
     * With [since], a started one is only reset when it was completed, or for
     * one in progress last changed, at or after it: during the cycle the move
     * closes. A copy an earlier cycle left, which nothing marks as one, is left
     * alone that way, and so is one with neither time to go by.
     */
    fun toReset(
        parentId: Long,
        shift: SeriesShift? = null,
        since: Long? = null,
        children: (Long) -> List<SubtaskNode>,
    ): List<ResetSubtask> {
        val seen = mutableSetOf(parentId)
        val reset = mutableListOf<ResetSubtask>()
        fun walk(id: Long) {
            children(id).filter { !it.recurring && seen.add(it.id) }.forEach {
                val started = !it.state.isFresh
                val stamp = it.state.completedAt ?: it.lastModified
                val earlier = started && since != null && (stamp == null || stamp < since)
                val moves = shift != null && !it.dates.isEmpty
                if (it.state.status != TaskStatus.CANCELLED && !earlier && (started || moves)) {
                    val dates = if (shift == null) it.dates else SubtaskDates(
                        it.dates.start?.let { at -> shift.apply(at, TaskEnd.START, it) },
                        it.dates.due?.let { at -> shift.apply(at, TaskEnd.DUE, it) },
                    )
                    reset += ResetSubtask(it.id, it.state, it.dates, dates)
                }
                walk(it.id)
            }
        }
        walk(parentId)
        return reset
    }

    /**
     * What moving back gives each reset sub-task: its state where it is still
     * fresh, and its dates where they are still the ones the reset wrote. What
     * changed since keeps the user's version and is listed as changed; a
     * deleted sub-task is neither.
     */
    fun toRestore(reset: List<ResetSubtask>, current: (Long) -> SubtaskNow?): SubtaskRestore {
        val restore = mutableListOf<SubtaskBack>()
        val changed = mutableListOf<Long>()
        reset.forEach { entry ->
            val now = current(entry.id) ?: return@forEach
            val state = entry.prior.takeIf { now.state.isFresh }
            val datesMoved = entry.dates != entry.priorDates
            val dates = entry.priorDates.takeIf { datesMoved && now.dates.sameAs(entry.dates, now.isAllDay) }
            if (state != null || dates != null) restore += SubtaskBack(entry.id, state, dates)
            if (state == null || (datesMoved && dates == null)) changed += entry.id
        }
        return SubtaskRestore(restore, changed)
    }

    fun encode(reset: List<ResetSubtask>): String = reset.joinToString(";") {
        listOf(
            it.id, it.prior.status.name, it.prior.percent, it.prior.completedAt,
            it.priorDates.start, it.priorDates.due, it.dates.start, it.dates.due,
        ).joinToString(",") { value -> value?.toString().orEmpty() }
    }

    fun decode(raw: String?): List<ResetSubtask> = raw.orEmpty().split(';').mapNotNull { entry ->
        val parts = entry.split(',')
        if (parts.size != 8) return@mapNotNull null
        val id = parts[0].toLongOrNull() ?: return@mapNotNull null
        val status = TaskStatus.entries.firstOrNull { it.name == parts[1] } ?: return@mapNotNull null
        ResetSubtask(
            id,
            SubtaskState(status, parts[2].toIntOrNull(), parts[3].toLongOrNull()),
            SubtaskDates(parts[4].toLongOrNull(), parts[5].toLongOrNull()),
            SubtaskDates(parts[6].toLongOrNull(), parts[7].toLongOrNull()),
        )
    }

    /** A provider series' rule set from its columns. */
    fun specOf(state: Map<String, Any?>): RecurrenceSpec? = TaskMapper.seriesSpec(MapColumnReader(state))

    /** How the series moved from [before] to [after], read in the zone its rule is expanded in. */
    fun shiftOf(before: Map<String, Any?>, after: Map<String, Any?>, floating: ZoneId = ZoneId.systemDefault()): SeriesShift? {
        val from = anchor(before) ?: return null
        val to = anchor(after) ?: return null
        val reader = MapColumnReader(after)
        return SeriesShift.of(from, to, reader.getBoolean(Tasks.IS_ALLDAY), reader.getString(Tasks.TZ), floating)
    }

    /**
     * Whether a provider tick moved the series on, judged by its columns
     * [before] and [after]: its start (or due) moved later and it is still open,
     * with [next], its rule set as it now stands, generating an occurrence from
     * there. An `EXDATE` or a status alone is no move; a series whose rule ran
     * out is finished.
     */
    fun movedOn(before: Map<String, Any?>?, after: Map<String, Any?>?, next: RecurrenceSpec? = after?.let(::specOf)): Boolean {
        val was = anchor(before ?: return false) ?: return false
        val now = anchor(after ?: return false) ?: return false
        if (now <= was) return false
        if (statusFromInt((after[Tasks.STATUS] as? Number)?.toInt()).isClosed) return false
        val spec = next ?: return false
        if (spec.rrule == null && spec.rdate == null) return false
        val parts = spec.rrule?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }
        val count = parts?.firstOrNull { it.startsWith("COUNT=", ignoreCase = true) }?.substringAfter('=')?.toIntOrNull()
        if (count != null && count <= 0) return false
        // Expanded from the old start, as an expansion always yields its own start
        // even past UNTIL. COUNT is left out: it was spent before the new start.
        val probe = spec.copy(
            rrule = parts?.filterNot { it.startsWith("COUNT=", ignoreCase = true) }?.joinToString(";"),
            anchor = Instant.fromEpochMilliseconds(was),
        )
        val from = Instant.fromEpochMilliseconds(now)
        return RecurrenceExpander.expand(probe, ExpansionWindow(from = from, until = from + LOOKAHEAD, maxOccurrences = 1)).isNotEmpty()
    }

    /** The anchor a series' columns put it at: its start, or else its due date. */
    fun anchor(state: Map<String, Any?>): Long? =
        (state[Tasks.DTSTART] as? Number)?.toLong() ?: (state[Tasks.DUE] as? Number)?.toLong()
}
