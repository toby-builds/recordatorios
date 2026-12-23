package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Tasks
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.recurrence.RecurrenceSpec
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Instant

class SubtaskResetTest {

    private val done = SubtaskState(TaskStatus.COMPLETED, 100, 1_000L)
    private val halfway = SubtaskState(TaskStatus.IN_PROCESS, 50, null)
    private val cancelled = SubtaskState(TaskStatus.CANCELLED, null, null)

    private fun node(id: Long, state: SubtaskState = done, recurring: Boolean = false) = SubtaskNode(id, recurring, state)

    private fun reset(vararg tree: Pair<Long, List<SubtaskNode>>): List<Long> {
        val children = tree.toMap()
        return SubtaskReset.toReset(1L) { children[it].orEmpty() }.map { it.id }
    }

    @Test
    fun `completed and half-done sub-tasks of a routine start over, fresh ones are left (#160)`() {
        val reopened = reset(1L to listOf(node(2), node(3, SubtaskState.FRESH), node(4, halfway)))
        assertThat(reopened).containsExactly(2L, 4L)
    }

    @Test
    fun `an open sub-task with progress counts as started`() {
        assertThat(reset(1L to listOf(node(2, SubtaskState(TaskStatus.NEEDS_ACTION, 20, null))))).containsExactly(2L)
    }

    @Test
    fun `a cancelled sub-task stays cancelled, what is under it still starts over`() {
        assertThat(reset(1L to listOf(node(2, cancelled)), 2L to listOf(node(3)))).containsExactly(3L)
    }

    @Test
    fun `nested sub-tasks start over too, also under a fresh one`() {
        val reopened = reset(
            1L to listOf(node(2, SubtaskState.FRESH)),
            2L to listOf(node(3)),
            3L to listOf(node(4)),
        )
        assertThat(reopened).containsExactly(3L, 4L)
    }

    @Test
    fun `a recurring sub-task, or a copy a tick of one left, is left alone with what is under it`() {
        val reopened = reset(
            1L to listOf(node(2, recurring = true), node(3), node(5, recurring = true)),
            2L to listOf(node(4)),
        )
        assertThat(reopened).containsExactly(3L)
    }

    @Test
    fun `a provider copy is left alone while it sits under the parent it was recorded or marked for`() {
        assertThat(SubtaskReset.recursOrCopy("FREQ=DAILY", null, null, null, "routine")).isTrue()
        assertThat(SubtaskReset.recursOrCopy(null, "20261110T080000Z", null, null, "routine")).isTrue()
        assertThat(SubtaskReset.recursOrCopy(" ", null, null, null, "routine")).isFalse()
        assertThat(SubtaskReset.recursOrCopy(null, null, knownParent = "routine", markerParent = null, parentUid = "routine")).isTrue()
        assertThat(SubtaskReset.recursOrCopy(null, null, knownParent = null, markerParent = "routine", parentUid = "routine")).isTrue()
        // Moved under another parent since: an ordinary completed sub-task there.
        assertThat(SubtaskReset.recursOrCopy(null, null, knownParent = "routine", markerParent = "routine", parentUid = "other")).isFalse()
        assertThat(SubtaskReset.recursOrCopy(null, null, knownParent = "routine", markerParent = null, parentUid = null)).isFalse()
    }

    @Test
    fun `sub-tasks in other lists join the routine's tree, level by level, each parent asked once`() {
        // id to parent: 2 and 3 in the routine's list, 4 elsewhere under 2, 5 elsewhere under 4, 6 back in the list under 5.
        val listRows = listOf(2L to 1L, 3L to 1L, 6L to 5L, 9L to 8L)
        val elsewhere = listOf(4L to 2L, 5L to 4L, 7L to 99L)
        val asked = mutableListOf<Set<Long>>()
        val merged = SubtaskReset.mergeSubtree(1L, listRows, { it.first }, { it.second }) { parents ->
            asked += parents
            elsewhere.filter { it.second in parents }
        }
        assertThat(merged.map { it.first }).containsExactly(2L, 3L, 6L, 9L, 4L, 5L)
        assertThat(asked).containsExactly(setOf(1L, 2L, 3L), setOf(4L), setOf(5L, 6L)).inOrder()
    }

