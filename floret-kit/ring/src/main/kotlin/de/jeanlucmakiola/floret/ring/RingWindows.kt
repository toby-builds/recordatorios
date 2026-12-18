package de.jeanlucmakiola.floret.ring

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.view.WindowManager

/**
 * Shows this activity over the lock screen, turns the display on, and keeps it
 * on for the window's life — scoped to the window, so unlike a wake lock it
 * cannot outlive the ring. Call from `onCreate`.
 */
fun Activity.showOverLockScreen() {
    setShowWhenLocked(true)
    setTurnScreenOn(true)
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}

/**
 * `startForeground` as a ring service: typed `systemExempted` from Android 14,
 * which is Android's own guidance for an app holding an exact-alarm permission
 * that continues an alarm in the background. The service must declare
 * `foregroundServiceType="systemExempted"` and the app hold
 * `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` plus `SCHEDULE_EXACT_ALARM` or
 * `USE_EXACT_ALARM`.
 */
fun Service.startRingForeground(id: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
    } else {
        startForeground(id, notification)
    }
}

/** Whether a call is going on, read from the audio mode, which needs no phone permission. */
fun Context.isInCall(): Boolean =
    when (getSystemService(AudioManager::class.java).mode) {
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE -> true
        else -> false
    }
