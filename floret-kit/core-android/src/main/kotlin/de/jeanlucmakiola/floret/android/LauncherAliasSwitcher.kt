package de.jeanlucmakiola.floret.android

import android.app.Activity
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.edit
import androidx.core.content.getSystemService
import java.util.concurrent.atomic.AtomicInteger

/**
 * Switches an app's launcher entry by enabling exactly one `<activity-alias>`.
 * The component-enabled state is the persisted choice; the enabled aliases are
 * read with one launcher query, so a set of hundreds stays cheap.
 *
 * Disabling the alias a task was started from closes that task. So while the
 * app is on screen a switch either waits until the user leaves ([setWhenAway],
 * [onUserLeft]) or reopens the app through the new alias in a task of its own
 * first ([switchAndReopen], [hold] + [reopenWithHeld]). The app reports its
 * visibility through [onActivityStarted]/[onActivityStopped], and calls
 * [finishHeldSwitch] from the activity the reopen starts.
 *
 * Keep one instance per app: it counts the visible activities. Every launcher
 * activity under the namespace is taken for one of the set's aliases. Every
 * method but [onActivityStarted]/[onActivityStopped] is blocking.
 *
 * @param namespace the app's namespace (R-class package), not its
 *   `applicationId`: a manifest alias `.Foo` resolves its class against the
 *   namespace, while the package is the (possibly suffixed) applicationId.
 * @param afterSet runs after every [set], including those made on leaving or
 *   finishing a held switch, e.g. to re-publish dynamic shortcuts.
 */
