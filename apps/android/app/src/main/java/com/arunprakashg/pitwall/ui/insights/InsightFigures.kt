package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.rides.Usual
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A figure, or what it is still waiting for. */
sealed interface Figure<out T> {
    class Known<out T>(val value: T) : Figure<T>
    /** There are [have] of the [need] it takes. */
    class NotYet(val needs: Need, val have: Int, val need: Int) : Figure<Nothing>

    val orNull: T? get() = when (this) { is Known -> value; is NotYet -> null }
}

/** What a figure can be short of, and what its numbers count. */
enum class Need {
    /** Minutes ridden with the phone listening. */
    MINUTES,
    /** Minutes ridden with a position. */
    MINUTES_PLACED,
    /** Rides past a quarter of an hour, which show what this engine's warm is. */
    LONG_RIDES,
    COLD_STARTS,
    /** Kilometres with a GPS height. */
    KM_WITH_HEIGHT,
    /** Rides that went well into a second hour without a proper rest. */
    RIDES_PAST_AN_HOUR,
    /** Points off the fuel gauge, over rides with revs and throttle. */
    GAUGE_POINTS,
    /** The fuel model and the gauge are too far apart on this bike to split anything: 0 of 1. */
    FUEL_MODEL,
    /** Kilometres with a route from before this month. */
    EARLIER_KM,
    /** Earlier months with enough of this riding. */
    EARLIER_MONTHS,
    /** Enough of this riding this month: 0 of 1. */
    THIS_MONTH,
}

