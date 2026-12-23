package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.untimedInstantOf
import java.time.LocalDate
import de.jeanlucmakiola.agendula.domain.recurrence.RepeatFromCompletion
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class TaskFormWriterSeriesTest {

    private val now = Instant.parse("2026-09-23T10:00:00Z")
    private val anchor = Instant.parse("2026-09-01T09:00:00Z")
    private val master = TaskEntity(
        id = 7,
        listId = 1,
        uid = "series",
        title = "Water plants",
        dtstart = anchor,
        due = anchor + 1.hours,
        rrule = "FREQ=DAILY;COUNT=30",
        timezone = "Europe/Berlin",
    )

    @Test
    fun `ending a series before an occurrence swaps COUNT for UNTIL`() {
        val ended = TaskFormWriter.endedBefore(master, anchor + 10.days, now, "Europe/Berlin")

        assertThat(ended.rrule).isEqualTo("FREQ=DAILY;UNTIL=20260911T085959Z")
        assertThat(ended.isDirty).isTrue()
    }

    @Test
    fun `an all-day series ends on the day before, as a DATE`() {
        val allDay = master.copy(isAllDay = true, dtstart = Instant.parse("2026-09-01T00:00:00Z"), due = null)

        val ended = TaskFormWriter.endedBefore(allDay, Instant.parse("2026-09-11T00:00:00Z"), now, "Europe/Berlin")

        assertThat(ended.rrule).isEqualTo("FREQ=DAILY;UNTIL=20260910")
    }

    @Test
    fun `the continuing series only counts what is left`() {
        assertThat(TaskFormWriter.remainingCount("FREQ=DAILY;COUNT=30", 10)).isEqualTo("FREQ=DAILY;COUNT=20")
        assertThat(TaskFormWriter.remainingCount("FREQ=WEEKLY", 10)).isEqualTo("FREQ=WEEKLY")
        // lib-recur rejects a FREQ it does not know, and the COUNT still goes down.
        assertThat(RepeatFromCompletion.ruleOf("FREQ=FORTNIGHTLY;COUNT=30")).isNull()
        assertThat(TaskFormWriter.remainingCount("FREQ=FORTNIGHTLY;COUNT=30", 10)).isEqualTo("FREQ=FORTNIGHTLY;COUNT=20")
    }

    @Test
    fun `moving one occurrence for the whole series moves the anchor by as much`() {
        val occurrenceStart = anchor + 5.days
        val form = TaskForm(
            title = "Water all plants",
            listId = 1,
            start = occurrenceStart + 2.hours,
            due = occurrenceStart + 3.hours,
            rrule = master.rrule,
        )

        val edited = TaskFormWriter.seriesEdit(master, occurrenceStart, occurrenceStart + 1.hours, form, now, "Europe/Berlin")

        assertThat(edited.title).isEqualTo("Water all plants")
        assertThat(edited.dtstart).isEqualTo(anchor + 2.hours)
        assertThat(edited.due).isEqualTo(anchor + 3.hours)
        assertThat(edited.rrule).isEqualTo(master.rrule)
    }

    @Test
    fun `dropping the rule ends the series and its exceptions`() {
        val withExceptions = master.copy(exdate = "20260905T090000Z")

        val plain = TaskFormWriter.withRule(withExceptions, null, fromCompletion = false)

        assertThat(plain.rrule).isNull()
        assertThat(plain.exdate).isNull()
    }

    @Test
    fun `an override never takes a rule`() {
        val override = master.copy(id = 9, masterId = 7, rrule = null)

        assertThat(TaskFormWriter.withRule(override, "FREQ=DAILY", fromCompletion = false).rrule).isNull()
    }

    @Test
    fun `a floating series ends on a floating UNTIL and drops later RDATEs`() {
        val floating = master.copy(timezone = null, rdate = "20260905T110000,20260920T110000")

        val ended = TaskFormWriter.endedBefore(floating, Instant.parse("2026-09-11T07:00:00Z"), now, "Europe/Berlin")

        assertThat(ended.rrule).isEqualTo("FREQ=DAILY;UNTIL=20260911T085959")
        assertThat(ended.rdate).isEqualTo("20260905T110000")
    }

    @Test
    fun `a series moved in time takes its exceptions along`() {
        val withException = master.copy(exdate = "20260905T090000Z")
        val occurrenceStart = anchor + 1.days
        val form = TaskForm(
            title = master.title!!,
            listId = 1,
            start = occurrenceStart + 1.hours,
            due = occurrenceStart + 2.hours,
            rrule = master.rrule,
        )

        val edited = TaskFormWriter.seriesEdit(withException, occurrenceStart, occurrenceStart + 1.hours, form, now, "Europe/Berlin")

        assertThat(edited.exdate).isEqualTo("20260905T100000Z")
    }

    @Test
    fun `editing the series through a completed occurrence leaves the series open`() {
        val occurrenceStart = anchor + 1.days
        val form = TaskForm(title = "x", listId = 1, start = occurrenceStart, due = occurrenceStart + 1.hours, percentComplete = 100, rrule = master.rrule)

        val edited = TaskFormWriter.seriesEdit(master, occurrenceStart, occurrenceStart + 1.hours, form, now, "Europe/Berlin")

        assertThat(edited.status).isEqualTo(master.status)
        assertThat(edited.completedAt).isNull()
    }

    @Test
    fun `repeating from completion is marked on the series and cleared again`() {
        val residue = "X-FOO:bar\r\n"
        val marked = TaskFormWriter.withRule(master.copy(unknownProperties = residue), master.rrule, fromCompletion = true)

        assertThat(marked.repeatsFromCompletion).isTrue()
        assertThat(marked.unknownProperties).contains(residue)

        val cleared = TaskFormWriter.withRule(marked, master.rrule, fromCompletion = false)
        assertThat(cleared.repeatsFromCompletion).isFalse()
        assertThat(cleared.unknownProperties).isEqualTo(residue)
    }

    @Test
    fun `dropping the rule drops the mark with it`() {
        val marked = TaskFormWriter.withRule(master, master.rrule, fromCompletion = true)

        val plain = TaskFormWriter.withRule(marked, null, fromCompletion = true)

        assertThat(plain.rrule).isNull()
        assertThat(plain.unknownProperties).isNull()
    }

    @Test
    fun `a sub-task or a series with RDATEs is not marked`() {
        val sub = master.copy(parentId = 3)
        val dated = master.copy(rdate = "20260905T090000Z")

        assertThat(TaskFormWriter.withRule(sub, sub.rrule, fromCompletion = true).unknownProperties).isNull()
        assertThat(TaskFormWriter.withRule(dated, dated.rrule, fromCompletion = true).unknownProperties).isNull()
    }

    @Test
    fun `an override carries no mark of its own`() {
        val override = master.copy(id = 8, masterId = 7, rrule = null)

        assertThat(TaskFormWriter.withRule(override, "FREQ=DAILY", fromCompletion = true)).isEqualTo(override)
    }

    @Test
    fun `a series edit takes the form's choice`() {
        val form = TaskForm(title = "Water plants", listId = 1, start = anchor, due = anchor + 1.hours, rrule = master.rrule, repeatFromCompletion = true)

        val edited = TaskFormWriter.seriesEdit(master, anchor, anchor + 1.hours, form, now, "Europe/Berlin")

        assertThat(edited.repeatsFromCompletion).isTrue()
    }

    @Test
    fun `COUNT is read from a rule in any order and case`() {
        assertThat(TaskFormWriter.countOf("FREQ=DAILY;count=4;INTERVAL=2")).isEqualTo(4)
        assertThat(TaskFormWriter.countOf("FREQ=DAILY")).isNull()
    }

    @Test
    fun `an untimed start moved for the whole series across a clock change stays on its day (#101)`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 1, 5), berlin),
            due = Instant.parse("2026-01-05T16:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=WEEKLY",
        )
        val occurrenceStart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 23), berlin)
        val form = TaskForm(
            title = "Water plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 30), berlin),
            due = Instant.parse("2026-03-30T15:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=WEEKLY",
        )
        val edited = TaskFormWriter.seriesEdit(untimed, occurrenceStart, Instant.parse("2026-03-23T16:00:00Z"), form, now, "Europe/Berlin")

        assertThat(edited.dtstart).isEqualTo(untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 1, 12), berlin))
        assertThat(edited.untimed).isEqualTo(TaskEnd.START)
    }

    @Test
    fun `its exceptions move by whole days with it`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 20), berlin),
            due = null,
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
            exdate = "20260327T000000",
        )
        val occurrence = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 28), berlin)
        val form = TaskForm(
            title = "Water plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 30), berlin),
            due = Instant.parse("2026-03-31T10:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
        )
        val edited = TaskFormWriter.seriesEdit(untimed, occurrence, null, form, now, "Europe/Berlin")

        assertThat(edited.exdate).isEqualTo("20260329T000000")
    }

    @Test
    fun `a title-only edit from another zone keeps an untimed series where it was (#101)`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val newYork = java.time.ZoneId.of("America/New_York")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 2), berlin),
            due = Instant.parse("2026-03-02T16:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
            exdate = "20260304T000000,20260305T000000",
        )
        val occurrence = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), berlin)
        val form = TaskForm(
            title = "Water all plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), newYork),
            due = Instant.parse("2026-03-10T16:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
        )
        val edited = TaskFormWriter.seriesEdit(untimed, occurrence, Instant.parse("2026-03-10T16:00:00Z"), form, now, "America/New_York")

        assertThat(edited.title).isEqualTo("Water all plants")
        assertThat(edited.dtstart).isEqualTo(untimed.dtstart)
        assertThat(edited.due).isEqualTo(untimed.due)
        assertThat(edited.timezone).isEqualTo("Europe/Berlin")
        assertThat(edited.exdate).isEqualTo(untimed.exdate)
    }

    @Test
    fun `moving it a day from another zone moves start and exceptions in the series' zone (#101)`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val newYork = java.time.ZoneId.of("America/New_York")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 2), berlin),
            due = null,
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
            exdate = "20260303T230000Z",
        )
        val occurrence = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), berlin)
        val form = TaskForm(
            title = "Water plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 11), newYork),
            due = Instant.parse("2026-03-12T16:00:00Z"),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
        )
        val edited = TaskFormWriter.seriesEdit(untimed, occurrence, null, form, now, "America/New_York")

        assertThat(edited.dtstart).isEqualTo(untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 3), berlin))
        assertThat(edited.timezone).isEqualTo("Europe/Berlin")
        assertThat(edited.exdate).isEqualTo("20260304T230000Z")
    }

    @Test
    fun `a title-only split from another zone keeps an untimed tail where it was (#101)`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val newYork = java.time.ZoneId.of("America/New_York")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 2), berlin),
            due = null,
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
            exdate = "20260304T000000,20260312T000000",
        )
        val occurrence = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), berlin)
        val form = TaskForm(
            title = "Water all plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), newYork),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
        )

        val tail = TaskFormWriter.splitTail(untimed, occurrence, occurrence, null, form, "FREQ=DAILY", "tail", now, "America/New_York")

        assertThat(tail.title).isEqualTo("Water all plants")
        assertThat(tail.timezone).isEqualTo("Europe/Berlin")
        assertThat(tail.dtstart).isEqualTo(occurrence)
        assertThat(tail.exdate).isEqualTo("20260312T000000")
        assertThat(untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 12), berlin)).isEqualTo(tail.dtstart!! + 2.days)
    }

    @Test
    fun `a split moved a day from another zone moves the tail's start and exceptions in the series' zone (#101)`() {
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val newYork = java.time.ZoneId.of("America/New_York")
        val untimed = master.copy(
            dtstart = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 2), berlin),
            due = null,
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
            exdate = "20260303T230000Z,20260311T230000Z",
        )
        val occurrence = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 10), berlin)
        val form = TaskForm(
            title = "Water plants",
            listId = 1,
            start = untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 11), newYork),
            untimed = TaskEnd.START,
            rrule = "FREQ=DAILY",
        )

        val tail = TaskFormWriter.splitTail(untimed, occurrence, occurrence, null, form, "FREQ=DAILY", "tail", now, "America/New_York")

        assertThat(tail.dtstart).isEqualTo(untimedInstantOf(TaskEnd.START, LocalDate.of(2026, 3, 11), berlin))
        assertThat(tail.timezone).isEqualTo("Europe/Berlin")
        assertThat(tail.exdate).isEqualTo("20260312T230000Z")
    }
}
