package com.arunprakashg.pitwall.ui.insights

import com.arunprakashg.pitwall.analytics.BrakeLevel
import com.arunprakashg.pitwall.analytics.Braking
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.HardBrake
import com.arunprakashg.pitwall.analytics.Stop
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.analytics.THROTTLE_CLOSED_PCT
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.rides.RideCounts
import java.util.Calendar
import java.util.SortedMap
import java.util.TreeMap

/** What a month of rides says about how you ride. Times come from the clock on each sample, which are a little over a second apart. */
class Insights(
    val rides: Int,
    val km: Double,
    val ridingS: Long,
    /** Typical rpm at each upshift, by the gear shifted out of; empty without gear data. */
    val upshifts: Map<Int, Int>,
    val upshiftRpm: Int?,
    val upshiftCount: Int,
    /** Of the speed lost, the share the engine took: throttle shut, in gear, off idle, no brake. [brakePct] is with the brake on; drag, hills and coasting are the rest. */
    val enginePct: Int?,
    val brakePct: Int?,
    val presses: Int,
    val pressesPer10Km: Double?,
    val revBands: List<RevBand>,
    val before10Pct: Int?,
    val earliestStartMs: Long?,
    /** km/h per 1,000 rpm in each gear, from the bike's own speed and rpm. */
    val ratios: Map<Int, Double> = emptyMap(),
    /** Speed and rpm at every upshift. */
    val shiftPoints: List<Pair<Int, Int>> = emptyList(),
    /** Seconds from closing the throttle to pressing the brake, on average. */
    val rollOffS: Double? = null,
    /** Stops harder than 0.5 g: over 17.7 km/h lost in one second. */
    val hardStops: Int = 0,
    /** Every firm, hard or panic stop ([BrakeLevel]), the hardest of them, and the counts by level. */
    val firmStops: Int = 0,
    val panicStops: Int = 0,
    val hardestStop: HardBrake? = null,
    /** Every stop to a standstill from 30 km/h or more with the brake on, for the stopping-distance table. */
    val stopsToZero: List<Stop> = emptyList(),
    /** How the month was ridden, from the samples; null when there were none. */
    val rider: RiderMetrics? = null,
    /** Riding seconds by hour of day. */
    val hourS: LongArray = LongArray(24),
    /** Every upshift the recorder counted, and the ones made with the throttle held open (no clutch). */
    val upshiftsTotal: Int = 0,
    val clutchlessUpshifts: Int = 0,
    /** Economy by cruising speed, from stretches where the gauge stepped down. */
    val econBands: List<EconBand> = emptyList(),
    /** The speed band that returns the most, from [econBands]; null until there is enough riding, or when they are [level]. */
    val sweet: EconBand? = null,
    /** Enough riding at several speeds, and they all come out much the same: none of them is the cheapest. */
    val level: Boolean = false,
    /** Top gear's km/h at 4,000 rpm, rounded to 5: the fallback when the gauge has not given a [sweet] band. */
    val sweetFromGearKmh: Int? = null,
    /** Share of moving time at 90 km/h or more, in percent. */
    val fastPct: Int? = null,
    /** Share of riding time under 2,000 rpm: idling, crawling and coasting. */
    val idlePct: Int? = null,
    /** Stops a ride was joined across: fuel, tea, a rest. Time off the bike is not riding time. */
    val breaks: Int = 0,
    val breakS: Long = 0,
    val longestBreakS: Long = 0,
    val ridesWithBreaks: Int = 0,
)

class RevBand(val label: String, val seconds: Long, val pct: Int)

/** Economy over riding between [fromKmh] and [fromKmh] + 10, with the distance and stretches it rests on. */
class EconBand(val fromKmh: Int, val km: Double, val kmpl: Double, val stretches: Int)

object InsightMath {
    private val BANDS = listOf(
        "Idle, under 2,000 rpm" to (0 until 2_000),
        "2,000 – 4,000 rpm" to (2_000 until 4_000),
        "4,000 – 6,000 rpm" to (4_000 until 6_000),
        "6,000 – 8,000 rpm" to (6_000 until 8_000),
        "Over 8,000 rpm" to (8_000 until Int.MAX_VALUE),
    )

