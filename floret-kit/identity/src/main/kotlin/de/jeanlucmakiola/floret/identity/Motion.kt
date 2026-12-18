package de.jeanlucmakiola.floret.identity

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * Whether motion is reduced: the app's own *Reduce motion* switch
 * ([LocalReduceMotion]) is on, or the user has asked the system to remove
 * animations (Settings → Accessibility → "Remove animations", which sets the
 * global animator duration scale to 0). The shared motion helpers check it and
 * fall back to no spatial movement — fades instead of slides, still loops,
 * snapped press feedback — keeping state changes legible.
 *
 * Inside [FloretExpressiveTheme] the system setting is followed live; outside
 * one it is read once.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    if (LocalReduceMotion.current) return true
    LocalSystemAnimationsRemoved.current?.let { return it }
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { animatorDurationScale(resolver) == 0f }
}

/**
 * The app's own *Reduce motion* switch, provided by [FloretExpressiveTheme].
 * It is the master: with it on the family's motion behaves as with the system's
 * "Remove animations". Read [rememberReduceMotion], which also honours the
 * system setting, rather than this directly.
 */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** The live "animations removed" system flag the theme observes; `null` outside a theme. */
internal val LocalSystemAnimationsRemoved = staticCompositionLocalOf<Boolean?> { null }

/**
 * Whether motion is reduced for the app's [reduceMotion] switch and the system's
 * [animatorDurationScale]: either one asks for it, 0 meaning animations are removed.
 */
fun motionReduced(reduceMotion: Boolean, animatorDurationScale: Float): Boolean =
    reduceMotion || animatorDurationScale == 0f

/**
 * Whether a looping, decorative animation (a progress wave, a morphing loading
 * indicator) may run; draw the resting state instead when it is false. The
 * opposite of [rememberReduceMotion].
 */
@Composable
fun rememberLoopingMotion(): Boolean = !rememberReduceMotion()

/**
 * [spec] as given, or [snap] when motion is reduced — for an app's own
 * `animate*AsState` press feedback and turns that don't go through the theme's
 * motion scheme.
 */
@Composable
fun <T> reducibleSpec(spec: AnimationSpec<T>): AnimationSpec<T> =
    if (rememberReduceMotion()) snap() else spec

/** Whether the system has removed animations, followed while composed. */
@Composable
internal fun observeAnimationsRemoved(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var scale by remember(resolver) { mutableFloatStateOf(animatorDurationScale(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale = animatorDurationScale(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return motionReduced(reduceMotion = false, animatorDurationScale = scale)
}

private fun animatorDurationScale(resolver: ContentResolver): Float =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/**
 * Animates a composable's own size changes with the family's spatial motion, so
 * a block that grows or shrinks — a text field wrapping to a new line, a value
 * swapped for a longer one — eases into its new height instead of jumping. Wraps
 * Compose's [androidx.compose.animation.animateContentSize] onto the active M3
 * Expressive motion scheme; under reduced motion the new size snaps in.
 *
 * Apply it high in the modifier chain of the element whose height changes.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.animateContentSizeMotion(reduceMotion: Boolean = rememberReduceMotion()): Modifier =
    if (reduceMotion) this
    else animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntSize>())

/**
 * The standard Android predictive-back transform for a full-screen surface: as
 * the back gesture is dragged, the surface scales toward ~90%, shifts toward the
 * swiped edge and rounds its corners, previewing what's behind. Completing the
 * gesture invokes [onBack] and keeps the preview transform, so the surface
 * leaves from where the finger let go instead of snapping back to full size —
 * pair it with [predictiveBackExit] on the surface's own exit. Cancelling
 * springs it back.
 *
 * A drop-in replacement for a screen's own `BackHandler(onBack)` — register it
 * once and apply the returned [Modifier] to that screen's root so the preview
 * respects the same back semantics. Under reduced motion the visual preview is
 * skipped (the back still works); on API < 34 the system delivers no progress,
 * so it degrades to a plain back. Shared so the family's apps preview the same
 * way.
 *
 * @param enabled gate the handler — e.g. set false while a screen's own inner
 *   back (a sub-section) should take the gesture instead.
 * @param visible whether the surface is currently shown — typically the
 *   `visible` of the `AnimatedVisibility` it lives in. The preview is held while
 *   the surface leaves and dropped the moment it is shown again, so reopening it
 *   mid-exit never starts from the shrunk state; a back that leaves it visible
 *   settles back. Null when the caller doesn't track it: the preview is then held
 *   for a fixed time before settling back. A surface that is leaving no longer
 *   takes back, so a second press reaches the screen underneath.
 */
@Composable
fun Modifier.predictiveBack(
    onBack: () -> Unit,
    enabled: Boolean = true,
    visible: Boolean? = null,
    reduceMotion: Boolean = rememberReduceMotion(),
): Modifier {
    val progress = remember { Animatable(0f) }
    var fromLeftEdge by remember { mutableStateOf(true) }
    val currentVisible by rememberUpdatedState(visible)

    LaunchedEffect(visible) {
        if (visible == true) progress.snapTo(0f)
    }

    PredictiveBackHandler(enabled = enabled && visible != false) { events ->
        try {
            events.collect { event ->
                fromLeftEdge = event.swipeEdge == BackEventCompat.EDGE_LEFT
                progress.snapTo(FastOutSlowInEasing.transform(event.progress))
            }
            onBack()
            if (currentVisible == null) {
                delay(COMMIT_SETTLE_DELAY_MILLIS)
                progress.animateTo(0f)
            } else {
                // Two frames guarantee the recomposition that onBack triggered.
                repeat(2) { withFrameNanos { } }
                if (currentVisible == true) progress.animateTo(0f)
            }
        } catch (e: CancellationException) {
            // A cancelled gesture also cancels this job, so the spring-back must not be.
            withContext(NonCancellable) { progress.animateTo(0f) }
            throw e
        }
    }

    if (reduceMotion) return this
    return this.graphicsLayer {
        val p = progress.value
        val scale = 1f - 0.1f * p
        scaleX = scale
        scaleY = scale
        translationX = (if (fromLeftEdge) 1f else -1f) * 24.dp.toPx() * p
        shape = RoundedCornerShape(32.dp.toPx() * p)
        clip = p > 0f
    }
}

/**
 * How long a committed preview is held before it settles back when the caller
 * doesn't pass `visible` — past any exit the surface would play.
 */
private const val COMMIT_SETTLE_DELAY_MILLIS = 1_000L

/**
 * The exit for a surface closed through [predictiveBack]: it fades while it keeps
 * shrinking from the preview's scale, rather than growing back and sliding off
 * at full size. Also reads right for a close without a gesture. Fade only under
 * reduced motion.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun predictiveBackExit(reduceMotion: Boolean = rememberReduceMotion()): ExitTransition {
    val fade = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec())
    return if (reduceMotion) {
        fade
    } else {
        fade + scaleOut(MaterialTheme.motionScheme.defaultSpatialSpec(), targetScale = 0.9f)
    }
}
