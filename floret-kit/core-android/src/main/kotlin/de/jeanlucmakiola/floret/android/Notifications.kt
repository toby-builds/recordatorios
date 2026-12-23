package de.jeanlucmakiola.floret.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * The system screen for this app's notifications, or for one channel when
 * [channelId] is given — where the user picks its sound, vibration and pop-up.
 */
fun Context.notificationSettingsIntent(channelId: String? = null): Intent {
    val action = if (channelId == null) {
        Settings.ACTION_APP_NOTIFICATION_SETTINGS
    } else {
        Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
    }
    return Intent(action)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .apply { if (channelId != null) putExtra(Settings.EXTRA_CHANNEL_ID, channelId) }
}

/**
 * Open [notificationSettingsIntent], stepping back to the app's notification
 * list and then its app-info page when a skin refuses the narrower screen.
 * Returns whether any of them opened.
 */
fun Context.openNotificationSettings(channelId: String? = null): Boolean {
    val candidates = listOfNotNull(
        channelId?.let { notificationSettingsIntent(it) },
        notificationSettingsIntent(),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
    )
    val fromActivity = findActivity() != null
    return candidates.any { intent ->
        if (!fromActivity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }.isSuccess
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
