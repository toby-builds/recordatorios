package de.jeanlucmakiola.agendula.data.appname

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.ui.navigation.AppShortcuts
import javax.inject.Inject
import javax.inject.Singleton

/** The label the launcher shows for the app (#104). */
enum class LauncherName { AGENDULA, TASKS }

/** The two launcher aliases declared in the manifest. */
enum class LauncherAlias { DEFAULT, TASKS }

/** One component-enable change in an [aliasWritePlan]. */
data class AliasStateChange(val alias: LauncherAlias, val enabled: Boolean)

/**
 * Reads the `TasksNameAlias` enabled state as a [LauncherName]. Only an explicit
 * enable means "Tasks"; never toggled and disabled both mean the manifest default.
 */
fun launcherNameFor(tasksAliasState: Int): LauncherName =
    if (tasksAliasState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
        LauncherName.TASKS
    } else {
        LauncherName.AGENDULA
    }

/**
 * The steps to switch to [target]: enable the target alias first, then disable
 * the other, so the launcher can briefly see two entries but never none.
 */
fun aliasWritePlan(target: LauncherName): List<AliasStateChange> = when (target) {
    LauncherName.TASKS -> listOf(
        AliasStateChange(LauncherAlias.TASKS, enabled = true),
        AliasStateChange(LauncherAlias.DEFAULT, enabled = false),
    )
    LauncherName.AGENDULA -> listOf(
        AliasStateChange(LauncherAlias.DEFAULT, enabled = true),
        AliasStateChange(LauncherAlias.TASKS, enabled = false),
    )
}

/**
 * Switches the launcher label by enabling one of the two `<activity-alias>`
 * components. The component state is the only source of truth; nothing is
 * stored in prefs.
 */
@Singleton
class LauncherNameManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val packageManager: PackageManager get() = context.packageManager

    // The package is the (suffixed) applicationId, the class is namespace-qualified.
    private fun component(alias: LauncherAlias): ComponentName {
        val simpleName = when (alias) {
            LauncherAlias.DEFAULT -> "DefaultNameAlias"
            LauncherAlias.TASKS -> "TasksNameAlias"
        }
        return ComponentName(context.packageName, "$NAMESPACE.$simpleName")
    }

    fun current(): LauncherName =
        launcherNameFor(packageManager.getComponentEnabledSetting(component(LauncherAlias.TASKS)))

    fun set(name: LauncherName) {
        for (change in aliasWritePlan(name)) {
            val state = if (change.enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            packageManager.setComponentEnabledSetting(component(change.alias), state, PackageManager.DONT_KILL_APP)
        }
        // Dynamic shortcuts hang off the launcher activity, which just changed.
        AppShortcuts.publish(context)
    }

    private companion object {
        /** `namespace` in app/build.gradle.kts, not the suffixed applicationId. */
        const val NAMESPACE = "de.jeanlucmakiola.agendula"
    }
}
