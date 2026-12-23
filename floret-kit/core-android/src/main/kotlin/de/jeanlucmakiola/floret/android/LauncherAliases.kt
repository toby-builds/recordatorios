package de.jeanlucmakiola.floret.android

/** One component-enable change in a [launcherAliasWritePlan]. */
data class AliasStateChange<A>(val alias: A, val enabled: Boolean)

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
 * What an app's `<activity-alias>` launcher entries show. The set may be
 * computed rather than fixed: [className] can depend on the date, say, as long
 * as [entryOf] reads every generated name back. Class names are simple names
 * under the app's namespace, e.g. `"PlainIconAlias"`.
 */
interface LauncherAliasSet<E> {
    /** What the launcher shows before any switch. */
    val default: E

    /** The alias the manifest enables (`android:enabled="true"`); every other one is disabled there. */
    val defaultClassName: String get() = className(default)

    /**
     * The alias that shows [entry] now, one this build's manifest declares (map
     * an entry it can't show to one it can). `entryOf(className(entry))` must be [entry].
     */
    fun className(entry: E): String

    /** What the alias [className] shows, or null for one this set doesn't know. */
    fun entryOf(className: String): E?

    /**
     * Which entry wins when several aliases are enabled, as after an
     * interrupted switch: the lowest. By default any entry wins over [default].
     */
    fun precedence(entry: E): Int = if (entry == default) 1 else 0
}

/** What the launcher shows, given the enabled launcher aliases' class names. */
fun <E> LauncherAliasSet<E>.shownBy(enabled: List<String>): E =
    enabled.mapNotNull(::entryOf).minByOrNull(::precedence) ?: default

/**
 * A launcher entry waiting to be switched to, kept through [store] so a
 * process death doesn't lose it. Stored as its alias's class name.
 */
internal class WaitingLauncherEntry<E>(
    private val aliases: LauncherAliasSet<E>,
    private val store: LauncherAliasSwitcher.Store,
) {
    val pending: E? get() = store.read()?.let(aliases::entryOf)

    /** The alias class name kept, which a computed set may since have moved on from. */
    val stored: String? get() = store.read()

    /** [entry] to switch to now, or null when [wait] and it is kept instead. */
    fun offer(entry: E, wait: Boolean): E? {
        store.write(if (wait) aliases.className(entry) else null)
        return entry.takeUnless { wait }
    }

    fun clear() {
        if (store.read() != null) store.write(null)
    }
}
