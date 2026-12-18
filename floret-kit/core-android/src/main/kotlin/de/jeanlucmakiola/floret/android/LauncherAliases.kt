package de.jeanlucmakiola.floret.android

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** One component-enable change in a [launcherAliasWritePlan]. */
data class AliasStateChange<A>(val alias: A, val enabled: Boolean)

/**
 * The alias in effect, given each alias's `getComponentEnabledSetting` state.
 * An explicitly enabled alias other than [default] wins; otherwise the manifest
 * default is in effect. If several are enabled (an interrupted switch), the
 * first in [states] order wins.
 */
fun <A> activeLauncherAlias(states: Map<A, Int>, default: A): A =
    states.entries.firstOrNull { (alias, state) ->
        alias != default && state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }?.key ?: default

/**
 * The ordered steps to make [target] the only enabled alias of [all]: the target
 * is enabled **first**, then every other alias disabled. The calls are not
 * atomic, and this order means a launcher can only ever see an extra entry,
 * never none.
 */
fun <A> launcherAliasWritePlan(target: A, all: Collection<A>): List<AliasStateChange<A>> =
    listOf(AliasStateChange(target, enabled = true)) +
        all.filter { it != target }.map { AliasStateChange(it, enabled = false) }

/**
 * Switches an app's launcher entry between `<activity-alias>` components, one
 * enabled at a time. The component-enabled state is the persisted choice, so
 * [current] reads it straight from [PackageManager].
 *
 * @param namespace the app's namespace (R-class package), not its
 *   `applicationId`: a manifest alias `.Foo` resolves its class against the
 *   namespace, while the package is the (possibly suffixed) applicationId.
 * @param aliases each alias and its class's simple name in the manifest, e.g. `"PlainIconAlias"`.
 * @param default the alias the manifest declares `enabled="true"`.
 */
class LauncherAliasSwitcher<A>(
    private val context: Context,
    private val namespace: String,
    private val aliases: Map<A, String>,
    private val default: A,
) {
    init {
        require(default in aliases) { "default alias missing from aliases" }
    }

    private val packageManager: PackageManager get() = context.packageManager

    private fun component(alias: A): ComponentName =
        ComponentName(context.packageName, "$namespace.${aliases.getValue(alias)}")

    /** The alias in effect. Blocking: a binder round-trip per alias. */
    fun current(): A = activeLauncherAlias(
        aliases.keys.associateWith { packageManager.getComponentEnabledSetting(component(it)) },
        default,
    )

    /** Make [target] the launcher entry. Blocking. */
    fun set(target: A) {
        for (change in launcherAliasWritePlan(target, aliases.keys)) {
            val state = if (change.enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            packageManager.setComponentEnabledSetting(component(change.alias), state, PackageManager.DONT_KILL_APP)
        }
    }
}
