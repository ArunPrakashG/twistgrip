package com.arunprakashg.pitwall.rides

import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.FrameFile
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import java.io.File

/**
 * What has to be read off every frame of a ride, because its samples show only one moment in each second: the highest
 * speed and revs, the brake presses, and the upshifts with the revs they were made at. The recorder keeps one as the
 * frames arrive, and a ride's frame file gives the same again.
 *
 * [from] is a ride this one carries on from.
 */
class RideCounts(from: Ride? = null) {
    /** An upshift out of [gear], and the highest revs in the moment before it with the speed they were at. */
    class Shift(val gear: Int, val kmh: Int, val rpm: Int)

    var topKmh = from?.maxSpeedKmh ?: 0
        private set
    var maxRpm = from?.maxRpm ?: 0
        private set
    var brakePresses = from?.brakeCount ?: 0
        private set
    var upshifts = from?.upshifts ?: 0
        private set
    /** Of the [upshifts], the ones made with the throttle held open. */
    var clutchless = from?.clutchlessUpshifts ?: 0
        private set
    private val _shifts = ArrayList<Shift>()
    /** The upshifts seen here, which leaves out those of a ride carried on from. */
    val shifts: List<Shift> get() = _shifts

    private val speed = Steady()
    private val revs = Steady()
    /** Speed and revs now, with a reading no other frame bears out left out; [Telemetry.UNKNOWN] before the first. */
    val kmh: Int get() = speed.value
    val rpm: Int get() = revs.value

    private var braking = false
    private var brakedSince = false
    /** The geared position last seen, 1..6, or -1 in neutral and before the first status frame. */
    private var gear = -1
    /** Readings from the last [SHIFT_WINDOW_MS]: whether the throttle closed before a shift, and the revs it was made at. */
    private val throttle = ArrayDeque<Pair<Long, Int>>()
    private val run = ArrayDeque<Triple<Long, Int, Int>>()

    /** One frame's values, or the last ones known. Speed and revs count only when [live] says this frame carries them. */
    fun push(atMs: Long, live: Boolean, speedKmh: Int, rpm: Int, throttlePct: Int, gear: Int, brake: Int) {
        if (live) {
            if (speed.push(atMs, speedKmh)) topKmh = maxOf(topKmh, kmh)
            if (revs.push(atMs, rpm)) maxRpm = maxOf(maxRpm, this.rpm)
            run.addLast(Triple(atMs, kmh, this.rpm))
        }
        while (run.isNotEmpty() && atMs - run.first().first > SHIFT_WINDOW_MS) run.removeFirst()
        if (throttlePct != Telemetry.UNKNOWN) throttle.addLast(atMs to throttlePct)
        while (throttle.isNotEmpty() && atMs - throttle.first().first > SHIFT_WINDOW_MS) throttle.removeFirst()

        if (brake != Telemetry.UNKNOWN) {
            val on = brake != 0
            if (on && !braking) brakePresses++
            braking = on
            if (on) brakedSince = true
        }
        if (gear != Telemetry.UNKNOWN) shift(gear.takeIf { it in 1..6 } ?: -1, speedKmh, rpm)
    }

    /**
     * Counts upshifts and, of those, the ones with the throttle held open. The cluster never says whether the clutch
     * was pulled, so this is the quickshifter's signature rather than a reading: with the clutch the throttle is rolled
     * off before the lever moves, without it the gear changes under load.
     */
    private fun shift(now: Int, speedKmh: Int, rpm: Int) {
        if (now == gear) return
        if (gear in 1..5 && now == gear + 1 && speedKmh >= MIN_SHIFT_KMH) {
            upshifts++
            if (throttle.size >= 2 && throttle.all { it.second >= QS_THROTTLE_PCT }) clutchless++
            val top = run.maxByOrNull { it.third }
            _shifts += Shift(gear, top?.second ?: speedKmh, top?.third ?: rpm)
        }
        gear = now
    }

    /** Whether the brake was on at any time since this was last asked, so a tap between two samples shows in the second. */
    fun braked(): Boolean = brakedSince.also { brakedSince = braking }

    /** [ride] with these in place of what its samples say. */
    fun on(ride: Ride): Ride =
        ride.copy(maxSpeedKmh = topKmh, maxRpm = maxRpm, brakeCount = brakePresses, upshifts = upshifts, clutchlessUpshifts = clutchless)

    /**
     * A reading that one odd frame can't move: the middle one of the last three, while they come quickly. A frame can be
     * wrong and still pass its checksum. Readings too far apart to bear each other out are taken as they are.
     */
    private class Steady {
        private var a = 0
        private var b = 0; private var bMs = 0L
        private var n = 0
        var value = Telemetry.UNKNOWN
            private set

        /** Takes a reading. False for the very first, which nothing bears out yet. */
        fun push(atMs: Long, x: Int): Boolean {
            val first = bMs == 0L
            if (n > 0 && atMs - bMs >= STEADY_MS) n = 0
            value = when (n) {
                0 -> x
                1 -> minOf(b, x)
                else -> maxOf(minOf(a, b), minOf(maxOf(a, b), x))
            }
            a = b; b = x; bMs = atMs
            if (n < 2) n++
            return !first
        }
    }

    companion object {
        /** An upshift counts as clutchless when the throttle stayed this open for [SHIFT_WINDOW_MS] before the gear changed. */
        internal const val QS_THROTTLE_PCT = 20
        private const val SHIFT_WINDOW_MS = 700L
        private const val MIN_SHIFT_KMH = 10
        private const val STEADY_MS = 500L

        /** The counts of a ride from its frames in [file]; null when this phone doesn't have them. */
        fun of(file: File, modelId: String?): RideCounts? {
            val (start, frames) = FrameFile.read(file)
            val model = Models.byId(modelId)
            val t = Telemetry()
            val counts = RideCounts()
            var any = false
            for (f in frames) {
                val at = start + f.atMs
                if (!FrameDecoder.decode(f.bytes, t, at, model)) continue
                any = true
                counts.push(at, Frame.isLive(f.bytes), t[Field.SPEED_KMH], t[Field.RPM], t[Field.THROTTLE_PCT], t[Field.GEAR], t[Field.BRAKE])
            }
            return counts.takeIf { any }
        }
    }
}