    @Test
    fun `a cycle or the parent listed under itself is not walked twice`() {
        val reopened = reset(
            1L to listOf(node(1), node(2)),
            2L to listOf(node(3)),
            3L to listOf(node(2)),
        )
        assertThat(reopened).containsExactly(2L, 3L)
    }

    @Test
    fun `only what was completed or changed during the closed cycle starts over`() {
        val since = at("2026-11-02T08:00:00Z")
        fun completed(at: Long) = SubtaskState(TaskStatus.COMPLETED, 100, at)
        val nodes = listOf(
            SubtaskNode(2, false, completed(since)),
            SubtaskNode(3, false, completed(since + 1)),
            // An unmarked copy from an earlier cycle.
            SubtaskNode(4, false, completed(since - 1)),
            SubtaskNode(5, false, halfway, lastModified = since + 1),
            SubtaskNode(6, false, halfway, lastModified = since - 1),
            // Nothing to date it by.
            SubtaskNode(7, false, halfway),
            SubtaskNode(8, false, SubtaskState(TaskStatus.COMPLETED, 100, null), lastModified = since + 1),
        )
        val reset = SubtaskReset.toReset(1L, since = since) { if (it == 1L) nodes else emptyList() }
        assertThat(reset.map { it.id }).containsExactly(2L, 3L, 5L, 8L)
        assertThat(SubtaskReset.cycleStart(at("2026-11-09T08:00:00Z"), at("2026-11-16T08:00:00Z"))).isEqualTo(since)
    }

    @Test
    fun `an earlier cycle's completed sub-task is neither reset nor moved`() {
        val shift = SeriesShift(at("2026-11-09T08:00:00Z"), at("2026-11-16T08:00:00Z"), ZoneOffset.UTC)
        val old = SubtaskNode(2, false, SubtaskState(TaskStatus.COMPLETED, 100, at("2026-10-01T08:00:00Z")), SubtaskDates(at("2026-10-01T08:00:00Z"), null))
        assertThat(SubtaskReset.toReset(1L, shift, since = at("2026-11-02T08:00:00Z")) { if (it == 1L) listOf(old) else emptyList() }).isEmpty()
    }

    @Test
    fun `what was reset survives encoding`() {
        val reset = listOf(
            ResetSubtask(2, done),
            ResetSubtask(3, halfway, SubtaskDates(1L, 2L), SubtaskDates(11L, 12L)),
            ResetSubtask(4, SubtaskState(TaskStatus.NEEDS_ACTION, 10, null), SubtaskDates(null, 5L), SubtaskDates(null, 15L)),
        )
        assertThat(SubtaskReset.decode(SubtaskReset.encode(reset))).isEqualTo(reset)
        assertThat(SubtaskReset.decode("")).isEmpty()
        assertThat(SubtaskReset.decode(null)).isEmpty()
        assertThat(SubtaskReset.decode("2,COMPLETED,100,1000")).isEmpty()
        assertThat(SubtaskReset.decode("x,COMPLETED,,,,,,;2,NOPE,,,,,,;3,IN_PROCESS")).isEmpty()
    }

    private fun now(state: SubtaskState, dates: SubtaskDates = SubtaskDates.NONE, allDay: Boolean = false) = SubtaskNow(state, dates, allDay)

