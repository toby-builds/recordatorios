package de.jeanlucmakiola.agendula.data.tasks.room

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.TaskQuery
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.SeriesCollapse
import de.jeanlucmakiola.agendula.domain.TaskStatus
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * The seam over Room, exercised through [de.jeanlucmakiola.agendula.data.tasks
 * .TasksDataSource] rather than the DAOs — recurrence expansion and override
 * forking only exist at this level.
 */
@RunWith(AndroidJUnit4::class)
class RoomTasksDataSourceTest {

    private lateinit var db: TasksDatabase
    private lateinit var source: RoomTasksDataSource
    private var listId = 0L

    /** Truncated to the store's granularity: instants are columns of epoch millis. */
    private val now get() = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TasksDatabase::class.java,
        ).allowMainThreadQueries().build()
        source = RoomTasksDataSource(db)
        listId = source.createLocalList("Personal", 0xFF112233.toInt())
    }

    @After
    fun tearDown() = db.close()

    private fun form(
        title: String = "task",
        due: Instant? = null,
        percentComplete: Int? = null,
    ) = TaskForm(title = title, listId = listId, due = due, percentComplete = percentComplete)

    /** A list that belongs to an account, so writes owe a server something. */
    private fun syncedList(): Long {
        val accountId = db.accounts().insert(
            AccountEntity(displayName = "me@example.com", username = "me"),
        )
        return db.taskLists().insert(
            TaskListEntity(name = "Work", color = 0, accountId = accountId, href = "https://s/w/"),
        )
    }

    /** Turns [taskId] into a weekly series anchored at [anchor]. */
    private fun makeRecurring(taskId: Long, anchor: Instant, rule: String = "FREQ=WEEKLY") {
        val entity = db.tasks().entity(taskId)!!
        db.tasks().update(entity.copy(dtstart = anchor, due = anchor + 1.days, rrule = rule))
    }

    @Test
    fun aWriteNamesTheListsItTouched() {
        val touched = mutableListOf<Set<Long>>()
        val observed = RoomTasksDataSource(db) { touched += it }
        val work = syncedList()
        val id = observed.insertTask(form().copy(listId = work))

        observed.updateTask(id, form().copy(listId = listId))

        assertThat(touched).containsExactly(setOf(work), setOf(work, listId)).inOrder()
    }

    @Test
    fun movingASyncedTaskLeavesATombstoneInTheOldList() {
        val work = syncedList()
        val id = source.insertTask(form().copy(listId = work))
        db.tasks().markSynced(listOf(id), "https://s/w/a.ics", "e1")

        source.updateTask(id, form().copy(listId = listId))

        val moved = db.tasks().entity(id)!!
        assertThat(moved.listId).isEqualTo(listId)
        assertThat(moved.href).isNull()
        val tombstone = db.tasks().allIn(work).single()
        assertThat(tombstone.isDeleted).isTrue()
        assertThat(tombstone.href).isEqualTo("https://s/w/a.ics")
        assertThat(tombstone.etag).isEqualTo("e1")
    }

    @Test
    fun createsAndReadsBackALocalList() {
        val lists = source.taskLists()

        assertThat(lists).hasSize(1)
        assertThat(lists.single().name).isEqualTo("Personal")
        // No account, so the list still has to report something the lists screen
        // can group under.
        assertThat(lists.single().isLocal).isTrue()
        assertThat(lists.single().accountName).isEqualTo("Local")
    }

    @Test
    fun renamesAndRecoloursAList() {
        source.updateList(listId, "  Errands  ", 0xFF445566.toInt())

        val list = source.taskLists().single()
        assertThat(list.name).isEqualTo("Errands")
        assertThat(list.color).isEqualTo(0xFF445566.toInt())
        // Nothing to sync a device-only list to, so the edit leaves it clean.
        assertThat(db.taskLists().entity(listId)!!.isDirty).isFalse()
    }

    @Test
    fun deletingAListTakesItsTasksWithIt() {
        source.insertTask(form(title = "Buy milk"))
        source.insertTask(form(title = "Call the bank"))
        val other = source.createLocalList("Work", 0xFF778899.toInt())
        val keeper = source.insertTask(TaskForm(title = "Ship it", listId = other))

        source.deleteList(listId)

        assertThat(source.taskLists().map { it.id }).containsExactly(other)
        assertThat(source.tasks(TaskQuery(includeCompleted = true)).map { it.taskId })
            .containsExactly(keeper)
    }

    @Test
    fun createsAndReadsBackANonRecurringTask() {
        val due = now + 1.days
        val id = source.insertTask(form(title = "Buy milk", due = due))

        val task = source.task(id)!!

        assertThat(task.taskId).isEqualTo(id)
        assertThat(task.title).isEqualTo("Buy milk")
        assertThat(task.due).isEqualTo(due)
        assertThat(task.isRecurring).isFalse()
        // A task that does not recur has no occurrence anchor, so it keys and edits
        // by task id exactly as it did against the provider.
        assertThat(task.occurrenceStart).isNull()
        assertThat(task.occurrenceKey).isEqualTo("$id")
    }

    @Test
    fun mintsAUidForEveryTask() {
        val id = source.insertTask(form())

        assertThat(db.tasks().entity(id)!!.uid).isNotEmpty()
    }

    @Test
    fun expandsARecurringSeriesIntoManyOccurrences() {
        val anchor = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, anchor)

        val occurrences = source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }

        // The provider materialised exactly one upcoming occurrence; we expand the
        // whole window, so a weekly series yields well over a hundred.
        assertThat(occurrences.size).isGreaterThan(100)
        assertThat(occurrences.map { it.occurrenceStart }).containsNoDuplicates()
        assertThat(occurrences.map { it.occurrenceKey }).containsNoDuplicates()
        assertThat(occurrences.all { it.isRecurring }).isTrue()
        // Each occurrence keeps the series' length rather than the master's dates.
        val first = occurrences.minBy { it.occurrenceStart!! }
        assertThat(first.due!! - first.start!!).isEqualTo(1.days)
    }

    @Test
    fun exactlyOneOccurrenceIsTheCurrentOne() {
        val id = source.insertTask(form())
        makeRecurring(id, now - 30.days)

        val occurrences = source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }

        assertThat(occurrences.count { it.distanceFromCurrent == 0 }).isEqualTo(1)
        assertThat(source.task(id)!!.distanceFromCurrent).isEqualTo(0)
    }

    @Test
    fun editingOneOccurrenceForksARecurrenceIdOverride() {
        val anchor = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, anchor)
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form(title = "Water them twice"))

        val override = db.tasks().override(id, target.occurrenceStart)!!
        // RFC 5545's model: the override shares its master's UID — that is what
        // makes it an override rather than a separate task. The dmfs provider
        // detached the occurrence into a new task with its own UID instead.
        assertThat(override.uid).isEqualTo(db.tasks().entity(id)!!.uid)
        assertThat(override.masterId).isEqualTo(id)
        assertThat(override.recurrenceId).isEqualTo(target.occurrenceStart)
        assertThat(override.rrule).isNull()
        assertThat(override.title).isEqualTo("Water them twice")
    }

    @Test
    fun completingOneOccurrenceLeavesTheRestOfTheSeriesOpen() {
        val id = source.insertTask(form(title = "Water the plants"))
        // Overdue occurrences before it, so it is not the first and forks an override.
        makeRecurring(id, now - 14.days)
        val open = { source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id } }
        val before = open()
        val target = before.first { it.distanceFromCurrent == 0 }

        source.setCompletedInstance(id, target.occurrenceStart!!, completed = true)

        // Writing the status onto the master would close the series: the master is
        // the row the task query filters on, so every occurrence would vanish.
        val after = open()
        assertThat(after).hasSize(before.size - 1)
        assertThat(after.map { it.occurrenceStart }).doesNotContain(target.occurrenceStart)
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)

        val override = db.tasks().override(id, target.occurrenceStart)!!
        assertThat(override.uid).isEqualTo(db.tasks().entity(id)!!.uid)
        assertThat(override.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(override.rrule).isNull()
        // The override stands for *that* occurrence, so it carries the
        // occurrence's resolved times, not the master's anchor.
        assertThat(override.dtstart).isEqualTo(target.occurrenceStart)
    }

    @Test
    fun reopeningACompletedOccurrenceReusesItsOverride() {
        val id = source.insertTask(form(title = "Water the plants"))
        // Overdue occurrences before it, so it is not the first and forks an override.
        makeRecurring(id, now - 14.days)
        val target = source.tasks(TaskQuery(listId = listId))
            .first { it.taskId == id && it.distanceFromCurrent == 0 }

        source.setCompletedInstance(id, target.occurrenceStart!!, completed = true)
        source.setCompletedInstance(id, target.occurrenceStart, completed = false)

        assertThat(db.tasks().overrides(id)).hasSize(1)
        assertThat(db.tasks().override(id, target.occurrenceStart)!!.status)
            .isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(source.tasks(TaskQuery(listId = listId)).map { it.occurrenceStart })
            .contains(target.occurrenceStart)
    }

    @Test
    fun cancellingOneOccurrenceLeavesTheRestOfTheSeriesOpen() {
        val id = source.insertTask(form(title = "Water the plants"))
        // Overdue occurrences before it, so it is not the first and forks an override.
        makeRecurring(id, now - 14.days)
        val target = source.tasks(TaskQuery(listId = listId))
            .first { it.taskId == id && it.distanceFromCurrent == 0 }

        source.setCancelledInstance(id, target.occurrenceStart!!, cancelled = true)

        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().override(id, target.occurrenceStart)!!.status).isEqualTo(TaskStatus.CANCELLED)

        source.setCancelledInstance(id, target.occurrenceStart, cancelled = false)

        assertThat(db.tasks().overrides(id)).hasSize(1)
        assertThat(db.tasks().override(id, target.occurrenceStart)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun completingTheFirstOccurrenceMovesTheSeriesOnAndKeepsACopy() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=4")

        source.setCompletedInstance(id, at, completed = true)

        val master = db.tasks().entity(id)!!
        assertThat(master.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(master.dtstart).isEqualTo(at + 7.days)
        assertThat(master.due).isEqualTo(at + 8.days)
        assertThat(master.rrule).isEqualTo("FREQ=WEEKLY;COUNT=3")
        assertThat(master.isDirty).isTrue()
        assertThat(db.tasks().overrides(id)).isEmpty()
        val copy = db.tasks().allIn(listId).single { it.id != id }
        assertThat(copy.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(copy.uid).isNotEqualTo(master.uid)
        assertThat(copy.rrule).isNull()
        assertThat(copy.masterId).isNull()
        assertThat(copy.dtstart).isEqualTo(at)
        assertThat(copy.title).isEqualTo("Water the plants")
    }

    @Test
    fun tickingTheOverdueOccurrenceOfAMissedSeriesMovesItOn() {
        val start = now - 14.days
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, start)
        val shown = SeriesCollapse.visible(source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }).single()
        assertThat(shown.distanceFromCurrent).isEqualTo(-1)

        source.setCompletedInstance(id, shown.occurrenceStart!!, completed = true)

        // A completed override instead leaves the master open where Apple Reminders reads it (#195).
        val master = db.tasks().entity(id)!!
        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(master.dtstart).isEqualTo(shown.occurrenceStart + 7.days)
        val copy = db.tasks().allIn(listId).single { it.id != id }
        assertThat(copy.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(copy.dtstart).isEqualTo(shown.occurrenceStart)

        source.setCompletedInstance(id, shown.occurrenceStart, completed = false)
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(start)
    }

    private fun fromCompletion(at: Instant, rule: String): Long = source.insertTask(
        TaskForm(title = "Water the plants", listId = listId, start = at, due = at + 1.hours, rrule = rule, repeatFromCompletion = true),
    )

    @Test
    fun aLateTickOfAFromCompletionSeriesCountsFromToday() {
        val at = now - 10.days
        val id = fromCompletion(at, "FREQ=DAILY;INTERVAL=7;COUNT=5")

        source.setCompletedInstance(id, at, completed = true)

        val master = db.tasks().entity(id)!!
        assertThat(master.dtstart!!).isGreaterThan(now)
        assertThat(master.dtstart!!).isLessThan(now + 8.days)
        assertThat(master.due).isEqualTo(master.dtstart!! + 1.hours)
        assertThat(master.rrule).isEqualTo("FREQ=DAILY;INTERVAL=7;COUNT=4")
        assertThat(master.repeatsFromCompletion).isTrue()
        val copy = db.tasks().allIn(listId).single { it.id != id }
        assertThat(copy.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(copy.dtstart).isEqualTo(at)
        assertThat(copy.repeatsFromCompletion).isFalse()
    }

    @Test
    fun anEarlyTickOfAFromCompletionSeriesStillMovesItOn() {
        val at = now + 1.days
        val id = fromCompletion(at, "FREQ=DAILY")

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart!!).isGreaterThan(at)
    }

    @Test
    fun reopeningAFromCompletionTickMovesTheSeriesBack() {
        val at = now - 10.days
        val id = fromCompletion(at, "FREQ=DAILY;INTERVAL=7;COUNT=5")
        source.setCompletedInstance(id, at, completed = true)

        source.setCompletedInstance(id, at, completed = false)

        val master = db.tasks().entity(id)!!
        assertThat(master.dtstart).isEqualTo(at)
        assertThat(master.rrule).isEqualTo("FREQ=DAILY;INTERVAL=7;COUNT=5")
        assertThat(db.tasks().allIn(listId).filter { !it.isDeleted }.map { it.id }).containsExactly(id)
    }

    @Test
    fun skippingAnOccurrenceOfAFromCompletionSeriesKeepsToTheSchedule() {
        val at = now - 10.days
        val id = fromCompletion(at, "FREQ=WEEKLY")

        source.setCancelledInstance(id, at, cancelled = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
    }

    @Test
    fun theLastTickOfAFromCompletionSeriesClosesIt() {
        val at = now - 1.days
        val id = fromCompletion(at, "FREQ=DAILY;COUNT=1")

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun anOpenOverrideOffTheMovedScheduleIsDeletedUntilTheTickIsUndone() {
        val at = now - 10.days
        val id = fromCompletion(at, "FREQ=DAILY;INTERVAL=7")
        // Not overdue, so the edit forks an override rather than moving the series on.
        val edited = at + 14.days
        source.updateInstance(
            id,
            edited,
            TaskForm(title = "Just this once", listId = listId, start = edited, due = edited + 1.hours),
            listOf(TaskReminder(15)),
        )

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().allIn(listId).map { it.title }).doesNotContain("Just this once")

        source.setCompletedInstance(id, at, completed = false)

        val back = db.tasks().override(id, edited)!!
        assertThat(back.title).isEqualTo("Just this once")
        assertThat(back.uid).isEqualTo(db.tasks().entity(id)!!.uid)
        assertThat(back.recurrenceId).isEqualTo(edited)
        assertThat(back.dtstart!!.epochSeconds).isEqualTo(edited.epochSeconds)
        assertThat(back.due!!.epochSeconds).isEqualTo((edited + 1.hours).epochSeconds)
        assertThat(db.alarms().forTask(back.id).map { it.minutesBefore }).containsExactly(15)
    }

    @Test
    fun anOccurrenceTickedEarlyCountsAgainstCountWhenTheSeriesMovesOffIt() {
        val at = now - 10.days
        val id = fromCompletion(at, "FREQ=DAILY;INTERVAL=7;COUNT=3")
        source.setCompletedInstance(id, at + 7.days, completed = true)

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.rrule).isEqualTo("FREQ=DAILY;INTERVAL=7;COUNT=1")
        val closed = db.tasks().allIn(listId).filter { it.id != id && it.status == TaskStatus.COMPLETED }
        assertThat(closed.map { it.dtstart }).containsExactly(at, at + 7.days)

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.rrule).isEqualTo("FREQ=DAILY;INTERVAL=7;COUNT=3")
        assertThat(db.tasks().override(id, at + 7.days)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun reopeningTheOccurrenceMovesTheSeriesBack() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=4")
        source.setCompletedInstance(id, at, completed = true)

        source.setCompletedInstance(id, at, completed = false)

        val master = db.tasks().entity(id)!!
        assertThat(master.dtstart).isEqualTo(at)
        assertThat(master.rrule).isEqualTo("FREQ=WEEKLY;COUNT=4")
        assertThat(db.tasks().allIn(listId).filter { !it.isDeleted }.map { it.id }).containsExactly(id)
    }

    @Test
    fun completingAnEditedFirstOccurrenceKeepsItsEdits() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)
        val override = seedOverride(id, at, "Water the cactus")

        source.setCompletedInstance(override.id, at, completed = true)

        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        val copy = db.tasks().allIn(listId).single { it.id != id }
        assertThat(copy.title).isEqualTo("Water the cactus")
        assertThat(copy.status).isEqualTo(TaskStatus.COMPLETED)
    }

    /** An override of [id]'s occurrence at [at], as another client would have written it. */
    private fun seedOverride(id: Long, at: Instant, title: String): TaskEntity {
        val master = db.tasks().entity(id)!!
        val overrideId = db.tasks().insert(
            master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, title = title, dtstart = at, due = at + 1.days),
        )
        return db.tasks().entity(overrideId)!!
    }

    @Test
    fun editingTheFirstOpenOccurrenceSplitsItOffAndMovesTheSeriesOn() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)

        source.updateInstance(
            id,
            at,
            TaskForm(title = "Water the cactus", listId = listId, start = at, due = at + 3.days),
            listOf(TaskReminder(15)),
        )

        // Nextcloud Tasks shows the master alone, so an override of it never showed (#200).
        val master = db.tasks().entity(id)!!
        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(master.dtstart).isEqualTo(at + 7.days)
        assertThat(master.title).isEqualTo("Water the plants")
        val copy = db.tasks().allIn(listId).single { it.title == "Water the cactus" }
        assertThat(copy.uid).isNotEqualTo(master.uid)
        assertThat(copy.masterId).isNull()
        assertThat(copy.recurrenceId).isNull()
        assertThat(copy.rrule).isNull()
        assertThat(copy.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(copy.due).isEqualTo(at + 3.days)
        assertThat(db.alarms().forTask(copy.id).map { it.minutesBefore }).containsExactly(15)
        assertThat(db.advancedOccurrences().forCopy(copy.id)!!.undoable).isFalse()
        // The editor returns to the occurrence it opened, which is the copy now.
        assertThat(source.task(id, at)!!.taskId).isEqualTo(copy.id)
    }

    @Test
    fun editingTheFirstOccurrenceOfASeriesWithSubtasksKeepsTheOverride() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)
        val step = source.insertTask(form(title = "Step").copy(parentId = id))
        source.setCompleted(step, completed = true)

        source.updateInstance(id, at, TaskForm(title = "Water the cactus", listId = listId, start = at, due = at + 3.days), reminders = null)

        // The sub-tasks would move on with the series, away from the occurrence being worked on.
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().overrides(id).single().title).isEqualTo("Water the cactus")
        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun editingTheOverdueOccurrenceOfAMissedSeriesKeepsTheOverride() {
        val start = now - 14.days
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, start)
        val shown = SeriesCollapse.visible(source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }).single()

        source.updateInstance(id, shown.occurrenceStart!!, TaskForm(title = "Water the cactus", listId = listId, start = now, due = now + 1.days), reminders = null)

        // Unlike a tick, an edit never skips the missed occurrences before it.
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(start)
        assertThat(db.tasks().overrides(id).single().title).isEqualTo("Water the cactus")
    }

    @Test
    fun tickingAndReopeningASplitOffOccurrenceLeavesTheSeriesWhereItIs() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)
        source.updateInstance(id, at, TaskForm(title = "Water the cactus", listId = listId, start = at, due = at + 3.days), reminders = null)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.setCompleted(copy.id, completed = true)
        source.setCompleted(copy.id, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(copy.id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isFalse()
    }

    @Test
    fun editingAnOverriddenFirstOccurrenceDetachesTheOverride() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)
        val override = seedOverride(id, at, "Water the cactus")

        source.updateInstance(id, at, TaskForm(title = "Water the roses", listId = listId, start = at, due = at + 2.days), reminders = null)

        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        val detached = db.tasks().entity(override.id)!!
        assertThat(detached.masterId).isNull()
        assertThat(detached.recurrenceId).isNull()
        assertThat(detached.title).isEqualTo("Water the roses")
        assertThat(detached.due).isEqualTo(at + 2.days)
    }

    @Test
    fun editingTheLastOccurrenceKeepsTheOverride() {
        val at = now
        val id = source.insertTask(form(title = "Once more"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=1")

        source.updateInstance(id, at, TaskForm(title = "Edited", listId = listId, start = at, due = at + 2.days), reminders = null)

        val master = db.tasks().entity(id)!!
        assertThat(master.dtstart).isEqualTo(at)
        assertThat(master.isClosed).isFalse()
        assertThat(db.tasks().override(id, at)!!.title).isEqualTo("Edited")
    }

    @Test
    fun editingTheFirstOccurrenceOfASeriesWithExtraDatesKeepsTheOverride() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        db.tasks().update(db.tasks().entity(id)!!.copy(rdate = "20991231T090000Z"))

        source.updateInstance(id, at, TaskForm(title = "Edited", listId = listId, start = at, due = at + 2.days), reminders = null)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().override(id, at)!!.title).isEqualTo("Edited")
    }

    @Test
    fun editingTheFirstOccurrenceOfARecurringSubtaskKeepsTheOverride() {
        val at = now
        val parent = source.insertTask(form(title = "Parent"))
        val id = source.insertTask(form(title = "Daily part").copy(parentId = parent))
        makeRecurring(id, at, rule = "FREQ=DAILY")

        source.updateInstance(id, at, TaskForm(title = "Edited", listId = listId, start = at, due = at + 2.days, parentId = parent), reminders = null)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().override(id, at)!!.title).isEqualTo("Edited")
    }

    @Test
    fun completingTheLastOccurrenceClosesTheSeries() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=1")

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().allIn(listId).map { it.id }).containsExactly(id)

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun cancellingTheFirstOccurrenceMovesTheSeriesOn() {
        val at = now
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, at)

        source.setCancelledInstance(id, at, cancelled = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().allIn(listId).single { it.id != id }.status).isEqualTo(TaskStatus.CANCELLED)
    }

    @Test
    fun aSeriesWhoseStartWasDeletedMovesPastTheTickedOne() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.deleteOccurrence(id, at)

        source.setCompletedInstance(id, at + 7.days, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 14.days)
    }

    @Test
    fun countSpendsExcludedOccurrencesAndReopeningRestoresThem() {
        val at = now
        val id = source.insertTask(form(title = "Daily"))
        makeRecurring(id, at, rule = "FREQ=DAILY;COUNT=4")
        source.deleteOccurrence(id, at + 1.days)
        val before = db.tasks().entity(id)!!

        source.setCompletedInstance(id, at, completed = true)

        val moved = db.tasks().entity(id)!!
        assertThat(moved.dtstart).isEqualTo(at + 2.days)
        assertThat(moved.rrule).isEqualTo("FREQ=DAILY;COUNT=2")

        source.setCompletedInstance(id, at, completed = false)

        val back = db.tasks().entity(id)!!
        assertThat(back.dtstart).isEqualTo(before.dtstart)
        assertThat(back.rrule).isEqualTo(before.rrule)
        assertThat(back.exdate).isEqualTo(before.exdate)
    }

    @Test
    fun reopeningTheCopyItselfMovesTheSeriesBack() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.setCompleted(copy.id, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().allIn(listId).filter { !it.isDeleted }.map { it.id }).containsExactly(id)
    }

    @Test
    fun undoingAnEditedOccurrenceBringsItsOverrideBack() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val override = seedOverride(id, at, "Just this once")
        source.setCompletedInstance(override.id, at, completed = true)

        source.setCompletedInstance(override.id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        val back = db.tasks().override(id, at)!!
        assertThat(back.title).isEqualTo("Just this once")
        assertThat(back.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun aStaleTickOfAnOccurrenceMovedPastForksNothing() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
    }

    @Test
    fun occurrencesClosedBeforeTheUpdateNoLongerHoldTheSeriesBack() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        db.tasks().insert(
            master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, status = TaskStatus.COMPLETED, completedAt = at),
        )

        source.setCompletedInstance(id, at + 7.days, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 14.days)
        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().allIn(listId).count { it.id != id && it.status == TaskStatus.COMPLETED }).isEqualTo(2)
    }

    @Test
    fun theTickedOccurrenceStillResolvesToItsCopy() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val occurrence = source.task(id, at)!!.occurrenceStart!!

        source.setCompletedInstance(id, occurrence, completed = true)

        val found = source.task(id, occurrence)!!
        assertThat(found.taskId).isNotEqualTo(id)
        assertThat(found.isCompleted).isTrue()
        assertThat(found.occurrenceStart).isEqualTo(occurrence)
    }

    @Test
    fun theNextOccurrenceStartsWithoutTheLastOnesProgress() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        db.tasks().update(db.tasks().entity(id)!!.copy(status = TaskStatus.IN_PROCESS, percentComplete = 60))

        source.setCompletedInstance(id, at, completed = true)

        val master = db.tasks().entity(id)!!
        assertThat(master.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(master.percentComplete).isNull()
    }

    @Test
    fun theCopyOfAnEditedOccurrenceKeepsItsOwnProperties() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        val override = db.tasks().insert(
            master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, unknownProperties = "COMMENT:only this one"),
        )

        source.setCompletedInstance(override, at, completed = true)

        assertThat(db.tasks().entity(override)!!.unknownProperties!!.lines()).contains("COMMENT:only this one")
    }

    @Test
    fun aRuleWithAGapOfMoreThanTenYearsKeepsGoing() {
        val at = now
        val id = source.insertTask(form(title = "Rare"))
        makeRecurring(id, at, rule = "FREQ=YEARLY;INTERVAL=11")

        source.setCompletedInstance(id, at, completed = true)

        val master = db.tasks().entity(id)!!
        assertThat(master.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(master.dtstart!!).isGreaterThan(at + (366 * 10).days)
    }

    @Test
    fun reopeningKeepsWhatChangedOnTheSeriesSince() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        source.deleteOccurrence(id, at + 28.days)

        source.setCompletedInstance(id, at, completed = false)

        val master = db.tasks().entity(id)!!
        assertThat(master.dtstart).isEqualTo(at)
        assertThat(master.exdate).isNotNull()
        assertThat(source.tasks(TaskQuery(listId = listId)).map { it.occurrenceStart?.epochSeconds })
            .doesNotContain((at + 28.days).epochSeconds)
    }

    @Test
    fun aSeriesWithExtraDatesKeepsTheOverrideModel() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        db.tasks().update(db.tasks().entity(id)!!.copy(rdate = "20991231T090000Z"))

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().overrides(id).single().status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun aDeletedSeriesIsNotBroughtBackByItsCopy() {
        val at = now
        val work = syncedList()
        val id = source.insertTask(form(title = "Weekly").copy(listId = work))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(work).single { it.id != id }
        source.deleteWithSubtasks(id)

        source.setCompleted(copy.id, completed = false)

        assertThat(db.tasks().entity(copy.id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isFalse()
    }

    @Test
    fun aSeriesEndedOnItsLastOpenOccurrenceReopens() {
        val at = now
        val id = source.insertTask(form(title = "Three"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=3")
        val master = db.tasks().entity(id)!!
        listOf(at, at + 7.days).forEach { done ->
            db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = done, rrule = null, status = TaskStatus.COMPLETED))
        }

        source.setCompletedInstance(id, at + 14.days, completed = true)
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
        // Nothing to move past: the closed occurrences stay the series' own.
        assertThat(db.tasks().overrides(id)).hasSize(2)

        source.setCompletedInstance(id, at + 14.days, completed = false)
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun reopeningAnOlderCopyReopensItOnItsOwn() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        source.setCompletedInstance(id, at + 7.days, completed = true)

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 14.days)
        val reopened = db.tasks().allIn(listId).single { it.id != id && it.dtstart == at }
        assertThat(reopened.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.advancedOccurrences().forCopy(reopened.id)!!.undoable).isFalse()
    }

    @Test
    fun aSeriesMovesPastOccurrencesAlreadyClosedAfterIt() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = at + 7.days, rrule = null, status = TaskStatus.COMPLETED))

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 14.days)
        assertThat(db.tasks().overrides(id)).isEmpty()
    }

    @Test
    fun aDetachedOccurrenceDeletedSinceStaysExcluded() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        val earlier = db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, status = TaskStatus.COMPLETED))
        source.setCompletedInstance(id, at + 7.days, completed = true)
        source.deleteTask(earlier)

        source.setCompletedInstance(id, at + 7.days, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(source.tasks(TaskQuery(listId = listId)).map { it.occurrenceStart?.epochSeconds })
            .doesNotContain(at.epochSeconds)
    }

    @Test
    fun aNestedComponentKeepsItsOwnUid() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        val override = db.tasks().insert(
            master.copy(
                id = 0, masterId = id, recurrenceId = at, rrule = null,
                unknownProperties = "BEGIN:VALARM\r\nUID:alarm-1\r\nACTION:AUDIO\r\nEND:VALARM",
            ),
        )

        source.setCompletedInstance(override, at, completed = true)

        assertThat(db.tasks().entity(override)!!.unknownProperties!!.lines()).contains("UID:alarm-1")
    }

    @Test
    fun reopeningTheCopyInTheEditorMovesTheSeriesBack() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.updateTask(
            copy.id,
            TaskForm(title = copy.title.orEmpty(), listId = listId, start = copy.dtstart, due = copy.due, percentComplete = 0),
            reminders = null,
        )

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
    }

    @Test
    fun anEditedCopyReopensAsATaskOfItsOwn() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }
        db.tasks().update(copy.copy(description = "notes"))
        source.updateTask(copy.id, TaskForm(title = "Renamed", listId = listId, start = copy.dtstart, due = copy.due, percentComplete = 100), null)

        source.setCompleted(copy.id, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(copy.id)!!.title).isEqualTo("Renamed")
        assertThat(db.tasks().entity(copy.id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun aCopyWithASubtaskReopensOnItsOwn() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }
        source.insertTask(form(title = "Part").copy(parentId = copy.id))

        source.setCompleted(copy.id, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(copy.id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun aRecurringSubtaskKeepsTheOverrideModel() {
        val at = now
        val parent = source.insertTask(form(title = "Parent"))
        val id = source.insertTask(form(title = "Daily part").copy(parentId = parent))
        makeRecurring(id, at, rule = "FREQ=DAILY")

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().overrides(id)).hasSize(1)
    }

    @Test
    fun movingARoutineOnReopensItsCompletedSubtasks() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val done = source.insertTask(form(title = "Step").copy(parentId = id))
        val nested = source.insertTask(form(title = "Nested").copy(parentId = done))
        val cancelled = source.insertTask(form(title = "Skipped").copy(parentId = id))
        val daily = source.insertTask(form(title = "Daily part").copy(parentId = id))
        makeRecurring(daily, at, rule = "FREQ=DAILY")
        source.setCompleted(done, completed = true)
        source.setCompleted(nested, completed = true)
        source.setCancelled(cancelled, cancelled = true)
        source.setCompletedInstance(daily, at, completed = true)

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(done)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(done)!!.completedAt).isNull()
        assertThat(db.tasks().entity(nested)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(cancelled)!!.status).isEqualTo(TaskStatus.CANCELLED)
        // A recurring subtask has its own series, and its closed occurrence stays closed.
        assertThat(db.tasks().overrides(daily).single().status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun aHalfDoneSubtaskStartsOverToo() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val step = source.insertTask(form(title = "Step", percentComplete = 40).copy(parentId = id))
        db.tasks().update(db.tasks().entity(step)!!.copy(status = TaskStatus.IN_PROCESS, percentComplete = 40))

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(step)!!.percentComplete).isNull()
    }

    @Test
    fun movingARoutineBackRestoresTheSubtasksItReset() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val done = source.insertTask(form(title = "Step").copy(parentId = id))
        val touched = source.insertTask(form(title = "Touched since").copy(parentId = id))
        source.setCompleted(done, completed = true)
        source.setCompleted(touched, completed = true)
        val completedAt = db.tasks().entity(done)!!.completedAt
        source.setCompletedInstance(id, at, completed = true)
        db.tasks().update(db.tasks().entity(touched)!!.copy(percentComplete = 30))

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().entity(done)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().entity(done)!!.completedAt).isEqualTo(completedAt)
        // Changed after the reset: the user's state wins.
        assertThat(db.tasks().entity(touched)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(touched)!!.percentComplete).isEqualTo(30)
    }

    @Test
    fun aDatedSubtaskMovesWithItsRoutineAndBack() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val step = source.insertTask(form(title = "Step", due = at + 1.days).copy(parentId = id))
        val undated = source.insertTask(form(title = "Undated").copy(parentId = id))
        source.setCompleted(step, completed = true)
        val due = db.tasks().entity(step)!!.due!!

        source.setCompletedInstance(id, at, completed = true)

        // A week of wall-clock time: an hour either way across a DST change.
        assertThat(db.tasks().entity(step)!!.due!! - due).isIn(com.google.common.collect.Range.closed(7.days - 1.hours, 7.days + 1.hours))
        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(undated)!!.due).isNull()

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(step)!!.due).isEqualTo(due)
        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun aMarkedCopyUnderARoutineIsLeftAlone() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val routineUid = db.tasks().entity(id)!!.uid
        val copy = source.insertTask(form(title = "Daily part").copy(parentId = id))
        val elsewhere = source.insertTask(form(title = "Moved here").copy(parentId = id))
        source.setCompleted(copy, completed = true)
        source.setCompleted(elsewhere, completed = true)
        db.tasks().update(db.tasks().entity(copy)!!.copy(unknownProperties = "X-AGENDULA-TICK-COPY:$routineUid"))
        db.tasks().update(db.tasks().entity(elsewhere)!!.copy(unknownProperties = "X-AGENDULA-TICK-COPY:another-parent"))

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(copy)!!.status).isEqualTo(TaskStatus.COMPLETED)
        // Its marker names a parent it no longer sits under: an ordinary sub-task here.
        assertThat(db.tasks().entity(elsewhere)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun aSubtaskInAnotherListStartsOverAndComesBack() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val otherList = source.createLocalList("Errands", 0)
        val step = source.insertTask(form(title = "Elsewhere", due = at + 1.days).copy(listId = otherList, parentId = id))
        source.setCompleted(step, completed = true)
        val due = db.tasks().entity(step)!!.due

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(step)!!.listId).isEqualTo(otherList)
        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(step)!!.due).isNotEqualTo(due)

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().entity(step)!!.due).isEqualTo(due)
    }

    @Test
    fun aSubtaskCompletedBeforeTheClosedCycleIsLeftAlone() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val old = source.insertTask(form(title = "Old copy", due = at - 30.days).copy(parentId = id))
        source.setCompleted(old, completed = true)
        db.tasks().update(db.tasks().entity(old)!!.copy(completedAt = at - 30.days))

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(old)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().entity(old)!!.due).isEqualTo(at - 30.days)
    }

    @Test
    fun aRestoredSubtaskTickedSinceKeepsItsStateAndGetsItsDateBack() {
        val at = now
        val id = source.insertTask(form(title = "Routine"))
        makeRecurring(id, at)
        val step = source.insertTask(form(title = "Step", due = at + 1.days).copy(parentId = id))
        source.setCompleted(step, completed = true)
        val due = db.tasks().entity(step)!!.due
        source.setCompletedInstance(id, at, completed = true)
        source.setCompleted(step, completed = true)

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().entity(step)!!.due).isEqualTo(due)
    }

    @Test
    fun aRoutineTickedOnItsLastOccurrenceLeavesItsSubtasksDone() {
        val at = now
        val id = source.insertTask(form(title = "Once more"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=1")
        val step = source.insertTask(form(title = "Step").copy(parentId = id))
        source.setCompleted(step, completed = true)

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(db.tasks().entity(step)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun aSeriesReshapedSinceIsNotMovedBack() {
        val at = now
        val id = source.insertTask(form(title = "Ten"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=10")
        source.setCompletedInstance(id, at, completed = true)
        db.tasks().update(db.tasks().entity(id)!!.copy(rrule = "FREQ=DAILY;COUNT=5"))

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(id)!!.rrule).isEqualTo("FREQ=DAILY;COUNT=5")
        assertThat(db.tasks().allIn(listId).single { it.id != id }.status).isEqualTo(TaskStatus.NEEDS_ACTION)
    }

    @Test
    fun tickingTheSameOccurrenceAgainKeepsOneRecord() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        source.setCompletedInstance(id, at, completed = false)

        source.setCompletedInstance(id, at, completed = true)

        assertThat(db.advancedOccurrences().forMaster(id)).hasSize(1)
        source.setCompletedInstance(id, at, completed = false)
        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
    }

    @Test
    fun anEditedCopyStillStandsForItsOccurrence() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        db.tasks().update(copy.copy(title = "Watered"))

        assertThat(source.task(id, at)!!.taskId).isEqualTo(copy.id)
    }

    @Test
    fun aDetachedOccurrenceWithALifeOfItsOwnStaysOut() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        val earlier = db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, status = TaskStatus.COMPLETED))
        source.setCompletedInstance(id, at + 7.days, completed = true)
        source.insertTask(form(title = "Follow-up").copy(parentId = earlier))

        source.setCompletedInstance(id, at + 7.days, completed = false)

        assertThat(db.tasks().entity(earlier)!!.masterId).isNull()
        assertThat(source.tasks(TaskQuery(listId = listId)).map { it.occurrenceStart?.epochSeconds })
            .doesNotContain(at.epochSeconds)
    }

    @Test
    fun reopeningAnotherOverrideOfAFinishedSeriesLeavesItsLastOccurrenceClosed() {
        val at = now
        val id = source.insertTask(form(title = "Three"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=3")
        val master = db.tasks().entity(id)!!
        val last = db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = at + 14.days, rrule = null, status = TaskStatus.COMPLETED))
        source.setCompletedInstance(id, at, completed = true)
        source.setCompletedInstance(id, at + 7.days, completed = true)
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)

        source.setCompletedInstance(last, at + 14.days, completed = false)

        assertThat(db.tasks().entity(last)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(source.task(id, at + 7.days)!!.isClosed).isTrue()
    }

    @Test
    fun reopeningTheCopyWithNewRemindersKeepsThem() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.updateTask(
            copy.id,
            TaskForm(title = copy.title.orEmpty(), listId = listId, start = copy.dtstart, due = copy.due, percentComplete = 0),
            reminders = listOf(TaskReminder(minutesBefore = 30)),
        )

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at + 7.days)
        assertThat(db.tasks().entity(copy.id)!!.status).isEqualTo(TaskStatus.NEEDS_ACTION)
        assertThat(db.alarms().forTask(copy.id)).hasSize(1)
    }

    @Test
    fun aDetachedOccurrenceReopenedSinceStaysOut() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        val master = db.tasks().entity(id)!!
        val earlier = db.tasks().insert(master.copy(id = 0, masterId = id, recurrenceId = at, rrule = null, status = TaskStatus.COMPLETED))
        source.setCompletedInstance(id, at + 7.days, completed = true)
        source.setCompleted(earlier, completed = false)

        source.setCompletedInstance(id, at + 7.days, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().entity(earlier)!!.masterId).isNull()
        assertThat(source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }.map { it.occurrenceStart?.epochSeconds })
            .doesNotContain(at.epochSeconds)
    }

    @Test
    fun anOccurrenceWhoseCopyIsGoneReadsAsNothing() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        source.deleteTask(db.tasks().allIn(listId).single { it.id != id }.id)

        assertThat(source.task(id, at)).isNull()
    }

    @Test
    fun catchingUpOnAnOverdueSeriesKeepsEachTickUndoable() {
        val at = now - 56.days
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val first = db.tasks().allIn(listId).single { it.id != id }
        source.setCompletedInstance(id, at + 7.days, completed = true)

        assertThat(db.advancedOccurrences().forCopy(first.id)).isNotNull()
    }

    @Test
    fun aRuleTheServerReorderedStillMovesBack() {
        val at = now
        val id = source.insertTask(form(title = "Ten"))
        makeRecurring(id, at, rule = "FREQ=WEEKLY;COUNT=10")
        source.setCompletedInstance(id, at, completed = true)
        db.tasks().update(db.tasks().entity(id)!!.copy(rrule = "count=9;FREQ=WEEKLY"))

        source.setCompletedInstance(id, at, completed = false)

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
    }

    @Test
    fun reopeningWithProgressKeepsIt() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.updateTask(
            copy.id,
            TaskForm(title = copy.title.orEmpty(), listId = listId, start = copy.dtstart, due = copy.due, percentComplete = 40),
            reminders = null,
        )

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
        assertThat(db.tasks().override(id, at)!!.percentComplete).isEqualTo(40)
    }

    @Test
    fun theEditorsTidyingDoesNotCountAsAnEdit() {
        val at = now
        val id = source.insertTask(form(title = "Weekly"))
        makeRecurring(id, at)
        db.tasks().update(db.tasks().entity(id)!!.copy(description = "From the server\n"))
        source.setCompletedInstance(id, at, completed = true)
        val copy = db.tasks().allIn(listId).single { it.id != id }

        source.updateTask(
            copy.id,
            TaskForm(title = copy.title.orEmpty(), listId = listId, description = copy.description, start = copy.dtstart, due = copy.due, percentComplete = 0),
            reminders = null,
        )

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(at)
    }

    @Test
    fun completingANonRecurringTaskThroughTheInstancePathWritesTheRowItself() {
        val id = source.insertTask(form(title = "Buy milk", due = now + 1.days))

        source.setCompletedInstance(id, now, completed = true)

        assertThat(db.tasks().overrides(id)).isEmpty()
        assertThat(db.tasks().entity(id)!!.status).isEqualTo(TaskStatus.COMPLETED)
    }

    @Test
    fun anOverrideReplacesOnlyItsOwnOccurrence() {
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, now)
        // The list holds this series alone, so no filter is needed — and none can
        // be written on taskId, since the override reports its own row id.
        val before = source.tasks(TaskQuery(listId = listId))
        val target = before.first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form(title = "Water them twice"))

        val after = source.tasks(TaskQuery(listId = listId))
        assertThat(after).hasSize(before.size)
        val edited = after.single { it.title == "Water them twice" }
        assertThat(edited.occurrenceStart).isEqualTo(target.occurrenceStart)
        assertThat(after.filter { it.occurrenceStart == target.occurrenceStart }).hasSize(1)
    }

    /**
     * An edited occurrence addresses its own row, not the master's. That is what
     * sends the *next* edit down `updateTask` rather than forking a second time:
     * an override carries no rule, so it reads back as non-recurring.
     */
    @Test
    fun anEditedOccurrenceReportsTheOverridesOwnId() {
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, now)
        val target = source.tasks(TaskQuery(listId = listId)).first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form(title = "Water them twice"))

        val edited = source.tasks(TaskQuery(listId = listId)).single { it.title == "Water them twice" }
        val overrideId = db.tasks().override(id, target.occurrenceStart)!!.id
        assertThat(edited.taskId).isEqualTo(overrideId)
        assertThat(edited.taskId).isNotEqualTo(id)
        assertThat(source.task(overrideId)!!.isRecurring).isFalse()
    }

    @Test
    fun editingASeriesDoesNotReAnchorItWhenOneOccurrenceIsEdited() {
        val anchor = now
        val id = source.insertTask(form())
        makeRecurring(id, anchor)
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 2 }

        source.updateInstance(id, target.occurrenceStart!!, form(due = now + 99.days))

        assertThat(db.tasks().entity(id)!!.dtstart).isEqualTo(anchor)
    }

    @Test
    fun updatingANonRecurringTaskWritesThroughToItsRow() {
        val id = source.insertTask(form(title = "old"))

        source.updateTask(id, form(title = "new"))

        assertThat(source.task(id)!!.title).isEqualTo("new")
    }

    @Test
    fun completionTogglesTheWholeTriple() {
        val id = source.insertTask(form())

        source.setCompleted(id, completed = true)
        val done = db.tasks().entity(id)!!
        assertThat(done.status).isEqualTo(TaskStatus.COMPLETED)
        assertThat(done.percentComplete).isEqualTo(100)
        assertThat(done.completedAt).isNotNull()

        source.setCompleted(id, completed = false)
        assertThat(db.tasks().entity(id)!!.completedAt).isNull()
    }

    @Test
    fun completedTasksAreExcludedUnlessAskedFor() {
        val id = source.insertTask(form())
        source.setCompleted(id, completed = true)

        assertThat(source.tasks(TaskQuery(listId = listId, includeCompleted = false))).isEmpty()
        assertThat(source.tasks(TaskQuery(listId = listId, includeCompleted = true))).hasSize(1)
    }

    @Test
    fun alarmsRoundTripAndReplaceRatherThanAccumulate() {
        val id = source.insertTask(form(due = now + 1.days))
        val start = TaskReminder(minutesBefore = 10, fromStart = true)

        // The whole reminder, not just the minute count: collapsing it to a bare
        // Int is what fired an imported START-referenced alarm off DUE.
        source.setReminders(id, listOf(start, TaskReminder(30)))
        assertThat(source.reminders()[id]).containsExactly(start, TaskReminder(30)).inOrder()

        source.setReminders(id, listOf(TaskReminder(60)))
        assertThat(db.alarms().forTask(id)).hasSize(1)
        assertThat(source.reminders()[id]).containsExactly(TaskReminder(60))
    }

    @Test
    fun forkingAnOccurrenceCarriesTheReminderOntoIt() {
        val id = source.insertTask(form(due = now + 1.days))
        makeRecurring(id, now)
        source.setReminders(id, listOf(TaskReminder(30)))
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form())

        val override = db.tasks().override(id, target.occurrenceStart)!!
        assertThat(db.alarms().forTask(override.id).single().minutesBefore).isEqualTo(30)
    }

    @Test
    fun aSaveKeepsTheIdentityOfAReminderItDidNotChange() {
        val id = source.insertTask(form(due = now + 1.days), listOf(TaskReminder(15)))
        val original = db.alarms().forTask(id).single()
        db.alarms().update(original.copy(raw = "BEGIN:VALARM\r\nX-VENDOR:keep\r\nEND:VALARM\r\n"))

        source.updateTask(id, form(title = "renamed", due = now + 2.days), reminders = listOf(TaskReminder(15), TaskReminder(60)))

        val rows = db.alarms().forTask(id)
        val kept = rows.single { it.minutesBefore == 15 }
        // Same row, same identity on the server, same original text.
        assertThat(kept.id).isEqualTo(original.id)
        assertThat(kept.uid).isEqualTo(original.uid)
        assertThat(kept.raw).contains("X-VENDOR:keep")
        assertThat(rows.single { it.minutesBefore == 60 }.uid).isNotEqualTo(original.uid)
    }

    @Test
    fun aSaveWritesBeforeStartAndBeforeDueRemindersAlike() {
        val id = source.insertTask(form(due = now + 1.days))
        source.setReminders(id, listOf(TaskReminder(10, fromStart = true), TaskReminder(30)))

        source.updateTask(id, form(due = now + 1.days), reminders = listOf(TaskReminder(5, fromStart = true), TaskReminder(45)))

        assertThat(source.reminders()[id]).containsExactly(TaskReminder(5, fromStart = true), TaskReminder(45))
    }

    @Test
    fun aReminderForOneOccurrenceLeavesTheSeriesUntouched() {
        val work = syncedList()
        val id = source.insertTask(form(due = now + 1.days).copy(listId = work), listOf(TaskReminder(30)))
        makeRecurring(id, now)
        db.tasks().update(db.tasks().entity(id)!!.copy(isDirty = false))
        val target = source.tasks(TaskQuery(listId = work))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form(title = "moved").copy(listId = work), listOf(TaskReminder(60)))

        // ⚠️ The master is never written, not even briefly: a sync landing in
        // between would upload the occurrence's reminder for the whole series.
        assertThat(db.alarms().forTask(id).map { it.minutesBefore }).containsExactly(30)
        assertThat(db.tasks().entity(id)!!.isDirty).isFalse()
        val override = db.tasks().override(id, target.occurrenceStart)!!
        assertThat(db.alarms().forTask(override.id).map { it.minutesBefore }).containsExactly(60)
    }

    @Test
    fun splittingASeriesGivesTheNewSeriesItsOwnReminderIdentities() {
        val id = source.insertTask(form(due = now + 1.days), listOf(TaskReminder(30)))
        makeRecurring(id, now - 14.days)
        val master = db.alarms().forTask(id).single()
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }

        val created = source.splitSeries(id, target.occurrenceStart!!, form(title = "later"), listOf(TaskReminder(30)))

        assertThat(created).isNotEqualTo(id)
        val copy = db.alarms().forTask(created).single()
        assertThat(copy.minutesBefore).isEqualTo(30)
        // A different UID on the server, so the alarm must not share one either.
        assertThat(copy.uid).isNotEqualTo(master.uid)
        assertThat(db.alarms().forTask(id).single().uid).isEqualTo(master.uid)
    }

    @Test
    fun changingOnlyTheRemindersOwesTheServerAPut() {
        val work = syncedList()
        val id = source.insertTask(form(due = now + 1.days).copy(listId = work))
        db.tasks().update(db.tasks().entity(id)!!.copy(isDirty = false))

        source.setReminders(id, listOf(TaskReminder(15)))
        assertThat(db.tasks().entity(id)!!.isDirty).isTrue()

        db.tasks().update(db.tasks().entity(id)!!.copy(isDirty = false))
        source.setReminders(id, listOf(TaskReminder(15)))
        // Nothing changed, so nothing is owed.
        assertThat(db.tasks().entity(id)!!.isDirty).isFalse()
    }

    @Test
    fun aSeriesReminderEditReachesTheOccurrencesThatStillHadTheOldOne() {
        val id = source.insertTask(form(due = now + 1.days), listOf(TaskReminder(15)))
        makeRecurring(id, now)
        val occurrences = source.tasks(TaskQuery(listId = listId)).filter { it.taskId == id }
        val completed = occurrences.first { it.distanceFromCurrent == 1 }.occurrenceStart!!
        val own = occurrences.first { it.distanceFromCurrent == 2 }.occurrenceStart!!
        source.setCompletedInstance(id, completed, true)
        source.updateInstance(id, own, form(title = "own"), listOf(TaskReminder(5)))

        // Same times and rule, so the series is not reshaped — that drops its overrides.
        val first = occurrences.first()
        val unchanged = form().copy(start = first.start, due = first.due, rrule = "FREQ=WEEKLY")
        source.updateSeries(id, first.occurrenceStart!!, unchanged, listOf(TaskReminder(60)))

        fun leads(anchor: Instant) = db.alarms().forTask(db.tasks().override(id, anchor)!!.id).map { it.minutesBefore }
        assertThat(db.alarms().forTask(id).map { it.minutesBefore }).containsExactly(60)
        // A snapshot of the series' reminder follows it…
        assertThat(leads(completed)).containsExactly(60)
        // …one set for that occurrence alone does not.
        assertThat(leads(own)).containsExactly(5)
    }

    @Test
    fun aTaskWhoseAlarmsWereTurnedOffElsewhereReportsNone() {
        val id = source.insertTask(form(due = now + 1.days))
        db.alarms().setRemindersOff(id, true)

        assertThat(source.reminders()[id]).isEmpty()
        assertThat(source.reminders()).containsKey(id)

        // A reminder of its own again: the flag goes.
        source.setReminders(id, listOf(TaskReminder(15)))
        assertThat(db.tasks().entity(id)!!.remindersOff).isFalse()
    }

    @Test
    fun settingRemindersOwesTheServerAPut() {
        val work = syncedList()
        val id = source.insertTask(form(due = now + 1.days).copy(listId = work))
        db.tasks().update(db.tasks().entity(id)!!.copy(isDirty = false))

        source.setReminders(id, listOf(TaskReminder(30)))

        assertThat(db.tasks().entity(id)!!.isDirty).isTrue()
    }

    @Test
    fun deletingATaskInALocalListRemovesItOutright() {
        val id = source.insertTask(form())

        source.deleteTask(id)

        // No account knows about it, so there is nothing to tombstone for.
        assertThat(db.tasks().entity(id)).isNull()
    }

    @Test
    fun deletingASeriesTakesItsOverridesWithIt() {
        val id = source.insertTask(form())
        makeRecurring(id, now)
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }
        source.updateInstance(id, target.occurrenceStart!!, form(title = "moved"))

        source.deleteTask(id)

        assertThat(db.tasks().allOverrides(listId)).isEmpty()
    }

    @Test
    fun aForkedOccurrenceCarriesTheSeriesReminder() {
        val id = source.insertTask(form())
        makeRecurring(id, now)
        source.setReminders(id, listOf(TaskReminder(30)))
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }

        source.updateInstance(id, target.occurrenceStart!!, form(title = "moved"))

        // The fork copies the master's properties, which is what carries the
        // reminder across.
        val override = db.tasks().override(id, target.occurrenceStart)!!
        assertThat(db.alarms().forTask(override.id).single().minutesBefore).isEqualTo(30)
    }

    @Test
    fun anOccurrenceCannotBeMovedOutOfItsSeriesList() {
        val other = source.createLocalList("Work", 0)
        val id = source.insertTask(form())
        makeRecurring(id, now)
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }
        source.updateInstance(id, target.occurrenceStart!!, form(title = "moved"))
        val override = db.tasks().override(id, target.occurrenceStart)!!

        source.updateTask(override.id, TaskForm(title = "moved", listId = other))

        // ⚠️ list_id = B with master_id in list A is invisible in both — the task
        // query skips non-null master_id, and the override query finds no master
        // in B — while still uploading as part of A's resource.
        assertThat(db.tasks().entity(override.id)!!.listId).isEqualTo(listId)
        assertThat(db.tasks().entity(override.id)!!.title).isEqualTo("moved")
    }

    @Test
    fun deletingASyncedSeriesTombstonesItsOverridesToo() {
        val syncedList = syncedList()
        val id = source.insertTask(TaskForm(title = "Standup", listId = syncedList))
        makeRecurring(id, now)
        val target = source.tasks(TaskQuery(listId = syncedList))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }
        source.updateInstance(id, target.occurrenceStart!!, TaskForm(title = "moved", listId = syncedList))

        source.deleteTask(id)

        // ⚠️ master_id cascades on delete, and a tombstone deletes nothing — so
        // a master marked alone left the resource reading as partly deleted, the
        // DELETE was never sent, and the task stayed on the server for ever.
        val rows = db.tasks().allIn(syncedList)
        assertThat(rows).hasSize(2)
        assertThat(rows.all { it.isDeleted && it.isDirty }).isTrue()
    }

    @Test
    fun deletingOneOccurrenceExceptsItOnTheMaster() {
        val id = source.insertTask(form())
        makeRecurring(id, now)
        val target = source.tasks(TaskQuery(listId = listId))
            .filter { it.taskId == id }
            .first { it.distanceFromCurrent == 1 }
        source.updateInstance(id, target.occurrenceStart!!, form(title = "moved"))
        val override = db.tasks().override(id, target.occurrenceStart)!!

        source.deleteTask(override.id)

        // ⚠️ Dropping the override row un-overrides the occurrence, and the
        // master's RRULE regenerates it. The EXDATE is the deletion.
        assertThat(db.tasks().entity(override.id)).isNull()
        assertThat(db.tasks().entity(id)!!.exdate).isNotEmpty()
        assertThat(source.tasks(TaskQuery(listId = listId)).map { it.occurrenceStart })
            .doesNotContain(target.occurrenceStart)
    }

    @Test
    fun subtasksReadBackUnderTheirParent() {
        val parent = source.insertTask(form(title = "Prepare invoice"))
        val child = source.insertTask(form(title = "Gather receipts").copy(parentId = parent))

        assertThat(source.subtasks(parent).map { it.taskId }).containsExactly(child)
    }

    @Test
    fun exportReadsMastersNotOccurrences() {
        val id = source.insertTask(form(title = "Water the plants"))
        makeRecurring(id, now)

        val exported = source.exportTasks(listId)

        // One row carrying the rule, not one row per occurrence with the rule lost.
        assertThat(exported).hasSize(1)
        assertThat(exported.single().rrule).isEqualTo("FREQ=WEEKLY")
        assertThat(exported.single().uid).isNotEmpty()
    }

    @Test
    fun insertingIntoAMissingListFails() {
        val thrown = runCatching { source.insertTask(form().copy(listId = 9_999)) }.exceptionOrNull()

        assertThat(thrown).isNotNull()
    }

    @Test
    fun subtaskIdsNameRowsNotOccurrences() {
        val parent = source.insertTask(form("parent"))
        val longAgo = now - 1000.days
        val outOfWindow = db.tasks().insert(
            TaskEntity(listId = listId, uid = "old", title = "old", dtstart = longAgo, rrule = "FREQ=DAILY;COUNT=2", parentId = parent),
        )
        val at = now
        val series = db.tasks().insert(
            TaskEntity(listId = listId, uid = "s", title = "s", dtstart = at, rrule = "FREQ=DAILY;COUNT=3", parentId = parent),
        )
        // Not the first occurrence, so it forks an override rather than a copy.
        source.setCompletedInstance(series, at + 1.days, true)
        val plain = source.insertTask(form("plain").copy(parentId = parent))

        assertThat(source.subtaskIds(parent)).containsExactly(outOfWindow, series, plain)
    }

    @Test
    fun deletingASubtreeEndsOnAParentLoop() {
        val a = source.insertTask(form("a"))
        val b = source.insertTask(form("b").copy(parentId = a))
        val c = source.insertTask(form("c").copy(parentId = b))
        db.tasks().update(db.tasks().entity(a)!!.copy(parentId = c))

        source.deleteWithSubtasks(a)

        assertThat(listOf(a, b, c).mapNotNull { db.tasks().entity(it) }).isEmpty()
    }

    @Test
    fun deletingFollowingFromTheFirstOccurrenceTakesTheWholeSubtree() {
        val start = now
        val series = db.tasks().insert(
            TaskEntity(listId = listId, uid = "s", title = "s", dtstart = start, rrule = "FREQ=DAILY;COUNT=3"),
        )
        val child = source.insertTask(form("child").copy(parentId = series))
        val grandchild = source.insertTask(form("grandchild").copy(parentId = child))

        source.deleteFollowing(series, start)

        assertThat(listOf(series, child, grandchild).mapNotNull { db.tasks().entity(it) }).isEmpty()
    }
}

