package de.jeanlucmakiola.agendula.data.prefs

import androidx.datastore.preferences.core.preferencesOf
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.DueWindow
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskSort
import de.jeanlucmakiola.agendula.domain.TaskSortOrder
import de.jeanlucmakiola.agendula.domain.TileColor
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.replaced
import de.jeanlucmakiola.agendula.domain.reordered
import de.jeanlucmakiola.agendula.domain.without
import de.jeanlucmakiola.agendula.domain.resized
import de.jeanlucmakiola.agendula.domain.withBlock
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

class ViewCodecTest {

    private val rule = Rule.AllOf(
        listOf(
            Rule.AnyOf(listOf(Rule.InList(setOf(2L), setOf("EXTERNAL:7")), Rule.HasTag("next, action|(x)"))),
            Rule.Not(Rule.Due(DueSpec.Window(DueWindow.NO_DATE))),
            Rule.MinPriority(Priority.HIGH),
            Rule.Due(DueSpec.NextDays(7)),
            Rule.Start(DueSpec.Dated),
        ),
    )

    private val everyBlock = listOf(
        Block(1, BlockType.PROGRESS, BlockSource.Smart(SmartList.TODAY), BlockWidth.HALF, options = BlockOptions.Progress(wave = false, title = "Mine | today; a=b")),
        Block(2, BlockType.COUNT_TILE, BlockSource.List(9), BlockWidth.HALF, ignoreScope = true, options = BlockOptions.CountTile("Tile", TileColor.TERTIARY, ViewIcon.BOLT)),
        Block(3, BlockType.COUNT_TILE, BlockSource.Tag("größe,x"), BlockWidth.FULL),
        Block(4, BlockType.PREVIEW, BlockSource.Filter(12), options = BlockOptions.Preview(count = 10, showAll = false, inlineDone = true, title = "Next; up=1")),
        Block(5, BlockType.LISTS, options = BlockOptions.Lists(accounts = setOf("me@example.org", "a,b;c"), counts = false)),
        Block(6, BlockType.TAGS),
        Block(7, BlockType.FILTERS),
        Block(8, BlockType.SECTION_HEADING, options = BlockOptions.SectionHeading("Work = 100%")),
        Block(9, BlockType.WEEK_STRIP, ignoreScope = true, options = BlockOptions.WeekStrip("This week")),
        Block(10, BlockType.RECENTLY_COMPLETED, options = BlockOptions.RecentlyCompleted(5, title = "Done")),
        Block(11, BlockType.TASK_LIST, BlockSource.Rules(rule), options = BlockOptions.TaskList(TaskSort(TaskSortOrder.TITLE, reversed = true), showCompleted = false, inlineDone = false)),
    )

    private val views = listOf(
        View.home(),
        View(id = 2, name = "Work | stuff\nmore", icon = ViewIcon.WORK, scope = rule, blocks = everyBlock, quickAdd = false),
        View(id = 3, name = "Empty", icon = ViewIcon.STAR, scope = Rule.Everything, blocks = emptyList()),
    )

