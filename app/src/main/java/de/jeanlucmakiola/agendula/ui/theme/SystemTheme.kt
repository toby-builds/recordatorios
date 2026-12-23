package de.jeanlucmakiola.agendula.ui.theme

import android.app.Activity
import android.app.UiModeManager
import android.os.Build
import androidx.annotation.StyleRes
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.floret.prefs.ThemeMode
import de.jeanlucmakiola.floret.prefs.isPureBlack

/**
 * Hands the app's theme setting to the system, which draws the launch window
 * and splash before any of the app runs (#119). The system keeps both across
 * launches, so the next start already matches.
 */
object SystemTheme {

    /** The light or dark the app's resources follow, as [UiModeManager.setApplicationNightMode] takes it. */
    fun nightModeOf(mode: ThemeMode): Int = when (mode) {
        ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
        ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
        ThemeMode.DARK, ThemeMode.BLACK -> UiModeManager.MODE_NIGHT_YES
    }

    /** The splash theme whose background is the one the app opens on. */
    @StyleRes
    fun splashThemeOf(mode: ThemeMode, dynamicColor: Boolean): Int = when {
        mode.isPureBlack -> R.style.Theme_Agendula_Black
        dynamicColor -> R.style.Theme_Agendula
        else -> R.style.Theme_Agendula_Fallback
    }

    /**
     * Applies [mode] and [dynamicColor]. A night mode the activity does not
     * have yet recreates it, once; the same one again changes nothing.
     */
    fun apply(activity: Activity, mode: ThemeMode, dynamicColor: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(nightModeOf(mode))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.splashScreen.setSplashScreenTheme(splashThemeOf(mode, dynamicColor))
        }
    }
}
