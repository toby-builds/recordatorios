package de.jeanlucmakiola.agendula.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.floret.identity.FloretExpressiveTheme
import de.jeanlucmakiola.floret.prefs.ActionStyle
import de.jeanlucmakiola.floret.prefs.LayoutDensity
import de.jeanlucmakiola.floret.prefs.isDark
import de.jeanlucmakiola.floret.prefs.isPureBlack

/**
 * Agendula's theme: the family's [FloretExpressiveTheme] machinery (dynamic
 * colour on API 31+, system light/dark, the standard motion scheme) fed with
 * Agendula's own identity — its seed-derived fallback schemes
 * ([AgendulaLightFallback] / [AgendulaDarkFallback]) and [AgendulaTypography].
 * The mechanics live in floret-kit; the look stays here.
 */
@Composable
fun AgendulaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    compactLayout: Boolean = false,
    shapedActions: Boolean = false,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    FloretExpressiveTheme(
        lightScheme = AgendulaLightFallback,
        darkScheme = AgendulaDarkFallback,
        darkTheme = darkTheme,
        dynamicColor = dynamicColor,
        pureBlack = pureBlack,
        typography = AgendulaTypography,
        compactLayout = compactLayout,
        shapedActions = shapedActions,
        reduceMotion = reduceMotion,
        content = content,
    )
}

/** [AgendulaTheme] as the stored [settings] ask for it: theme mode, colours, density, buttons and motion. */
@Composable
fun AgendulaTheme(settings: Settings, content: @Composable () -> Unit) = AgendulaTheme(
    darkTheme = settings.themeMode.isDark(isSystemInDarkTheme()),
    // The palette is the app's own: wallpaper colours would replace it.
    dynamicColor = false,
    pureBlack = settings.themeMode.isPureBlack,
    compactLayout = settings.density == LayoutDensity.COMPACT,
    shapedActions = settings.actionStyle == ActionStyle.SHAPES,
    reduceMotion = settings.reduceMotion,
    content = content,
)
