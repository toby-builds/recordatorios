package de.jeanlucmakiola.floret.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.unit.ColorProvider
import de.jeanlucmakiola.floret.components.Position

/**
 * The Glance counterpart of `components`' `GroupedSurface`: a tonal container
 * whose corners come from [position], so a run of rows reads as one rounded
 * card. Glance's `cornerRadius` modifier takes one radius for the whole shape —
 * no per-corner overload — so the asymmetric shapes are four tinted drawables
 * (`floret_widget_row_*`) rather than a computed
 * [androidx.compose.ui.graphics.Shape]. There is no press-morph here (Glance has
 * no interaction source); the radii match
 * [de.jeanlucmakiola.floret.components.groupedShape]'s resting values.
 *
 * [color] defaults to `surfaceVariant` — the nearest tonal-card role Glance's
 * `ColorProviders` exposes (no `surfaceContainerHigh` there). On a [WidgetBackground.TRANSPARENT]
 * root this container is what keeps the row's text readable over an arbitrary
 * wallpaper (calendula#292): every row stays opaque regardless of the surface.
 * [gapBelow] false drops the 2dp gap under a top or middle row and squares the
 * inner corners, so a run of rows reads as one solid card.
 */
@Composable
fun WidgetGroupedRow(
    position: Position,
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = GlanceTheme.colors.surfaceVariant,
    gapBelow: Boolean = true,
    content: @Composable () -> Unit,
) {
    val shape = when (position) {
        Position.Alone -> R.drawable.floret_widget_row_alone
        Position.Top -> if (gapBelow) R.drawable.floret_widget_row_top else R.drawable.floret_widget_row_top_joined
        Position.Middle -> if (gapBelow) R.drawable.floret_widget_row_middle else R.drawable.floret_widget_row_middle_joined
        Position.Bottom -> if (gapBelow) R.drawable.floret_widget_row_bottom else R.drawable.floret_widget_row_bottom_joined
    }
    val gap = if (gapBelow && (position == Position.Top || position == Position.Middle)) 2.dp else 0.dp
    // The gap has to live on a Box with no background of its own: Android draws a
    // View's background to its full bounds regardless of that View's own padding
    // (padding only insets children), so putting both modifiers on one Box left
    // the tinted shape covering the gap and rows touching.
    Box(modifier = modifier.fillMaxWidth().padding(bottom = gap)) {
        Box(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(ImageProvider(shape), colorFilter = ColorFilter.tint(color)),
        ) {
            content()
        }
    }
}
