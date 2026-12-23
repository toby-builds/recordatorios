package de.jeanlucmakiola.agendula.data.appname

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import de.jeanlucmakiola.agendula.ui.navigation.AppShortcuts
import de.jeanlucmakiola.floret.android.LauncherAliasSet
import de.jeanlucmakiola.floret.android.LauncherAliasSwitcher
import de.jeanlucmakiola.floret.android.userLeftApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** The label the launcher shows for the app (#104). */
enum class LauncherName { AGENDULA, TASKS }

/** The two `<activity-alias>` entries declared in the manifest. */
object LauncherNameAliases : LauncherAliasSet<LauncherName> {
    override val default = LauncherName.AGENDULA

    override fun className(entry: LauncherName): String = when (entry) {
        LauncherName.AGENDULA -> "DefaultNameAlias"
        LauncherName.TASKS -> "TasksNameAlias"
    }

    override fun entryOf(className: String): LauncherName? =
        LauncherName.entries.firstOrNull { className(it) == className }
}

/**
 * Switches the launcher label through floret's [LauncherAliasSwitcher]. A switch
 * waits until the user leaves the app, as disabling the alias the task was
 * started from would close it.
 */
@Singleton
class LauncherNameManager @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val switcher = LauncherAliasSwitcher(
        context = context,
        namespace = NAMESPACE,
        aliases = LauncherNameAliases,
        afterSet = { AppShortcuts.publish(context) },
    )

    /** The chosen name, including one still waiting for the user to leave. */
    fun current(): LauncherName = switcher.current()

    fun set(name: LauncherName) = switcher.setWhenAway(name)

    /** Counts visible activities and applies a waiting switch once the user leaves. */
    fun register(app: Application) = app.registerActivityLifecycleCallbacks(
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) = switcher.onActivityStarted()

            override fun onActivityStopped(activity: Activity) {
                switcher.onActivityStopped()
                if (activity.userLeftApp()) scope.launch(io) { switcher.onUserLeft() }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        },
    )

    private companion object {
        /** `namespace` in app/build.gradle.kts, not the suffixed applicationId. */
        const val NAMESPACE = "de.jeanlucmakiola.agendula"
    }
}
