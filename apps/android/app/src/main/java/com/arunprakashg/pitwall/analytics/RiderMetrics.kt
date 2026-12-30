package com.arunprakashg.pitwall.analytics

import com.arunprakashg.pitwall.data.rides.Sample
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * How a ride was ridden, as scores from 0 to 100 (higher is smoother and cheaper to run), worked
 * out from the recorded samples. Null means the ride had too little of that kind of riding to judge.
 * Every score is a smooth curve of one measured quantity, so a small change in riding moves it a
 * little, and the scales are first guesses to be tuned against real rides.
 */
class RiderMetrics(
    /** Seconds of the ride spent moving; the weight for averaging several rides. */
    val movingS: Int,
    /** Jerk: how abruptly acceleration changes. Low means speed is eased up and down. */
    val smooth: Int?,
    /** Throttle twitchiness: how much the twist-grip moves from second to second. */
    val throttle: Int?,
    /** Whether the throttle closed before the brake went on, a sign of looking ahead. */
    val anticipation: Int?,
    /** How little speed wanders on a steady cruise. */
    val steady: Int?,
    /** Revs kept out of lugging and the top of the range for the gear. */
    val gearFit: Int?,
    /** Share of moving time scoring well on [Eco]. */
    val eco: Int?,
    /** How evenly ordinary stops are made: a smooth squeeze scores high, a grab and release low. */
    val stopSmooth: Int?,
    /** In emergency stops (over 0.5 g), the share of a [Braking.REFERENCE_G] stop's grip that was used. */
    val grip: Int?,
    /** Stops of [BrakeLevel.HARD] or more. Firmer than usual is ordinary riding and costs nothing. */
    val hardBrakes: Int,
    val km: Double,
) {
    /**
     * The headline: a weighted mean of the scores the card lists, with up to 15 points taken off for hard stops. [grip]
     * stays out of it, or braking harder in an emergency would raise the score.
     */
    val overall: Int? get() {
        val parts = listOf(smooth to 25, throttle to 10, anticipation to 15, steady to 15, gearFit to 15, eco to 20, stopSmooth to 10)
            .mapNotNull { (v, w) -> v?.let { it to w } }
        if (parts.sumOf { it.second } < 50) return null
        val mean = parts.sumOf { it.first * it.second } / parts.sumOf { it.second }.toDouble()
        val stops = if (km >= 1) hardBrakes * 100 / km else 0.0
        return Math.round((mean - minOf(15.0, stops * 1.5)).coerceIn(0.0, 100.0)).toInt()
    }

    /** The same ride with [eco] judged against another sweet spot. */
    fun withEco(eco: Int?) = RiderMetrics(movingS, smooth, throttle, anticipation, steady, gearFit, eco, stopSmooth, grip, hardBrakes, km)

    companion object {
        /** Bump when [overall] or [hardBrakes] is worked out another way, so kept scores are too. The parts have [EfficiencyScore.FORMULA]. */
        const val VERSION = 2

        /** Distance-and-time weighted blend of several rides' metrics. */
        fun combine(rides: List<RiderMetrics>): RiderMetrics {
            fun mean(pick: (RiderMetrics) -> Int?): Int? {
                val xs = rides.mapNotNull { r -> pick(r)?.let { it to r.movingS } }
                val w = xs.sumOf { it.second }
                return if (w <= 0) null else Math.round(xs.sumOf { it.first.toDouble() * it.second } / w).toInt()
            }
            return RiderMetrics(
                rides.sumOf { it.movingS }, mean { it.smooth }, mean { it.throttle }, mean { it.anticipation },
                mean { it.steady }, mean { it.gearFit }, mean { it.eco }, mean { it.stopSmooth }, mean { it.grip }, rides.sumOf { it.hardBrakes }, rides.sumOf { it.km },
            )
        }

        private const val MIN_MOVING_S = 60
        /** Jerk the speed sensor's rounding alone produces; taken off before scoring. */
        private const val JERK_FLOOR = 0.35
        private const val JERK_SCALE = 1.5
        private const val TWITCH_SCALE = 12.0
        /** How far back a cruise's speed is compared. Same as the server's. */
        private const val STEADY_WINDOW_MS = 30_000L

        fun of(list: List<Sample>, km: Double = 0.0, sweetKmh: Int = Eco.DEFAULT_SWEET_KMH): RiderMetrics {
            val moving = list.count { (it.speedKmh ?: 0) > 5 }
            val hard = Braking.detect(list).count { it.level >= BrakeLevel.HARD }
            if (moving < MIN_MOVING_S) return RiderMetrics(moving, null, null, null, null, null, null, null, null, hard, km)

            // Jerk and throttle twitch over consecutive moving seconds.
            var jerk2 = 0.0; var jerkN = 0
            var twitch = 0.0; var twitchN = 0
            var prevA: Double? = null
            for (i in 1 until list.size) {
                val a = list[i - 1]; val b = list[i]
                val sa = a.speedKmh; val sb = b.speedKmh
                val dt = (b.tMs - a.tMs) / 1000.0
                if (sa == null || sb == null || dt <= 0.0 || dt > 1.5 || (sa <= 5 && sb <= 5)) { prevA = null; continue }
                val acc = (sb - sa) / 3.6 / dt
                prevA?.let { jerk2 += ((acc - it) / dt).let { j -> j * j }; jerkN++ }
                prevA = acc
                val ta = a.throttlePct; val tb = b.throttlePct
                if (ta != null && tb != null) { twitch += abs(tb - ta) / dt; twitchN++ }
            }
            val smooth = if (jerkN >= 30) smooth(jerk2 / jerkN) else null
            val throttle = if (twitchN >= 30) score(twitch / twitchN / TWITCH_SCALE) else null

            // Anticipation: each brake press, and whether the throttle was shut for the second before it.
            var presses = 0; var led = 0
            for (i in 1 until list.size) {
                if (list[i].brake == true && list[i - 1].brake != true && (list[i].speedKmh ?: 0) > 15) {
                    presses++
                    val before = (maxOf(0, i - 2) until i).map { list[it].throttlePct ?: 0 }
                    if (before.all { it <= THROTTLE_CLOSED_PCT }) led++
                }
            }
            val anticipation = if (presses >= 3) Math.round(led * 100.0 / presses).toInt() else null

            // Steadiness: on cruises of 20 s or more above 40 km/h, how far speed strays from its mean over the last
            // STEADY_WINDOW_MS. Moving to another steady speed costs little, and wandering around one still counts.
            var devSum = 0.0; var devN = 0
            fun cruise(from: Int, until: Int) {
                if (until - from < 20) return
                var first = from; var sum = 0
                for (i in from until until) {
                    val v = list[i].speedKmh!!
                    sum += v
                    while (list[i].tMs - list[first].tMs >= STEADY_WINDOW_MS) sum -= list[first++].speedKmh!!
                    val mean = sum.toDouble() / (i - first + 1)
                    devSum += abs(v - mean) / mean
                }
                devN += until - from
            }
            var from = 0
            for (i in list.indices) if ((list[i].speedKmh ?: 0) < 40 || (list[i].throttlePct ?: 0) > 60) { cruise(from, i); from = i + 1 }
            cruise(from, list.size)
            val steady = if (devN >= 60) score(devSum / devN / 0.10) else null

            // Gear fit: lugging (low revs, throttle open, in gear) and the top of the range.
            var lug = 0; var over = 0; var inGear = 0
            for (s in list) {
                val v = s.speedKmh ?: continue; val r = s.rpm ?: continue
                if (v <= 5 || (s.gear ?: 0) < 1) continue
                inGear++
                if (r < 2_800 && (s.throttlePct ?: 0) >= 35) lug++
                if (r > 8_000) over++
            }
            val gearFit = if (inGear >= 60) (100 - 250.0 * lug / inGear - 150.0 * over / inGear).coerceIn(0.0, 100.0).toInt() else null

            // Stops: ordinary ones scored on how evenly the brake was squeezed, emergency ones on grip used.
            val stops = Braking.stops(list)
            val calm = stops.filter { it.peakG < 0.5 && it.jerkG != null }
            val stopSmooth = if (calm.size >= 3) score(calm.map { it.jerkG!! }.average() / 0.25) else null
            val emergency = stops.filter { it.peakG >= 0.5 }
            val grip = if (emergency.isNotEmpty()) Math.round(emergency.map { it.gripUsed }.average() * 100).toInt() else null

            return RiderMetrics(moving, smooth, throttle, anticipation, steady, gearFit, eco(list, sweetKmh), stopSmooth, grip, hard, km)
        }

        /** The eco part alone: replays the live meter over the ride and counts the seconds it called economical. */
        fun eco(list: List<Sample>, sweetKmh: Int): Int? {
            if (list.count { (it.speedKmh ?: 0) > 5 } < MIN_MOVING_S) return null
            val meter = Eco.Meter()
            var n = 0; var good = 0
            for (s in list) {
                val v = meter.push(s.tMs, s.speedKmh ?: 0, s.rpm ?: 0, s.gear ?: 0, s.throttlePct ?: 0, s.brake == true, sweetKmh)
                if (v != null) { n++; if (v >= Eco.GOOD) good++ }
            }
            return if (n >= 60) Math.round(good * 100.0 / n).toInt() else null
        }

        /** [smooth] for riding whose squared jerk averages [meanSquare]. */
        internal fun smooth(meanSquare: Double): Int = score(maxOf(0.0, sqrt(meanSquare) - JERK_FLOOR) / JERK_SCALE)

        /** 100 at zero, easing down: 1.0 of [x] is about 37. */
        private fun score(x: Double): Int = Math.round(100 * exp(-x)).toInt().coerceIn(0, 100)
    }
}
