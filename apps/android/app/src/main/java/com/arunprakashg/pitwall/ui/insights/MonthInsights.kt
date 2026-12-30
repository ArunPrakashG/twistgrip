package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.analytics.Sun
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberLast
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The pages behind Insights' tiles. */
enum class InsightPage { ECONOMY, EFFICIENCY, BRAKING, SHIFTING, ENGINE, CLIMB, ROADS, BREAKS, HOURS }

/**
 * One month of one bike, as Insights and the pages behind it show it. The parts are worked out one after another, the
 * ones at the top of the page first, and a null one is still to come. Kept for this run of the app, so a page opened
 * from a tile draws at once.
 */
@Stable
internal class MonthInsights(val month: YearMonth, private val scope: BikeScope) {
    var rides by mutableStateOf<List<Ride>?>(null)
        private set
    var data by mutableStateOf<Insights?>(null)
        private set
    /** The month before, only to compare the score with. */
    var previous by mutableStateOf<RiderMetrics?>(null)
        private set
    var figures by mutableStateOf<InsightFigures?>(null)
        private set
    var trends by mutableStateOf<Map<TrendTile, Figure<Trend>>?>(null)
        private set
    var roads by mutableStateOf<Figure<NewRoads>?>(null)
        private set
    /** Heights along the ride that reached the highest, evenly spread. */
    var profile by mutableStateOf<List<Float>>(emptyList())
        private set
    /** The ride with the most new road, drawn with the new parts apart. */
    var road by mutableStateOf<RoadSketch?>(null)
        private set
    /** Sunrise and sunset in the middle of the month, in hours of the day, where the bike last was. */
    var daylight by mutableStateOf<Pair<Float, Float>?>(null)
        private set

    /** The length of each break, in the order they were taken. */
    var breaks by mutableStateOf<List<Long>>(emptyList())
        private set

    private val lock = Mutex()
    private var doneFor: Any? = null
    private var steps = 0

    fun trend(tile: TrendTile): Trend? = trends?.get(tile)?.orNull

    /** Works out what isn't yet, or everything again once the rides or a learned fuel gauge change. */
    suspend fun load(context: Context, every: List<Ride>, gauges: Any) = lock.withLock {
        val from = MonthCard.startOf(month)
        val to = MonthCard.startOf(month.plusMonths(1))
        val mine = every.filter(scope::counts)
        val list = mine.filter { it.startMs in from until to }.sortedBy { it.startMs }
        val key = every.map { Triple(it.id, it.endMs, it.samplesRev) } to gauges
        if (doneFor != key) { doneFor = key; steps = 0 }
        rides = list
        val settings = Settings(context)
        val sweetNow = settings.sweetKmh.takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH
        val isNow = month == YearMonth.now()
        val lastFrom = MonthCard.startOf(month.minusMonths(1))

        step(1) {
            val sums = RideSumsStore.of(context, list)
            val d = InsightMath.of(list, sums, sweetNow)
            breaks = list.flatMap { sums[it.id]?.breakS.orEmpty() }
            data = d
            // The live economy bar aims at the band this month's riding says is best. The demo's riding says nothing about it.
            if (isNow && list.none { it.origin == RideOrigin.DEMO }) d.sweet?.let { settings.setSweetKmh(scope.active, it.fromKmh + 5) }
        }
        step(2) {
            previous = InsightMath.rider(RideSumsStore.of(context, mine.filter { it.startMs in lastFrom until from }).values, sweetNow)
        }
        if (list.isEmpty()) return@withLock
        step(3) { figures = InsightFigures.load(context, list, mine.filter { it.startMs < from }) }
        step(4) {
            val dao = PitwallDb.get(context).rides()
            val top = figures?.hills?.orNull?.highest
            profile = top?.let { h -> even(dao.samples(h.rideId).mapNotNull { it.altM?.toFloat() }, PROFILE_POINTS) }.orEmpty()
            val at = list.lastOrNull { it.hasRoute }?.let { dao.lastFix(it.id) }
            val lat = at?.lat; val lon = at?.lon
            daylight = if (lat != null && lon != null) daylight(lat, lon) else null
        }
        step(5) {
            val end = minOf(System.currentTimeMillis(), to - 1)
            trends = InsightTrends.load(context, mine.filter { it.startMs in InsightTrends.from(end) until to }, end, sweetNow)
            // The trends look back a year; older sums than that are only worth their space while such a month is open.
            if (isNow) RideSumsStore.keepOnly(context, every.filter { it.startMs >= InsightTrends.from(end) }.mapTo(HashSet()) { it.id })
        }
        step(6) {
            // A road is not new for being ridden on another bike, but the demo's roads are nobody's.
            val all = every.filter { it.origin != RideOrigin.DEMO || scope.active == null }
            val found = NewRoads.load(context, list, all)
            roads = found
            road = found.orNull?.byRide?.maxByOrNull { it.value }?.key?.let { id -> RoadStore.sketch(context, id, found.orNull!!.stretches.getValue(id)) }
        }
    }