    @Test
    fun `moving back gives back state and dates each where the reset's still stands`() {
        val prior = SubtaskDates(10_000L, null)
        val moved = SubtaskDates(20_000L, null)
        val reset = listOf(
            ResetSubtask(2, done),
            ResetSubtask(3, halfway),
            ResetSubtask(4, done),
            ResetSubtask(5, done, prior, moved),
            ResetSubtask(6, done, prior, moved),
            ResetSubtask(7, done, prior, moved),
        )
        val current = mapOf(
            2L to now(SubtaskState.FRESH),
            3L to now(done),
            5L to now(SubtaskState.FRESH, moved),
            // Re-dated since: the user's dates stay, the state comes back.
            6L to now(SubtaskState.FRESH, SubtaskDates(30_000L, null)),
            // Ticked since: the user's state stays, the dates go back.
            7L to now(done, moved),
        )
        val outcome = SubtaskReset.toRestore(reset, current::get)
        assertThat(outcome.restore).containsExactly(
            SubtaskBack(2, done, null),
            SubtaskBack(5, done, prior),
            SubtaskBack(6, done, null),
            SubtaskBack(7, null, prior),
        )
        // 4 is gone: neither restored nor reported as changed.
        assertThat(outcome.changed).containsExactly(3L, 6L, 7L)
    }

    @Test
    fun `dates compare as a store keeps them, to the second or the day`() {
        val timed = ResetSubtask(2, done, SubtaskDates(1L, null), SubtaskDates(at("2026-11-09T10:00:00.250Z"), null))
        val allDay = ResetSubtask(3, done, SubtaskDates(null, 1L), SubtaskDates(null, at("2026-11-10T00:00:00Z")))
        fun datesBack(entry: ResetSubtask, stored: Long, isAllDay: Boolean) =
            SubtaskReset.toRestore(listOf(entry)) { now(done, SubtaskDates(if (isAllDay) null else stored, if (isAllDay) stored else null), isAllDay) }
                .restore.singleOrNull()?.dates != null

        assertThat(datesBack(timed, at("2026-11-09T10:00:00Z"), isAllDay = false)).isTrue()
        assertThat(datesBack(timed, at("2026-11-09T10:00:01Z"), isAllDay = false)).isFalse()
        assertThat(datesBack(allDay, at("2026-11-10T12:00:00Z"), isAllDay = true)).isTrue()
        assertThat(datesBack(allDay, at("2026-11-11T00:00:00Z"), isAllDay = true)).isFalse()
    }

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun at(text: String) = java.time.Instant.parse(text).toEpochMilli()

    @Test
    fun `a dated sub-task keeps its offset to the routine across a DST change`() {
        // A weekly routine at 09:00 Berlin moves from the last Monday of summer time to the first of winter time.
        val shift = SeriesShift(at("2026-10-19T07:00:00Z"), at("2026-10-26T08:00:00Z"), berlin)
        assertThat(shift.apply(at("2026-10-20T08:00:00Z"), isAllDay = false)).isEqualTo(at("2026-10-27T09:00:00Z"))
        assertThat(shift.apply(at("2026-10-21T00:00:00Z"), isAllDay = true)).isEqualTo(at("2026-10-28T00:00:00Z"))
    }

    @Test
    fun `a sub-task stored in UTC under a Berlin routine keeps its offset across DST`() {
        // 10:00 Berlin, an hour after the routine, stored as 08:00 UTC: an hour after it again a week on, at 09:00 UTC.
        val shift = SeriesShift(at("2026-10-19T07:00:00Z"), at("2026-10-26T08:00:00Z"), berlin)
        val moved = shift.apply(at("2026-10-19T08:00:00Z"), isAllDay = false)
        assertThat(moved).isEqualTo(at("2026-10-26T09:00:00Z"))
        assertThat(moved - at("2026-10-26T08:00:00Z")).isEqualTo(at("2026-10-19T08:00:00Z") - at("2026-10-19T07:00:00Z"))
    }

