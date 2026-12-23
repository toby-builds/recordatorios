package de.jeanlucmakiola.floret.android

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** Whether [permission] is currently granted to this app. */
fun Context.hasPermission(permission: String): Boolean =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
