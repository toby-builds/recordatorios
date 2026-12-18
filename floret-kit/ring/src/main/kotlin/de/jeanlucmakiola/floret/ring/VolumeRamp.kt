package de.jeanlucmakiola.floret.ring

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * A ring's volume climbing from a whisper to full. Quadratic in amplitude is
 * roughly linear in perceived loudness, so the ramp sounds like a steady climb
 * rather than a jump at the end.
 */
object VolumeRamp {

    /** How often a ramping ring steps its volume. */
    val TICK: Duration = 200.milliseconds

    /** The floor: a ramping ring never starts at true silence. */
    const val MIN_LEVEL: Float = 0.05f

    /** [MIN_LEVEL]..1f. Never throws. */
    fun levelAt(elapsed: Duration, ramp: Duration): Float {
        if (ramp <= Duration.ZERO || elapsed >= ramp) return 1f
        if (elapsed <= Duration.ZERO) return MIN_LEVEL

        val progress = (elapsed / ramp).toFloat()
        val level = MIN_LEVEL + (1f - MIN_LEVEL) * progress * progress
        return level.coerceIn(MIN_LEVEL, 1f)
    }

    /** Steps [setLevel] along the ramp every [TICK], from [from] until [ramp] has passed. */
    fun launch(scope: CoroutineScope, ramp: Duration, from: Duration, setLevel: (Float) -> Unit): Job =
        scope.launch {
            var elapsed = from
            while (isActive && elapsed < ramp) {
                delay(TICK)
                elapsed += TICK
                setLevel(levelAt(elapsed, ramp))
            }
        }
}