    @Test
    fun `a timed sub-task under an all-day routine keeps its local time across DST`() {
        // A weekly all-day routine on Saturdays moves past the change to summer time in Berlin.
        val shift = SeriesShift.of(at("2026-03-28T00:00:00Z"), at("2026-04-04T00:00:00Z"), isAllDay = true, timeZone = null, floating = berlin)
        // Saturday 09:00 Berlin, still winter time, to the next Saturday 09:00, summer time.
        assertThat(shift.apply(at("2026-03-28T08:00:00Z"), isAllDay = false)).isEqualTo(at("2026-04-04T07:00:00Z"))
        assertThat(shift.apply(at("2026-03-29T00:00:00Z"), isAllDay = true)).isEqualTo(at("2026-04-05T00:00:00Z"))
    }

    @Test
    fun `a provider series' shift reads an all-day one's timed sub-tasks in the device zone`() {
        val before = mapOf<String, Any?>(Tasks.DUE to at("2026-03-28T00:00:00Z"), Tasks.IS_ALLDAY to 1L)
        val after = mapOf<String, Any?>(Tasks.DUE to at("2026-04-04T00:00:00Z"), Tasks.IS_ALLDAY to 1L)
        val shift = SubtaskReset.shiftOf(before, after, floating = berlin)!!
        assertThat(shift.apply(at("2026-03-28T08:00:00Z"), isAllDay = false)).isEqualTo(at("2026-04-04T07:00:00Z"))
    }

    @Test
    fun `an all-day sub-task follows the routine's change of date, also on a step under a day`() {
        // An eight-hourly routine moves from 20:00 to 04:00 the next day in Berlin.
        val shift = SeriesShift(at("2026-11-09T19:00:00Z"), at("2026-11-10T03:00:00Z"), berlin)
        assertThat(shift.apply(at("2026-11-09T00:00:00Z"), isAllDay = true)).isEqualTo(at("2026-11-10T00:00:00Z"))
        // From 04:00 to 12:00 the date stays.
        val sameDay = SeriesShift(at("2026-11-10T03:00:00Z"), at("2026-11-10T11:00:00Z"), berlin)
        assertThat(sameDay.apply(at("2026-11-10T00:00:00Z"), isAllDay = true)).isEqualTo(at("2026-11-10T00:00:00Z"))
    }

    @Test
    fun `an untimed sub-task end moves by whole days, not by the routine's clock change`() {
        // An eight-hourly routine moves from 20:00 to 04:00 the next day in Berlin: the untimed due goes to the next day's end.
        val hourly = SeriesShift(at("2026-11-09T19:00:00Z"), at("2026-11-10T03:00:00Z"), berlin)
        val node = SubtaskNode(2, false, done, SubtaskDates(null, at("2026-11-09T22:59:59Z")), untimed = TaskEnd.DUE, timeZone = "Europe/Berlin")
        val reset = SubtaskReset.toReset(1L, hourly) { if (it == 1L) listOf(node) else emptyList() }
        assertThat(reset.single().dates.due).isEqualTo(at("2026-11-10T22:59:59Z"))
        // A UTC routine a week on across the end of summer time: the Berlin date's last second, not an hour past it.
        val weekly = SeriesShift(at("2026-10-19T07:00:00Z"), at("2026-10-26T07:00:00Z"), ZoneOffset.UTC)
        val start = SubtaskNode(3, false, done, SubtaskDates(at("2026-10-19T22:00:00Z"), at("2026-10-20T12:00:00Z")), untimed = TaskEnd.START, timeZone = "Europe/Berlin")
        val moved = SubtaskReset.toReset(1L, weekly) { if (it == 1L) listOf(start) else emptyList() }.single().dates
        assertThat(moved.start).isEqualTo(at("2026-10-26T23:00:00Z"))
        assertThat(moved.due).isEqualTo(at("2026-10-27T12:00:00Z"))
    }

