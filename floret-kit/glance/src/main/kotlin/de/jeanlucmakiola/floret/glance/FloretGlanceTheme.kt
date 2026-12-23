package de.jeanlucmakiola.floret.glance

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.color.ColorProviders as GlanceColorProviders
import androidx.glance.color.colorProviders
import androidx.glance.material3.ColorProviders

/**
 * A widget's own light/dark decision, independent of the app's night-resource
 * qualifier: [SYSTEM] follows the device, [LIGHT]/[DARK] pin one regardless.
 * An app's per-widget "Light" / "Dark" override maps straight to these; its
 * "Follow app" option resolves to whichever of the three the app's own theme
 * setting currently means, then passes that resolved value in.
 */
enum class WidgetThemeMode { SYSTEM, LIGHT, DARK }

/**
 * Glance counterpart of [FloretExpressiveTheme][de.jeanlucmakiola.floret.identity.FloretExpressiveTheme]:
 * Material You on API 31+ when [dynamicColor] is on, the app-supplied
 * [lightScheme] / [darkScheme] otherwise. On [WidgetThemeMode.SYSTEM] it draws
 * only from colour-role tokens (`GlanceTheme.colors`), so light/dark follows the
 * system without a redraw; [WidgetThemeMode.LIGHT] / [WidgetThemeMode.DARK] pin
 * one scheme for both themes.
 */
@Composable
fun FloretGlanceTheme(
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    dynamicColor: Boolean,
    mode: WidgetThemeMode,
    content: @Composable () -> Unit,
) {
    val dynamic = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    val colors = when (mode) {
        WidgetThemeMode.SYSTEM -> if (dynamic) GlanceTheme.colors else ColorProviders(light = lightScheme, dark = darkScheme)
        WidgetThemeMode.LIGHT -> if (dynamic) pinnedDynamic(context, night = false) else ColorProviders(lightScheme)
        WidgetThemeMode.DARK -> if (dynamic) pinnedDynamic(context, night = true) else ColorProviders(darkScheme)
    }
    CompositionLocalProvider(LocalWidgetThemeMode provides mode, LocalWidgetDynamicColor provides dynamic) {
        GlanceTheme(colors = colors, content = content)
    }
}

/** The [WidgetThemeMode] the nearest [FloretGlanceTheme] was given. */
val LocalWidgetThemeMode = compositionLocalOf { WidgetThemeMode.SYSTEM }

/** Whether the nearest [FloretGlanceTheme] draws Material You colours. */
val LocalWidgetDynamicColor = compositionLocalOf { false }

/**
 * A colour an app computes per theme (an event colour, say), resolved like the
 * theme around it: a day/night pair on [WidgetThemeMode.SYSTEM], only [day] or
 * only [night] when the widget pins a theme, so it never contradicts the
 * pinned scheme it sits on.
 */
@Composable
fun themedColor(day: Color, night: Color): ColorProvider = when (LocalWidgetThemeMode.current) {
    WidgetThemeMode.SYSTEM -> ColorProvider(day = day, night = night)
    WidgetThemeMode.LIGHT -> ColorProvider(day)
    WidgetThemeMode.DARK -> ColorProvider(night)
}

/**
 * Glance's own Material You roles resolved once in the light or dark theme, so a
 * pinned widget draws the same tones [WidgetThemeMode.SYSTEM] shows in that theme.
 */
@Composable
private fun pinnedDynamic(context: Context, night: Boolean): GlanceColorProviders {
    val colors = GlanceTheme.colors
    return remember(context, night, colors) { colors.resolvedIn(context.withNight(night)) }
}

private fun GlanceColorProviders.resolvedIn(context: Context): GlanceColorProviders {
    fun ColorProvider.fixed() = ColorProvider(getColor(context))
    return colorProviders(
        primary = primary.fixed(),
        onPrimary = onPrimary.fixed(),
        primaryContainer = primaryContainer.fixed(),
        onPrimaryContainer = onPrimaryContainer.fixed(),
        secondary = secondary.fixed(),
        onSecondary = onSecondary.fixed(),
        secondaryContainer = secondaryContainer.fixed(),
        onSecondaryContainer = onSecondaryContainer.fixed(),
        tertiary = tertiary.fixed(),
        onTertiary = onTertiary.fixed(),
        tertiaryContainer = tertiaryContainer.fixed(),
        onTertiaryContainer = onTertiaryContainer.fixed(),
        error = error.fixed(),
        errorContainer = errorContainer.fixed(),
        onError = onError.fixed(),
        onErrorContainer = onErrorContainer.fixed(),
        background = background.fixed(),
        onBackground = onBackground.fixed(),
        surface = surface.fixed(),
        onSurface = onSurface.fixed(),
        surfaceVariant = surfaceVariant.fixed(),
        onSurfaceVariant = onSurfaceVariant.fixed(),
        outline = outline.fixed(),
        inverseOnSurface = inverseOnSurface.fixed(),
        inverseSurface = inverseSurface.fixed(),
        inversePrimary = inversePrimary.fixed(),
        widgetBackground = widgetBackground.fixed(),
    )
}
