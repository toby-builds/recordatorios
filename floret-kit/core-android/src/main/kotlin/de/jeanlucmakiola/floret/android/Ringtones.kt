package de.jeanlucmakiola.floret.android

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.IntentCompat

/**
 * The system's notification-sound picker, with "Silent" and "Default" offered
 * and [current] preselected. Start it for a result and read it with [pickedSound].
 */
fun notificationSoundPickerIntent(current: Uri?, title: String? = null): Intent =
    Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_NOTIFICATION_URI)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        .apply { if (title != null) putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title) }

/** A sound chosen in the picker; a null [uri] is "Silent". */
data class PickedSound(val uri: Uri?)

/** The picker's answer, or null when it was cancelled. */
fun pickedSound(resultCode: Int, data: Intent?): PickedSound? {
    if (resultCode != Activity.RESULT_OK || data == null) return null
    return PickedSound(IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java))
}

/**
 * The display title of the sound at [uri], following a "default sound" uri to
 * the sound it currently stands for; null when it can't be resolved. Reads the
 * media title directly, without the player a `Ringtone` would prepare.
 */
fun Context.ringtoneTitle(uri: Uri): String? = runCatching {
    val actual = if (uri.authority == Settings.AUTHORITY) {
        RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.getDefaultType(uri))
    } else {
        uri
    } ?: return null
    contentResolver.query(actual, arrayOf(MediaStore.MediaColumns.TITLE), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull()
