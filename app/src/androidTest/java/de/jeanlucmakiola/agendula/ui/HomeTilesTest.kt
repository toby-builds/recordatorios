package de.jeanlucmakiola.agendula.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertWithMessage
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.ui.lists.BlockActions
import de.jeanlucmakiola.agendula.ui.lists.BlockProgress
import de.jeanlucmakiola.agendula.ui.lists.EditLayoutContent
import de.jeanlucmakiola.agendula.ui.lists.HalfRow
import de.jeanlucmakiola.agendula.ui.lists.ListsUiState
import de.jeanlucmakiola.agendula.ui.lists.Tile
import de.jeanlucmakiola.agendula.ui.theme.AgendulaTheme
import de.jeanlucmakiola.floret.identity.LocalCompactLayout
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Home's tiles hold their text whole and stay equally tall in a row, whatever the density and font scale. */
@RunWith(AndroidJUnit4::class)
class HomeTilesTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private var compact by mutableStateOf(false)
    private var fontScale by mutableStateOf(1f)

    @Test
    fun tilesHoldTheirText() {
        rule.setContent { Tiles() }
        forEachLook { look ->
            tiles().forEach { tile ->
                texts(tile).forEach { text ->
                    val layout = layoutOf(text)
                    val name = "$look: \"${layout.layoutInput.text}\""
                    assertWithMessage("$name fits its own box").that(layout.didOverflowHeight).isFalse()
                    assertWithMessage("$name top").that(text.positionInRoot.y).isAtLeast(tile.positionInRoot.y)
                    assertWithMessage("$name bottom").that(text.positionInRoot.y + layout.size.height)
                        .isAtMost(tile.positionInRoot.y + tile.size.height)
                    assertWithMessage("$name is shown whole").that(text.boundsInRoot.height)
                        .isWithin(1f).of(layout.size.height.toFloat())
                }
            }
        }
    }

    /** The rings keep their size, so their text has to shrink rather than lose the total. */
    @Test
    fun ringsShowTheWholeCount() {
        rule.setContent {
            Looks {
                Column(Modifier.width(360.dp)) {
                    Tile(HERO, BUSY, ACTIONS)
                    HalfRow(listOf(RING, HUGE), BUSY, ACTIONS, Modifier)
                }
            }
        }
        forEachLook { look ->
            listOf(100 to 120, 100 to 120, 1000 to 1200).zip(tiles()).forEach { (count, tile) ->
                val fraction = rule.activity.getString(R.string.progress_fraction_compact, count.first, count.second)
                val layout = texts(tile).map(::layoutOf).single { it.layoutInput.text.text == fraction }
                assertWithMessage("$look: $fraction lines").that(layout.lineCount).isEqualTo(1)
                assertWithMessage("$look: shown of $fraction").that(layout.getLineEnd(0, visibleEnd = true)).isEqualTo(fraction.length)
                assertWithMessage("$look: $fraction overflows").that(layout.didOverflowHeight).isFalse()
            }
        }
    }

    @Test
    fun halfTilesOfARowAreEquallyTall() {
        rule.setContent { Tiles() }
        forEachLook { look ->
            val all = tiles()
            val rows = all.filter { it.size.width < all.maxOf { tile -> tile.size.width } }.groupBy { it.positionInRoot.y }.values
            assertWithMessage("$look rows").that(rows.map { it.size }).containsExactly(2, 2)
            rows.forEach { row ->
                assertWithMessage("$look heights").that(row.map { it.size.height }.distinct()).hasSize(1)
            }
        }
    }

    /** Also with a taller tile beside a shorter one, each laid out on its own by the edit grid. */
    @Test
    fun editedHalfTilesOfARowAreEquallyTall() {
        rule.setContent { Looks { EditLayoutContent(STATE, {}, { _, _ -> }, {}, {}, {}, bottomPadding = 0.dp) } }
        val drag = rule.activity.getString(R.string.block_drag)
        forEachLook { look ->
            val handles = rule.onAllNodesWithContentDescription(drag, useUnmergedTree = true).fetchSemanticsNodes()
            assertWithMessage("$look blocks").that(handles).hasSize(STATE.view.blocks.size)
            val frames = tiles().filter { it.config.getOrNull(SemanticsActions.OnClick)?.label == rule.activity.getString(R.string.block_settings) }
            val rows = frames.groupBy { it.positionInRoot.y }.values.filter { it.size == 2 }
            assertWithMessage("$look rows").that(rows).hasSize(2)
            rows.forEach { row ->
                assertWithMessage("$look heights").that(row.map { it.size.height }.distinct()).hasSize(1)
            }
        }
    }

    @Test
    fun compactTilesAreShorter() {
        rule.setContent { Tiles() }
        val heights = listOf(false, true).map { dense ->
            rule.runOnIdle { compact = dense }
            rule.waitForIdle()
            tiles().map { it.size.height }
        }
        heights[0].zip(heights[1]).forEach { (comfortable, dense) ->
            assertWithMessage("compact height").that(dense).isLessThan(comfortable)
        }
    }

    private fun forEachLook(check: (String) -> Unit) {
        listOf(false, true).forEach { dense ->
            listOf(1f, 1.3f, 2f).forEach { scale ->
                rule.runOnIdle {
                    compact = dense
                    fontScale = scale
                }
                rule.waitForIdle()
                check("compact=$dense, font scale $scale")
            }
        }
    }

    private fun tiles(): List<SemanticsNode> =
        rule.onAllNodes(hasClickAction(), useUnmergedTree = true).fetchSemanticsNodes()

    private fun texts(node: SemanticsNode): List<SemanticsNode> =
        node.children.flatMap { child ->
            (if (child.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null) listOf(child) else emptyList()) + texts(child)
        }

    private fun layoutOf(text: SemanticsNode): TextLayoutResult = rule.runOnIdle {
        buildList { text.config[SemanticsActions.GetTextLayoutResult].action!!(this) }.single()
    }

    @Composable
    private fun Tiles() = Looks {
        Column(Modifier.width(360.dp)) {
            Tile(HERO, STATE, ACTIONS)
            Tile(WIDE, STATE, ACTIONS)
            HalfRow(listOf(OVERDUE, ALL), STATE, ACTIONS, Modifier)
            HalfRow(listOf(RING, UPCOMING), STATE, ACTIONS, Modifier)
        }
    }

    @Composable
    private fun Looks(content: @Composable () -> Unit) {
        AgendulaTheme {
            CompositionLocalProvider(
                LocalCompactLayout provides compact,
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
            ) {
                // Composed afresh, as a new font scale recreates the activity.
                key(compact, fontScale) { content() }
            }
        }
    }

    private companion object {
        val HERO = Block(1, BlockType.PROGRESS, BlockSource.Smart(SmartList.TODAY), BlockWidth.FULL)
        val WIDE = count(2, SmartList.ALL, BlockWidth.FULL)
        val OVERDUE = count(3, SmartList.OVERDUE, BlockWidth.HALF)
        val ALL = count(4, SmartList.ALL, BlockWidth.HALF)
        val RING = Block(5, BlockType.PROGRESS, BlockSource.Smart(SmartList.TODAY), BlockWidth.HALF)
        val HUGE = RING.copy(id = 7)
        val UPCOMING = count(6, SmartList.UPCOMING, BlockWidth.HALF)

        val STATE = ListsUiState.Content(
            view = View(View.HOME_ID, "", ViewIcon.entries.first(), scope = null, blocks = listOf(HERO, WIDE, OVERDUE, ALL, RING, UPCOMING)),
            progress = mapOf(1L to BlockProgress(3, 12), 5L to BlockProgress(0, 0)),
            counts = mapOf(2L to 16, 3L to 0, 4L to 16, 6L to 128),
        )

        val BUSY = STATE.copy(progress = mapOf(1L to BlockProgress(100, 120), 5L to BlockProgress(100, 120), 7L to BlockProgress(1000, 1200)))

        val ACTIONS = BlockActions({ _, _ -> }, {}, {}, {}, {}, {}, {}, { null })

        fun count(id: Long, list: SmartList, width: BlockWidth) =
            Block(id, BlockType.COUNT_TILE, BlockSource.Smart(list), width, options = BlockOptions.CountTile())
    }
}
