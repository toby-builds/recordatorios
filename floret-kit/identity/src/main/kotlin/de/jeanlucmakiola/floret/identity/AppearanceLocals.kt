package de.jeanlucmakiola.floret.identity

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Whether the app runs in its compact density, provided by [FloretExpressiveTheme].
 * Shared rows and tiles read it through [byDensity] to pack tighter.
 */
val LocalCompactLayout = staticCompositionLocalOf { false }

/**
 * Whether header and top-bar actions sit on expressive shapes rather than being
 * plain icons, provided by [FloretExpressiveTheme]. Read by the components'
 * `ActionButton`.
 */
val LocalShapedActions = staticCompositionLocalOf { false }

/** [comfortable] or [compact], whichever the current [LocalCompactLayout] asks for. */
@Composable
@ReadOnlyComposable
fun <T> byDensity(comfortable: T, compact: T): T =
    if (LocalCompactLayout.current) compact else comfortable

/**
 * The family's density-aware row metrics, each the comfortable value or its
 * compact one per [LocalCompactLayout]. Take these rather than pairing numbers
 * at each call site, so rows of one kind stay the same height across screens.
 */
object FloretDensity {
    /** A list row with a title and maybe a summary: 72dp, 56dp compact. */
    val rowHeight: Dp
        @Composable @ReadOnlyComposable get() = byDensity(72.dp, 56.dp)

    /** A card row that lays out its own content (a task card, a reorderable row): 64dp, 56dp compact. */
    val cardRowHeight: Dp
        @Composable @ReadOnlyComposable get() = byDensity(64.dp, 56.dp)

    /** The vertical inset inside a [cardRowHeight] row: 8dp, 4dp compact. */
    val cardRowInset: Dp
        @Composable @ReadOnlyComposable get() = byDensity(8.dp, 4.dp)

    /** A row nested under a card row (a subtask): 56dp, 48dp compact. */
    val nestedRowHeight: Dp
        @Composable @ReadOnlyComposable get() = byDensity(56.dp, 48.dp)

    /** The vertical inset inside a [nestedRowHeight] row: 6dp, 2dp compact. */
    val nestedRowInset: Dp
        @Composable @ReadOnlyComposable get() = byDensity(6.dp, 2.dp)

    /** A dashboard tile (a count, a small progress ring): 116dp, 88dp compact. */
    val tileHeight: Dp
        @Composable @ReadOnlyComposable get() = byDensity(116.dp, 88.dp)

    /** The gap between tiles side by side and between their rows: 8dp, 6dp compact. */
    val tileGap: Dp
        @Composable @ReadOnlyComposable get() = byDensity(8.dp, 6.dp)
}
