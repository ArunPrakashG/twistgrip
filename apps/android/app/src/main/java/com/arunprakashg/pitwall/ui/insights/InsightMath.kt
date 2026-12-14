package com.arunprakashg.pitwall.ui.insights

import com.arunprakashg.pitwall.analytics.BrakeLevel
import com.arunprakashg.pitwall.analytics.Braking
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.HardBrake
import com.arunprakashg.pitwall.analytics.Stop
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.analytics.THROTTLE_CLOSED_PCT
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.fuel.TANK_LITRES
import java.util.Calendar

/** What a month of rides says about how you ride. Samples are one a second, so one sample is one second. */
class Insights(
    val rides: Int,
    val km: Double,
    val ridingS: Long,
    /** Typical rpm at each upshift, by the gear shifted out of; empty without gear data. */
    val upshifts: Map<Int, Int>,
    val upshiftRpm: Int?,
    val upshiftCount: Int,
    val enginePct: Int?,
    val presses: Int,
    val pressesPer10Km: Double?,
    val revBands: List<RevBand>,
    val busiestHour: Int?,
    val busiestHourS: Long,
    val before10Pct: Int?,
    val earliestStartMs: Long?,
    /** km/h per 1,000 rpm in each gear, from the bike's own speed and rpm. */
    val ratios: Map<Int, Double> = emptyMap(),
    /** Speed and rpm at each upshift, for the chart. */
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
    /** Riding seconds by the hour the ride started. */
    val hourS: LongArray = LongArray(24),
    /** Every upshift the recorder counted, and the ones made with the throttle held open (no clutch). */
    val upshiftsTotal: Int = 0,
    val clutchlessUpshifts: Int = 0,
    /** Economy by cruising speed, from stretches where the gauge stepped down. */
    val econBands: List<EconBand> = emptyList(),
    /** The speed band that returns the most, from [econBands]; null until there is enough riding. */
    val sweet: EconBand? = null,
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

    fun of(rides: List<Ride>, samples: List<Sample>, sweetNow: Int = Eco.DEFAULT_SWEET_KMH): Insights {
        val byRide = samples.groupBy { it.rideId }

        // Upshifts: the rpm just before the gear goes up by one.
        val shiftRpms = HashMap<Int, MutableList<Int>>()
        // Slowing: speed lost with the brake on versus rolled off.
        var brakeLoss = 0L
        var engineLoss = 0L
        val bandS = LongArray(BANDS.size)
        val perGear = HashMap<Int, MutableList<Double>>()
        val points = ArrayList<Pair<Int, Int>>()
        val rollOffs = ArrayList<Long>()
        val stops = ArrayList<HardBrake>()
        val standstills = ArrayList<Stop>()
        val perRide = ArrayList<RiderMetrics>()
        val kmOf = rides.associate { it.id to it.distanceKm }

        var movingS = 0L
        var fastS = 0L
        val econKm = HashMap<Int, Double>()
        val econL = HashMap<Int, Double>()
        val econN = HashMap<Int, Int>()
        // Cut each ride at its stops: speed before a break against speed after is not slowing down.
        var breaks = 0; var breakS = 0L; var longestBreakS = 0L; var ridesWithBreaks = 0
        for ((_, whole) in byRide) {
            val cuts = RideMath.stops(whole)
            if (cuts.isNotEmpty()) { ridesWithBreaks++; breaks += cuts.size; breakS += cuts.sumOf { it.seconds }; longestBreakS = maxOf(longestBreakS, cuts.maxOf { it.seconds }) }
        }
        for ((_, list, segKm) in parts(byRide, kmOf)) {
            stops += Braking.detect(list)
            standstills += Braking.stops(list)
            perRide += RiderMetrics.of(list, segKm, sweetNow)
            econStretches(list) { band, km, litres ->
                econKm[band] = (econKm[band] ?: 0.0) + km
                econL[band] = (econL[band] ?: 0.0) + litres
                econN[band] = (econN[band] ?: 0) + 1
            }
            for (s in list) s.speedKmh?.let { if (it > 0) { movingS++; if (it >= 90) fastS++ } }
            for (i in list.indices) {
                val s = list[i]
                val g = s.gear; val v = s.speedKmh; val r = s.rpm
                if (g != null && g in 1..8 && v != null && v > 5 && r != null && r > 1_500) perGear.getOrPut(g) { ArrayList() } += v * 1000.0 / r
                // A press while moving: look back for the moment the throttle shut. Straight from throttle to
                // brake counts as no roll-off at all; shut for the whole look-back counts as the look-back.
                if (i > 0 && s.brake == true && list[i - 1].brake != true && (v ?: 0) > 15) {
                    val open = (i - 1 downTo maxOf(0, i - ROLL_OFF_LOOK_BACK)).firstOrNull { (list[it].throttlePct ?: 0) > THROTTLE_CLOSED_PCT }
                    rollOffs += when (open) {
                        i - 1 -> 0L
                        null -> list[i].tMs - list[maxOf(0, i - ROLL_OFF_LOOK_BACK)].tMs
                        else -> list[i].tMs - list[open + 1].tMs
                    }
                }
            }
            for (i in 1 until list.size) {
                val a = list[i - 1]; val b = list[i]
                val ga = a.gear; val gb = b.gear; val rpm = a.rpm
                if (ga != null && gb != null && ga in 1..8 && gb == ga + 1 && rpm != null && rpm > 0) {
                    shiftRpms.getOrPut(ga) { ArrayList() } += rpm
                    if (points.size < 300) points += (a.speedKmh ?: 0) to rpm
                }
                val sa = a.speedKmh; val sb = b.speedKmh
                if (sa != null && sb != null && sb < sa) {
                    if (b.brake == true || a.brake == true) brakeLoss += sa - sb else engineLoss += sa - sb
                }
            }
            for (s in list) {
                val rpm = s.rpm ?: continue
                val idx = BANDS.indexOfFirst { rpm in it.second }
                if (idx >= 0) bandS[idx]++
            }
        }
        val all = shiftRpms.values.flatten()
        val totalBand = bandS.sum()
        val bands = econKm.keys.sorted().map { EconBand(it, econKm.getValue(it), econKm.getValue(it) / econL.getValue(it), econN.getValue(it)) }
        val sweet = bands.filter { it.km >= SWEET_MIN_KM && it.stretches >= SWEET_MIN_STRETCHES }.maxByOrNull { it.kmpl }
        val ratios = perGear.filterValues { it.size >= 5 }.toSortedMap().mapValues { (_, xs) -> xs.sorted()[xs.size / 2] }

        // When: riding seconds by hour of day the ride started.
        val hourS = LongArray(24)
        var before10 = 0L
        var earliest: Long? = null
        var earliestMin = Int.MAX_VALUE
        val cal = Calendar.getInstance()
        for (r in rides) {
            cal.timeInMillis = r.startMs
            val h = cal.get(Calendar.HOUR_OF_DAY)
            hourS[h] += r.durationS
            if (h < 10) before10 += r.durationS
            val m = h * 60 + cal.get(Calendar.MINUTE)
            if (m < earliestMin) { earliestMin = m; earliest = r.startMs }
        }
        val riding = rides.sumOf { it.durationS }
        val km = rides.sumOf { it.distanceKm }
        val presses = rides.sumOf { it.brakeCount }
        val busiest = hourS.indices.maxByOrNull { hourS[it] }?.takeIf { hourS[it] > 0 }

        return Insights(
            rides = rides.size,
            km = km,
            ridingS = riding,
            upshifts = shiftRpms.toSortedMap().mapValues { median(it.value) },
            upshiftRpm = if (all.isEmpty()) null else median(all),
            upshiftCount = all.size,
            enginePct = (brakeLoss + engineLoss).takeIf { it > 0 }?.let { Math.round(engineLoss * 100.0 / it).toInt() },
            presses = presses,
            pressesPer10Km = if (km >= 1) presses * 10 / km else null,
            revBands = if (totalBand == 0L) emptyList() else BANDS.mapIndexed { i, b -> RevBand(b.first, bandS[i], Math.round(bandS[i] * 100.0 / totalBand).toInt()) },
            busiestHour = busiest,
            busiestHourS = busiest?.let { hourS[it] } ?: 0,
            before10Pct = if (riding > 0) Math.round(before10 * 100.0 / riding).toInt() else null,
            earliestStartMs = earliest,
            ratios = ratios,
            shiftPoints = points,
            rollOffS = if (rollOffs.isEmpty()) null else rollOffs.average() / 1000,
            hardStops = stops.count { it.level >= BrakeLevel.HARD },
            firmStops = stops.size,
            panicStops = stops.count { it.level == BrakeLevel.PANIC },
            hardestStop = stops.maxByOrNull { it.peakG },
            stopsToZero = standstills,
            rider = if (perRide.isEmpty()) null else RiderMetrics.combine(perRide),
            hourS = hourS,
            upshiftsTotal = rides.sumOf { it.upshifts },
            clutchlessUpshifts = rides.sumOf { it.clutchlessUpshifts },
            econBands = bands,
            sweet = sweet,
            sweetFromGearKmh = ratios.entries.maxByOrNull { it.key }?.takeIf { it.key >= 5 }?.let { (Math.round(it.value * 4 / 5) * 5).toInt() },
            fastPct = if (movingS >= 300) Math.round(fastS * 100.0 / movingS).toInt() else null,
            idlePct = if (totalBand > 0) Math.round(bandS[0] * 100.0 / totalBand).toInt() else null,
            breaks = breaks,
            breakS = breakS,
            longestBreakS = longestBreakS,
            ridesWithBreaks = ridesWithBreaks,
        )
    }

    /** Only the rider scores, for a month being compared against; null with nothing to score. */
    fun rider(rides: List<Ride>, samples: List<Sample>, sweetNow: Int = Eco.DEFAULT_SWEET_KMH): RiderMetrics? {
        val per = parts(samples.groupBy { it.rideId }, rides.associate { it.id to it.distanceKm }).map { (_, seg, km) -> RiderMetrics.of(seg, km, sweetNow) }
        return if (per.isEmpty()) null else RiderMetrics.combine(per)
    }

    /** Each ride cut at its stops, with each piece's distance: speed before a break against speed after is not slowing down. */
    private fun parts(byRide: Map<Long, List<Sample>>, kmOf: Map<Long, Double>): List<Triple<Long, List<Sample>, Double>> =
        byRide.flatMap { (rideId, whole) ->
            RideMath.segments(whole).map { seg ->
                val a = seg.firstNotNullOfOrNull { it.odoKm }; val b = seg.lastOrNull { it.odoKm != null }?.odoKm
                val km = if (a != null && b != null) (b - a).coerceAtLeast(0.0) else (kmOf[rideId] ?: 0.0) * seg.size / whole.size
                Triple(rideId, seg, km)
            }
        }

    /** Samples (about a second each) looked back over for where the throttle shut before a press. */
    private const val ROLL_OFF_LOOK_BACK = 10
    private const val SWEET_MIN_KM = 8.0
    private const val SWEET_MIN_STRETCHES = 2
    /** A stretch has to burn at least this much of the gauge (0.22 L) and cover this far for the economy to mean anything. */
    private const val STRETCH_MIN_STEPS = 2
    private const val STRETCH_MIN_KM = 3.0

    /**
     * Economy by speed. The gauge steps down in whole percent (0.11 L), so a single step says little;
     * a stretch runs from one step to a later one that is at least [STRETCH_MIN_STEPS] lower, and
     * its economy is the distance over the fuel between the two. [each] gets the 10 km/h band of the
     * stretch's moving average, its distance and its litres. The gauge only counts as having dropped
     * when it goes below its lowest reading so far, so the sender wobbling up and down adds nothing.
     */
    private fun econStretches(list: List<Sample>, each: (band: Int, km: Double, litres: Double) -> Unit) {
        var low = Int.MAX_VALUE
        var a = -1
        for (i in list.indices) {
            if ((list[i].speedKmh ?: 0) <= 0) continue   // parked, the sender reads the tank at a lean
            val f = list[i].fuelPct ?: continue
            if (f >= low) continue
            low = f
            if (a == -1) { a = i; continue }
            val steps = list[a].fuelPct!! - f
            if (steps < STRETCH_MIN_STEPS) continue
            val km = (list[i].odoKm ?: continue) - (list[a].odoKm ?: continue)
            val moving = (a..i).mapNotNull { list[it].speedKmh }.filter { it > 0 }
            if (km >= STRETCH_MIN_KM && moving.size >= 60) each((moving.average().toInt() / 10) * 10, km, steps / 100.0 * TANK_LITRES)
            a = i
        }
    }

    /** Median, rounded to the nearest 100 rpm. */
    private fun median(xs: List<Int>): Int {
        val s = xs.sorted()
        val m = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        return Math.round(m / 100.0).toInt() * 100
    }
}
