package de.jeanlucmakiola.floret.ring

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration

/**
 * A looping tone on the alarm stream, the first of a list of sources that
 * opens, with an optional [VolumeRamp]. The ramp is stepped into
 * [MediaPlayer.setVolume] and never into `AudioManager.setStreamVolume`, which
 * would edit the user's own alarm volume and leave it edited.
 *
 * Main thread only: call [play] and [stop] there, with a main-thread scope,
 * since a player's error callback arrives on the main looper too.
 */
class TonePlayer(
    private val context: Context,
    private val attributes: AudioAttributes = ALARM_ATTRIBUTES,
) {

    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)

    private var player: MediaPlayer? = null
    private var focusRequest: AudioFocusRequest? = null
    private var rampJob: Job? = null

    /**
     * Which play is live. [stop] moves it on, so a `prepare` still in flight
     * sees it is no longer wanted and releases what it opened.
     */
    private var generation: Int = 0

    /**
     * Plays the first of [sources] that opens, looping, from [rampFrom] along a
     * ramp of [ramp] (zero for full volume at once). Prepares on IO, because
     * [MediaPlayer.prepare] is blocking I/O.
     *
     * Stops whatever played before. Returns whether a source started; false
     * too when [stop] came first, and a cancelled caller gets its
     * cancellation. A player that errors once playing hands the ring to the
     * sources after its own, unramped, and calls [onSilenced] when none is
     * left — never after [stop].
     */
    suspend fun play(
        scope: CoroutineScope,
        sources: List<Uri>,
        ramp: Duration = Duration.ZERO,
        rampFrom: Duration = Duration.ZERO,
        onSilenced: () -> Unit = {},
    ): Boolean {
        stop()
        return play(generation, scope, sources, ramp.coerceAtLeast(Duration.ZERO), rampFrom.coerceAtLeast(Duration.ZERO), onSilenced, from = 0)
    }

    fun stop() {
        generation++
        rampJob?.cancel()
        rampJob = null
        player?.let(::release)
        player = null
        abandonFocus()
    }

    private suspend fun play(
        ring: Int,
        scope: CoroutineScope,
        sources: List<Uri>,
        rampFor: Duration,
        rampStart: Duration,
        onSilenced: () -> Unit,
        from: Int,
    ): Boolean {
        for ((index, uri) in sources.withIndex()) {
            if (index < from) continue
            currentCoroutineContext().ensureActive()
            if (ring != generation) return false
            // The block hands its player over before returning, so a caller
            // cancelled meanwhile still releases it rather than leaking it.
            var opened: MediaPlayer? = null
            try {
                withContext(Dispatchers.IO + NonCancellable) { opened = prepare(uri) }
            } catch (e: CancellationException) {
                opened?.let(::release)
                throw e
            }
            val prepared = opened ?: continue
            if (ring != generation) {
                release(prepared)
                return false
            }
            requestFocus()
            val initial = VolumeRamp.levelAt(rampStart, rampFor)
            val started = runCatching {
                prepared.setVolume(initial, initial)
                prepared.start()
            }.isSuccess
            if (!started) {
                release(prepared)
                abandonFocus()
                continue
            }
            player = prepared
            prepared.setOnErrorListener { failed, _, _ ->
                if (player === failed && ring == generation) {
                    rampJob?.cancel()
                    rampJob = null
                    player = null
                    release(failed)
                    abandonFocus()
                    scope.launch {
                        val next = play(ring, scope, sources, Duration.ZERO, Duration.ZERO, onSilenced, index + 1)
                        if (!next && ring == generation) onSilenced()
                    }
                }
                true
            }
            rampJob = VolumeRamp.launch(scope, rampFor, rampStart) { level -> runCatching { player?.setVolume(level, level) } }
            return true
        }
        return false
    }

    /**
     * A prepared, not-yet-started player, or null. A source that throws has its
     * player released here, so an unusable fallback leaks nothing.
     */
    private fun prepare(uri: Uri): MediaPlayer? {
        val candidate = MediaPlayer()
        return runCatching {
            candidate.setAudioAttributes(attributes)
            candidate.setDataSource(context, uri)
            candidate.isLooping = true
            candidate.prepare()
            candidate
        }.getOrElse {
            release(candidate)
            null
        }
    }

    private fun release(player: MediaPlayer) {
        runCatching { player.stop() }
        runCatching { player.release() }
    }

    /** GAIN_TRANSIENT: a ring interrupts what is playing; it does not duck it. */
    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .build()
        focusRequest = request
        runCatching { audioManager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    companion object {
        /** `USAGE_ALARM` is what makes Do Not Disturb's alarm exemption apply. */
        val ALARM_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
    }
}
