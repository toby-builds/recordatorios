package de.jeanlucmakiola.agendula.data.tasks

import android.content.ContentValues
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.TasksContract.Tasks
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskReminder
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

/**
 * Recurrence against a real external provider (#135). Skipped unless one is
 * installed and its permissions are granted, so it only runs where set up:
 * `pm grant <app> org.tasks.permission.READ_TASKS` (and WRITE_TASKS).
 */
@RunWith(AndroidJUnit4::class)
class ExternalProviderRecurrenceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver = ProviderResolver(AndroidProviderEnvironment(context)).apply {
        storageMode = StorageMode.EXTERNAL
    }
    private val source = AndroidTasksDataSource(context, resolver)
    private var listId = 0L

    @Before
    fun setUp() {
        val provider = resolver.resolve()
        assumeTrue("no external tasks provider, or not granted", provider != null && resolver.hasPermission(provider))
        listId = source.createLocalList("Recurrence test", 0)
    }

    @After
    fun tearDown() {
        if (listId != 0L) source.deleteList(listId)
    }

    private fun dailyTask(): Long {
        // Milliseconds and all, as the "start today" default gives.
        val start = Clock.System.now() + 1.hours
        return source.insertTask(
            TaskForm(title = "Daily", listId = listId, start = start, due = start + 1.hours, rrule = "FREQ=DAILY"),
            reminders = null,
        )
    }

    private fun storedRule(taskId: Long): String? = context.contentResolver.query(
        TasksContract.tasksUri(resolver.resolve()!!.authority),
        arrayOf(Tasks.RRULE),
        "${Tasks.ID} = ?",
        arrayOf(taskId.toString()),
        null,
    )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setRule(taskId: Long, rule: String) {
        context.contentResolver.update(
            TasksContract.tasksUri(resolver.resolve()!!.authority),
            ContentValues().apply { put(Tasks.RRULE, rule) },
            "${Tasks.ID} = ?",
            arrayOf(taskId.toString()),
        )
    }

    @Test
    fun aSeriesReadsAsRecurringWithItsRule() {
        val id = dailyTask()

        val listed = source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }.minBy { it.occurrenceStart!! }
        assertThat(listed.isRecurring).isTrue()
        assertThat(listed.isOccurrence).isTrue()
        assertThat(listed.recurrenceRule).isEqualTo("FREQ=DAILY")

        val opened = source.task(id)!!
        assertThat(opened.recurrenceRule).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun savingTheSeriesKeepsItsRule() {
        val id = dailyTask()
        val task = source.task(id)!!

        source.updateSeries(
            id,
            task.occurrenceStart!!,
            TaskForm(title = "Daily, renamed", listId = listId, start = task.start, due = task.due, rrule = task.recurrenceRule),
            reminders = null,
        )

        assertThat(storedRule(id)).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun completingAnOccurrenceMovesTheSeriesOn() {
        val id = dailyTask()
        val task = source.task(id)!!

        source.setCompletedInstance(id, task.occurrenceStart!!, completed = true)

        assertSeriesMovedOn(id, task.occurrenceStart!!)
    }

    @Test
    fun aTickedOccurrenceReadsAsItsCopy() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!

        source.setCompletedInstance(id, anchor, completed = true)

        val read = source.task(id, anchor)!!
        assertThat(read.taskId).isNotEqualTo(id)
        assertThat(read.isClosed).isTrue()
    }

    @Test
    fun undoingATickMovesTheSeriesBack() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!
        source.setCompletedInstance(id, anchor, completed = true)
        val copy = source.task(id, anchor)!!.taskId

        source.setCompletedInstance(id, anchor, completed = false)

        val read = source.task(id, anchor)!!
        assertThat(read.taskId).isEqualTo(id)
        assertThat(read.isClosed).isFalse()
        assertThat(source.task(copy)).isNull()
    }

    @Test
    fun reopeningTheCopyItselfMovesTheSeriesBack() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!
        source.setCompletedInstance(id, anchor, completed = true)
        val copy = source.task(id, anchor)!!.taskId

        source.setCompleted(copy, completed = false)

        assertThat(source.task(id, anchor)!!.taskId).isEqualTo(id)
        assertThat(source.task(copy)).isNull()
    }

    @Test
    fun aSeriesChangedSinceTheTickReopensOnlyTheCopy() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!
        source.setCompletedInstance(id, anchor, completed = true)
        val copy = source.task(id, anchor)!!.taskId
        setRule(id, "FREQ=WEEKLY")

        source.setCompletedInstance(id, anchor, completed = false)

        assertThat(source.task(copy)!!.isClosed).isFalse()
        assertThat(storedRule(id)).isEqualTo("FREQ=WEEKLY")
    }

    @Test
    fun anOccurrenceThatIsGoneReadsAsNothing() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!

        assertThat(source.task(id, anchor + 30.hours)).isNull()
    }

    @Test
    fun aSeriesStoredWithMillisecondsStillMovesOn() {
        val id = legacySeries()
        val task = source.task(id)!!

        source.setCompletedInstance(id, task.occurrenceStart!!, completed = true)

        assertSeriesMovedOn(id, task.occurrenceStart)
    }

    @Test
    fun anUnknownOccurrenceDoesNotCloseTheSeries() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart!!

        assertThrows(TaskWriteFailedException::class.java) {
            source.setCompletedInstance(id, anchor + 30.hours, completed = true)
        }

        assertThat(source.task(id)!!.isClosed).isFalse()
    }

    @Test
    fun roundingALegacySeriesLeavesItUnmodified() {
        val id = legacySeries()
        val before = storedColumn(id, Tasks.LAST_MODIFIED)

        source.task(id)

        assertThat(storedStart(id)!! % 1000).isEqualTo(0L)
        assertThat(storedColumn(id, Tasks.LAST_MODIFIED)).isEqualTo(before)
    }

    /** A daily series as builds before whole-second writes left it, already in sync with its server. */
    private fun legacySeries(): Long {
        val start = (Clock.System.now() + 1.hours).toEpochMilliseconds() / 1000 * 1000
        return insertAsSyncAdapter(
            Tasks.LIST_ID to listId,
            Tasks.TITLE to "Old daily",
            Tasks.DTSTART to start + 345,
            Tasks.DUE to start + 3_600_345,
            Tasks.TZ to "UTC",
            Tasks.RRULE to "FREQ=DAILY",
        ).also {
            // The app's own reads may already have run the one-time rounding.
            context.getSharedPreferences("provider_migrations", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun insertAsSyncAdapter(vararg values: Pair<String, Any>): Long {
        val uri = TasksContract.asSyncAdapter(
            TasksContract.tasksUri(resolver.resolve()!!.authority),
            TasksContract.LOCAL_ACCOUNT_NAME,
            TasksContract.LOCAL_ACCOUNT_TYPE,
        )
        val cv = ContentValues().apply {
            values.forEach { (k, v) -> if (v is Long) put(k, v) else put(k, v.toString()) }
        }
        return context.contentResolver.insert(uri, cv)!!.lastPathSegment!!.toLong()
    }

    /** Edits the series' first occurrence on its own and returns the override that makes. */
    private fun overrideOf(id: Long): Task {
        val task = source.task(id)!!
        source.updateInstance(
            id,
            task.occurrenceStart!!,
            TaskForm(title = "Just this once", listId = listId, start = task.start, due = task.due),
            reminders = null,
        )
        return source.tasks(TaskQuery(listId = listId)).single { it.seriesId == id && it.taskId != id }
    }

    @Test
    fun anOverrideBelongsToItsSeries() {
        val id = dailyTask()
        val anchor = source.task(id)!!.occurrenceStart

        val override = overrideOf(id)

        assertThat(override.title).isEqualTo("Just this once")
        assertThat(override.isOccurrence).isTrue()
        assertThat(override.occurrenceStart).isEqualTo(anchor)
        assertThat(override.recurrenceRule).isEqualTo("FREQ=DAILY")
        assertThat(source.task(override.taskId, override.occurrenceStart)?.taskId).isEqualTo(override.taskId)
    }

    @Test
    fun anAllDayDueAddedToTheSeriesStaysOnItsDay() {
        val day = Clock.System.now().toEpochMilliseconds() / 86_400_000 * 86_400_000
        val id = source.insertTask(
            TaskForm(title = "All day", listId = listId, start = Instant.fromEpochMilliseconds(day), isAllDay = true, rrule = "FREQ=DAILY"),
            reminders = null,
        )
        val task = source.task(id)!!
        // Local midnight the next day, as the date picker hands it over.
        val localMidnight = Instant.fromEpochMilliseconds(day + 86_400_000 - java.util.TimeZone.getDefault().getOffset(day))

        source.updateSeries(
            id,
            task.occurrenceStart!!,
            TaskForm(title = "All day", listId = listId, start = task.start, due = localMidnight, isAllDay = true, rrule = "FREQ=DAILY"),
            reminders = null,
        )

        assertThat(storedColumn(id, Tasks.DUE)!!.toLong() % 86_400_000).isEqualTo(0L)
    }

    @Test
    fun savingAllFromAnOverrideKeepsTheSeriesWhereItIs() {
        val id = dailyTask()
        val before = storedStart(id)
        val override = overrideOf(id)

        source.updateSeries(
            id,
            override.occurrenceStart!!,
            TaskForm(title = "Renamed", listId = listId, start = override.start, due = override.due, rrule = override.recurrenceRule),
            reminders = null,
        )

        assertThat(storedStart(id)).isEqualTo(before)
        assertThat(storedRule(id)).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun deletingAnOverrideExcludesItsOccurrence() {
        val id = dailyTask()
        val override = overrideOf(id)

        source.deleteOverride(override.taskId, override.occurrenceStart!!)

        // Excluded on the master, not just the override dropped.
        assertThat(storedColumn(id, Tasks.EXDATE)).isNotNull()
        val open = source.tasks(TaskQuery(listId = listId)).filter { it.seriesId == id }
        assertThat(open.map { it.occurrenceStart }).doesNotContain(override.occurrenceStart)
        assertThat(storedRule(id)).isEqualTo("FREQ=DAILY")
    }

    @Test
    fun editingAnOverrideAgainKeepsItsNewTagsAndReminders() {
        val id = dailyTask()
        val override = overrideOf(id)
        val form = TaskForm(
            title = override.title,
            listId = listId,
            start = override.start,
            due = override.due,
            tags = listOf("urgent"),
            reminders = listOf(TaskReminder(minutesBefore = 15)),
        )

        source.updateInstance(override.taskId, override.occurrenceStart!!, form, form.reminders)

        assertThat(source.task(override.taskId)!!.tags).containsExactly("urgent")
        assertThat(source.reminders()[override.taskId]).containsExactly(TaskReminder(minutesBefore = 15))
        assertThat(source.task(id)?.tags.orEmpty()).isEmpty()
    }

    @Test
    fun anOccurrenceIsFoundByItsAnchorToTheSecond() {
        val id = dailyTask()
        val override = overrideOf(id)

        val found = source.task(id, override.occurrenceStart!! + 345.milliseconds)

        assertThat(found?.taskId).isEqualTo(override.taskId)
    }

    private fun storedStart(taskId: Long): Long? = storedColumn(taskId, Tasks.DTSTART)?.toLong()

    private fun storedColumn(taskId: Long, column: String): String? = context.contentResolver.query(
        TasksContract.tasksUri(resolver.resolve()!!.authority),
        arrayOf(column),
        "${Tasks.ID} = ?",
        arrayOf(taskId.toString()),
        null,
    )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun assertSeriesMovedOn(id: Long, completed: Instant) {
        assertThat(storedRule(id)).isNotNull()
        val open = source.tasks(TaskQuery(listId = listId)).filter { it.seriesId == id }
        assertThat(open).isNotEmpty()
        assertThat(open.minOf { it.occurrenceStart!! }).isGreaterThan(completed)
    }
}
