package com.arunprakashg.pitwall.analytics

import com.arunprakashg.pitwall.data.rides.Sample

/** How hard a stop was, by the peak deceleration in g. */
enum class BrakeLevel(val label: String, val minG: Double) {
    FIRM("Firm", 0.30),
    HARD("Hard", 0.50),
    PANIC("Panic", 0.70),
}

/** One hard stop: the run of readings where speed fell faster than [BrakeLevel.FIRM]. */
class HardBrake(
    val atMs: Long,
    val fromKmh: Int,
    val toKmh: Int,
    val peakG: Double,
    val seconds: Int,
    /** True when the brake switch was on during the run; the bike's brake bit is the only proof the rider braked. */
    val braked: Boolean,
    /** Metres covered from the first second of the stop to its last, from the speed readings. */
    val distanceM: Int = 0,
) {
    val level: BrakeLevel get() = BrakeLevel.entries.last { peakG >= it.minG }
    val lostKmh: Int get() = fromKmh - toKmh
}

/**
 * Hard stops from the recorded samples (a little over a second apart). Speed is whole km/h, so a step is good to
 * about 0.03 g; 1 g is 35.3 km/h lost every second.
 */
object Braking {
    const val KMH_PER_S_PER_G = 3.6 * 9.81
    private const val START_G = 0.30
    private const val KEEP_G = 0.20
    private const val MIN_FROM_KMH = 20
    private const val MIN_LOST_KMH = 12
    /** Without the brake bit a drop only counts when it is this hard: nothing but a brake stops a bike like that. */
    private const val UNBRAKED_G = 0.45

    fun detect(list: List<Sample>): List<HardBrake> {
        val out = ArrayList<HardBrake>()
        fun g(i: Int): Double {
            val a = list[i - 1]; val b = list[i]
            val sa = a.speedKmh ?: return 0.0; val sb = b.speedKmh ?: return 0.0
            val dt = (b.tMs - a.tMs) / 1000.0
            if (dt <= 0.0 || dt > 1.5) return 0.0
            return (sa - sb) / dt / KMH_PER_S_PER_G
        }
        var i = 1
        while (i < list.size) {
            if (g(i) < START_G) { i++; continue }
            val start = i - 1
            var end = i
            var peak = g(i)
            while (end + 1 < list.size && g(end + 1) >= KEEP_G) { end++; peak = maxOf(peak, g(end)) }
            val from = list[start].speedKmh ?: 0
            val to = list[end].speedKmh ?: 0
            // A glitch drops for one sample and comes straight back; a stop stays down.
            val rebound = list.getOrNull(end + 1)?.speedKmh?.let { it > to + 8 } == true
            val braked = (maxOf(0, start - 1)..end).any { list[it].brake == true }
            if (from >= MIN_FROM_KMH && from - to >= MIN_LOST_KMH && !rebound && (braked || peak >= UNBRAKED_G)) {
                out += HardBrake(list[start].tMs, from, to, peak, Math.round((list[end].tMs - list[start].tMs) / 1000.0).toInt(), braked, Math.round(Braking.distanceM(list, start, end)).toInt())
            }
            i = end + 1
        }
        return out
    }

    /** Metres between samples [from] and [to], integrating speed with the trapezoid rule. */
    fun distanceM(list: List<Sample>, from: Int, to: Int): Double {
        var m = 0.0
        for (i in from + 1..to) {
            val a = list[i - 1].speedKmh ?: continue; val b = list[i].speedKmh ?: continue
            val dt = (list[i].tMs - list[i - 1].tMs) / 1000.0
            if (dt in 0.0..1.5) m += (a + b) / 2.0 / 3.6 * dt
        }
        return m
    }

    /** Grip a bike on dry tarmac with ABS can use in a straight-line emergency stop: the yardstick for "effective" braking, not a measurement. */
    const val REFERENCE_G = 0.8

    /** The distance a stop from [kmh] takes at [g]: v squared over twice the deceleration. */
    fun idealM(kmh: Int, g: Double = REFERENCE_G): Double = (kmh / 3.6).let { it * it / (2 * g * 9.81) }

    /**
     * Every stop to a standstill from at least 30 km/h with the brake on, from the first second the
     * brake bit was set. Distance and average deceleration come from speed readings (one a second,
     * whole km/h), so a stop is good to a metre or two and a few hundredths of a g.
     */
    fun stops(list: List<Sample>): List<Stop> {
        val out = ArrayList<Stop>()
        var j = 1
        while (j < list.size) {
            val arrived = (list[j].speedKmh ?: 99) <= 5 && (list[j - 1].speedKmh ?: 0) > 5
            if (!arrived) { j++; continue }
            // The brake run that ends at the standstill: the last brake sample at or before it, then back to where that run began.
            var last = j
            while (last > 0 && j - last <= 3 && list[last].brake != true) last--
            var onset: Int? = if (list[last].brake == true) last else null
            if (onset != null) while (onset!! > 0 && (list[onset!! - 1].brake == true || (onset!! > 1 && list[onset!! - 2].brake == true))) onset = onset!! - 1
            // Every second between must be slowing (1 km/h of noise allowed), or this was a stop and a restart.
            if (onset != null && (onset!!..j).zipWithNext().any { (a, b) -> (list[b].speedKmh ?: 0) > (list[a].speedKmh ?: 0) + 1 }) onset = null
            val v0 = onset?.let { list[it].speedKmh } ?: 0
            if (onset != null && v0 >= 30 && onset!! < j) {
                val onset = onset!!
                val secs = (list[j].tMs - list[onset].tMs) / 1000.0
                val dist = distanceM(list, onset, j)
                val perSec = (onset + 1..j).map { i -> ((list[i - 1].speedKmh ?: 0) - (list[i].speedKmh ?: 0)) / 3.6 / 9.81 / maxOf(0.5, (list[i].tMs - list[i - 1].tMs) / 1000.0) }
                // How much deceleration changes from second to second: a smooth squeeze is low, a grab and release is high.
                val jerk = if (perSec.size >= 3) perSec.zipWithNext { a, b -> Math.abs(b - a) }.average() else null
                if (secs > 0 && dist > 0) out += Stop(list[onset].tMs, v0, secs, dist, (v0 / 3.6 / 9.81) / secs, perSec.maxOrNull() ?: 0.0, jerk)
            }
            j++
        }
        return out
    }
}

/** A stop to a standstill: where it started (speed when the brake went on), how long and how far it took, and how it was done. */
class Stop(
    val atMs: Long,
    val fromKmh: Int,
    val seconds: Double,
    val distanceM: Double,
    val avgG: Double,
    val peakG: Double,
    /** Mean change in deceleration per second, in g; null for stops too short to say. */
    val jerkG: Double?,
) {
    /** The distance a [Braking.REFERENCE_G] stop from the same speed would take. */
    val idealM: Double get() = Braking.idealM(fromKmh)
    /** How much of the reference grip the stop used, 0 to 1. */
    val gripUsed: Double get() = (avgG / Braking.REFERENCE_G).coerceIn(0.0, 1.0)
}
