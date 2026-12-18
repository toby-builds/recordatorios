package de.jeanlucmakiola.floret.prefs

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Light/dark override. [SYSTEM] follows the device setting; [BLACK] is dark
 * with pure-black surfaces (the AMOLED option).
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK, BLACK }

/** Resolve to a concrete dark flag; [SYSTEM] defers to [systemDark]. */
fun ThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.BLACK -> true
}

/** Whether the theme should draw pure-black surfaces; only [ThemeMode.BLACK] does. */
val ThemeMode.isPureBlack: Boolean get() = this == ThemeMode.BLACK

/** How tightly rows and tiles pack; [COMPACT] trades breathing room for more on screen. */
enum class LayoutDensity { COMFORTABLE, COMPACT }

/** How header and top-bar actions are drawn: plain [ICONS], or icons on expressive [SHAPES]. */
enum class ActionStyle { ICONS, SHAPES }

/** The appearance choices every app in the family has. */
data class Appearance(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val density: LayoutDensity = LayoutDensity.COMFORTABLE,
    val actionStyle: ActionStyle = ActionStyle.ICONS,
    /** Takes the movement out of the app, as the system's "Remove animations" does; that setting applies regardless. */
    val reduceMotion: Boolean = false,
)

/**
 * The family's shared appearance preferences. The key names are fixed at the
 * values Calendula and Agendula already write — changing one is a data migration.
 */
object AppearancePrefs {
    val themeMode: Pref<ThemeMode> = enumPref("theme_mode", ThemeMode.SYSTEM)
    val dynamicColor: Pref<Boolean> = booleanPref("dynamic_color", true)
    val density: Pref<LayoutDensity> = enumPref("layout_density", LayoutDensity.COMFORTABLE)
    val actionStyle: Pref<ActionStyle> = enumPref("action_style", ActionStyle.ICONS)
    val reduceMotion: Pref<Boolean> = booleanPref("reduce_motion", false)
}

/** Every appearance choice as one distinct-until-changed stream. */
fun PrefStore.appearance(): Flow<Appearance> = data
    .map {
        Appearance(
            themeMode = AppearancePrefs.themeMode.read(it),
            dynamicColor = AppearancePrefs.dynamicColor.read(it),
            density = AppearancePrefs.density.read(it),
            actionStyle = AppearancePrefs.actionStyle.read(it),
            reduceMotion = AppearancePrefs.reduceMotion.read(it),
        )
    }
    .distinctUntilChanged()
