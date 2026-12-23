package de.jeanlucmakiola.floret.glance

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

/** Visual weight of a [WidgetActionButton]. */
enum class WidgetActionStyle { TONAL, FILLED }

/**
 * A widget's title row: the title (clickable to [titleAction], when given),
 * weighted to fill, and a trailing slot for [WidgetActionButton]s. On a
 * [WidgetBackground.TRANSPARENT] root the title gets its own small pill behind
 * it, so it stays legible over an arbitrary wallpaper (calendula#292); on a
 * filled root it sits directly on the surface, as before, [titleInset] in from
 * the start to line it up with the content below. The pill sits flush instead,
 * like the actions on the other side, its own padding insetting the text.
 */
@Composable
fun WidgetHeader(
    title: String,
    modifier: GlanceModifier = GlanceModifier,
    titleAction: Action? = null,
    titleInset: Dp = 0.dp,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val transparentTitle = LocalWidgetSeeThrough.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val clickable = if (titleAction != null) GlanceModifier.clickable(titleAction) else GlanceModifier
        if (transparentTitle) {
            // The pill hugs the title; a spacer takes the rest of the row so it
            // doesn't stretch into a full-width bar.
            Box(
                modifier = clickable
                    .cornerRadius(12.dp)
                    .background(GlanceTheme.colors.widgetBackground)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                HeaderText(title)
            }
            Spacer(GlanceModifier.defaultWeight())
        } else {
            Box(modifier = GlanceModifier.defaultWeight().then(clickable).padding(start = titleInset)) {
                HeaderText(title)
            }
        }
        actions()
    }
}

@Composable
private fun HeaderText(title: String) {
    Text(
        text = title,
        maxLines = 1,
        style = TextStyle(
            color = GlanceTheme.colors.primary,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
        ),
    )
}

/**
 * The standard trailing action of a [WidgetHeader]: a flat pill
 * ([HeaderActionWidth] × [HeaderActionHeight]) that leads without crowding
 * the rows below it. Filled by default; a header with several actions makes
 * the secondary ones [WidgetActionStyle.TONAL], and the filled one is drawn
 * wider so the primary action is the easier target.
 */
@Composable
fun WidgetHeaderAction(
    icon: ImageProvider,
    contentDescription: String,
    action: Action,
    modifier: GlanceModifier = GlanceModifier,
    style: WidgetActionStyle = WidgetActionStyle.FILLED,
) {
    WidgetActionButton(
        icon = icon,
        contentDescription = contentDescription,
        action = action,
        modifier = modifier,
        style = style,
        size = style.headerWidth(),
        height = HeaderActionHeight,
    )
}

/** A [WidgetHeaderAction] that carries a short [text] (a day number, a count) instead of an icon. */
@Composable
fun WidgetHeaderTextAction(
    text: String,
    contentDescription: String,
    action: Action,
    modifier: GlanceModifier = GlanceModifier,
    style: WidgetActionStyle = WidgetActionStyle.FILLED,
) {
    ActionPill(
        style = style,
        width = style.headerWidth(),
        height = HeaderActionHeight,
        action = action,
        modifier = modifier.semantics { this.contentDescription = contentDescription },
    ) {
        Text(
            text = text,
            maxLines = 1,
            style = TextStyle(color = style.content(), fontSize = 14.sp, fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun WidgetActionStyle.container(): ColorProvider = when (this) {
    WidgetActionStyle.TONAL -> GlanceTheme.colors.primaryContainer
    WidgetActionStyle.FILLED -> GlanceTheme.colors.primary
}

@Composable
private fun WidgetActionStyle.content(): ColorProvider = when (this) {
    WidgetActionStyle.TONAL -> GlanceTheme.colors.onPrimaryContainer
    WidgetActionStyle.FILLED -> GlanceTheme.colors.onPrimary
}

/** The standard space between two actions in a [WidgetHeader]'s trailing slot. */
@Composable
fun RowScope.WidgetHeaderActionGap() {
    Spacer(GlanceModifier.width(HeaderActionGap))
}

/** The fixed-size, full-pill container both icon and text actions are drawn in. */
@Composable
private fun ActionPill(
    style: WidgetActionStyle,
    width: Dp,
    height: Dp,
    action: Action,
    modifier: GlanceModifier = GlanceModifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .cornerRadius(height / 2)
            .background(style.container())
            .clickable(action),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private val HeaderActionWidth = 36.dp
private val FilledHeaderActionWidth = 44.dp
private val HeaderActionHeight = 28.dp
private val HeaderActionGap = 4.dp

private fun WidgetActionStyle.headerWidth(): Dp =
    if (this == WidgetActionStyle.FILLED) FilledHeaderActionWidth else HeaderActionWidth

/**
 * A widget's primary tappable action: a [size] × [height] target (a 48dp
 * circle by default) in a full-pill shape, [WidgetActionStyle.TONAL]
 * (`primaryContainer`) by default or [WidgetActionStyle.FILLED] (`primary`)
 * for the one action a widget wants to lead with. With [label] it widens into
 * an extended pill ("+ New task") for a widget wide enough to carry one;
 * without it, it stays [size] wide. A header that only has room to spare
 * above a short list can pass a shorter [height] than [size] — a flatter pill
 * rather than a full circle — to stay out of the rows' way.
 */
@Composable
fun WidgetActionButton(
    icon: ImageProvider,
    contentDescription: String,
    action: Action,
    modifier: GlanceModifier = GlanceModifier,
    style: WidgetActionStyle = WidgetActionStyle.TONAL,
    label: String? = null,
    size: Dp = 48.dp,
    height: Dp = size,
) {
    val container = style.container()
    val content = style.content()
    val iconSize = height * 0.65f
    if (label == null) {
        ActionPill(style = style, width = size, height = height, action = action, modifier = modifier) {
            ActionIcon(icon, contentDescription, content, iconSize = iconSize)
        }
    } else {
        Row(
            modifier = modifier
                .height(height)
                .cornerRadius(height / 2)
                .background(container)
                .clickable(action)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionIcon(icon, contentDescription, content, iconSize = iconSize)
            Spacer(GlanceModifier.width(8.dp))
            Text(
                text = label,
                maxLines = 1,
                style = TextStyle(color = content, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
        }
    }
}

@Composable
private fun ActionIcon(icon: ImageProvider, contentDescription: String, tint: ColorProvider, iconSize: Dp) {
    Image(
        provider = icon,
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(tint),
        modifier = GlanceModifier.size(iconSize),
    )
}