    private suspend fun step(n: Int, work: suspend () -> Unit) {
        if (steps >= n) return
        withContext(Dispatchers.Default) { work() }
        steps = n
    }

    private fun daylight(lat: Double, lon: Double): Pair<Float, Float>? {
        val midnight = month.atDay(15).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val up = (0 until 24 * 12).filter { Sun.isUp(midnight + it * 300_000L, lat, lon) }
        if (up.isEmpty() || up.size == 24 * 12) return null
        return up.first() / 12f to (up.last() + 1) / 12f
    }

    private companion object {
        const val PROFILE_POINTS = 48

        /** [n] values spread evenly over [all]. */
        fun even(all: List<Float>, n: Int) = if (all.size <= n) all else List(n) { all[(it.toLong() * (all.size - 1) / (n - 1)).toInt()] }
    }
}

/** Which month Insights shows, shared by the pages behind it, and what was worked out for the last few. */
internal object InsightMonths {
    private const val KEEP = 4

    /** Months back from this one. */
    var back by mutableIntStateOf(0)

    private val kept = LinkedHashMap<Pair<YearMonth, BikeScope>, MonthInsights>()

    val shown: YearMonth get() = YearMonth.now().minusMonths(back.toLong())

    @Synchronized fun of(month: YearMonth, scope: BikeScope): MonthInsights {
        val key = month to scope
        val m = kept.remove(key) ?: MonthInsights(month, scope)
        kept[key] = m
        while (kept.size > KEEP) kept.remove(kept.keys.first())
        return m
    }

    @Synchronized fun forget() { kept.clear(); back = 0; lastEfficiency = emptyList() }

    @Volatile var lastEfficiency: List<BikeEfficiency> = emptyList()
}

internal fun forgetLastInsights() = InsightMonths.forget()

/** The month on show, and the first one the bike has a ride in; null until the rides are read. */
internal class ShownMonth(val insights: MonthInsights, val first: YearMonth, val scope: BikeScope)

@Composable
internal fun rememberMonthInsights(): ShownMonth? {
    val context = LocalContext.current
    val every = rememberLast(Reads.RIDES) { PitwallDb.get(context).rides().finished() }
    val scope = rememberBikeScope() ?: return null
    val shown = InsightMonths.shown
    val m = remember(shown, scope) { InsightMonths.of(shown, scope) }
    val gauges = GaugePoint.points
    LaunchedEffect(m, every, gauges) { every?.let { m.load(context, it, gauges) } }
    val first = remember(every, scope) {
        every?.filter(scope::counts)?.minOfOrNull { it.startMs }?.let { YearMonth.from(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())) } ?: YearMonth.now()
    }
    return if (every == null && m.data == null) null else ShownMonth(m, first, scope)
}

/** The 90-day efficiency score of each bike ridden in that time. It doesn't move with the month. */
@Composable
internal fun rememberEfficiency(rides: List<Ride>?): List<BikeEfficiency> {
    val context = LocalContext.current
    var bikes by remember { mutableStateOf(InsightMonths.lastEfficiency) }
    LaunchedEffect(rides) {
        if (rides != null) bikes = withContext(Dispatchers.IO) { EfficiencyStore.load(context) }.also { InsightMonths.lastEfficiency = it }
    }
    return bikes
}
