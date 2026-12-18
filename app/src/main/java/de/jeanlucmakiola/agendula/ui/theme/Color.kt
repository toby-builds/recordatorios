package de.jeanlucmakiola.agendula.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Seed color anchoring the entire palette. A warm mauve — sibling to
 * Calendula's cool slate ([0xFF5C6B7A]) and deliberately distinct from
 * HouseHoldKeaper's sage. Evokes the marigold florets a Calendula head is
 * made of, kept muted to match the family's restrained aesthetic.
 *
 * Placeholder until branding lands; refine alongside the launcher icon.
 */
val AgendulaSeed: Color = Color(0xFF7A5C6B)

/**
 * Fallback light scheme for devices without dynamic color (API < 31) or when
 * the user disables it. Dynamic color (API 31+) is the real path; these are a
 * hand-picked approximation of the tonal palette generated from [AgendulaSeed].
 */
val AgendulaLightFallback = lightColorScheme(
    // Los colores medidos en el vídeo de la app vieja: cabecera azul grisácea,
    // tarjetas casi blancas sobre fondo gris claro.
    primary = Color(0xFF86A4C4),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6F2),
    onPrimaryContainer = Color(0xFF1C2026),
    secondary = Color(0xFF9CB9D7),
    onSecondary = Color(0xFF1C2026),
    background = Color(0xFFEFF0F5),
    onBackground = Color(0xFF1C2026),
    surface = Color(0xFFF9FAFD),
    onSurface = Color(0xFF1C2026),
    surfaceVariant = Color(0xFFE7ECF3),
    onSurfaceVariant = Color(0xFF5C6B7A),
    outline = Color(0xFFD8E0EA),
    error = Color(0xFFB0555C),
    onError = Color(0xFFFFFFFF),
)

val AgendulaDarkFallback = darkColorScheme(
    primary = Color(0xFFA9C2DC),
    onPrimary = Color(0xFF12181F),
    primaryContainer = Color(0xFF33465C),
    onPrimaryContainer = Color(0xFFDCE6F2),
    secondary = Color(0xFF9CB9D7),
    onSecondary = Color(0xFF12181F),
    background = Color(0xFF12161B),
    onBackground = Color(0xFFE8EDF3),
    surface = Color(0xFF1A1F26),
    onSurface = Color(0xFFE8EDF3),
    surfaceVariant = Color(0xFF262D36),
    onSurfaceVariant = Color(0xFFAEBBC9),
    outline = Color(0xFF3A444F),
    error = Color(0xFFD98A8F),
    onError = Color(0xFF2A1214),
)

/** The cream widget of the app this one replaces: #F3EAE0 with #BE5F58 as its accent. */
val WidgetCreamLight = lightColorScheme(
    primary = Color(0xFFBE5F58),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFFBE9159),
    onSecondary = Color(0xFF1A1206),
    background = Color(0xFFF3EAE0),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFF3EAE0),
    onSurface = Color(0xFF000000),
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = Color(0xFF6B6660),
)

/** The same cream at night, so the widget keeps its paper feel instead of turning black. */
val WidgetCreamDark = darkColorScheme(
    primary = Color(0xFFBE5F58),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFFBE9159),
    onSecondary = Color(0xFF1A1206),
    background = Color(0xFF241E19),
    onBackground = Color(0xFFF3EAE0),
    surface = Color(0xFF241E19),
    onSurface = Color(0xFFF3EAE0),
    surfaceVariant = Color(0xFF3A322B),
    onSurfaceVariant = Color(0xFFC9C0B6),
)
