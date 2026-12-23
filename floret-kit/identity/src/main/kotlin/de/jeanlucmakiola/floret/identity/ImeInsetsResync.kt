package de.jeanlucmakiola.floret.identity

import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView

/**
 * Keeps Compose's keyboard insets (`WindowInsets.ime`, `imePadding`,
 * `isImeVisible`) from sticking after a gesture-driven keyboard animation.
 *
 * Compose applies a window's final insets at the end of an insets animation only
 * when the animation has a duration. One the user drives has none, and that is
 * how Android 15+ hides the keyboard on a predictive back gesture, so the
 * keyboard height Compose saw last stays in place until the keyboard next opens:
 * every `imePadding` in the window keeps a keyboard-sized gap. This asks for the
 * insets again once such an animation has ended. Only active from Android 15:
 * before that, only an app driving the keyboard animation itself runs into this.
 *
 * [FloretExpressiveTheme] installs it for the window it is set in (unless told
 * not to, for a window that still fits system windows), and
 * `FullScreenPicker` for its own dialog window, so apps don't call it. Call it
 * directly only at the root of another edge-to-edge window that shows text input
 * outside both. In a window that still fits system windows it would hand Compose
 * keyboard animations the framework otherwise keeps from it. All calls in a
 * window share one callback, set on its `android.R.id.content` view; a window
 * without one (a popup, a preview) is skipped. Anything else that sets an
 * animation callback there replaces it, and is cleared when the last call leaves.
 */
@Composable
fun ImeInsetsResync() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || LocalInspectionMode.current) return
    val view = LocalView.current
    DisposableEffect(view) {
        // Follows the view into whichever window it is attached to.
        val attachment = HostAttachment(view)
        view.addOnAttachStateChangeListener(attachment)
        if (view.isAttachedToWindow) attachment.attach()
        onDispose {
            view.removeOnAttachStateChangeListener(attachment)
            attachment.detach()
        }
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class HostAttachment(private val view: View) : View.OnAttachStateChangeListener {

    private var host: View? = null

    fun attach() {
        if (host != null) return
        // Above Compose's own views, which hold callbacks of their own.
        val host: View = view.rootView.findViewById(android.R.id.content) ?: return
        val callback = host.getTag(R.id.floret_ime_insets_resync) as? InsetsResyncCallback
            ?: InsetsResyncCallback(host).also {
                host.setTag(R.id.floret_ime_insets_resync, it)
                host.setWindowInsetsAnimationCallback(it)
            }
        callback.users++
        this.host = host
    }

    fun detach() {
        val host = host ?: return
        this.host = null
        val callback = host.getTag(R.id.floret_ime_insets_resync) as? InsetsResyncCallback ?: return
        if (--callback.users == 0) {
            host.setTag(R.id.floret_ime_insets_resync, null)
            host.setWindowInsetsAnimationCallback(null)
        }
    }

    override fun onViewAttachedToWindow(v: View) = attach()

    override fun onViewDetachedFromWindow(v: View) = detach()
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private class InsetsResyncCallback(private val host: View) :
    WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {

    var users = 0

    override fun onProgress(insets: WindowInsets, running: List<WindowInsetsAnimation>) = insets

    override fun onEnd(animation: WindowInsetsAnimation) {
        if (animation.durationMillis <= 0 && (animation.typeMask and WindowInsets.Type.ime()) != 0) {
            host.requestApplyInsets()
        }
    }
}