    @Test
    fun `moving on shifts dated sub-tasks, fresh ones included, and leaves undated fresh ones`() {
        val shift = SeriesShift(at("2026-11-02T08:00:00Z"), at("2026-11-09T08:00:00Z"), ZoneOffset.UTC)
        val nodes = listOf(
            SubtaskNode(2, false, done, SubtaskDates(at("2026-11-02T10:00:00Z"), null)),
            SubtaskNode(3, false, SubtaskState.FRESH, SubtaskDates(null, at("2026-11-03T00:00:00Z")), isAllDay = true),
            SubtaskNode(4, false, SubtaskState.FRESH),
            SubtaskNode(5, false, cancelled, SubtaskDates(at("2026-11-02T10:00:00Z"), null)),
        )
        val reset = SubtaskReset.toReset(1L, shift) { if (it == 1L) nodes else emptyList() }
        assertThat(reset).containsExactly(
            ResetSubtask(2, done, SubtaskDates(at("2026-11-02T10:00:00Z"), null), SubtaskDates(at("2026-11-09T10:00:00Z"), null)),
            ResetSubtask(3, SubtaskState.FRESH, SubtaskDates(null, at("2026-11-03T00:00:00Z")), SubtaskDates(null, at("2026-11-10T00:00:00Z"))),
        )
    }

    @Test
    fun `a provider series' shift is read in its own zone`() {
        val before = mapOf<String, Any?>(Tasks.DTSTART to at("2026-10-19T07:00:00Z"), Tasks.TZ to "Europe/Berlin", Tasks.IS_ALLDAY to 0L)
        val after = before + (Tasks.DTSTART to at("2026-10-26T08:00:00Z"))
        val shift = SubtaskReset.shiftOf(before, after, floating = ZoneOffset.UTC)!!
        assertThat(shift.apply(at("2026-10-20T08:00:00Z"), isAllDay = false)).isEqualTo(at("2026-10-27T09:00:00Z"))
    }

    @Test
    fun `a provider series' rule set is read from its columns`() {
        val state = mapOf<String, Any?>(
            Tasks.DTSTART to at("2026-11-02T08:00:00Z"), Tasks.RRULE to "FREQ=WEEKLY", Tasks.EXDATE to null,
            Tasks.IS_ALLDAY to 1L, Tasks.TZ to null,
        )
        val spec = SubtaskReset.specOf(state)!!
        assertThat(spec.rrule).isEqualTo("FREQ=WEEKLY")
        assertThat(spec.isAllDay).isTrue()
        assertThat(SubtaskReset.specOf(state + (Tasks.RRULE to " "))!!.rrule).isNull()
        assertThat(SubtaskReset.specOf(state + (Tasks.DTSTART to null))).isNull()
    }

    @Test
    fun `the copy marker names the parent it was left under`() {
        val json = SubtaskReset.copyMarkerJson("parent-\"1\"")
        assertThat(SubtaskReset.markerParentFromJson(json)).isEqualTo("parent-\"1\"")
        assertThat(SubtaskReset.markerParentFromJson(" [\"x-agendula-tick-copy\", \"p\"]")).isEqualTo("p")
        assertThat(SubtaskReset.markerParentFromJson("[\"X-AGENDULA-TICK-COPYRIGHT\",\"p\"]")).isNull()
        assertThat(SubtaskReset.markerParentFromJson(null)).isNull()
        assertThat(SubtaskReset.markerParentFromResidue("X-OTHER:1\r\nX-AGENDULA-TICK-COPY:p\\,1")).isEqualTo("p,1")
        assertThat(SubtaskReset.markerParentFromResidue("X-AGENDULA-TICK-COPY;X-P=1:p")).isEqualTo("p")
        assertThat(SubtaskReset.markerParentFromResidue("X-AGENDULA-TICK-COPYRIGHT:p")).isNull()
        assertThat(SubtaskReset.markerParentFromResidue(null)).isNull()
    }

