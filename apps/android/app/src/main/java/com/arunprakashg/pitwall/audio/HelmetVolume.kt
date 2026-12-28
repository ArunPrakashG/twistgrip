package com.arunprakashg.pitwall.audio

import android.content.Context
import android.media.AudioManager
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * Raises the music in a Bluetooth helmet with the bike's speed. Runs only while the bike service does,
 * only with the switch on, and only with the real bike live and the rider's own headset connected. One volume step at
 * most per tick, so it's never a jump. A change the rider makes by hand holds for [HOLD_MS] and is
 * then the volume left behind; otherwise the volume from before the ride comes back when it ends.
 */
object HelmetVolume {
    private const val TAG = "HelmetVolume"
    private const val TICK_MS = 2_000L
    private const val HOLD_MS = 60_000L
    /** How far past a step the target has to be, so a speed sitting on a boundary doesn't hunt. */
    private const val DEADBAND_STEPS = 0.75f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private var job: Job? = null
    private var before: Int? = null
    private var lastSet: Int? = null
    private var holdUntilMs = 0L
    private var touched = false

    /** Volume in percent at [kmh]: the low end up to [Settings.helmetSpeedLow], the high end from [Settings.helmetSpeedHigh], a straight line between. */
    fun percentAt(kmh: Int, s: Settings): Float {
        val low = s.helmetSpeedLow
        val high = s.helmetSpeedHigh
        val along = if (high > low) ((kmh - low).toFloat() / (high - low)).coerceIn(0f, 1f) else if (kmh >= high) 1f else 0f
        return s.helmetVolumeMin + (s.helmetVolumeMax - s.helmetVolumeMin) * along
    }

    /** Start or stop to match the switch. Called by the bike service, and when the switch changes while it runs. */
    fun sync(context: Context) {
        val app = context.applicationContext
        if (!Settings(app).helmetVolume) { stop(app); return }
        if (job?.isActive == true) return
        job = scope.launch {
            BikeLog.i(TAG, "following speed")
            while (isActive) {
                tick(app)
                delay(TICK_MS)
            }
        }
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        job?.cancel()
        job = null
        scope.launch { release(app) }
    }

    /** One look at the speed and the volume. */
    internal fun tick(context: Context, nowMs: Long = System.currentTimeMillis()) {
        if (Live.source != Source.Bike) { release(context); return }
        Helmet.chooseIfNone(context)
        if (!Helmet.chosenConnected(context)) { release(context); return }
        val am = context.getSystemService(AudioManager::class.java)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (before == null) before = current
        if (lastSet.let { it != null && it != current }) {
            touched = true
            holdUntilMs = nowMs + HOLD_MS
            lastSet = current
        }
        if (nowMs < holdUntilMs) return
        if (!Live.isFresh()) return   // the last speed may be long gone: leave the volume where it is
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = percentAt(Live.speed.intValue, Settings(context)) / 100f * max
        if (abs(target - current) < DEADBAND_STEPS) return
        val next = (current + sign(target - current).toInt()).coerceIn(0, max)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
        lastSet = next
    }

    /** Back to where the rider had it, unless they've since set their own or the helmet has gone (the volume would land on the speaker). */
    private fun release(context: Context) {
        val was = before
        if (was != null && !touched && Helmet.chosenConnected(context)) {
            context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, was, 0)
        }
        before = null
        lastSet = null
        holdUntilMs = 0L
        touched = false
    }
}