/** Six of the newer figures, for one month's rides. The other two take older rides: [InsightTrends] and [NewRoads]. */
class InsightFigures(
    val standing: Figure<Standing>,
    val cold: Figure<ColdEngine>,
    val hills: Figure<Hills>,
    val holding: Figure<Holding>,
    val fuel: Figure<FuelSplit>,
    val night: Figure<Night>,
) {
    /** Standing with the key on, between setting off and arriving. Ten minutes in one place is the rider's own stop, and left out. */
    class Standing(
        val standingS: Long,
        /** Standing and moving together: what [standingS] is a share of. */
        val riddenS: Long,
        val pct: Int,
        /** Standstills of five seconds or more, and the longest. */
        val stops: Int,
        val longestS: Long,
        /** All 24 hours, for a chart; an hour with little riding has no [Hour.pct]. */
        val byHour: List<Hour>,
        /** The hour that stands the largest share of its time. */
        val worst: Hour?,
    ) {
        class Hour(val hour: Int, val standingS: Long, val riddenS: Long, val pct: Int?)
    }

    /**
     * Cold starts, with warm judged against the reading this engine settles at on longer rides, so it holds whichever
     * way the sensor's unconfirmed offset turns out.
     */
    class ColdEngine(
        val starts: Int,
        /** Of [starts], how many ended before the engine was warm. */
        val endedCold: Int,
        /** The middle time to warm, over the starts that got there; null with fewer than three. */
        val minutesToWarm: Double?,
        /** While still cold: average and highest rpm, and the time over [FigureSums.HIGH_COLD_RPM]. */
        val typicalRpm: Int?,
        val topRpm: Int?,
        val highRevS: Long,
        val coldS: Long,
        val curve: Curve?,
    ) {
        /**
         * A usual warm-up, and the longest start that never got there. Each point is minutes from the start and how
         * much of the way to warm; either line is empty when no start was like that.
         */
        class Curve(val warmed: List<Pair<Float, Float>>, val cold: List<Pair<Float, Float>>)
    }

    class Hills(
        val climbM: Int,
        val descentM: Int,
        /** What the climb was measured over; rides without heights are missing from it. */
        val km: Double,
        val highest: Highest?,
    ) {
        /**
         * [gpsM] is above the GPS's own sea level, which can be up to 100 m off the real one (in Kerala it reads about
         * 90 m low), so a screen should not call it height above the sea. [aboveLowestM] is above the lowest point of
         * the same ride and has no such error.
         */
        class Highest(val rideId: Long, val atMs: Long, val gpsM: Int, val aboveLowestM: Int)
    }

    /** How smoothness holds on long rides. */
    class Holding(val hours: List<Hour>) {
        /**
         * [hour] is 2, 3 or 4 (4 and later). [smooth] is its smoothness score and [firstHour] that of the same rides'
         * first hour, both over the same mix of speeds.
         */
        class Hour(val hour: Int, val smooth: Int, val firstHour: Int, val rides: Int)
    }

    /** An estimate: the gauge's litres, shared out by what the fuel model says each part of the riding burned. */
    class FuelSplit(
        val litres: Double,
        val town: Part,
        val open: Part,
        /** Over [FigureSums.HIGH_RPM]: its share of the fuel, and of the riding time. */
        val highRevFuelPct: Int,
        val highRevTimePct: Int,
        /** Burned standing still. */
        val standingPct: Int,
        /** Rides under [SHORT_KM], from the gauge alone; null until enough of them add up to something it can read. */
        val short: ShortTrips?,
    ) {
        /** [kmpl] is null when there was too little of this riding to divide by. */
        class Part(val litres: Double, val km: Double, val kmpl: Double?, val pct: Int)
        class ShortTrips(val rides: Int, val km: Double, val kmpl: Double, val restKmpl: Double)
    }

    /** Riding between sunset and sunrise where the bike was. */
    class Night(
        val darkS: Long,
        val pct: Int,
        /** What the share is of, and the riding with no position to tell by. */
        val placedS: Long,
        val unplacedS: Long,
    )

    companion object {
        const val SHORT_KM = 5.0

        private const val MIN_RIDDEN_S = 3_600L
        private const val MIN_HOUR_S = 1_200L
        /** This many raw degrees under where it settles, the engine is warm; a cold start begins [COLD_BELOW] under that. */
        private const val WARM_BELOW = 10
        private const val COLD_BELOW = 20
        private const val MIN_LONG_RIDES = 3
        private const val MIN_COLD_STARTS = 5
        private const val MIN_WARMED = 3
        private const val MIN_START_MS = RideMath.MIN_DURATION_S * 1000
        /** How far back to look for rides that show the settled reading, when this month has too few. */
        private const val LOOK_BACK_RIDES = 60
        private const val MIN_HEIGHT_KM = 10.0
        private const val MIN_HOLD_RIDES = 3
        /** Jerk readings, a little over a second apart: two minutes in a speed band, and half an hour in all. */
        private const val MIN_BAND_READINGS = 100
        private const val MIN_HOLD_READINGS = 1_500
        /** Ten points of a gauge that is off by one at each end. */
        private const val MIN_GAUGE_POINTS = 10
        private const val MIN_PART_KM = 10.0
        private const val MIN_SHORT_RIDES = 10
        private const val MIN_KNOWN = 0.9

        /** The figures for [rides], a month's of one bike. [earlier] are that bike's older ones, read only when this month can't say what warm is. */
        suspend fun load(context: Context, rides: List<Ride>, earlier: List<Ride> = emptyList()): InsightFigures {
            val sums = RideSumsStore.of(context, rides)
            val settled = sums.values.mapNotNullTo(ArrayList()) { it.figures.settledRaw }
            for (r in earlier.sortedByDescending { it.startMs }.take(LOOK_BACK_RIDES)) {
                if (settled.size >= MIN_LONG_RIDES) break
                currentCoroutineContext().ensureActive()
                RideSumsStore.of(context, listOf(r))[r.id]?.figures?.settledRaw?.let { settled += it }
            }
            return of(rides, sums, settled)
        }

        internal fun of(rides: List<Ride>, sums: Map<Long, RideSums>, settled: List<Int> = sums.values.mapNotNull { it.figures.settledRaw }): InsightFigures {
            val all = rides.mapNotNull { r -> sums[r.id]?.let { r to it.figures } }
            val figures = all.map { it.second }
            return InsightFigures(standing(figures), cold(figures, settled), hills(all), holding(figures), fuel(all), night(figures))
        }

        private fun pct(part: Double, of: Double) = if (of > 0) Math.round(part * 100 / of).toInt() else 0

        private fun standing(all: List<FigureSums>): Figure<Standing> {
            val hours = List(24) { h ->
                val stood = all.sumOf { it.standMs[h] } / 1000
                val ridden = stood + all.sumOf { it.moveMs[h] } / 1000
                Standing.Hour(h, stood, ridden, if (ridden >= MIN_HOUR_S) pct(stood.toDouble(), ridden.toDouble()) else null)
            }
            val ridden = hours.sumOf { it.riddenS }
            if (ridden < MIN_RIDDEN_S) return Figure.NotYet(Need.MINUTES, (ridden / 60).toInt(), (MIN_RIDDEN_S / 60).toInt())
            val stood = hours.sumOf { it.standingS }
            return Figure.Known(
                Standing(
                    stood, ridden, pct(stood.toDouble(), ridden.toDouble()), all.sumOf { it.stands }, (all.maxOfOrNull { it.longestStandMs } ?: 0) / 1000, hours,
                    hours.filter { it.pct != null && it.standingS > 0 }.maxByOrNull { it.standingS.toDouble() / it.riddenS },
                ),
            )
        }

        private fun cold(all: List<FigureSums>, settled: List<Int>): Figure<ColdEngine> {
            if (settled.size < MIN_LONG_RIDES) return Figure.NotYet(Need.LONG_RIDES, settled.size, MIN_LONG_RIDES)
            val warm = Usual.middle(settled.map { it.toDouble() }) - WARM_BELOW
            var ended = 0
            val minutes = ArrayList<Double>()
            val cold = ArrayList<FigureSums.Step>()
            val warmedUp = ArrayList<FigureSums.WarmUp>(); val gaveUp = ArrayList<FigureSums.WarmUp>()
            for (w in all.flatMap { it.warmUps }) {
                if (w.startRaw > warm - COLD_BELOW || w.steps.last().atMs < MIN_START_MS) continue
                val warmed = w.steps.firstOrNull { it.raw >= warm }
                // The phone lost the bike while it was warming up: nobody saw when it got there, or whether it did.
                if (w.silentFromMs != null && (warmed == null || warmed.atMs > w.silentFromMs)) continue
                if (warmed == null) { ended++; gaveUp += w } else { minutes += warmed.atMs / 60_000.0; warmedUp += w }
                cold += warmed ?: w.steps.last()
            }
            if (cold.size < MIN_COLD_STARTS) return Figure.NotYet(Need.COLD_STARTS, cold.size, MIN_COLD_STARTS)
            val held = cold.sumOf { it.heldMs }
            return Figure.Known(
                ColdEngine(
                    cold.size, ended, if (minutes.size >= MIN_WARMED) Usual.middle(minutes) else null,
                    if (held > 0) Math.round(cold.sumOf { it.rpmMs }.toDouble() / held / 100).toInt() * 100 else null,
                    cold.maxOf { it.topRpm }.takeIf { it > 0 }, cold.sumOf { it.highMs } / 1000, held / 1000, curve(warm, warmedUp, gaveUp),
                ),
            )
        }

        private fun curve(warm: Double, warmedUp: List<FigureSums.WarmUp>, gaveUp: List<FigureSums.WarmUp>): ColdEngine.Curve? {
            fun toWarm(w: FigureSums.WarmUp) = w.steps.indexOfFirst { it.raw >= warm }
            val usual = warmedUp.sortedBy { it.steps[toWarm(it)].atMs }.let { it.getOrNull(it.size / 2) }
            val longest = gaveUp.maxByOrNull { it.steps.last().atMs }
            val from = listOfNotNull(usual, longest).minOfOrNull { it.startRaw } ?: return null
            fun line(w: FigureSums.WarmUp?, steps: List<FigureSums.Step>) =
                if (w == null) emptyList() else steps.map { it.atMs / 60_000f to ((it.raw - from) / (warm - from)).toFloat().coerceIn(0f, 1f) }
            return ColdEngine.Curve(line(usual, usual?.let { it.steps.take(toWarm(it) + 1) }.orEmpty()), line(longest, longest?.steps.orEmpty()))
        }

        private fun hills(all: List<Pair<Ride, FigureSums>>): Figure<Hills> {
            val km = all.sumOf { it.second.heightKm }
            if (km < MIN_HEIGHT_KM) return Figure.NotYet(Need.KM_WITH_HEIGHT, km.toInt(), MIN_HEIGHT_KM.toInt())
            val top = all.filter { it.second.highestM != null }.maxByOrNull { it.second.highestM!! }
            return Figure.Known(
                Hills(
                    Math.round(all.sumOf { it.second.climbM }).toInt(), Math.round(all.sumOf { it.second.descentM }).toInt(), km,
                    top?.let { (r, f) ->
                        // The climb leaves out what is under one step at the top; the same hill shouldn't have two heights.
                        val range = f.highestM!! - f.lowestM!!
                        val rise = if (range - f.climbM in 0.0..FigureSums.HILL_M) f.climbM else range
                        Hills.Highest(r.id, f.highestAtMs, Math.round(f.highestM).toInt(), Math.round(rise).toInt())
                    },
                ),
            )
        }

        private fun holding(all: List<FigureSums>): Figure<Holding> {
            var most = 0
            val hours = (1 until FigureSums.HOURS).mapNotNull { h ->
                var first = 0.0; var later = 0.0; var weight = 0L; var rides = 0
                for (s in all.flatMap { it.saddle }) {
                    var used = false
                    for (band in 0 until FigureSums.SPEEDS) {
                        val n0 = s.n[band]; val nh = s.n[h * FigureSums.SPEEDS + band]
                        if (n0 < MIN_BAND_READINGS || nh < MIN_BAND_READINGS) continue
                        // Each speed counts as much in the first hour as in this one, so leaving town doesn't look like settling in.
                        val w = minOf(n0, nh)
                        first += w * s.jerk2[band] / n0
                        later += w * s.jerk2[h * FigureSums.SPEEDS + band] / nh
                        weight += w
                        used = true
                    }
                    if (used) rides++
                }
                most = maxOf(most, rides)
                if (rides < MIN_HOLD_RIDES || weight < MIN_HOLD_READINGS) null
                else Holding.Hour(h + 1, RiderMetrics.smooth(later / weight), RiderMetrics.smooth(first / weight), rides)
            }
            // Three rides that only just passed the hour are still short of one more.
            return if (hours.isEmpty()) Figure.NotYet(Need.RIDES_PAST_AN_HOUR, most.coerceAtMost(MIN_HOLD_RIDES - 1), MIN_HOLD_RIDES) else Figure.Known(Holding(hours))
        }

        private fun fuel(all: List<Pair<Ride, FigureSums>>): Figure<FuelSplit> {
            val used = all.filter { (r, f) ->
                r.fuelUsedPct != null && r.distanceKm > 0 && !Models.byId(r.modelId).sendsBars && f.burn.heardMs > 0 && f.burn.knownMs >= f.burn.heardMs * MIN_KNOWN
            }
            val points = used.sumOf { it.first.fuelUsedPct!! }
            if (points < MIN_GAUGE_POINTS) return Figure.NotYet(Need.GAUGE_POINTS, points, MIN_GAUGE_POINTS)
            fun litres(rides: List<Pair<Ride, FigureSums>>) = rides.sumOf { (r, _) -> r.fuelUsedPct!! * GaugePoint.litres(r) }
            val litres = litres(used)
            val town = used.sumOf { it.second.burn.townL }
            val model = town + used.sumOf { it.second.burn.openL }
            val agrees = pct(model, litres)
            if (agrees !in 50..200) return Figure.NotYet(Need.FUEL_MODEL, 0, 1)
            val km = used.sumOf { it.first.distanceKm }
            val townKm = used.sumOf { (r, f) -> r.distanceKm * f.burn.townShare }
            fun part(share: Double, km: Double) = FuelSplit.Part(litres * share, km, if (km >= MIN_PART_KM && share > 0) km / (litres * share) else null, pct(share, 1.0))
            val (short, rest) = used.partition { it.first.distanceKm < SHORT_KM }
            val shortKm = short.sumOf { it.first.distanceKm }
            val reads = { rides: List<Pair<Ride, FigureSums>> -> rides.sumOf { it.first.fuelUsedPct!! } >= MIN_GAUGE_POINTS }
            return Figure.Known(
                FuelSplit(
                    litres, part(town / model, townKm), part(1 - town / model, km - townKm),
                    pct(used.sumOf { it.second.burn.highL }, model), pct(used.sumOf { it.second.burn.highMs }.toDouble(), used.sumOf { it.second.burn.knownMs }.toDouble()),
                    pct(used.sumOf { it.second.burn.standL }, model),
                    if (short.size >= MIN_SHORT_RIDES && reads(short) && reads(rest)) FuelSplit.ShortTrips(short.size, shortKm, shortKm / litres(short), (km - shortKm) / litres(rest)) else null,
                ),
            )
        }

        private fun night(all: List<FigureSums>): Figure<Night> {
            val dark = all.sumOf { it.darkMs } / 1000
            val placed = dark + all.sumOf { it.lightMs } / 1000
            if (placed < MIN_RIDDEN_S) return Figure.NotYet(Need.MINUTES_PLACED, (placed / 60).toInt(), (MIN_RIDDEN_S / 60).toInt())
            return Figure.Known(Night(dark, pct(dark.toDouble(), placed.toDouble()), placed, all.sumOf { it.unplacedMs } / 1000))
        }
    }
}
