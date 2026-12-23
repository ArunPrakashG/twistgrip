package com.arunprakashg.pitwall.protocol

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A synthetic ride for demo mode, previews, tests and benchmarks. Every identifier
 * here is invented: the VIN and MAC do not belong to any real bike.
 */
object DemoRide {
    const val VIN = "DEMO310RTR0000001"
    const val CLUSTER_MAC = "02:00:00:31:00:01"   // locally administered address
    private val FRONT_SENSOR = byteArrayOf(0x02, 0, 0, 0x31, 0, 0x0F)
    private val REAR_SENSOR = byteArrayOf(0x02, 0, 0, 0x31, 0, 0x0E)

    private const val TICK_MS = 100L
    private const val START_ODO_DECI_KM = 12_345_0
    private const val ACCEL_PER_TICK = 2.1
    private const val BRAKE_PER_TICK = 3.0
    private val GEAR_TOP_KMH = intArrayOf(0, 25, 45, 70, 95, 120, 160)

    /** Frames for a ride of [minutes], at the cluster's ~10 Hz live rate. */
    fun frames(minutes: Int = 6): List<TimedFrame> {
        val out = ArrayList<TimedFrame>()
        val buf = ByteArray(Frame.SIZE)
        fun emit(at: Long) { out += TimedFrame(at, buf.copyOf()) }

        FrameBuilder.vin(buf, VIN); emit(0)
        FrameBuilder.clusterMac(buf, CLUSTER_MAC); emit(0)

        val total = minutes * 60_000L
        var distM = 0.0
        var top = 0
        var temp = 38
        var prev = 0
        var v = 0.0
        for (t in 0..total step TICK_MS) {
            val s = t / 1000.0
            // Idle, pull away, cruise with a few surges, stop at a light, ride on, park.
            val target = when {
                s < 8 -> 0.0
                t > total - 15_000 -> 0.0
                s % 150 in 90.0..105.0 -> 0.0
                else -> 62 + 28 * sin(s / 23 * PI) + 12 * sin(s / 7)
            }
            // Pull away like the real bike, about 0-60 in 2.9 s, and stop a little harder.
            v = if (target > v) min(target, v + ACCEL_PER_TICK) else max(target, v - BRAKE_PER_TICK)
            val speed = max(0.0, v).roundToInt()
            distM += speed / 3.6 * (TICK_MS / 1000.0)
            top = max(top, speed)
            val gear = if (speed == 0) 0 else GEAR_TOP_KMH.indexOfFirst { it >= speed }.let { if (it < 1) 6 else it }
            val rpm = if (speed == 0) 1_450 else min(11_500, 2_200 + speed * 9_000 / max(1, GEAR_TOP_KMH[gear]))
            val throttle = if (speed == 0) 0 else min(100, 18 + (rpm - 2_200) / 110)
            if (t % 10_000 == 0L) temp = min(92, temp + 2)
            val odo = START_ODO_DECI_KM + (distM / 100).toInt()

            FrameBuilder.live(buf, speed, odo, fuelPct = 64 - (distM / 4000).toInt(), topSpeedKmh = top,
                throttlePct = throttle, zeroTo60DeciS = 48, avgKmpl = 34, rpm = rpm)
            emit(t)
            if (t % 300 == 0L) {
                FrameBuilder.status(buf, gear = gear, engineTempC = temp, batteryV = 14,
                    brake = speed < prev - 1, sideStandDown = s < 3,
                    // A forgotten indicator, so the cockpit alert has something to show.
                    indicator = if (s % 150 in 40.0..70.0) Indicator.LEFT else Indicator.OFF)
                emit(t)
                val tripMin = (s / 60).toInt()
                FrameBuilder.trip(buf, rangeKm = 210 - (distM / 1000).toInt(), tripDeciKm = (distM / 100).toInt(),
                    tripHours = tripMin / 60, tripMinutes = tripMin % 60, tripKmpl = 34)
                emit(t)
            }
            if (t % 5_000 == 0L) {
                FrameBuilder.tpms(buf, FRONT_SENSOR, rear = false, psi = 30, tempC = 29, battDeciV = 30); emit(t)
                FrameBuilder.tpms(buf, REAR_SENSOR, rear = true, psi = 33, tempC = 31, battDeciV = 30); emit(t)
            }
            prev = speed
        }
        return out
    }

    /** The ride, over and over with [loop]. The odometer carries on from one lap to the next: a bike's never goes back. */
    fun source(speed: Double = 1.0, loop: Boolean = true): FrameSource {
        val laps = ReplaySource(frames(), speed, loop)
        return FrameSource { sink ->
            var before = 0   // what the laps before this one added
            var last = 0
            laps.run { f ->
                if (Frame.isLive(f)) {
                    val odo = (f[3].toInt() and 0xFF shl 16) or (f[4].toInt() and 0xFF shl 8) or (f[5].toInt() and 0xFF)
                    if (odo + before < last) before = last - odo
                    last = odo + before
                    if (before > 0) FrameBuilder.odometer(f, last)
                }
                sink(f)
            }
        }
    }
}