    @Test
    fun `a moved-on provider series resets, and a copy's record is found by series and anchor`() {
        val before = state(start) + (Tasks.RRULE to "FREQ=WEEKLY")
        val after = state(start + week) + (Tasks.RRULE to "FREQ=WEEKLY")
        assertThat(SubtaskReset.movedOn(before, after)).isTrue()
        assertThat(SubtaskReset.movedOn(before, before)).isFalse()

        val anchor = SubtaskReset.anchor(after)!!
        val key = TickResets.key("org.dmfs.tasks", 4, anchor)
        val record = SubtaskReset.encode(listOf(ResetSubtask(2, done)))
        assertThat(key).isEqualTo("org.dmfs.tasks|4|${start + week}")
        assertThat(TickResets.decode(TickResets.encode(1L, record))).isEqualTo(record)
        assertThat(SubtaskReset.toRestore(SubtaskReset.decode(record)) { now(SubtaskState.FRESH) }.restore.map { it.id }).containsExactly(2L)
    }

    @Test
    fun `a reset record expires with the tick horizon`() {
        val now = 100L * 24 * 60 * 60 * 1000
        val entries = mapOf(
            "a|1|1" to TickResets.encode(now - 31L * 24 * 60 * 60 * 1000, "2,COMPLETED,,,,,,"),
            "a|1|2" to TickResets.encode(now - 1, "3,COMPLETED,,,,,,"),
            "garbage" to "x",
        )
        assertThat(TickResets.expire(entries, now)).containsExactly("a|1|1", "garbage")
        assertThat(TickResets.decode("x")).isNull()
    }

    private val week = 7L * 24 * 60 * 60 * 1000
    private val start = Instant.parse("2026-11-02T08:00:00Z").toEpochMilliseconds()

    private fun state(dtstart: Long?, status: Int = TasksContract.STATUS_NEEDS_ACTION, exdate: String? = null, due: Long? = null) =
        mapOf<String, Any?>(Tasks.DTSTART to dtstart, Tasks.DUE to due, Tasks.STATUS to status.toLong(), Tasks.EXDATE to exdate)

    private fun spec(at: Long, rrule: String = "FREQ=WEEKLY") =
        RecurrenceSpec(rrule = rrule, rdate = null, exdate = null, anchor = Instant.fromEpochMilliseconds(at), isAllDay = false, timeZone = "UTC")

    @Test
    fun `a provider series whose start moved later has moved on`() {
        assertThat(SubtaskReset.movedOn(state(start), state(start + week), spec(start + week))).isTrue()
        assertThat(SubtaskReset.movedOn(state(null, due = start), state(null, due = start + week), spec(start + week))).isTrue()
    }

    @Test
    fun `ticking a later occurrence only adds an exception and moves nothing`() {
        val after = state(start, exdate = "20261109T080000Z")
        assertThat(SubtaskReset.movedOn(state(start), after, spec(start))).isFalse()
    }

    @Test
    fun `a provider series ticked on its last occurrence is finished`() {
        // OpenTasks deletes the master or drops its rule: there is no series state after.
        assertThat(SubtaskReset.movedOn(state(start), null, null)).isFalse()
        // Closed through its status.
        assertThat(SubtaskReset.movedOn(state(start), state(start + week, TasksContract.STATUS_COMPLETED), spec(start + week))).isFalse()
        // Dates moved, but the rule has nothing left from there.
        val ended = spec(start + week, rrule = "FREQ=WEEKLY;UNTIL=20261103T080000Z")
        assertThat(SubtaskReset.movedOn(state(start), state(start + week), ended)).isFalse()
        assertThat(SubtaskReset.movedOn(state(start), state(start + week), null)).isFalse()
    }

    @Test
    fun `a provider series moved earlier or without dates has not moved on`() {
        assertThat(SubtaskReset.movedOn(state(start), state(start - week), spec(start - week))).isFalse()
        assertThat(SubtaskReset.movedOn(state(null), state(null), spec(start))).isFalse()
        assertThat(SubtaskReset.movedOn(null, state(start + week), spec(start + week))).isFalse()
    }
}
