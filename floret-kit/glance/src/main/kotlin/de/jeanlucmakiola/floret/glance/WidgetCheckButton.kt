package de.jeanlucmakiola.floret.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.size
import androidx.glance.unit.ColorProvider

/**
 * A task row's leading "complete" tap target: a round hit area around the check
 * glyph. [checked] fills it with `primary` — the frame a widget shows between
 * the tap and the row going away, since RemoteViews can't animate the change.
 */
@Composable
fun WidgetCheckButton(
    contentDescription: String,
    action: Action,
    tint: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    checked: Boolean = false,
) {
    val filled = if (checked) GlanceModifier.background(GlanceTheme.colors.primary) else GlanceModifier
    Box(
        modifier = modifier
            .size(TargetSize)
            .cornerRadius(TargetSize / 2)
            .then(filled)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(R.drawable.floret_ic_widget_check),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(if (checked) GlanceTheme.colors.onPrimary else tint),
            modifier = GlanceModifier.size(IconSize),
        )
    }
}

private val TargetSize = 28.dp
private val IconSize = 16.dp