    fun monthStart(now: Long = System.currentTimeMillis()): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Everything a month needs from one ride's samples, and [shifts] as its frames show them when the phone still has those. */
    internal fun sums(ride: Ride, samples: List<Sample>, shifts: List<RideCounts.Shift>? = null): RideSums {
        // Upshifts: the rpm just before the gear goes up by one. Samples show it up to a second early.
        val upshifts = ArrayList<RideSums.Upshift>()
        shifts?.mapTo(upshifts) { RideSums.Upshift(it.gear, it.kmh, it.rpm) }
        // Slowing: speed lost with the brake on, on the engine, and to anything else.
        var brakeLoss = 0L
        var engineLoss = 0L
        var otherLoss = 0L
        val bandMs = LongArray(BANDS.size)
        val ratios = HashMap<Int, HashMap<Int, Int>>()
        var rollOffs = 0
        var rollOffMs = 0L
        val stops = ArrayList<HardBrake>()
        val standstills = ArrayList<Stop>()
        val rider = ArrayList<RideSums.Scored>()
        var moving = 0
        var fast = 0
        val econ = HashMap<Int, RideSums.Econ>()
        // Cut the ride at each long silence: speed before a break against speed after is not slowing down.
        val parts = parts(ride, samples)
        for ((list, segKm) in parts) {
            stops += Braking.detect(list)
            standstills += Braking.stops(list)
            rider += RideSums.Scored(RiderMetrics.of(list, segKm), Eco.SWEETS.map { RiderMetrics.eco(list, it) })
            econStretches(list) { band, km, points ->
                val e = econ[band]
                econ[band] = RideSums.Econ((e?.km ?: 0.0) + km, (e?.points ?: 0) + points, (e?.stretches ?: 0) + 1)
            }
            for (s in list) s.speedKmh?.let { if (it > 0) { moving++; if (it >= 90) fast++ } }
            for (i in list.indices) {
                val s = list[i]
                val g = s.gear; val v = s.speedKmh; val r = s.rpm
                if (g != null && g in 1..8 && v != null && v > 5 && r != null && r > 1_500) ratios.getOrPut(g) { HashMap() }.merge(Math.round(v * 100_000.0 / r).toInt(), 1, Int::plus)
                // A press while moving: look back for the moment the throttle shut. Straight from throttle to
                // brake counts as no roll-off at all; shut for the whole look-back counts as the look-back.
                if (i > 0 && s.brake == true && list[i - 1].brake != true && (v ?: 0) > 15) {
                    val open = (i - 1 downTo maxOf(0, i - ROLL_OFF_LOOK_BACK)).firstOrNull { (list[it].throttlePct ?: 0) > THROTTLE_CLOSED_PCT }
                    rollOffs++
                    rollOffMs += when (open) {
                        i - 1 -> 0L
                        null -> list[i].tMs - list[maxOf(0, i - ROLL_OFF_LOOK_BACK)].tMs
                        else -> list[i].tMs - list[open + 1].tMs
                    }
                }
            }
            for (i in 1 until list.size) {
                val a = list[i - 1]; val b = list[i]
                val ga = a.gear; val gb = b.gear; val rpm = a.rpm
                if (shifts == null && ga != null && gb != null && ga in 1..8 && gb == ga + 1 && rpm != null && rpm > 0) upshifts += RideSums.Upshift(ga, a.speedKmh ?: 0, rpm)
                val sa = a.speedKmh; val sb = b.speedKmh
                if (sa != null && sb != null && sb < sa) {
                    when {
                        b.brake == true || a.brake == true -> brakeLoss += sa - sb
                        // As the efficiency score counts it: with the clutch in or in neutral the engine holds nothing back.
                        (b.throttlePct ?: 100) <= THROTTLE_CLOSED_PCT && (b.gear ?: 0) >= 1 && (b.rpm ?: 0) >= ENGINE_BRAKING_RPM -> engineLoss += sa - sb
                        else -> otherLoss += sa - sb
                    }
                }
                if (rpm == null) continue
                val idx = BANDS.indexOfFirst { rpm in it.second }
                if (idx >= 0) bandMs[idx] += RideMath.heldMs(a, b)
            }
        }
        return RideSums(
            ridden = RideMath.stretches(samples).map { it.first().tMs to it.last().tMs },
            breakS = RideMath.stops(samples).map { it.seconds },
            upshifts, brakeLoss, engineLoss, otherLoss, bandMs, ratios, rollOffs, rollOffMs, stops, standstills, moving, fast, econ, rider,
            figures = FigureSums.of(ride, samples),
        )
    }