    @Test
    fun `an edited layout is stored with its new blocks, widths and options`() {
        val raw = ViewCodec.encode(views, "OWN")
        val work = views[1]
        val edited = work.copy(
            blocks = work.blocks
                .withBlock(BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING))
                .resized(2, BlockWidth.FULL)
                .without(6)
                .reordered(listOf(10, 1))
                .let { blocks ->
                    val preview = blocks.last { it.type == BlockType.PREVIEW }
                    blocks.replaced(preview.copy(ignoreScope = true, options = BlockOptions.Preview(count = 5, inlineDone = true, title = "Soon")))
                },
        )
        val stored = ViewCodec.decode(ViewCodec.upsert(raw, edited, "OWN"), "OWN").first { it.id == work.id }
        assertThat(stored).isEqualTo(edited)
        assertThat(stored.problems).isEmpty()
        assertThat(stored.blocks.first().id).isEqualTo(10L)
    }

    @Test
    fun `views round-trip with every block, source and option`() {
        val raw = ViewCodec.encode(views, "OWN")
        assertThat(raw.lines().first()).isEqualTo("v2")
        assertThat(ViewCodec.decode(raw, "OWN")).isEqualTo(views)
    }

    @Test
    fun `default options round-trip for every type`() {
        val blocks = BlockType.entries.mapIndexed { i, type ->
            Block(i + 1L, type, if (type.takesSource) BlockSource.Smart(SmartList.ALL) else null, type.widths.first())
        }.let { it.filterNot { b -> b.type == BlockType.TASK_LIST } + it.single { b -> b.type == BlockType.TASK_LIST } }
        val view = View(1, "x", ViewIcon.HOME, null, blocks)
        assertThat(ViewCodec.decode(ViewCodec.encode(listOf(view), "OWN"), "OWN")).containsExactly(view)
    }

    @Test
    fun `another store's lists read as theirs only, and survive a rewrite there`() {
        val raw = ViewCodec.encode(views, "OWN")
        val external = ViewCodec.decode(raw, "EXTERNAL")
        assertThat(external[1].blocks.single { it.id == 2L }.source).isEqualTo(BlockSource.ListElsewhere("OWN:9"))
        val scope = external[1].scope as Rule.AllOf
        assertThat((scope.children[0] as Rule.AnyOf).children[0]).isEqualTo(Rule.InList(setOf(7L), setOf("OWN:2")))
        assertThat(ViewCodec.decode(ViewCodec.encode(external, "EXTERNAL"), "OWN")).isEqualTo(views)
    }

    @Test
    fun `an empty title reads as none`() {
        val raw = "v1\nview|1|x|HOME|1|\nblock|1|PROGRESS|FULL|0|smart:TODAY|wave=1;title=\nblock|2|COUNT_TILE|HALF|0|smart:ALL|title=+"
        val blocks = ViewCodec.decode(raw, "OWN").single().blocks
        assertThat(blocks.map { it.options }).containsExactly(BlockOptions.Progress(), BlockOptions.CountTile()).inOrder()
    }

    @Test
    fun `rules are stored in the saved filters' grammar`() {
        val view = View(5, "x", ViewIcon.HOME, Rule.AllOf(listOf(Rule.HasTag("a b"), Rule.InList(setOf(3L)))), emptyList())
        assertThat(ViewCodec.encode(listOf(view), "OWN").lines()[1]).isEqualTo("view|5|x|HOME|1|and(tag(a+b),list(OWN%3A3))")
    }

    @Test
    fun `an account without a name and a list id that isn't one survive`() {
        val view = View(1, "x", ViewIcon.HOME, null, listOf(Block(1, BlockType.LISTS, options = BlockOptions.Lists(accounts = setOf("")))))
        assertThat(ViewCodec.decode(ViewCodec.encode(listOf(view), "OWN"), "OWN")).containsExactly(view)
        val odd = ViewCodec.decode("v1\nview|1|x|HOME|1|\nblock|4|COUNT_TILE|HALF|0|list:OWN%3Aabc|", "OWN").single()
        assertThat(odd.blocks.single().source).isEqualTo(BlockSource.ListElsewhere("OWN:abc"))
    }

    @Test
    fun `a rule reads back exactly as written, with no saved-filter pruning`() {
        val scopes = listOf(
            Rule.InList(emptySet()),
            Rule.AllOf(listOf(Rule.InList(emptySet()), Rule.HasTag("x"))),
            Rule.AllOf(listOf(Rule.InList(emptySet()), Rule.InList(emptySet(), setOf("EXTERNAL:7")))),
            Rule.InList(setOf(3L), setOf("OWN:abc")),
        )
        scopes.forEachIndexed { i, scope ->
            val view = View(i + 1L, "x", ViewIcon.HOME, scope, listOf(Block(1, BlockType.TASK_LIST, BlockSource.Rules(scope))))
            assertThat(ViewCodec.decode(ViewCodec.encode(listOf(view), "OWN"), "OWN")).containsExactly(view)
        }
    }

    @Test
    fun `nothing stored, or another version, reads as no views`() {
        assertThat(ViewCodec.decode(null, "OWN")).isEmpty()
        assertThat(ViewCodec.decode("", "OWN")).isEmpty()
        assertThat(ViewCodec.decode("v3\nview|1|x|HOME|1|", "OWN")).isEmpty()
        assertThat(ViewCodec.decode("view|1|x|HOME|1|", "OWN")).isEmpty()
    }

    @Test
    fun `lines that don't read are skipped, with their blocks`() {
        val raw = listOf(
            "v1",
            "view|1|Home|HOME|1|",
            "block|1|TAGS|FULL|0||",
            "block|2|NOPE|FULL|0||",
            "block|3|PREVIEW|FULL|0|smart:NOPE|",
            "block|4|PREVIEW|FULL|0|rules:and(|",
            "block|x|FILTERS|FULL|0||",
            "garbage",
            "block|5|FILTERS|FULL|0||",
            "view|x|Broken|HOME|1|",
            "block|6|TAGS|FULL|0||",
            "view|2|Odd|NOPE|0|and(",
            "view|3|Fine|NOPE|0|",
            "block|7|COUNT_TILE|WIDE|0|smart:ALL|count=x;color=PINK",
            "block|8|PREVIEW|HALF|0|smart:UPCOMING|count=4;showAll=0",
            "block|9|LISTS|FULL|0|smart:ALL|",
            "view|1|Again|HOME|1|",
        ).joinToString("\n")
        val decoded = ViewCodec.decode(raw, "OWN")
        assertThat(decoded.map { it.id }).containsExactly(1L, 3L).inOrder()
        assertThat(decoded[0].blocks.map { it.id }).containsExactly(1L, 5L).inOrder()
        val fine = decoded[1]
        assertThat(fine.icon).isEqualTo(ViewIcon.HOME)
        assertThat(fine.quickAdd).isFalse()
        // An unknown width or value falls back; a block with a source its type doesn't take drops out.
        assertThat(fine.blocks).containsExactly(
            Block(7, BlockType.COUNT_TILE, BlockSource.Smart(SmartList.ALL), BlockWidth.HALF),
            Block(8, BlockType.PREVIEW, BlockSource.Smart(SmartList.UPCOMING), options = BlockOptions.Preview(showAll = false)),
        ).inOrder()
    }

    @Test
    fun `the migration stores Home once, and only when there are no views`() = runBlocking {
        assertThat(ViewsMigration.shouldMigrate(preferencesOf())).isTrue()
        val migrated = ViewsMigration.migrate(preferencesOf())
        assertThat(ViewCodec.decode(migrated[ViewsMigration.KEY], "OWN")).containsExactly(View.home())
        assertThat(ViewsMigration.shouldMigrate(migrated)).isFalse()
        assertThat(ViewsMigration.migrate(preferencesOf())).isEqualTo(migrated)

        val stored = preferencesOf(ViewsMigration.KEY to ViewCodec.encode(views.drop(1), "OWN"))
        assertThat(ViewsMigration.shouldMigrate(stored)).isFalse()
    }
    @Test
    fun `a view is written in its place, or after the others`() {
        val raw = ViewCodec.encode(views, "OWN")
        val renamed = views[1].copy(name = "Job", scope = null)
        val replaced = ViewCodec.upsert(raw, renamed, "OWN")
        assertThat(ViewCodec.decode(replaced, "OWN")).containsExactly(views[0], renamed, views[2]).inOrder()

        val added = View(9, "New", ViewIcon.STAR, null, View.home().blocks)
        assertThat(ViewCodec.decode(ViewCodec.upsert(raw, added, "OWN"), "OWN").map { it.id })
            .containsExactly(1L, 2L, 3L, 9L).inOrder()
        assertThat(ViewCodec.decode(ViewCodec.upsert(null, added, "OWN"), "OWN")).containsExactly(added)
    }

    @Test
    fun `writing a view keeps the lines that don't read`() {
        val raw = listOf(
            "v1",
            "garbage",
            "view|1|Home|HOME|1|",
            "block|1|TAGS|FULL|0||",
            "block|2|NOPE|FULL|0||",
            "view|x|Broken|HOME|1|",
            "block|6|TAGS|FULL|0||",
            "view|3|Fine|STAR|1|",
        ).joinToString("\n")
        val home = ViewCodec.decode(raw, "OWN").first().copy(name = "Mine")
        val written = ViewCodec.upsert(raw, home, "OWN")
        assertThat(written.lines()).containsExactly(
            "v2",
            "garbage",
            "view|1|Mine|HOME|1|",
            "block|1|TAGS|FULL|0||",
            "block|2|NOPE|FULL|0||",
            "view|x|Broken|HOME|1|",
            "block|6|TAGS|FULL|0||",
            "view|3|Fine|STAR|1|",
        ).inOrder()
        assertThat(ViewCodec.remove(written, 3).lines()).doesNotContain("view|3|Fine|STAR|1|")
        assertThat(ViewCodec.remove(written, 3).lines()).contains("view|x|Broken|HOME|1|")
    }

    @Test
    fun `views reorder by id, those not named keeping their slot`() {
        val raw = ViewCodec.encode(views + View(4, "Four", ViewIcon.BOLT, null, emptyList()), "OWN")
        val reordered = ViewCodec.reorder(raw, listOf(1L, 4L, 2L))
        assertThat(ViewCodec.decode(reordered, "OWN").map { it.id }).containsExactly(1L, 4L, 3L, 2L).inOrder()
        assertThat(ViewCodec.decode(reordered, "OWN").single { it.id == 2L }).isEqualTo(views[1])
    }

    @Test
    fun `another version's layout is never written over`() {
        val newer = "v3\nview|1|x|HOME|1|"
        val view = View(5, "x", ViewIcon.HOME, null, emptyList())
        assertThat(ViewCodec.upsert(newer, view, "OWN")).isEqualTo(newer)
        assertThat(ViewCodec.remove(newer, 1)).isEqualTo(newer)
        assertThat(ViewCodec.reorder(newer, listOf(1L))).isEqualTo(newer)
    }

    @Test
    fun `a 1_5 layout reads unchanged and is written back as v2`() {
        val old = "v1\nview|2|x|HOME|1|and(due(TODAY),range(next,7))\nblock|1|TASK_LIST|FULL|0|smart:ALL|sort=PRIORITY;completed=1;inlineDone=1"
        val view = ViewCodec.decode(old, "OWN").single()
        assertThat(view.scope).isEqualTo(Rule.AllOf(listOf(Rule.Due(DueSpec.Window(DueWindow.TODAY)), Rule.Due(DueSpec.NextDays(7)))))
        assertThat((view.blocks.single().options as BlockOptions.TaskList).sort).isEqualTo(TaskSort(TaskSortOrder.PRIORITY))
        val rewritten = ViewCodec.upsert(old, view.copy(name = "y"), "OWN")
        assertThat(rewritten.lines().first()).isEqualTo("v2")
        assertThat(ViewCodec.decode(rewritten, "OWN").single()).isEqualTo(view.copy(name = "y"))
    }

    @Test
    fun `a block sort stores its direction`() {
        val block = Block(1, BlockType.TASK_LIST, BlockSource.Smart(SmartList.ALL), options = BlockOptions.TaskList(TaskSort(TaskSortOrder.START, reversed = true)))
        val raw = ViewCodec.encode(listOf(View(1, "x", ViewIcon.HOME, null, listOf(block))), "OWN")
        assertThat(raw.lines().last()).contains("sort=START:R")
    }
}
