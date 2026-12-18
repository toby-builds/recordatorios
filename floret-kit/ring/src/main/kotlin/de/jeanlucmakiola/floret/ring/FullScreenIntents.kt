package de.jeanlucmakiola.floret.ring

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Whether a notification's full-screen intent will open its screen. Android
 * 14 made `USE_FULL_SCREEN_INTENT` revocable; before that it was a plain
 * install-time permission, so the answer there is true. Re-read it whenever it
 * matters: the user can revoke it at any time.
 */
fun Context.canUseFullScreenIntent(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    } else {
        true
    }

/** The system page granting this app full-screen notifications, or null below Android 14. */
fun Context.fullScreenIntentSettingsIntent(): Intent? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", packageName, null))
    } else {
        null
    }

/**
 * Open [fullScreenIntentSettingsIntent], falling back to the app-info page on a
 * skin without it. Returns whether either opened.
 */
fun Context.openFullScreenIntentSettings(): Boolean {
    val candidates = listOfNotNull(
        fullScreenIntentSettingsIntent(),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
    )
    return candidates.any { intent ->
        if (this !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.isSuccess
    }
}
