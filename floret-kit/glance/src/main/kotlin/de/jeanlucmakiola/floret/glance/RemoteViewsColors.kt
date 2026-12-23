package de.jeanlucmakiola.floret.glance

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.os.Build
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.color.ColorProviders
import androidx.glance.unit.ColorProvider

/**
 * A colour for a view a widget draws as plain [RemoteViews] (embedded through
 * `AndroidRemoteViews`), resolved like the Glance theme around it.
 */
sealed interface RemoteColor {
    /** A colour resource with its own night variant: the host resolves it, so it follows palette and light/dark changes. */
    data class Resource(@ColorRes val resId: Int) : RemoteColor

    /** A light/dark pair; equal when the widget pins one theme. */
    data class DayNight(@ColorInt val day: Int, @ColorInt val night: Int) : RemoteColor
}

/** The theme roles [remoteColor] hands to plain RemoteViews. */
enum class WidgetColorRole(@ColorRes internal val resId: Int) {
    ON_SURFACE(R.color.floret_widget_on_surface),
    ON_SURFACE_VARIANT(R.color.floret_widget_on_surface_variant),
    PRIMARY(R.color.floret_widget_primary),
    ON_PRIMARY(R.color.floret_widget_on_primary),
    ON_SECONDARY_CONTAINER(R.color.floret_widget_on_secondary_container),
    SURFACE_VARIANT(R.color.floret_widget_surface_variant),
    WIDGET_BACKGROUND(R.color.floret_widget_widget_background),
}

/**
 * [role] as the nearest [FloretGlanceTheme] and [WidgetSurface] draw it: the
 * system palette's resource when the theme follows Material You and the device,
 * else the theme's own light/dark pair. Text roles on a [WidgetBackground.TINTED]
 * surface move to `onSecondaryContainer`, as `GlanceTheme.colors` does there.
 */
@Composable
fun remoteColor(role: WidgetColorRole): RemoteColor {
    val tinted = LocalWidgetBackground.current == WidgetBackground.TINTED
    val resolved = if (tinted && (role == WidgetColorRole.ON_SURFACE || role == WidgetColorRole.ON_SURFACE_VARIANT)) {
        WidgetColorRole.ON_SECONDARY_CONTAINER
    } else {
        role
    }
    val mode = LocalWidgetThemeMode.current
    if (mode == WidgetThemeMode.SYSTEM && LocalWidgetDynamicColor.current && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return RemoteColor.Resource(resolved.resId)
    }
    val provider = GlanceTheme.colors.provider(resolved)
    val contexts = dayNightContexts()
    return when (mode) {
        WidgetThemeMode.SYSTEM -> RemoteColor.DayNight(
            day = provider.getColor(contexts.first).toArgb(),
            night = provider.getColor(contexts.second).toArgb(),
        )
        WidgetThemeMode.LIGHT -> provider.getColor(contexts.first).toArgb().let { RemoteColor.DayNight(it, it) }
        WidgetThemeMode.DARK -> provider.getColor(contexts.second).toArgb().let { RemoteColor.DayNight(it, it) }
    }
}

/** An app-computed [day]/[night] colour (an event colour, say) for plain RemoteViews, pinned like [themedColor]. */
fun WidgetThemeMode.remoteColor(day: Color, night: Color): RemoteColor.DayNight = when (this) {
    WidgetThemeMode.SYSTEM -> RemoteColor.DayNight(day.toArgb(), night.toArgb())
    WidgetThemeMode.LIGHT -> RemoteColor.DayNight(day.toArgb(), day.toArgb())
    WidgetThemeMode.DARK -> RemoteColor.DayNight(night.toArgb(), night.toArgb())
}

/** Sets [viewId]'s text colour to [color]. */
fun RemoteViews.setTextColor(context: Context, viewId: Int, color: RemoteColor) {
    when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> setTextColor(viewId, color.current(context))
        color is RemoteColor.Resource -> setColorStateList(viewId, "setTextColor", color.resId)
        color is RemoteColor.DayNight -> setColorInt(viewId, "setTextColor", color.day, color.night)
    }
}

/**
 * Tints [viewId]'s image with [color]. Always the tint list from API 31 on, so a
 * host reapplying a new rendering over the last never stacks a filter on a tint.
 */
fun RemoteViews.setImageTint(context: Context, viewId: Int, color: RemoteColor) {
    when {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> setInt(viewId, "setColorFilter", color.current(context))
        color is RemoteColor.Resource -> setColorStateList(viewId, "setImageTintList", color.resId)
        color is RemoteColor.DayNight -> setColorStateList(
            viewId,
            "setImageTintList",
            ColorStateList.valueOf(color.day),
            ColorStateList.valueOf(color.night),
        )
    }
}

private fun RemoteColor.current(context: Context): Int = when (this) {
    is RemoteColor.Resource -> context.getColor(resId)
    is RemoteColor.DayNight -> if (context.isNight()) night else day
}

private fun Context.isNight(): Boolean =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

@Composable
internal fun dayNightContexts(): Pair<Context, Context> {
    val context = LocalContext.current
    return remember(context) { context.withNight(false) to context.withNight(true) }
}

internal fun Context.withNight(night: Boolean): Context {
    val config = Configuration(resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }
    return createConfigurationContext(config)
}

private fun ColorProviders.provider(role: WidgetColorRole): ColorProvider = when (role) {
    WidgetColorRole.ON_SURFACE -> onSurface
    WidgetColorRole.ON_SURFACE_VARIANT -> onSurfaceVariant
    WidgetColorRole.PRIMARY -> primary
    WidgetColorRole.ON_PRIMARY -> onPrimary
    WidgetColorRole.ON_SECONDARY_CONTAINER -> onSecondaryContainer
    WidgetColorRole.SURFACE_VARIANT -> surfaceVariant
    WidgetColorRole.WIDGET_BACKGROUND -> widgetBackground
}
