package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.rides.Usual
import com.arunprakashg.pitwall.ui.common.EconomyText
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** The tiles that show a trend, and what their months count. */
enum class TrendTile {
    /** km/l over the month's rides with a gauge reading. */
    ECONOMY,
    /** The middle of the 10 km/h band that returned the most. */
    CHEAPEST_SPEED,
    /** Percent of the speed lost that the engine took. */
    ENGINE_BRAKING,
    /** Typical rpm at an upshift. */
    SHIFT_UP,
    /** Metres of a typical stop from 50 to 70 km/h. */
    STOP_FROM_50,
    /** Breaks for every ten hours of riding. */
    BREAKS,
    /** Percent of the riding before ten in the morning. */
    BEFORE_TEN,
    RIDER_SCORE,
}

/** One tile month by month, oldest first and this month last. A month with too little of that riding has no value. */
class Trend(val months: List<Month>, val usual: Usual) {
    class Month(val month: YearMonth, val value: Double?)

    enum class Change { LOWER, AS_USUAL, HIGHER }

    val now: Double get() = months.last().value!!

    /** Against the months before. Whether higher is better depends on the tile, and for some it is neither. */
    val change: Change get() = when {
        now < usual.low -> Change.LOWER
        now > usual.high -> Change.HIGHER
        else -> Change.AS_USUAL
    }
}

/** This month against the usual of the ones before, for each tile. Only a few numbers a month are held at once. */
object InsightTrends {
    /** Months looked back over, besides this one. */
    const val MONTHS = 12

    private const val MIN_MONTHS = 3
    private const val MIN_GAUGE_POINTS = 10
    private const val MIN_SPEED_LOST = 1_000
    private const val MIN_UPSHIFTS = 20
    private const val MIN_STOPS = 3
    private const val MIN_RIDING_S = 2 * 3_600L
    private const val MIN_BREAKS_RIDING_S = 5 * 3_600L

    /** Where the first month begins, for the month [now] falls in. */
    fun from(now: Long): Long = month(now).minusMonths(MONTHS.toLong()).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun month(ms: Long) = YearMonth.from(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    /**
     * [rides] are one bike's, from [from] on; others are passed over. The first time, a year of samples is read, newest
     * month first and a ride at a time, and what each ride came to is kept. Leaving the page and coming back carries on from there.
     */
    suspend fun load(context: Context, rides: List<Ride>, now: Long = System.currentTimeMillis(), sweetNow: Int = Eco.DEFAULT_SWEET_KMH): Map<TrendTile, Figure<Trend>> {
        val byMonth = rides.groupBy { month(it.startMs) }
        val last = month(now)
        val values = (0L..MONTHS).associate { back ->
            currentCoroutineContext().ensureActive()
            val m = last.minusMonths(back)
            m to byMonth[m].orEmpty().let { if (it.isEmpty()) emptyMap() else month(it, RideSumsStore.of(context, it), sweetNow) }
        }.toSortedMap()
        return TrendTile.entries.associateWith { tile ->
            val months = values.map { (m, v) -> Trend.Month(m, v[tile]) }
            val before = months.dropLast(1).mapNotNull { it.value }
            when {
                months.last().value == null -> Figure.NotYet(Need.THIS_MONTH, 0, 1)
                before.size < MIN_MONTHS -> Figure.NotYet(Need.EARLIER_MONTHS, before.size, MIN_MONTHS)
                else -> Figure.Known(Trend(months, Usual.of(before)!!))
            }
        }
    }

    /** What the tiles would say of one month, leaving out those with too little behind them to compare. */
    private fun month(rides: List<Ride>, sums: Map<Long, RideSums>, sweetNow: Int): Map<TrendTile, Double> {
        val i = InsightMath.of(rides, sums, sweetNow)
        val lost = sums.values.sumOf { it.brakeLoss + it.engineLoss + it.otherLoss }
        val stops = i.stopsToZero.filter { it.fromKmh in 50..69 }.map { it.distanceM }.sorted()
        return buildMap {
            fun put(tile: TrendTile, value: Number?, enough: Boolean) { if (enough && value != null) put(tile, value.toDouble()) }
            put(TrendTile.ECONOMY, EconomyText.ofRides(rides), rides.sumOf { it.fuelUsedPct ?: 0 } >= MIN_GAUGE_POINTS)
            put(TrendTile.CHEAPEST_SPEED, i.sweet?.let { it.fromKmh + 5 }, true)
            put(TrendTile.ENGINE_BRAKING, i.enginePct, lost >= MIN_SPEED_LOST)
            put(TrendTile.SHIFT_UP, i.upshiftRpm, i.upshiftCount >= MIN_UPSHIFTS)
            put(TrendTile.STOP_FROM_50, stops.getOrNull(stops.size / 2), stops.size >= MIN_STOPS)
            put(TrendTile.BREAKS, i.breaks * 36_000.0 / i.ridingS.coerceAtLeast(1), i.ridingS >= MIN_BREAKS_RIDING_S && sums.isNotEmpty())
            put(TrendTile.BEFORE_TEN, i.before10Pct, i.ridingS >= MIN_RIDING_S)
            put(TrendTile.RIDER_SCORE, i.rider?.overall, (i.rider?.movingS ?: 0) >= MIN_RIDING_S / 4)
        }
    }
}
