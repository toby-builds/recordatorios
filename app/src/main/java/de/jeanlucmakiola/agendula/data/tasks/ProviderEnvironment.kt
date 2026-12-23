package de.jeanlucmakiola.agendula.data.tasks

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The two platform facts [ProviderResolver] needs, behind an interface.
 *
 * Same seam the data source uses, for the same reason: which store a returning
 * user lands on is decided by [ProviderResolver.autoMode], getting it wrong shows
 * them an empty app, and that decision is worth testing on the JVM rather than
 * only on a device. Everything Android-shaped lives here so the logic above stays
 * plain Kotlin.
 */
interface ProviderEnvironment {

    /** The package declaring [authority], or `null` when nothing on the device does. */
    fun packageDeclaring(authority: String): String?

    /** Whether this app currently holds [permission]. */
    fun isGranted(permission: String): Boolean

    /** [packageName]'s own app name, or null when it cannot be read. */
    fun appLabel(packageName: String): String?

    /** Calls [listener] whenever an app is installed, updated or removed, which may change [packageDeclaring]'s answer. */
    fun onPackagesChanged(listener: () -> Unit) {}
}

@Singleton
class AndroidProviderEnvironment @Inject constructor(
    @ApplicationContext private val context: Context,
) : ProviderEnvironment {

    override fun packageDeclaring(authority: String): String? =
        context.packageManager.resolveContentProvider(authority, 0)?.packageName

    override fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    override fun appLabel(packageName: String): String? = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()

    override fun onPackagesChanged(listener: () -> Unit) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = listener()
        }
        // System broadcasts still reach a receiver that is not exported.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
}
