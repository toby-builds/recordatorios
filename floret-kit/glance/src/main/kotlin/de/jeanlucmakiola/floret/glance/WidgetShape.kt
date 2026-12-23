package de.jeanlucmakiola.floret.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.size
import androidx.glance.unit.ColorProvider

/**
 * M3 Expressive shapes for widgets. RemoteViews can't clip to an arbitrary
 * outline, so each is a tinted vector drawn behind the content instead.
 */
enum class WidgetShape(internal val drawable: Int) {
    COOKIE(R.drawable.floret_widget_shape_cookie),
    SUNNY(R.drawable.floret_widget_shape_sunny),
}

/** A [size] square filled with [shape] in [color], with [content] centred on top. */
@Composable
fun WidgetShapedBox(
    shape: WidgetShape,
    color: ColorProvider,
    size: Dp,
    modifier: GlanceModifier = GlanceModifier,
    onClick: Action? = null,
    content: @Composable () -> Unit = {},
) {
    val clickable = if (onClick != null) GlanceModifier.clickable(onClick) else GlanceModifier
    Box(modifier = modifier.size(size).then(clickable), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(shape.drawable),
            contentDescription = null,
            colorFilter = ColorFilter.tint(color),
            modifier = GlanceModifier.size(size),
        )
        content()
    }
}

/** A [shape]-backed icon button — a widget's hero action, louder than a pill. */
@Composable
fun WidgetShapedIconButton(
    shape: WidgetShape,
    icon: ImageProvider,
    contentDescription: String,
    action: Action,
    color: ColorProvider,
    iconTint: ColorProvider,
    size: Dp,
    modifier: GlanceModifier = GlanceModifier,
) {
    WidgetShapedBox(shape = shape, color = color, size = size, modifier = modifier, onClick = action) {
        Image(
            provider = icon,
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(iconTint),
            modifier = GlanceModifier.size(size * 0.42f),
        )
    }
}
