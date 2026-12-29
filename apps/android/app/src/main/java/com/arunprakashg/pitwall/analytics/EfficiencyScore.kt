package com.arunprakashg.pitwall.analytics

import com.arunprakashg.pitwall.data.rides.Sample
import kotlin.math.floor

/**
 * The efficiency score: how efficiently a rider uses a bike over the last [WINDOW_DAYS], never a
 * safety rating. A port of the server's `score.rs`, which still scores group rides; the two must
 * agree number for number, and `services/api/spec/vectors/score-1.efficiency.json` holds both to the same figures.
 * Bump [FORMULA] with the server's when the sums change, here or in [RiderMetrics]. Scores the phone has kept are
 * then worked out again.
 */
object EfficiencyScore {
    const val FORMULA = 3
    const val WINDOW_DAYS = 90
    const val MIN_KM = 300.0
    const val MIN_RIDES = 5
    /** Below this share of the weights there's too little riding to call it a score. */
    private const val MIN_WEIGHT = 50
    /** The highest throttle reading that still means shut; the same as [RiderMetrics] uses. */
    private const val THROTTLE_CLOSED_PCT = 8

    /** First guesses for each model, to tune on real rides. Only the RTR 310 has been ridden with the app. */
    class Limits(val sweetKmh: Int, val lugRpm: Int, val overRpm: Int, val tested: Boolean)

    fun limits(model: String?): Limits = when (model) {
        "rtr310" -> Limits(60, 2_800, 8_000, tested = true)
        "rr310", "apache-n597" -> Limits(60, 2_800, 8_000, tested = false)
        "rtr160-180", "apache-newer" -> Limits(50, 2_500, 8_000, tested = false)
        else -> Limits(60, 2_800, 8_000, tested = false)
    }

    /** The parts, in the order the card lists them, with their weights. */
    val WEIGHTS = listOf(
        "eco" to 40, "smooth" to 10, "throttle" to 5, "steady" to 5, "anticipation" to 8,
        "stop_smooth" to 7, "engine_braking" to 10, "gear_fit" to 10, "shifts" to 5,
    )

    /** One ride's parts (null where it had too little of that riding), its moving seconds and hard stops. */
    class RideParts(val parts: Map<String, Int?>, val movingS: Int, val hardBrakes: Int) {
        fun encode(): String = (listOf("$movingS", "$hardBrakes") + WEIGHTS.map { (k, _) -> parts[k]?.toString() ?: "" }).joinToString(",")

        companion object {
            fun decode(s: String): RideParts? = runCatching {
                val xs = s.split(",")
                if (xs.size != WEIGHTS.size + 2) return null
                RideParts(WEIGHTS.mapIndexed { i, (k, _) -> k to xs[i + 2].toIntOrNull() }.toMap(), xs[0].toInt(), xs[1].toInt())
            }.getOrNull()
        }
    }

    /** The server's `metrics`: the parts [RiderMetrics] shares, plus the mean eco value, engine braking and shifts. */
    fun parts(list: List<Sample>, limits: Limits): RideParts {
        val m = RiderMetrics.of(list, 0.0, limits.sweetKmh)
        val stops = m.hardBrakes
        if (m.movingS < 60) return RideParts(emptyMap(), m.movingS, stops)
        return RideParts(
            mapOf(
                "eco" to ecoMean(list, limits.sweetKmh), "smooth" to m.smooth, "throttle" to m.throttle, "steady" to m.steady,
                "anticipation" to m.anticipation, "stop_smooth" to m.stopSmooth, "engine_braking" to engineBraking(list),
                "gear_fit" to gearFit(list, limits), "shifts" to shifts(list, limits),
            ),
            m.movingS, stops,
        )
    }

    class Overall(val score: Int, val parts: Map<String, Int>)

    /** Moving-time weighted mean of each part, weighted together, less a penalty for hard stops. */
    fun overall(rides: List<RideParts>, hardBrakes: Int, km: Double): Overall? {
        val movingS = rides.sumOf { it.movingS.toLong() }
        val parts = LinkedHashMap<String, Int>()
        var sum = 0.0; var weight = 0
        for ((name, w) in WEIGHTS) {
            val scored = rides.mapNotNull { r -> r.parts[name]?.let { it.toDouble() to r.movingS.toLong() } }
            val time = scored.sumOf { it.second }
            if (time == 0L) continue
            val mean = scored.sumOf { (v, s) -> v * s } / time
            parts[name] = round(mean)
            sum += mean * w; weight += w
        }
        if (weight < MIN_WEIGHT) return null
        return Overall(round((sum / weight - brakePenalty(hardBrakes, km, movingS)).coerceIn(0.0, 100.0)), parts)
    }

