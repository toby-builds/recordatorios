package de.jeanlucmakiola.agendula.data.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.tasks.room.RoomTasksDataSource
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** A server version replacing a moved series takes the moves' copies with it (#137). */
@RunWith(AndroidJUnit4::class)
class RoomTaskRowStoreAdvancesTest {

    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), TasksDatabase::class.java)
        .allowMainThreadQueries().build()

    @After
    fun tearDown() = db.close()

    @Test
    fun droppingAdvancesDeletesTheirCopies() {
        val list = db.taskLists().insert(TaskListEntity(name = "Home", color = 0))
        val at = Instant.fromEpochSeconds(Clock.System.now().epochSeconds)
        val series = db.tasks().insert(TaskEntity(listId = list, uid = "s", title = "Weekly", dtstart = at, rrule = "FREQ=WEEKLY"))
        RoomTasksDataSource(db).setCompletedInstance(series, at, true)
        val copy = db.tasks().allIn(list).single { it.id != series }
        db.tasks().update(copy.copy(href = "copy.ics"))

        RoomTaskRowStore(db).dropAdvances(series)

        assertThat(db.advancedOccurrences().forMaster(series)).isEmpty()
        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isTrue()
    }

    @Test
    fun movesTheServerAlreadyHasStay() {
        val list = db.taskLists().insert(TaskListEntity(name = "Home", color = 0))
        val at = Instant.fromEpochSeconds(Clock.System.now().epochSeconds)
        val series = db.tasks().insert(TaskEntity(listId = list, uid = "s", title = "Weekly", dtstart = at, rrule = "FREQ=WEEKLY"))
        RoomTasksDataSource(db).setCompletedInstance(series, at, true)
        val copy = db.tasks().allIn(list).single { it.id != series }
        val store = RoomTaskRowStore(db)
        store.markSynced(listOf(db.tasks().entity(series)!!), "s.ics", "1")

        store.dropAdvances(series)

        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isFalse()
    }

    @Test
    fun aCopyGivenASubtaskSurvivesTheServerWinning() {
        val list = db.taskLists().insert(TaskListEntity(name = "Home", color = 0))
        val at = Instant.fromEpochSeconds(Clock.System.now().epochSeconds)
        val series = db.tasks().insert(TaskEntity(listId = list, uid = "s", title = "Weekly", dtstart = at, rrule = "FREQ=WEEKLY"))
        RoomTasksDataSource(db).setCompletedInstance(series, at, true)
        val copy = db.tasks().allIn(list).single { it.id != series }
        db.tasks().insert(TaskEntity(listId = list, uid = "p", title = "Part", parentId = copy.id))

        RoomTaskRowStore(db).dropAdvances(series)

        assertThat(db.tasks().entity(copy.id)).isNotNull()
        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isFalse()
    }

    @Test
    fun anEditedOccurrenceGoesBackOnTheServersSeries() {
        val list = db.taskLists().insert(TaskListEntity(name = "Home", color = 0))
        val at = Instant.fromEpochSeconds(Clock.System.now().epochSeconds)
        val series = db.tasks().insert(TaskEntity(listId = list, uid = "s", title = "Weekly", dtstart = at, rrule = "FREQ=WEEKLY"))
        RoomTasksDataSource(db).updateInstance(series, at, TaskForm(title = "Moved", listId = list, start = at + 3600.seconds), null)
        val copy = db.tasks().allIn(list).single { it.id != series }
        db.tasks().update(copy.copy(href = "copy.ics"))
        // The server's series replaced the moved one, still starting at the edited occurrence.
        db.tasks().update(db.tasks().entity(series)!!.copy(dtstart = at, rrule = "FREQ=WEEKLY"))

        RoomTaskRowStore(db).dropAdvances(series)

        assertThat(db.tasks().entity(copy.id)!!.isDeleted).isTrue()
        val override = db.tasks().override(series, at)!!
        assertThat(override.title).isEqualTo("Moved")
        assertThat(override.uid).isEqualTo("s")
        assertThat(override.dtstart).isEqualTo(at + 3600.seconds)
        assertThat(db.advancedOccurrences().forMaster(series)).isEmpty()
    }

    @Test
    fun aTickDuringTheUploadIsNotSettled() {
        val list = db.taskLists().insert(TaskListEntity(name = "Home", color = 0))
        val at = Instant.fromEpochSeconds(Clock.System.now().epochSeconds)
        val series = db.tasks().insert(
            TaskEntity(listId = list, uid = "s", title = "Weekly", dtstart = at, rrule = "FREQ=WEEKLY", lastModified = at - 1.seconds),
        )
        val uploaded = db.tasks().entity(series)!!
        RoomTasksDataSource(db).setCompletedInstance(series, at, true)
        val store = RoomTaskRowStore(db)

        store.markSynced(listOf(uploaded), "s.ics", "1")

        assertThat(db.tasks().entity(series)!!.isDirty).isTrue()
        assertThat(db.advancedOccurrences().forMaster(series).single().settled).isFalse()
    }
}