class LauncherAliasSwitcher<E> internal constructor(
    private val aliases: LauncherAliasSet<E>,
    private val namespace: String,
    private val components: Components,
    pendingStore: Store,
    heldStore: Store,
    private val afterSet: () -> Unit,
) {
    constructor(
        context: Context,
        namespace: String,
        aliases: LauncherAliasSet<E>,
        prefsName: String = "launcher",
        afterSet: () -> Unit = {},
    ) : this(
        aliases,
        namespace,
        AndroidComponents(context.applicationContext, namespace),
        PrefsStore(context.applicationContext, prefsName, PENDING_KEY),
        PrefsStore(context.applicationContext, prefsName, HELD_KEY),
        afterSet,
    )

    /** A persisted string value. */
    interface Store {
        fun read(): String?
        fun write(value: String?)
    }

    /** The launcher components, by class name under the namespace. */
    internal interface Components {
        fun enabled(): List<String>
        fun setState(className: String, state: Int)

        /** Starts the app through [className] in a task of its own. */
        fun launch(className: String)
    }

    private val deferred = WaitingLauncherEntry(aliases, pendingStore)

    /** Switched to only through [reopenWithHeld], from a flow's explicit closing step. */
    private val held = WaitingLauncherEntry(aliases, heldStore)

    private val visibleActivities = AtomicInteger(0)

    private val visible: Boolean get() = visibleActivities.get() > 0

    fun onActivityStarted() {
        visibleActivities.incrementAndGet()
    }

    fun onActivityStopped() {
        visibleActivities.decrementAndGet()
    }

    /** What the launcher shows, or will once a waiting or held switch is made. */
    fun current(): E = deferred.pending ?: held.pending ?: shown()

    /** What the launcher shows now. */
    fun shown(): E = aliases.shownBy(components.enabled())

    /** Switch to [entry] now, dropping any waiting or held one. Closes a task started from the old alias. */
    @Synchronized
    fun set(entry: E) = setAlias(aliases.className(entry))

    private fun setAlias(target: String) {
        deferred.clear()
        held.clear()
        val enabled = components.enabled()
        if (enabled != listOf(target)) switch(target, enabled)
        afterSet()
    }

    /** Like [set], but while the app is on screen the switch waits for [onUserLeft]. */
    @Synchronized
    fun setWhenAway(entry: E) {
        deferred.offer(entry, wait = visible)?.let(::set)
    }

    /** Keep [entry] for [reopenWithHeld] instead of switching. */
    @Synchronized
    fun hold(entry: E) {
        if (entry == shown()) held.clear() else held.offer(entry, wait = true)
    }

    fun releaseHeld() = held.clear()

    /** The held entry, when it differs from what the launcher shows. */
    fun heldChange(): E? = held.pending?.takeIf { it != shown() }

    /** Switch to [entry] by reopening the app through it in a task of its own. */
    @Synchronized
    fun switchAndReopen(entry: E) {
        if (entry == shown()) {
            set(entry)
            return
        }
        held.offer(entry, wait = true)
        reopenWithHeld()
    }

    /**
     * Enables the held entry's alias next to the current one and starts the
     * app through it in a new task, whose base is that alias. [finishHeldSwitch],
     * from that task, then retires the old alias, which closes only the old task.
     * False when nothing is held.
     */
    @Synchronized
    fun reopenWithHeld(): Boolean {
        val entry = held.pending ?: return false
        val target = aliases.className(entry)
        components.setState(target, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
        components.launch(target)
        return true
    }

    /**
     * Completes a held switch once a task runs through its alias:
     * [launchedVia] is the class name the activity was started through
     * (`intent.component.className`). True once every old alias is disabled,
     * so the caller can close the app's older tasks ([finishOtherTasks]).
     */
    @Synchronized
    fun finishHeldSwitch(launchedVia: String?): Boolean {
        val entry = held.pending ?: return false
        val via = launchedVia?.removePrefix("$namespace.") ?: return false
        // The alias stored at the reopen, should a computed one have moved on since: this task runs through it.
        if (via != aliases.className(entry) && via != held.stored) return false
        setAlias(via)
        return true
    }

    /**
     * Once the user has left the app: completes a begun held switch, applies a
     * [setWhenAway] entry, or moves the shown entry onto its alias of now (a
     * computed set's date alias, say, or the default when none is enabled).
     * Does nothing while the app is on screen.
     */
    @Synchronized
    fun onUserLeft() {
        if (visible) return
        held.pending?.let { entry ->
            val enabled = components.enabled()
            if (aliases.className(entry) in enabled || held.stored in enabled) {
                if (!visible) set(entry)
                return
            }
        }
        deferred.pending?.let {
            if (!visible) set(it)
            return
        }
        val enabled = components.enabled()
        val target = aliases.className(aliases.shownBy(enabled))
        if (enabled != listOf(target) && !visible) {
            switch(target, enabled)
            afterSet()
        }
    }

    private fun switch(target: String, enabled: List<String>) {
        for (change in launcherAliasWritePlan(target, (enabled + target).distinct())) {
            val state = when {
                change.enabled -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                change.alias == aliases.defaultClassName -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                else -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            }
            components.setState(change.alias, state)
        }
    }

    companion object {
        internal const val PENDING_KEY = "pending_alias"
        internal const val HELD_KEY = "held_alias"

        /** A new task even though one of the app's exists: reusing it would keep the old alias as its base. */
        const val REOPEN_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
    }
}

private class AndroidComponents(private val context: Context, private val namespace: String) :
    LauncherAliasSwitcher.Components {

    private val packageManager: PackageManager get() = context.packageManager

    private fun component(className: String) = ComponentName(context.packageName, "$namespace.$className")

    override fun enabled(): List<String> {
        val launcher = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)
        return packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.name }
            .filter { it.startsWith("$namespace.") }
            .map { it.removePrefix("$namespace.") }
    }

    override fun setState(className: String, state: Int) =
        packageManager.setComponentEnabledSetting(component(className), state, PackageManager.DONT_KILL_APP)

    override fun launch(className: String) = context.startActivity(
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component(className))
            .addFlags(LauncherAliasSwitcher.REOPEN_FLAGS),
    )
}

private class PrefsStore(private val context: Context, private val name: String, private val key: String) :
    LauncherAliasSwitcher.Store {

    private val prefs get() = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(key, null)

    override fun write(value: String?) {
        prefs.edit(commit = true) { if (value == null) remove(key) else putString(key, value) }
    }
}

/**
 * Whether this activity stopped because the user left the app, not for a
 * rotation, a screen-off or another app's screen opened in its task. For
 * [LauncherAliasSwitcher.onUserLeft], from `onStop`.
 */
fun Activity.userLeftApp(): Boolean {
    if (isChangingConfigurations) return false
    if (getSystemService<PowerManager>()?.isInteractive == false) return false
    val tasks = getSystemService<ActivityManager>()?.appTasks.orEmpty()
    return tasks.none { task ->
        task.taskInfo?.topActivity?.packageName.let { it != null && it != packageName }
    }
}

/** Closes the app's tasks other than this activity's, e.g. the one a held switch was started from. */
fun Activity.finishOtherTasks() {
    getSystemService<ActivityManager>()?.appTasks.orEmpty()
        .filter { it.taskInfo?.taskId != taskId }
        .forEach { runCatching { it.finishAndRemoveTask() } }
}
