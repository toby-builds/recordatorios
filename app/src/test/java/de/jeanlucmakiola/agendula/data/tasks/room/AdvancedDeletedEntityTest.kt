package de.jeanlucmakiola.agendula.data.tasks.room

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskStatus
import org.junit.jupiter.api.Test
import kotlin.time.Instant

class AdvancedDeletedEntityTest {

    @Test
    fun alarmsRoundTripWithWhatTheirTextMightHoldInIt() {
        val alarms = listOf(
            TaskAlarmEntity(id = 4, taskId = 9, minutesBefore = 15, reference = AlarmReference.START, message = "a, b; c+%", uid = "u-1", raw = "BEGIN:VALARM\r\nEND:VALARM"),
            TaskAlarmEntity(id = 5, taskId = 9, minutesBefore = -30, message = null, uid = "u-2", raw = null),
        )

        val back = AdvancedDeletedEntity.decodeAlarms(AdvancedDeletedEntity.encodeAlarms(alarms), taskId = 12)

        assertThat(back).containsExactly(
            alarms[0].copy(id = 0, taskId = 12),
            alarms[1].copy(id = 0, taskId = 12),
        ).inOrder()
    }

    @Test
    fun noAlarmsDecodeToNone() {
        assertThat(AdvancedDeletedEntity.decodeAlarms(AdvancedDeletedEntity.encodeAlarms(emptyList()), taskId = 1)).isEmpty()
    }

    @Test
    fun aDeletedOverrideReadsBackAsItStood() {
        val at = Instant.parse("2026-11-20T09:00:00Z")
        val row = TaskEntity(
            id = 42,
            listId = 3,
            uid = "series-1",
            href = "/x.ics",
            etag = "\"e\"",
            title = "Just this once, really",
            description = "line one\nline two; with a comma, too",
            location = "Room 4",
            url = "https://example.org/?a=1&b=2",
            color = 0xFF336699.toInt(),
            categories = listOf("home", "errands"),
            status = TaskStatus.IN_PROCESS,
            percentComplete = 40,
            priority = 3,
            classification = 1,
            dtstart = at,
            due = Instant.parse("2026-11-20T22:59:59Z"),
            untimed = TaskEnd.DUE,
            timezone = "Europe/Berlin",
            recurrenceId = at,
            masterId = 7,
            sortOrder = 5,
            createdAt = Instant.parse("2026-11-01T08:00:00Z"),
            lastModified = Instant.parse("2026-11-19T08:00:00Z"),
            sequence = 2,
            unknownProperties = "X-CUSTOM;X-PARAM=1:kept\r\n",
            remindersOff = true,
        )
        val alarm = TaskAlarmEntity(taskId = 42, minutesBefore = 15, reference = AlarmReference.START)

        val stored = AdvancedDeletedEntity.of(copyId = 9, anchor = at, row = row, alarms = listOf(alarm))
        val back = checkNotNull(stored.read())

        assertThat(back.entity.copy(listId = row.listId, id = row.id, href = row.href, etag = row.etag, masterId = row.masterId))
            .isEqualTo(row)
        assertThat(back.alarms).isEmpty()
        assertThat(AdvancedDeletedEntity.decodeAlarms(stored.alarms, taskId = 1).map { it.minutesBefore to it.reference })
            .containsExactly(15 to AlarmReference.START)
    }
}
