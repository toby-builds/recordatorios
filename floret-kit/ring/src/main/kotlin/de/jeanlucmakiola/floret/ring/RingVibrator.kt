package de.jeanlucmakiola.floret.ring

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/** A looped vibration waveform; the arrays are copied, so the pattern cannot be changed after the fact. */
class VibrationPattern(
    timings: LongArray,
    amplitudes: IntArray,
    /** The index the pattern loops from. */
    val repeatIndex: Int,
) {
    private val timingArray = timings.copyOf()
    private val amplitudeArray = amplitudes.copyOf()

    val timings: List<Long> get() = timingArray.toList()
    val amplitudes: List<Int> get() = amplitudeArray.toList()

    internal fun effect(): VibrationEffect = VibrationEffect.createWaveform(timingArray, amplitudeArray, repeatIndex)

    companion object {
        /** Long buzz, short gap, long buzz, longer gap — loudly rhythmic, not a doorbell. */
        val Alarm: VibrationPattern = VibrationPattern(
            timings = longArrayOf(500L, 250L, 500L, 1_000L),
            amplitudes = intArrayOf(255, 0, 255, 0),
            repeatIndex = 0,
        )
    }
}

/**
 * [pattern], looped, with `USAGE_ALARM` attributes so Do Not Disturb treats it
 * the way it treats an alarm's sound. Needs the `VIBRATE` permission.
 */
class RingVibrator(
    context: Context,
    private val pattern: VibrationPattern = VibrationPattern.Alarm,
) {

    private val attributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Vibrator::class.java)
    }

    fun start() {
        val device = vibrator?.takeIf { it.hasVibrator() } ?: return
        // A malformed pattern costs the vibration, never the ring.
        runCatching {
            @Suppress("DEPRECATION")
            device.vibrate(pattern.effect(), attributes)
        }
    }

    fun stop() {
        runCatching { vibrator?.cancel() }
    }
}
