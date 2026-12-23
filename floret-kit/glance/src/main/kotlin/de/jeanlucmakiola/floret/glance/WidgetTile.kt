package de.jeanlucmakiola.floret.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.padding
import androidx.glance.unit.ColorProvider

/**
 * A fully-rounded tonal block — the Lists widget's per-list tile and the Week
 * widget's per-day column share this shape. Unlike [WidgetGroupedRow] it is
 * always [de.jeanlucmakiola.floret.components.Position.Alone]-shaped (every
 * tile stands on its own, with its own gap to its neighbours), so it uses a
 * plain `cornerRadius` rather than the position-aware shape drawables.
 */
@Composable
fun WidgetTile(
    color: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    onClick: Action? = null,
    content: @Composable () -> Unit,
) {
    val clickable = if (onClick != null) GlanceModifier.clickable(onClick) else GlanceModifier
    Box(
        modifier = modifier
            .fillMaxHeight()
            .cornerRadius(TileRadius)
            .background(color)
            .then(clickable)
            .padding(TilePadding),
        content = content,
    )
}

private val TileRadius = 16.dp
private val TilePadding = 8.dp
