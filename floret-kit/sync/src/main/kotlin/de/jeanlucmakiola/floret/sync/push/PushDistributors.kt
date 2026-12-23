package de.jeanlucmakiola.floret.sync.push

import android.content.Context
import android.content.pm.PackageManager
import de.jeanlucmakiola.floret.accounts.PushDistributor
import de.jeanlucmakiola.floret.sync.SyncSettings
import kotlinx.coroutines.flow.first
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.ResolvedDistributor

/**
 * Which UnifiedPush distributor delivers our pushes, and whether push is on. The
 * connector keeps the choice; the on/off switch lives in [SyncSettings].
 */
class PushDistributors(
    private val context: Context,
    private val settings: SyncSettings,
) {

    /** The distributor apps installed right now. */
    fun installed(): List<PushDistributor> =
        UnifiedPush.getDistributors(context)
            .filter { it != context.packageName }
            .map { PushDistributor(it, labelOf(it)) }
            .sortedBy { it.label.lowercase() }

    /**
     * The distributor to register with, or null when push is off or none is
     * usable. With no choice saved, a default or sole distributor is adopted.
     */
    suspend fun toUse(): String? {
        if (!settings.pushEnabled.first()) return null
        UnifiedPush.getSavedDistributor(context)?.let { return it }
        return when (val resolved = UnifiedPush.resolveDefaultDistributor(context)) {
            is ResolvedDistributor.Found -> resolved.packageName
                .takeIf { it != context.packageName }
                ?.also { UnifiedPush.saveDistributor(context, it) }
            ResolvedDistributor.ToSelect, ResolvedDistributor.NoneAvailable -> null
        }
    }

    /** The saved choice, without resolving a default. For display. */
    fun saved(): String? = UnifiedPush.getSavedDistributor(context)

    suspend fun select(packageName: String) {
        UnifiedPush.saveDistributor(context, packageName)
        settings.setPushEnabled(true)
    }

    /** Turns push off. Every registration with the distributor goes with it. */
    suspend fun disable() {
        settings.setPushEnabled(false)
        UnifiedPush.removeDistributor(context)
    }

    /**
     * Unregisters one instance without losing the user's choice, which the
     * connector drops along with its last instance.
     */
    fun unregister(instance: String) {
        val chosen = UnifiedPush.getSavedDistributor(context)
        UnifiedPush.unregister(context, instance)
        if (chosen != null && UnifiedPush.getSavedDistributor(context) == null) {
            UnifiedPush.saveDistributor(context, chosen)
        }
    }

    fun labelOf(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
}
