package de.jeanlucmakiola.floret.identity

import androidx.compose.animation.core.SnapSpec
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** When motion is reduced, and what the reduced motion scheme keeps. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
class ReducedMotionTest {

    @Test
    fun `motion runs with the switch off and system animations at normal speed`() {
        assertThat(motionReduced(reduceMotion = false, animatorDurationScale = 1f)).isFalse()
    }

    @Test
    fun `a slowed or sped up system scale still runs motion`() {
        val reduced = listOf(0.5f, 2f, 10f).map { motionReduced(reduceMotion = false, animatorDurationScale = it) }

        assertThat(reduced).containsExactly(false, false, false)
    }

    @Test
    fun `the app switch reduces motion`() {
        assertThat(motionReduced(reduceMotion = true, animatorDurationScale = 1f)).isTrue()
    }

    @Test
    fun `system remove animations reduces motion even with the app switch off`() {
        assertThat(motionReduced(reduceMotion = false, animatorDurationScale = 0f)).isTrue()
    }

    @Test
    fun `the reduced scheme snaps every spatial spec`() {
        val scheme = ReducedMotionScheme(MotionScheme.standard())

        val specs = listOf(
            scheme.defaultSpatialSpec<Float>(),
            scheme.fastSpatialSpec<Float>(),
            scheme.slowSpatialSpec<Float>(),
        )

        assertThat(specs.all { it is SnapSpec<*> }).isTrue()
    }

    @Test
    fun `the reduced scheme keeps the base scheme's fades`() {
        val base = MotionScheme.standard()
        val scheme = ReducedMotionScheme(base)

        assertThat(scheme.defaultEffectsSpec<Float>()).isEqualTo(base.defaultEffectsSpec<Float>())
    }
}
