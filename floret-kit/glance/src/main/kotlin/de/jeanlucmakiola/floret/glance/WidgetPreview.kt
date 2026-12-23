package de.jeanlucmakiola.floret.glance

import android.os.Build
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import kotlinx.coroutines.CancellationException

/**
 * [color] with a rounded hole cut into it, [inset] in from the sides, through
 * which whatever the window draws behind the app shows: the wallpaper, in an
 * activity themed with `windowShowWallpaper`. For a widget config screen, so a
 * transparent widget previews against the real home screen.
 */
@Composable
fun WallpaperWindow(
    color: Color,
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    cornerRadius: Dp = 28.dp,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
            .drawBehind {
                drawRect(color)
                val side = inset.toPx()
                drawRoundRect(
                    color = Color.Black,
                    topLeft = Offset(side, 0f),
                    size = Size(size.width - side * 2, size.height),
                    cornerRadius = CornerRadius(cornerRadius.toPx()),
                    blendMode = BlendMode.Clear,
                )
            }
            .padding(horizontal = inset),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * A Glance [content] composition rendered to RemoteViews and inflated here, so
 * a config screen previews the real widget rather than a copy of it. Laid out
 * at the widget's own [size], shrunk only to fit [maxSize]'s width so its text
 * reads as it does on the home screen, and cropped below [maxSize]'s height,
 * keeping the top and closing the cut with the widget's own corner radius. A picture, not a
 * control: touches stop here. [placeholder] shows until the first render and
 * [failure] if it can't render; [keys] re-render it when they change.
 *
 * Below Android 12, RemoteViews applies a lazy list only inside a real widget
 * host, so [content] should draw lists as plain columns here.
 */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@Composable
fun GlanceWidgetPreview(
    size: DpSize,
    maxSize: DpSize,
    vararg keys: Any?,
    modifier: Modifier = Modifier,
    placeholder: @Composable () -> Unit = {},
    failure: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(size, *keys) {
        try {
            views = GlanceRemoteViews().compose(context, size) { content() }.remoteViews
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = views == null
        }
    }
    val scale = minOf(1f, maxSize.width / size.width)
    val corner = widgetCornerRadius() * scale
    Box(
        modifier = modifier
            .size(size.width * scale, minOf(size.height * scale, maxSize.height))
            .clip(RoundedCornerShape(corner)),
        contentAlignment = Alignment.Center,
    ) {
        val current = views
        when {
            current != null -> AndroidView(
                factory = { FrameLayout(it) },
                update = { frame ->
                    frame.removeAllViews()
                    frame.addView(current.apply(frame.context, frame))
                },
                modifier = Modifier
                    .wrapContentSize(Alignment.TopCenter, unbounded = true)
                    .requiredSize(size)
                    .graphicsLayer(scaleX = scale, scaleY = scale, transformOrigin = TransformOrigin(0.5f, 0f))
                    .clearAndSetSemantics {}
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    },
            )
            failed -> failure()
            else -> placeholder()
        }
    }
}

/** The corner [WidgetSurface] draws: the system widget radius on API 31+, its fallback below. */
@Composable
private fun widgetCornerRadius(): Dp =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dimensionResource(android.R.dimen.system_app_widget_background_radius)
    } else {
        LegacyWidgetCornerRadius
    }
