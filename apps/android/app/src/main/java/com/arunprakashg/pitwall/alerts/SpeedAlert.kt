package com.arunprakashg.pitwall.alerts

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import com.arunprakashg.pitwall.data.BikeLog

/**
 * Pitwall's own speed alert, separate from the cluster's over-speed warning (which only the bike
 * can set). At the rider's speed the phone chimes and the cockpit flashes, once; it fires again
 * only after the speed has dropped [REARM_KMH] below, so riding at the limit doesn't chime on
 * every frame. Driven by [Watch] from the live frames of either source.
 */
object SpeedAlert {
    private const val TAG = "SpeedAlert"
    const val REARM_KMH = 5
    /** The cockpit flashes for an alert this recent; one from before it opened stays quiet. */
    const val FRESH_MS = 2_000L
    private const val CHIME_MS = 450

    /** Alerts so far; the cockpit flashes each time it ticks. */
    val fired = mutableIntStateOf(0)
    /** Elapsed-realtime of the last alert, and the speed it fired at. */
    val firedAtMs = mutableLongStateOf(0L)
    val firedAtKmh = mutableIntStateOf(0)

    private var armed = true
    private var tone: ToneGenerator? = null

    /** Called by [Watch] (synchronised) on each frame. [limit] 0 means off. */
    internal fun onFrame(speed: Int, limit: Int, chime: Boolean, onFired: () -> Unit = {}) {
        if (limit <= 0) { armed = true; return }
        if (armed && speed >= limit) {
            armed = false
            firedAtKmh.intValue = speed
            firedAtMs.longValue = SystemClock.elapsedRealtime()
            fired.intValue++
            BikeLog.i(TAG, "$speed km/h, alert at $limit")
            if (chime) chime()
            onFired()
        } else if (!armed && speed < limit - REARM_KMH) {
            armed = true
        }
    }

    internal fun reset() { armed = true }

    private fun chime() {
        val t = tone ?: runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100) }.getOrNull()?.also { tone = it } ?: return
        t.startTone(ToneGenerator.TONE_PROP_BEEP2, CHIME_MS)
    }
}
