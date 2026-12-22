package com.arunprakashg.pitwall.analytics

import kotlin.math.abs
import kotlin.math.exp

/**
 * How kind to the tank the bike is being ridden right now, 0 to 1. A rule of thumb in the spirit
 * of the economy gauges in cars, not a measured fuel flow: the bike does not report one.
 *
 * - Cruising speed: the sweet spot is wherever the rider's own gauge data says economy peaks
 *   ([DEFAULT_SWEET_KMH] until they have enough riding), falling off either side.
 * - Revs: the broad middle of the range is cheap; lugging and screaming both cost fuel.
 * - Throttle: light is cheap, wide open is not.
 * - Acceleration: hard pulls and hard stops both spend fuel or energy.
 * - Rolling on with the throttle closed in gear is free: the injectors cut fuel on overrun.
 *
 * The constants are first guesses for a 300 cc single and are meant to be tuned against rides.
 */
object Eco {
    const val DEFAULT_SWEET_KMH = 60
    /** Every sweet spot the app can set: the middle of a 10 km/h band inside the 35 to 90 km/h that [instant] allows, and the default. */
    val SWEETS = listOf(35, 45, 55, DEFAULT_SWEET_KMH, 65, 75, 85, 90)
    /** The score at which a moment counts as economical in the ride summaries. */
    const val GOOD = 0.6f

    fun instant(speedKmh: Int, rpm: Int, gear: Int, throttlePct: Int, brake: Boolean, accelKmhS: Float, sweetKmh: Int = DEFAULT_SWEET_KMH): Float? {
        if (speedKmh < 5) return null // stopped or crawling: there is nothing to coach
        if (brake) return 0.1f
        if (throttlePct <= THROTTLE_CLOSED_PCT && gear >= 1 && rpm > 1_500 && speedKmh >= 20) return 1f
        val sweet = sweetKmh.coerceIn(35, 90)
        val z = (speedKmh - sweet) / 28f
        val speedFit = maxOf(0.15f, exp(-z * z))
        val rpmFit = when {
            rpm < 1_500 -> 0.3f
            rpm < 3_000 -> 0.3f + 0.7f * (rpm - 1_500) / 1_500f
            rpm <= 5_500 -> 1f
            rpm < 9_000 -> 1f - 0.8f * (rpm - 5_500) / 3_500f
            else -> 0.2f
        }
        val throttleFit = when {
            throttlePct <= 25 -> 1f
            throttlePct < 80 -> 1f - 0.7f * (throttlePct - 25) / 55f
            else -> 0.3f
        }
        val pull = when {
            accelKmhS > 10 -> 0.4f
            accelKmhS > 6 -> 0.6f
            accelKmhS < -9 -> 0.3f
            else -> 1f
        }
        return (0.4f * speedFit + 0.3f * rpmFit + 0.3f * throttleFit) * pull
    }

    /** A running average of [instant] over about a second of frames; [reset] when the bike stops. */
    class Meter(private val alpha: Float = 0.25f) {
        var value: Float? = null
            private set
        private var lastSpeed = -1
        private var lastMs = 0L

        fun push(nowMs: Long, speedKmh: Int, rpm: Int, gear: Int, throttlePct: Int, brake: Boolean, sweetKmh: Int = DEFAULT_SWEET_KMH): Float? {
            val dt = (nowMs - lastMs) / 1000f
            val accel = if (lastSpeed >= 0 && dt in 0.05f..1.5f) (speedKmh - lastSpeed) / dt else 0f
            lastSpeed = speedKmh; lastMs = nowMs
            val x = instant(speedKmh, rpm, gear, throttlePct, brake, accel, sweetKmh)
            value = when {
                x == null -> null
                value == null -> x
                abs(x - value!!) < 1e-4f -> x
                else -> value!! + alpha * (x - value!!)
            }
            return value
        }

        fun reset() { value = null; lastSpeed = -1 }
    }
}