    fun enoughRiding(km: Double, rides: Int) = km >= MIN_KM && rides >= MIN_RIDES

    private fun brakePenalty(hardBrakes: Int, km: Double, movingS: Long): Double {
        if (km < 1.0) return 0.0
        val avgKmh = km / (maxOf(movingS, 1L) / 3600.0)
        val allowed = if (avgKmh < 35.0) 2.0 else 1.0
        return (hardBrakes * 100.0 / km - allowed).coerceIn(0.0, 10.0)
    }

    /** Kotlin's `Math.round` for doubles, as the server writes it. */
    private fun round(x: Double): Int = floor(x + 0.5).toInt()

    private fun speed(s: Sample) = s.speedKmh ?: 0

    /** The mean of the live eco meter over the ride, in %. */
    private fun ecoMean(list: List<Sample>, sweet: Int): Int? {
        val meter = Eco.Meter()
        var n = 0; var sum = 0.0
        for (s in list) {
            val v = meter.push(s.tMs, speed(s), s.rpm ?: 0, s.gear ?: 0, s.throttlePct ?: 0, s.brake == true, sweet) ?: continue
            n++; sum += v.toDouble()
        }
        return if (n >= 60) round(sum * 100.0 / n) else null
    }

    private fun gearFit(list: List<Sample>, limits: Limits): Int? {
        var lug = 0; var over = 0; var inGear = 0
        for (s in list) {
            val v = s.speedKmh ?: continue; val r = s.rpm ?: continue
            if (v <= 5 || (s.gear ?: 0) < 1) continue
            inGear++
            if (r < limits.lugRpm && (s.throttlePct ?: 0) >= 35) lug++
            if (r > limits.overRpm) over++
        }
        if (inGear < 60) return null
        val bad = 250.0 * lug / inGear + 150.0 * over / inGear
        return (100.0 - bad).coerceIn(0.0, 100.0).toInt()
    }

    /** Share of the speed shed with the throttle shut that went to the engine rather than the brake. A best guess: the clutch isn't visible. */
    private fun engineBraking(list: List<Sample>): Int? {
        if (list.none { it.gear != null }) return null   // a scooter sends no gear, so nothing says what the engine did
        var engine = 0.0; var total = 0.0; var secs = 0
        for (i in 1 until list.size) {
            val a = list[i - 1]; val b = list[i]
            val sa = a.speedKmh ?: continue; val sb = b.speedKmh ?: continue
            val dt = (b.tMs - a.tMs) / 1000.0
            if (dt <= 0.0 || dt > 1.5 || sb >= sa || sa < 15 || (b.throttlePct ?: 100) > THROTTLE_CLOSED_PCT) continue
            val energy = (sa * sa - sb * sb).toDouble()
            total += energy; secs++
            if (b.brake != true && (b.gear ?: 0) >= 1 && (b.rpm ?: 0) >= 1_800) engine += energy
        }
        return if (secs >= 30) round(minOf(engine / total / 0.6 * 100.0, 100.0)) else null
    }

    /** Where gear changes landed: an upshift that lugs, a downshift that over-revs. */
    private fun shifts(list: List<Sample>, limits: Limits): Int? {
        var all = 0; var bad = 0
        for (i in 1 until list.size) {
            val a = list[i - 1]; val b = list[i]
            val ga = a.gear ?: continue; val gb = b.gear ?: continue; val ra = a.rpm ?: continue; val rb = b.rpm ?: continue
            if (ga < 1 || gb < 1 || ga == gb || speed(a) <= 5 || speed(b) <= 5 || b.tMs - a.tMs > 1_500) continue
            all++
            val landedBadly = if (gb > ga) rb < limits.lugRpm && (b.throttlePct ?: 0) >= 35 else rb > limits.overRpm || rb - ra > 3_000
            if (landedBadly) bad++
        }
        return if (all >= 10) round(100.0 - 100.0 * bad / all) else null
    }
}
