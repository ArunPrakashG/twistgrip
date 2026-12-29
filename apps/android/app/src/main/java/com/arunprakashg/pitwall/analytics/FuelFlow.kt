package com.arunprakashg.pitwall.analytics

import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.live.Source

/**
 * An estimate of how fast the engine is burning fuel, from rpm and throttle. The bike does not
 * report a fuel flow, so this is a model, not a measurement, and the UI says so.
 *
 * Injected fuel follows air, and air follows revs times load. So: a small idle burn, plus a term
 * that grows with rpm and with how far the throttle is open. With the throttle shut in gear above
 * idle the injectors cut fuel completely (overrun), so that burns nothing.
 *
 * The constants are first guesses for a 300 cc single (about 0.5 L/h at idle, about 1.7 L/h
 * cruising at 60 km/h, about 9 L/h flat out at 9,000 rpm) and are meant to be tuned against tank
 * fills. [Live.avgKmpl] from the cluster is the cross-check.
 */
object FuelFlow {
    const val IDLE_LPH = 0.5
    private const val K = 0.9

    /** Multiplier fitted from rides where the gauge gave a trustworthy drop ([Calibration]); 1.0 until then. */
    @Volatile var scale = 1.0

    /** Whether the model says anything about the engine behind [from]. A scooter's automatic gearbox and small engine are not in it. */
    fun fits(from: Source): Boolean = from == Source.Demo || !BikeRepository.model.value.sendsBars

    /** The model before [scale], so calibration compares like with like. */
    fun rawLph(rpm: Int, throttlePct: Int, gear: Int, speedKmh: Int): Double {
        if (rpm < 600) return 0.0
        if (throttlePct <= THROTTLE_CLOSED_PCT && gear >= 1 && rpm > 1_500 && speedKmh >= 20) return 0.0
        val load = 0.15 + 0.85 * throttlePct.coerceIn(0, 100) / 100.0
        return IDLE_LPH + K * (rpm / 1_000.0) * load
    }

    /** Litres an hour at this instant, with the fitted [scale]. */
    fun litresPerHour(rpm: Int, throttlePct: Int, gear: Int, speedKmh: Int): Double =
        rawLph(rpm, throttlePct, gear, speedKmh) * scale

    /**
     * Smooths [litresPerHour] over about a second of frames and adds up what was burnt since
     * [reset], on top of the litres it started with. Frames more than [MAX_GAP_MS] apart (a dropout) are not integrated across.
     */
    class Meter(private val alpha: Double = 0.3, startLitres: Double = 0.0) {
        /** Smoothed litres an hour; null before the first frame. */
        var lph: Double? = null
            private set
        var litres = startLitres
            private set
        var km = 0.0
            private set
        private var lastMs = 0L

        fun push(nowMs: Long, rpm: Int, throttlePct: Int, gear: Int, speedKmh: Int) {
            val x = litresPerHour(rpm, throttlePct, gear, speedKmh)
            val prev = lph
            lph = if (prev == null) x else prev + alpha * (x - prev)
            val dtMs = nowMs - lastMs
            if (lastMs != 0L && dtMs in 1..MAX_GAP_MS) {
                val h = dtMs / 3_600_000.0
                litres += x * h
                km += speedKmh * h
            }
            lastMs = nowMs
        }

        fun reset() { lph = null; litres = 0.0; km = 0.0; lastMs = 0L }
    }

    const val MAX_GAP_MS = 1_500L

    /**
     * What the unscaled model says a ride burned, from its samples (about a second apart). Kilometres ridden while the
     * phone heard nothing burn what the rest of the ride did.
     */
    fun rawLitres(samples: List<com.arunprakashg.pitwall.data.rides.Sample>): Double {
        var litres = 0.0
        var heard = 0.0; var unheard = 0.0
        for (i in 1 until samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            val dt = b.tMs - a.tMs
            if (dt <= 0) continue
            val ao = a.odoKm; val bo = b.odoKm
            val km = if (ao != null && bo != null) (bo - ao).coerceAtLeast(0.0) else 0.0
            if (dt > MAX_GAP_MS * 2) { unheard += km; continue }
            heard += km
            litres += rawLph(a.rpm ?: 0, a.throttlePct ?: 0, a.gear ?: 0, a.speedKmh ?: 0) * dt / 3_600_000.0
        }
        return if (heard >= MIN_HEARD_KM) litres * (heard + unheard) / heard else litres
    }

    /** Less heard than this says nothing of what a kilometre burns. */
    private const val MIN_HEARD_KM = 0.5

    /**
     * Fits [scale] so the model matches the gauge, over every ride with a gauge reading. It needs [MIN_RIDES] of
     * them that used [MIN_DROP_PCT] of the gauge between them, at [pointLitres] a point; one ride's drop is mostly rounding, so
     * a ride that shows none counts too. Returns the new scale, or null when there is not enough to go on.
     */
    fun fit(pairs: List<Pair<Double, Double>>, pointLitres: Double): Double? {
        // pair = (gauge litres, raw model litres)
        val good = pairs.filter { it.second > 0 }
        if (good.size < MIN_RIDES || good.sumOf { it.first } < MIN_DROP_PCT * pointLitres) return null
        return (good.sumOf { it.first } / good.sumOf { it.second }).coerceIn(0.6, 1.6)
    }

    const val MIN_DROP_PCT = 18
    const val MIN_RIDES = 3
}
