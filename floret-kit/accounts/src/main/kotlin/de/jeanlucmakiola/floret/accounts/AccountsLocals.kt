package de.jeanlucmakiola.floret.accounts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** The app's name, for the strings that say who is asking. Set by every public screen. */
internal val LocalAppName = staticCompositionLocalOf { "" }

@Composable
internal fun ProvideAppName(appName: String, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalAppName provides appName, content = content)

/** Runs [block] on every `ON_RESUME`, for state that changes outside the app. */
@Composable
internal fun OnResume(block: () -> Unit) {
    val current by rememberUpdatedState(block)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) current()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}
