package de.jeanlucmakiola.floret.identity

import android.os.Build
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/**
 * The resolved light/dark decision the current [FloretExpressiveTheme] is running
 * with, carried down the tree so components can align window chrome (e.g. status-
 * and navigation-bar icon appearance) with the *runtime* theme rather than the
 * system night resource qualifier — the two diverge whenever an app overrides
 * light/dark from settings. Defaults to `false` (light) outside a Floret theme.
 */
val LocalFloretDarkTheme = staticCompositionLocalOf { false }

/**
 * The family's Material 3 Expressive theme factory. Honours system light/dark
 * and Material You dynamic colour (API 31+), falling back to the app-supplied
 * [lightScheme] / [darkScheme] otherwise. Routes all component + custom motion
 * through `MaterialTheme.motionScheme` with the **standard** scheme — spring
 * choreography without the overshoot, the family's deliberate motion choice.
 *
 * The mechanics are shared; the look is not. Each app keeps its identity by
 * passing its own hand-tuned, seed-derived [lightScheme] / [darkScheme] and an
 * optional [typography]. A thin per-app wrapper (e.g. `AgendulaTheme`) supplies
 * those and forwards [darkTheme] / [dynamicColor] from settings.
 *
 * [pureBlack] swaps the dark scheme — dynamic or app-supplied — for its
 * [toPureBlack] take, the AMOLED option. It has no effect on a light theme.
 *
 * [resyncImeInsets] installs [ImeInsetsResync] for the window the theme is set
 * in; pass false for a window that still fits system windows.
 *
 * [compactLayout], [shapedActions] and [reduceMotion] carry the family's other
 * appearance choices down the tree as [LocalCompactLayout], [LocalShapedActions]
 * and [LocalReduceMotion]. With [reduceMotion] on, or the system's animations
 * removed, the motion scheme's spatial specs snap: everything that moves through
 * the scheme (navigation slides, component shape morphs) arrives at once, while
 * fades keep their timing.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloretExpressiveTheme(
    lightScheme: ColorScheme,
    darkScheme: ColorScheme,
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    pureBlack: Boolean = false,
    typography: Typography = Typography(),
    resyncImeInsets: Boolean = true,
    compactLayout: Boolean = false,
    shapedActions: Boolean = false,
    reduceMotion: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        darkTheme -> darkScheme
        else -> lightScheme
    }.let { if (darkTheme && pureBlack) it.toPureBlack() else it }

    if (resyncImeInsets) ImeInsetsResync()
    val animationsRemoved = observeAnimationsRemoved()
    val standard = MotionScheme.standard()
    val motionScheme = remember(reduceMotion, animationsRemoved) {
        if (reduceMotion || animationsRemoved) ReducedMotionScheme(standard) else standard
    }
    CompositionLocalProvider(
        LocalFloretDarkTheme provides darkTheme,
        LocalCompactLayout provides compactLayout,
        LocalShapedActions provides shapedActions,
        LocalReduceMotion provides reduceMotion,
        LocalSystemAnimationsRemoved provides animationsRemoved,
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = typography,
            motionScheme = motionScheme,
            content = content,
        )
    }
}

/** [base] with every spatial spec snapped, for reduced motion; the effects (fades) are kept. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal class ReducedMotionScheme(private val base: MotionScheme) : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = snap()
    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = base.defaultEffectsSpec()
    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = base.fastEffectsSpec()
    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = base.slowEffectsSpec()
}

/**
 * This motion scheme as reduced motion has it: every spatial spec snapped, the
 * effects (fades) kept. What [FloretExpressiveTheme] provides with motion
 * reduced, for a component that has to hold to it on its own.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun MotionScheme.reduced(): MotionScheme = this as? ReducedMotionScheme ?: ReducedMotionScheme(this)
