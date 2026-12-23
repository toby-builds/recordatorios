package de.jeanlucmakiola.floret.glance

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.size
import androidx.glance.unit.ColorProvider
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A determinate ring, since Glance 1.2's own `CircularProgressIndicator` is
 * indeterminate only — drawn as a bitmap (round-capped arc over its track)
 * rather than a Compose `Shape`, the only way to get a determinate ring into
 * a `RemoteViews` tree. [progress] is clamped to `0f..1f`; [content] (a
 * count or label) is centred over it.
 */
@Composable
fun WidgetProgressRing(
    progress: Float,
    size: Dp,
    trackColor: ColorProvider,
    indicatorColor: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    strokeWidth: Dp = size * STROKE_FRACTION,
    content: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val density = context.resources.displayMetrics.density
    val pixels = min((size.value * density).roundToInt(), MAX_BITMAP_PX)
    val strokePixels = strokeWidth.value * density
    val track = trackColor.getColor(context).toArgb()
    val indicator = indicatorColor.getColor(context).toArgb()
    val bitmap = ringBitmap(pixels, strokePixels, progress.coerceIn(0f, 1f), track, indicator)
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = null,
            modifier = GlanceModifier.size(size),
        )
        content()
    }
}

private fun ringBitmap(pixels: Int, strokePx: Float, progress: Float, trackArgb: Int, indicatorArgb: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val inset = strokePx / 2
    val bounds = RectF(inset, inset, pixels - inset, pixels - inset)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
    }
    paint.color = trackArgb
    canvas.drawOval(bounds, paint)
    if (progress > 0f) {
        paint.color = indicatorArgb
        canvas.drawArc(bounds, START_ANGLE, SWEEP_DEGREES * progress, false, paint)
    }
    return bitmap
}

private const val STROKE_FRACTION = 0.1f
private const val START_ANGLE = -90f
private const val SWEEP_DEGREES = 360f

/** Keeps the bitmap well under the RemoteViews binder transaction limit. */
private const val MAX_BITMAP_PX = 512
