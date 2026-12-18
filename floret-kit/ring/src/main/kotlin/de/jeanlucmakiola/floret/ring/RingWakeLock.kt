package de.jeanlucmakiola.floret.ring

import android.content.Context
import android.os.PowerManager

/**
 * A ring service's partial wake lock: held from the first moment of the ring,
 * released with it, and timed so a crashed service cannot leak it. Needs the
 * `WAKE_LOCK` permission.
 */
class RingWakeLock(
    private val context: Context,
    private val tag: String,
    private val timeoutMillis: Long,
) {
    private var lock: PowerManager.WakeLock? = null

    /** Does nothing while already held; takes a fresh lock once the last one timed out. */
    fun acquire() {
        if (lock?.isHeld == true) return
        release()
        val power = context.getSystemService(PowerManager::class.java) ?: return
        lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
            runCatching { acquire(timeoutMillis) }
        }
    }

    fun release() {
        lock?.let { if (it.isHeld) runCatching { it.release() } }
        lock = null
    }

    companion object {
        /**
         * Keeps the CPU awake across the gap between an AlarmManager broadcast
         * and the service it starts, whose own lock may wait on a storage read.
         * Timed rather than released, so a hand-off that crashes cannot leak it.
         */
        fun handOff(context: Context, tag: String, timeoutMillis: Long = HAND_OFF_TIMEOUT_MILLIS) {
            val power = context.getSystemService(PowerManager::class.java) ?: return
            runCatching {
                power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
                    setReferenceCounted(false)
                    acquire(timeoutMillis)
                }
            }
        }

        const val HAND_OFF_TIMEOUT_MILLIS: Long = 30_000L
    }
}