    /** The month, added up from each ride and what its samples came to; a ride without samples has no [sums]. */
    internal fun of(rides: List<Ride>, sums: Map<Long, RideSums>, sweetNow: Int = Eco.DEFAULT_SWEET_KMH): Insights {
        // In the order the rides were recorded, whatever order they are listed in.
        val all = sums.toSortedMap().values
        val shifts = all.flatMap { it.upshifts }
        val stops = all.flatMap { it.hardStops }
        val breaks = all.flatMap { it.breakS }
        val bandMs = LongArray(BANDS.size) { b -> all.sumOf { it.bandMs[b] } }
        val totalBand = bandMs.sum()
        val moving = all.sumOf { it.moving }
        val rollOffs = all.sumOf { it.rollOffs }

        // What a point of the gauge holds is each bike's own, and can change as its fill-ups teach it ([GaugePoint]).
        val point = rides.associate { it.id to GaugePoint.litres(it) }
        val bands = sums.toSortedMap().flatMap { (id, s) -> s.econ.map { (band, e) -> band to (e to e.points * point.getValue(id)) } }
            .groupBy({ it.first }, { it.second }).toSortedMap().map { (band, xs) ->
                val km = xs.sumOf { it.first.km }
                EconBand(band, km, km / xs.sumOf { it.second }, xs.sumOf { it.first.stretches })
            }
        val known = bands.filter { it.km >= SWEET_MIN_KM && it.stretches >= SWEET_MIN_STRETCHES }
        val level = known.size > 1 && known.maxOf { it.kmpl } < known.minOf { it.kmpl } * LEVEL_WITHIN
        val sweet = if (level) null else known.maxByOrNull { it.kmpl }

        val perGear = TreeMap<Int, TreeMap<Int, Int>>()
        for (s in all) for ((gear, counts) in s.ratios) perGear.getOrPut(gear) { TreeMap() }.let { into -> counts.forEach { (r, n) -> into.merge(r, n, Int::plus) } }
        val ratios = perGear.filterValues { it.values.sum() >= 5 }.mapValues { (_, counts) -> middle(counts) / 100.0 }

        // When: riding seconds by hour of day, each stretch cut at the hours it crosses.
        val hourMs = LongArray(24)
        var earliest: Long? = null
        var earliestMin = Int.MAX_VALUE
        val cal = Calendar.getInstance()
        for (r in rides) {
            cal.timeInMillis = r.startMs
            val h = cal.get(Calendar.HOUR_OF_DAY)
            val ridden = sums[r.id]?.ridden ?: listOf(r.startMs to r.startMs + r.durationS * 1000)
            ridden.forEach { (a, b) -> addByHour(a, b, hourMs) }
            val m = h * 60 + cal.get(Calendar.MINUTE)
            if (m < earliestMin) { earliestMin = m; earliest = r.startMs }
        }
        val riding = rides.sumOf { it.durationS }
        val byHour = hourMs.sum()
        val brakeLoss = all.sumOf { it.brakeLoss }
        val engineLoss = all.sumOf { it.engineLoss }
        val slowed = brakeLoss + engineLoss + all.sumOf { it.otherLoss }
        val km = rides.sumOf { it.distanceKm }
        val presses = rides.sumOf { it.brakeCount }

        return Insights(
            rides = rides.size,
            km = km,
            ridingS = riding,
            upshifts = shifts.groupBy({ it.gear }, { it.rpm }).toSortedMap().mapValues { median(it.value) },
            upshiftRpm = if (shifts.isEmpty()) null else median(shifts.map { it.rpm }),
            upshiftCount = shifts.size,
            enginePct = if (slowed > 0) Math.round(engineLoss * 100.0 / slowed).toInt() else null,
            brakePct = if (slowed > 0) Math.round(brakeLoss * 100.0 / slowed).toInt() else null,
            presses = presses,
            pressesPer10Km = if (km >= 1) presses * 10 / km else null,
            revBands = if (totalBand == 0L) emptyList() else BANDS.mapIndexed { i, b -> RevBand(b.first, bandMs[i] / 1000, Math.round(bandMs[i] * 100.0 / totalBand).toInt()) },
            before10Pct = if (byHour > 0) Math.round(hourMs.take(10).sum() * 100.0 / byHour).toInt() else null,
            earliestStartMs = earliest,
            ratios = ratios,
            shiftPoints = shifts.map { it.speedKmh to it.rpm },
            rollOffS = if (rollOffs == 0) null else all.sumOf { it.rollOffMs }.toDouble() / rollOffs / 1000,
            hardStops = stops.count { it.level >= BrakeLevel.HARD },
            firmStops = stops.size,
            panicStops = stops.count { it.level == BrakeLevel.PANIC },
            hardestStop = stops.maxByOrNull { it.peakG },
            stopsToZero = all.flatMap { it.standstills },
            rider = rider(all, sweetNow),
            hourS = LongArray(24) { hourMs[it] / 1000 },
            upshiftsTotal = rides.sumOf { it.upshifts },
            clutchlessUpshifts = rides.sumOf { it.clutchlessUpshifts },
            econBands = bands,
            sweet = sweet,
            level = level,
            sweetFromGearKmh = ratios.entries.maxByOrNull { it.key }?.takeIf { it.key >= 5 }?.let { (Math.round(it.value * 4 / 5) * 5).toInt() },
            fastPct = if (moving >= 300) Math.round(all.sumOf { it.fast } * 100.0 / moving).toInt() else null,
            idlePct = if (totalBand > 0) Math.round(bandMs[0] * 100.0 / totalBand).toInt() else null,
            breaks = breaks.size,
            breakS = breaks.sum(),
            longestBreakS = breaks.maxOrNull() ?: 0,
            ridesWithBreaks = all.count { it.breakS.isNotEmpty() },
        )
    }

