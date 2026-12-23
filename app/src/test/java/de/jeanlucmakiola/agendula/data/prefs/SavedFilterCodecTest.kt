package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.preferences.core.preferencesOf
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.FilterCriteria
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.TagMatch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class SavedFilterCodecTest {

    @Test
    fun `the stored line stays byte for byte, and its rule reads back through the rule codec`() {
        val rule = Rule.AllOf(
            listOf(
                Rule.AnyOf(listOf(Rule.InList(setOf(4L, 2L), setOf("EXTERNAL:7")), Rule.HasTag("a b,c"))),
                Rule.Not(Rule.Due(DueSpec.Window(DueWindow.NO_DATE))),
                Rule.MinPriority(Priority.HIGH),
                Rule.Due(DueSpec.ThisWeek),
                Rule.Due(DueSpec.NextDays(7)),
            ),
        )
        val text = "and(or(list(OWN%3A2,OWN%3A4,EXTERNAL%3A7),tag(a+b%2Cc)),not(due(NO_DATE)),prio(HIGH),range(week),range(next,7))"
        assertThat(SavedFilterCodec.upsert(null, SavedFilter(3, "Work | x", rule), "OWN")).isEqualTo("v2|3|Work+%7C+x|$text")
        assertThat(RuleCodec.encode(rule, "OWN")).isEqualTo(text)
        assertThat(RuleCodec.decode(text, "OWN")).isEqualTo(rule)
        // The rule codec prunes nothing; the saved filter drops an empty top-level list condition itself.
        assertThat(RuleCodec.decode("list()", "OWN")).isEqualTo(Rule.InList(emptySet()))
        assertThat(SavedFilterCodec.decode("v2|1|x|list()", "OWN").single().rule).isEqualTo(Rule.Everything)
        // A ref of this store that names no id is kept as it is.
        assertThat(RuleCodec.decode("list(OWN%3Aabc,OWN%3A3)", "OWN")).isEqualTo(Rule.InList(setOf(3L), setOf("OWN:abc")))
    }

    private val criteria = FilterCriteria(
        due = setOf(DueWindow.TODAY, DueWindow.OVERDUE),
        listIds = setOf(4L, 9L),
        tags = setOf("a,b", "größe", "x|y", "f(x)"),
        tagMatch = TagMatch.ALL,
        minPriority = Priority.MEDIUM,
    )
    private val filter = SavedFilter(id = 3, name = "Work | today, 100% (v2|x)", criteria = criteria)

    private fun SavedFilter.flat(): FilterCriteria = criteria!!

    @Test
    fun `a filter round-trips, separators and all`() {
        val raw = SavedFilterCodec.upsert(null, filter, "OWN")
        assertThat(raw).startsWith("v2|3|")
        assertThat(SavedFilterCodec.decode(raw, "OWN")).containsExactly(filter)
    }

    @Test
    fun `a nested rule round-trips`() {
        val rule = Rule.AllOf(
            listOf(
                Rule.AnyOf(listOf(Rule.InList(setOf(2L), setOf("EXTERNAL:7")), Rule.HasTag("next action"))),
                Rule.Not(Rule.AnyOf(listOf(Rule.HasTag("someday"), Rule.Due(DueSpec.Window(DueWindow.NO_DATE))))),
                Rule.Not(Rule.Not(Rule.MinPriority(Priority.LOW))),
                Rule.AnyOf(
                    listOf(
                        Rule.Due(DueSpec.ThisWeek),
                        Rule.Due(DueSpec.ThisMonth),
                        Rule.Due(DueSpec.NextDays(0)),
                        Rule.Due(DueSpec.NextDays(14)),
                    ),
                ),
                Rule.AnyOf(emptyList()),
                Rule.AllOf(emptyList()),
            ),
        )
        val nested = SavedFilter(id = 5, name = "GTD", rule = rule)
        val raw = SavedFilterCodec.upsert(null, nested, "OWN")
        assertThat(SavedFilterCodec.decode(raw, "OWN")).containsExactly(nested)
        assertThat(nested.criteria).isNull()
    }

    @Test
    fun `a filter of everything round-trips`() {
        val all = SavedFilter(id = 1, name = "All")
        assertThat(SavedFilterCodec.decode(SavedFilterCodec.upsert(null, all, "OWN"), "OWN")).containsExactly(all)
    }

    @Test
    fun `upsert replaces by id and keeps the order`() {
        val first = filter.copy(id = 1, name = "one")
        var raw = SavedFilterCodec.upsert(null, first, "OWN")
        raw = SavedFilterCodec.upsert(raw, filter, "OWN")
        raw = SavedFilterCodec.upsert(raw, first.copy(name = "renamed"), "OWN")
        assertThat(SavedFilterCodec.decode(raw, "OWN").map { it.name }).containsExactly("renamed", filter.name).inOrder()
    }

    @Test
    fun `list ids belong to their store`() {
        val raw = SavedFilterCodec.upsert(null, filter, "OWN")
        val elsewhere = SavedFilterCodec.decode(raw, "EXTERNAL").single().flat()
        assertThat(elsewhere.listIds).isEmpty()
        assertThat(elsewhere.listsElsewhere).containsExactly("OWN:4", "OWN:9")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().flat().listsElsewhere).isEmpty()
    }

    @Test
    fun `choosing any list in one store drops the other store's lists`() {
        var raw = SavedFilterCodec.upsert(null, filter, "OWN")
        val external = SavedFilterCodec.decode(raw, "EXTERNAL").single()
        raw = SavedFilterCodec.upsert(raw, external.edit { it.copy(listIds = emptySet(), listsElsewhere = emptySet()) }, "EXTERNAL")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().flat().anyList).isTrue()
    }

    @Test
    fun `unticking the last list here keeps the other store's lists`() {
        var raw = SavedFilterCodec.upsert(null, filter, "OWN")
        var external = SavedFilterCodec.decode(raw, "EXTERNAL").single()
        raw = SavedFilterCodec.upsert(raw, external.edit { it.copy(listIds = setOf(1L)) }, "EXTERNAL")
        external = SavedFilterCodec.decode(raw, "EXTERNAL").single()
        assertThat(external.flat().listsElsewhere).isNotEmpty()
        raw = SavedFilterCodec.upsert(raw, external.edit { it.copy(listIds = emptySet()) }, "EXTERNAL")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().flat().listIds).containsExactly(4L, 9L)
        assertThat(SavedFilterCodec.decode(raw, "EXTERNAL").single().flat().anyList).isFalse()
    }

    @Test
    fun `saving untouched in the other store keeps the lists`() {
        var raw = SavedFilterCodec.upsert(null, filter, "OWN")
        val elsewhere = SavedFilterCodec.decode(raw, "EXTERNAL").single()
        raw = SavedFilterCodec.upsert(raw, elsewhere.copy(name = "renamed"), "EXTERNAL")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().flat().listIds).containsExactly(4L, 9L)
    }

    @Test
    fun `editing in one store keeps the other store's lists`() {
        var raw = SavedFilterCodec.upsert(null, filter, "OWN")
        val external = SavedFilterCodec.decode(raw, "EXTERNAL").single()
        raw = SavedFilterCodec.upsert(raw, external.edit { it.copy(listIds = setOf(1L)) }, "EXTERNAL")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().flat().listIds).containsExactly(4L, 9L)
        assertThat(SavedFilterCodec.decode(raw, "EXTERNAL").single().flat().listIds).containsExactly(1L)
    }

    @Test
    fun `remove drops only that filter`() {
        var raw = SavedFilterCodec.upsert(null, filter.copy(id = 1), "OWN")
        raw = SavedFilterCodec.upsert(raw, filter, "OWN")
        assertThat(SavedFilterCodec.decode(SavedFilterCodec.remove(raw, 1), "OWN").map { it.id }).containsExactly(3L)
    }

    @Test
    fun `saving keeps no other store's list pruned meanwhile`() {
        val both = SavedFilter(1, "f", FilterCriteria(listIds = setOf(1L), listsElsewhere = setOf("EXTERNAL:5", "EXTERNAL:6")))
        var raw = SavedFilterCodec.upsert(null, both, "OWN")
        val loaded = SavedFilterCodec.decode(raw, "OWN").single()
        raw = SavedFilterCodec.withoutLists(raw, "EXTERNAL") { it == 5L }
        raw = SavedFilterCodec.upsert(raw, loaded.copy(name = "renamed"), "OWN")
        assertThat(SavedFilterCodec.decode(raw, "OWN").single().criteria!!.listsElsewhere).containsExactly("EXTERNAL:6")
    }

    @Test
    fun `flat and v2 lines are told apart per line`() {
        val raw = legacyLine(id = 7, refs = listOf("OWN:2")) + "\n" + SavedFilterCodec.upsert(null, filter, "OWN")
        assertThat(SavedFilterCodec.decode(raw, "OWN").map { it.id }).containsExactly(7L, 3L).inOrder()
        assertThat(SavedFilterCodec.decode(raw, "OWN").first().criteria!!.listIds).containsExactly(2L)
        assertThat(SavedFilterCodec.decode(SavedFilterCodec.remove(raw, 7), "OWN").map { it.id }).containsExactly(3L)
        val renamed = SavedFilterCodec.upsert(raw, SavedFilter(7, "renamed", FilterCriteria(listIds = setOf(2L))), "OWN")
        assertThat(renamed.lines().first()).startsWith("v2|7|renamed|")
    }

    @Test
    fun `broken lines are skipped`() {
        val raw = "nonsense\n" + SavedFilterCodec.upsert(null, filter, "OWN") +
            "\n7|short\n8|bad%zz||||ANY|NONE\nv2|9|x|and(\nv2|10|x|what(1)\nv2|11|x|and()trailing\nv2|12|x|range(next,-1)"
        assertThat(SavedFilterCodec.decode(raw, "OWN")).containsExactly(filter)
    }

    @Test
    fun `a flat line reads as the same filter`() {
        val raw = legacyLine(
            id = 3,
            name = "Work+%7C+today",
            due = "OVERDUE,TODAY",
            refs = listOf("OWN:4", "OWN:9", "EXTERNAL:2"),
            tags = "a%2Cb,gr%C3%B6%C3%9Fe",
            match = "ALL",
            priority = "MEDIUM",
        )
        val migrated = SavedFilterCodec.migrate(raw)
        val own = SavedFilterCodec.decode(migrated, "OWN").single()
        assertThat(own.name).isEqualTo("Work | today")
        assertThat(own.flat()).isEqualTo(
            FilterCriteria(
                due = setOf(DueWindow.OVERDUE, DueWindow.TODAY),
                listIds = setOf(4L, 9L),
                listsElsewhere = setOf("EXTERNAL:2"),
                tags = setOf("a,b", "größe"),
                tagMatch = TagMatch.ALL,
                minPriority = Priority.MEDIUM,
            ),
        )
        assertThat(SavedFilterCodec.decode(migrated, "EXTERNAL").single().flat().listIds).containsExactly(2L)
    }

    @Test
    fun `migration rewrites flat lines once and reads the same`() {
        val raw = listOf(
            legacyLine(id = 1, due = "UPCOMING", refs = listOf("OWN:1", "EXTERNAL:5"), tags = "x", match = "ANY"),
            SavedFilterCodec.upsert(null, filter, "OWN"),
            "garbage",
            legacyLine(id = 2, refs = listOf("OWN:nope")),
        ).joinToString("\n")
        assertThat(SavedFilterCodec.needsMigration(raw)).isTrue()
        val migrated = SavedFilterCodec.migrate(raw)
        assertThat(SavedFilterCodec.needsMigration(migrated)).isFalse()
        for (mode in listOf("OWN", "EXTERNAL")) {
            assertThat(SavedFilterCodec.decode(migrated, mode)).isEqualTo(SavedFilterCodec.decode(raw, mode))
        }
        assertThat(migrated.lines()).hasSize(3)
        assertThat(migrated.lines().all { it.startsWith("v2|") }).isTrue()
        assertThat(SavedFilterCodec.migrate(migrated)).isEqualTo(migrated)
        val upcomingX = FilterCriteria(due = setOf(DueWindow.UPCOMING), tags = setOf("x"))
        assertThat(SavedFilterCodec.decode(migrated, "OWN").map { it.criteria }).containsExactly(
            upcomingX.copy(listIds = setOf(1L), listsElsewhere = setOf("EXTERNAL:5")),
            criteria,
            FilterCriteria(),
        ).inOrder()
        assertThat(SavedFilterCodec.decode(migrated, "EXTERNAL").map { it.criteria }).containsExactly(
            upcomingX.copy(listIds = setOf(5L), listsElsewhere = setOf("OWN:1")),
            criteria.copy(listIds = emptySet(), listsElsewhere = setOf("OWN:4", "OWN:9")),
            FilterCriteria(listsElsewhere = setOf("OWN:nope")),
        ).inOrder()
        // An unreadable list of this store reads as no list condition, as it did before.
        assertThat(SavedFilterCodec.decode(migrated, "OWN").single { it.id == 2L }.rule).isEqualTo(Rule.Everything)
    }

    @Test
    fun `the datastore migration rewrites the key in place and is idempotent`() = runBlocking<Unit> {
        val raw = legacyLine(id = 1, refs = listOf("OWN:1")) + "\n" + SavedFilterCodec.upsert(null, filter, "OWN")
        val prefs = preferencesOf(SavedFilterMigration.KEY to raw)
        assertThat(SavedFilterMigration.shouldMigrate(prefs)).isTrue()
        val once = SavedFilterMigration.migrate(prefs)
        assertThat(once[SavedFilterMigration.KEY]!!.lines().all { it.startsWith("v2|") }).isTrue()
        assertThat(once.asMap().keys).containsExactly(SavedFilterMigration.KEY)
        assertThat(SavedFilterMigration.shouldMigrate(once)).isFalse()
        val twice = SavedFilterMigration.migrate(once)
        assertThat(twice).isEqualTo(once)
        assertThat(SavedFilterCodec.decode(twice[SavedFilterMigration.KEY], "OWN"))
            .isEqualTo(SavedFilterCodec.decode(raw, "OWN"))
        assertThat(SavedFilterMigration.shouldMigrate(preferencesOf())).isFalse()
    }

    @Test
    fun `dropping lists prunes them from every filter`() {
        val nested = SavedFilter(
            id = 5,
            name = "n",
            rule = Rule.AnyOf(listOf(Rule.InList(setOf(1L)), Rule.Not(Rule.InList(setOf(1L, 2L))))),
        )
        val raw = SavedFilterCodec.upsert(null, nested, "OWN") + "\n" + SavedFilterCodec.migrate(legacyLine(id = 6, refs = listOf("OWN:1", "OWN:3")))
        val pruned = SavedFilterCodec.decode(SavedFilterCodec.withoutLists(raw, "OWN") { it == 1L }, "OWN")
        assertThat(pruned[0].rule).isEqualTo(Rule.AnyOf(listOf(Rule.InList(emptySet()), Rule.Not(Rule.InList(setOf(2L))))))
        assertThat(pruned[1].flat().listIds).containsExactly(3L)
        assertThat(SavedFilterCodec.withoutLists(raw, "OWN") { it == 99L }).isEqualTo(raw)
    }

    @Test
    fun `start conditions round-trip through the rule codec`() {
        val rules = mapOf(
            Rule.Start(DueSpec.Window(DueWindow.OVERDUE)) to "start(OVERDUE)",
            Rule.Start(DueSpec.Dated) to "start(DATED)",
            Rule.Start(DueSpec.ThisWeek) to "start(week)",
            Rule.Start(DueSpec.ThisMonth) to "start(month)",
            Rule.Start(DueSpec.NextDays(7)) to "start(next,7)",
            Rule.Due(DueSpec.Dated) to "due(DATED)",
            Rule.Not(Rule.Start(DueSpec.Window(DueWindow.NO_DATE))) to "not(start(NO_DATE))",
        )
        for ((rule, text) in rules) {
            assertThat(RuleCodec.encode(rule, "OWN")).isEqualTo(text)
            assertThat(RuleCodec.decode(text, "OWN")).isEqualTo(rule)
        }
        assertThat(runCatching { RuleCodec.decode("start()", "OWN") }.isFailure).isTrue()
        assertThat(runCatching { RuleCodec.decode("start(BOGUS)", "OWN") }.isFailure).isTrue()
    }

    @Test
    fun `the planned-tasks filter round-trips, and a 1_5 line still reads the same`() {
        val planned = SavedFilter(4, "Planned", Rule.AllOf(listOf(Rule.Start(DueSpec.Dated))))
        val raw = SavedFilterCodec.upsert(null, planned, "OWN")
        assertThat(raw).isEqualTo("v2|4|Planned|and(start(DATED))")
        assertThat(SavedFilterCodec.decode(raw, "OWN")).containsExactly(planned)
        assertThat(SavedFilterCodec.needsMigration(raw)).isFalse()

        val old = "v2|1|Soon|and(or(due(OVERDUE),due(TODAY)),list(OWN%3A3))"
        assertThat(SavedFilterCodec.decode(old, "OWN").single().rule).isEqualTo(
            Rule.AllOf(listOf(Rule.AnyOf(listOf(Rule.Due(DueSpec.Window(DueWindow.OVERDUE)), Rule.Due(DueSpec.Window(DueWindow.TODAY)))), Rule.InList(setOf(3L)))),
        )
        assertThat(SavedFilterCodec.upsert(old, SavedFilterCodec.decode(old, "OWN").single(), "OWN")).isEqualTo(old)
    }

    @Test
    fun `a start condition keeps the flat form`() {
        val criteria = FilterCriteria(start = setOf(DueSpec.Dated, DueSpec.Window(DueWindow.TODAY)), listIds = setOf(2L))
        assertThat(FilterCriteria.of(criteria.toRule())).isEqualTo(criteria)
        assertThat(FilterCriteria.of(Rule.Start(DueSpec.ThisWeek))).isNull()
    }

    private fun SavedFilter.edit(transform: (FilterCriteria) -> FilterCriteria) =
        SavedFilter(id, name, transform(criteria!!))
}

/** A line as 1.4 and earlier wrote it. */
internal fun legacyLine(
    id: Long,
    name: String = "f",
    due: String = "",
    refs: List<String> = emptyList(),
    tags: String = "",
    match: String = "ANY",
    priority: String = "NONE",
): String = listOf(id.toString(), name, due, refs.joinToString(","), tags, match, priority).joinToString("|")
