package com.arunprakashg.pitwall.protocol

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * An invented loop for the demo bike's GPS: a rounded rectangle about 6 km around,
 * centred on a city centre. It belongs to no real rider.
 */
object DemoRoute {
    private const val LAT0 = 12.9716
    private const val LON0 = 77.5946
    private const val RX_M = 1_300.0
    private const val RY_M = 900.0
    private const val STEPS = 720
    private const val M_PER_DEG_LAT = 111_320.0
    private val mPerDegLon = M_PER_DEG_LAT * cos(LAT0 * PI / 180)

    // Points around the loop and the distance to each, so position follows distance evenly.
    private val xs = DoubleArray(STEPS + 1)
    private val ys = DoubleArray(STEPS + 1)
    private val cum = DoubleArray(STEPS + 1)

    init {
        for (i in 0..STEPS) {
            val a = 2 * PI * i / STEPS
            xs[i] = RX_M * superellipse(cos(a))
            ys[i] = RY_M * superellipse(sin(a))
            if (i > 0) cum[i] = cum[i - 1] + kotlin.math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        }
    }

    private fun superellipse(v: Double) = sign(v) * abs(v).pow(0.5)

    val lengthM: Double get() = cum[STEPS]

    /** Latitude and longitude after riding [distanceM] metres from the start. */
    fun at(distanceM: Double): Pair<Double, Double> {
        val d = ((distanceM % lengthM) + lengthM) % lengthM
        var lo = 0
        var hi = STEPS
        while (hi - lo > 1) { val mid = (lo + hi) / 2; if (cum[mid] <= d) lo = mid else hi = mid }
        val f = if (cum[hi] > cum[lo]) (d - cum[lo]) / (cum[hi] - cum[lo]) else 0.0
        val x = xs[lo] + (xs[hi] - xs[lo]) * f
        val y = ys[lo] + (ys[hi] - ys[lo]) * f
        return (LAT0 + y / M_PER_DEG_LAT) to (LON0 + x / mPerDegLon)
    }
}