    /** The rider scores over several rides, with eco judged against [sweetNow]; null with nothing to score. */
    internal fun rider(sums: Collection<RideSums>, sweetNow: Int = Eco.DEFAULT_SWEET_KMH): RiderMetrics? {
        val sweet = Eco.SWEETS.indices.minBy { Math.abs(Eco.SWEETS[it] - sweetNow) }
        val per = sums.flatMap { it.rider }.map { it.metrics.withEco(it.eco[sweet]) }
        return if (per.isEmpty()) null else RiderMetrics.combine(per)
    }

    /** The ride cut at each long silence, with each piece's distance. */
    private fun parts(ride: Ride, whole: List<Sample>): List<Pair<List<Sample>, Double>> =
        RideMath.segments(whole).map { seg ->
            val a = seg.firstNotNullOfOrNull { it.odoKm }; val b = seg.lastOrNull { it.odoKm != null }?.odoKm
            seg to if (a != null && b != null) (b - a).coerceAtLeast(0.0) else ride.distanceKm * seg.size / whole.size
        }

    /** Adds the time from [fromMs] to [toMs] to the hours of the day it covers. */
    internal fun addByHour(fromMs: Long, toMs: Long, into: LongArray) {
        val cal = Calendar.getInstance()
        var at = fromMs
        while (at < toMs) {
            cal.timeInMillis = at
            val h = cal.get(Calendar.HOUR_OF_DAY)
            cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.HOUR_OF_DAY, 1)
            val next = minOf(toMs, cal.timeInMillis)
            into[h] += next - at
            at = next
        }
    }

    /** Under this the engine is near idle and holds little back. The efficiency score draws the line in the same place. */
    private const val ENGINE_BRAKING_RPM = 1_800

    /** Samples (about a second each) looked back over for where the throttle shut before a press. */
    private const val ROLL_OFF_LOOK_BACK = 10
    private const val SWEET_MIN_KM = 8.0
    private const val SWEET_MIN_STRETCHES = 2
    /** Closer together than this the gauge can't tell which speed is the cheapest. */
    private const val LEVEL_WITHIN = 1.03
    /** A stretch has to burn at least this much of the gauge (0.22 L) and cover this far for the economy to mean anything. */
    private const val STRETCH_MIN_STEPS = 2
    private const val STRETCH_MIN_KM = 3.0

    /**
     * Economy by speed. The gauge steps down in whole percent (0.11 L), so a single step says little;
     * a stretch runs from one step to a later one that is at least [STRETCH_MIN_STEPS] lower, and
     * its economy is the distance over the fuel between the two. [each] gets the 10 km/h band of the
     * stretch's moving average, its distance and the points it burned. The gauge only counts as having dropped
     * when it goes below its lowest reading so far, so the sender wobbling up and down adds nothing.
     * The first reading is somewhere inside a step, so the first stretch waits for the first step down.
     */
    private fun econStretches(ride: List<Sample>, each: (band: Int, km: Double, points: Int) -> Unit) = RideMath.fuelStretches(ride).forEach { list ->
        var low: Int? = null
        var a = -1
        for (i in list.indices) {
            if ((list[i].speedKmh ?: 0) <= 0) continue   // parked, the sender reads the tank at a lean
            val f = list[i].fuelPct ?: continue
            if (low == null) { low = f; continue }
            if (f >= low) continue
            low = f
            if (a == -1) { a = i; continue }
            val steps = list[a].fuelPct!! - f
            if (steps < STRETCH_MIN_STEPS) continue
            val km = (list[i].odoKm ?: continue) - (list[a].odoKm ?: continue)
            val moving = (a..i).mapNotNull { list[it].speedKmh }.filter { it > 0 }
            if (km >= STRETCH_MIN_KM && moving.size >= 60) each((moving.average().toInt() / 10) * 10, km, steps)
            a = i
        }
    }

    /** The middle of a list given as how many times each value came up. */
    private fun middle(counts: SortedMap<Int, Int>): Int {
        var left = counts.values.sum() / 2
        for ((v, n) in counts) { if (left < n) return v; left -= n }
        return counts.lastKey()
    }

    /** Median, rounded to the nearest 100 rpm. */
    private fun median(xs: List<Int>): Int {
        val s = xs.sorted()
        val m = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        return Math.round(m / 100.0).toInt() * 100
    }
}
