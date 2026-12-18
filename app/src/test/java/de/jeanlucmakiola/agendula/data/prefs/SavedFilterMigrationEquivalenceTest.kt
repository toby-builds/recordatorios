package de.jeanlucmakiola.agendula.data.prefs

import com.google.common.truth.Truth.assertWithMessage
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.RuleClock
import de.jeanlucmakiola.agendula.domain.TagMatch
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.domain.dueWindowOf
import de.jeanlucmakiola.agendula.domain.testTask
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.ZoneId
import kotlin.time.Instant

/** Every flat filter, migrated to a rule, keeps the tasks the 1.4 filter kept, in every store. */
class SavedFilterMigrationEquivalenceTest {

    private val dayMs = 86_400_000L
    private val todayStart = Instant.fromEpochMilliseconds(1000 * dayMs)
    private val todayEnd = Instant.fromEpochMilliseconds(1001 * dayMs)
    private val clock = RuleClock(todayStart, todayEnd, ZoneId.systemDefault(), DayOfWeek.MONDAY)

    /** The 1.4 filter as its codec read it for one store, and its `matches`. */
    private data class Legacy(
        val due: Set<DueWindow>,
        val listIds: Set<Long>,
        val listsElsewhere: Boolean,
        val tags: Set<String>,
        val tagMatch: TagMatch,
        val minPriority: Priority,
    ) {
        fun matches(task: Task, todayStart: Instant, todayEnd: Instant): Boolean {
            if (task.isClosed) return false
            if (listsElsewhere && listIds.isEmpty()) return false
            if (listIds.isNotEmpty() && task.listId !in listIds) return false
            if (task.priority < minPriority) return false
            if (due.isNotEmpty() && dueWindowOf(task, todayStart, todayEnd) !in due) return false
            return when {
                tags.isEmpty() -> true
                tagMatch == TagMatch.ALL -> task.tags.containsAll(tags)
                else -> task.tags.any { it in tags }
            }
        }

        companion object {
            fun read(refs: List<String>, mode: String, due: Set<DueWindow>, tags: Set<String>, match: TagMatch, priority: Priority) =
                Legacy(
                    due = due,
                    listIds = refs.filter { it.startsWith("$mode:") }.mapNotNull { it.removePrefix("$mode:").toLongOrNull() }.toSet(),
                    listsElsewhere = refs.any { !it.startsWith("$mode:") },
                    tags = tags,
                    tagMatch = match,
                    minPriority = priority,
                )
        }
    }

    private val tasks: List<Task> = buildList {
        val dues = listOf(
            null,
            Instant.fromEpochMilliseconds(999 * dayMs),
            Instant.fromEpochMilliseconds(1000 * dayMs + 1),
            Instant.fromEpochMilliseconds(1003 * dayMs),
        )
        val tagSets = listOf(emptyList(), listOf("a"), listOf("b"), listOf("a", "b"), listOf("A"), listOf("c"))
        for (listId in 1L..3L) for (due in dues) for (tags in tagSets) for (priority in Priority.entries) {
            for (status in listOf(TaskStatus.NEEDS_ACTION, TaskStatus.COMPLETED)) {
                add(testTask(listId = listId, due = due, tags = tags, priority = priority, status = status))
            }
        }
    }

    @Test
    fun `every flat filter matches the same tasks after migration`() {
        val dueSets = (0 until 16).map { bits -> DueWindow.entries.filterIndexed { i, _ -> bits and (1 shl i) != 0 }.toSet() }
        val refSets = listOf(
            emptyList(),
            listOf("OWN:1"),
            listOf("OWN:1", "OWN:2"),
            listOf("EXTERNAL:3"),
            listOf("OWN:2", "EXTERNAL:1"),
            listOf("OWN:x"),
        )
        val tagChoices = listOf(
            emptySet<String>() to TagMatch.ANY,
            emptySet<String>() to TagMatch.ALL,
            setOf("a") to TagMatch.ANY,
            setOf("a") to TagMatch.ALL,
            setOf("a", "b") to TagMatch.ANY,
            setOf("a", "b") to TagMatch.ALL,
        )
        var id = 0L
        var checked = 0
        val mismatches = mutableListOf<String>()
        for (due in dueSets) for (refs in refSets) for ((tags, match) in tagChoices) for (priority in Priority.entries) {
            id++
            val line = legacyLine(
                id = id,
                due = due.joinToString(",") { it.name },
                refs = refs,
                tags = tags.joinToString(","),
                match = match.name,
                priority = priority.name,
            )
            val migrated = SavedFilterCodec.migrate(line)
            for (mode in listOf("OWN", "EXTERNAL")) {
                val legacy = Legacy.read(refs, mode, due, tags, match, priority)
                val now = SavedFilterCodec.decode(migrated, mode).single()
                for (task in tasks) {
                    if (now.matches(task, clock) != legacy.matches(task, todayStart, todayEnd)) {
                        mismatches += "$line in $mode: $task"
                    }
                    checked++
                }
            }
        }
        assertWithMessage("mismatches").that(mismatches.take(5)).isEmpty()
        assertWithMessage("checked").that(checked).isGreaterThan(1_000_000)
    }
}
