package de.jeanlucmakiola.floret.glance

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProviders
import androidx.glance.color.colorProviders
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.unit.ColorProvider

/**
 * How a widget's root fills in behind its content. [TINTED] is the softer tone
 * requested for the M3 Expressive pass (calendula#90); [TRANSPARENT] draws no
 * fill at all, so rows must stay in their own opaque [WidgetGroupedRow]
 * container to keep contrast on an arbitrary wallpaper (calendula#292).
 */
enum class WidgetBackground { SOLID, TINTED, TRANSPARENT }

/** The [WidgetBackground] the nearest [WidgetSurface] was given, for a child that adapts to it. */
val LocalWidgetBackground = compositionLocalOf { WidgetBackground.SOLID }

/**
 * Whether the nearest [WidgetSurface] lets the wallpaper show through: a
 * [WidgetBackground.TRANSPARENT] root, or a fill faded below [SeeThroughOpacity].
 * Text that needs contrast backs itself when this is on.
 */
val LocalWidgetSeeThrough = compositionLocalOf { false }

/** The opacity below which a filled [WidgetSurface] counts as see-through. */
const val SeeThroughOpacity = 0.5f

/**
 * An explicit no-fill. A host may reapply a new rendering onto the views of the
 * last one, so a fill that's left out rather than cleared stays on screen.
 */
private val NoFill = ColorProvider(Color.Transparent)

/** Falls back to this radius below API 31, where there's no system widget-corner dimension. */
internal val LegacyWidgetCornerRadius = 20.dp

/**
 * A widget's root container: fills the host, takes the system's rounded corner
 * on API 31+ (a fixed fallback below that), and fills with [background].
 * `appWidgetBackground()` lets the launcher draw its own selection/press
 * affordance behind the widget; it carries no colour of its own, so the fill is
 * layered on top of it here. [opacity] fades a [WidgetBackground.SOLID] or
 * [WidgetBackground.TINTED] fill towards the wallpaper.
 */
@Composable
fun WidgetSurface(
    background: WidgetBackground,
    modifier: GlanceModifier = GlanceModifier,
    opacity: Float = 1f,
    content: @Composable () -> Unit,
) {
    val radius = modifier.appWidgetBackground().let {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            it.cornerRadius(android.R.dimen.system_app_widget_background_radius)
        } else {
            it.cornerRadius(LegacyWidgetCornerRadius)
        }
    }
    val filled = when (background) {
        WidgetBackground.SOLID -> radius.background(GlanceTheme.colors.widgetBackground.withAlpha(opacity))
        WidgetBackground.TINTED -> radius.background(GlanceTheme.colors.secondaryContainer.withAlpha(opacity))
        WidgetBackground.TRANSPARENT -> radius.background(NoFill)
    }
    val seeThrough = background == WidgetBackground.TRANSPARENT || opacity < SeeThroughOpacity
    CompositionLocalProvider(LocalWidgetBackground provides background, LocalWidgetSeeThrough provides seeThrough) {
        Box(modifier = filled.fillMaxSize()) {
            if (background == WidgetBackground.TINTED) {
                GlanceTheme(colors = GlanceTheme.colors.onTint(), content = content)
            } else {
                content()
            }
        }
    }
}

/**
 * This colour at [alpha], resolved per theme like [themedColor]. Resolving drops
 * a Material You resource, so a full-opacity fill keeps the provider as it is.
 */
@Composable
fun ColorProvider.withAlpha(alpha: Float): ColorProvider {
    if (alpha >= 1f) return this
    val (day, night) = dayNightContexts()
    return themedColor(day = getColor(day).copy(alpha = alpha), night = getColor(night).copy(alpha = alpha))
}

/**
 * The scheme with its surface roles moved onto `secondaryContainer`, so text a
 * widget draws in `onSurface` / `onSurfaceVariant` reads in
 * `onSecondaryContainer` on a [WidgetBackground.TINTED] fill. `primaryContainer`
 * shares that fill's tone, so tonal pills take `inversePrimary` to stand out.
 */
private fun ColorProviders.onTint(): ColorProviders = colorProviders(
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = inversePrimary,
    onPrimaryContainer = onPrimaryContainer,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    error = error,
    errorContainer = errorContainer,
    onError = onError,
    onErrorContainer = onErrorContainer,
    background = secondaryContainer,
    onBackground = onSecondaryContainer,
    surface = secondaryContainer,
    onSurface = onSecondaryContainer,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSecondaryContainer,
    outline = outline,
    inverseOnSurface = inverseOnSurface,
    inverseSurface = inverseSurface,
    inversePrimary = inversePrimary,
    widgetBackground = widgetBackground,
)

/**
 * Backs this element with the widget surface colour on a
 * see-through root ([LocalWidgetSeeThrough]), so what it holds stays readable over an
 * arbitrary wallpaper (calendula#292). Clears the backing on a filled root.
 * [horizontalPadding] insets the content on the backing, [filledHorizontalPadding]
 * on a filled root.
 */
@Composable
fun GlanceModifier.wallpaperBacking(
    radius: Dp = 16.dp,
    horizontalPadding: Dp = 0.dp,
    filledHorizontalPadding: Dp = 0.dp,
): GlanceModifier =
    if (LocalWidgetSeeThrough.current) {
        cornerRadius(radius).background(GlanceTheme.colors.widgetBackground).padding(horizontal = horizontalPadding)
    } else {
        cornerRadius(radius).background(NoFill).padding(horizontal = filledHorizontalPadding)
    }
