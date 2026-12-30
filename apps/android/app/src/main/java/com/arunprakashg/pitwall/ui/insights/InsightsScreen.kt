package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.largeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

/** A month of riding as figures and small charts. Each tile opens a page with the rest of it. */
@Composable
fun InsightsScreen(
    modifier: Modifier = Modifier, onShareMonth: (month: YearMonth, year: Boolean) -> Unit = { _, _ -> },
    onOpenHealth: () -> Unit = {}, onOpen: (InsightPage) -> Unit = {},
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val shown = rememberMonthInsights()
    val scope = shown?.scope
    val m = shown?.insights
    // Last month's card, offered in the first week of a new one until it is opened, or around New Year the year's.
    var ready by remember { mutableStateOf<MonthCard.Ready?>(null) }
    var yearReady by remember { mutableStateOf<YearCard.Ready?>(null) }
    // In January, the year that just ended: the share button leads to it until this month has a ride.
    var yearOver by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(scope) {
        val b = scope ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            ready = MonthCard.ready(context, b)
            yearReady = YearCard.ready(context, b)
            yearOver = YearCard.current(context, b).takeIf { it < MonthCard.thisMonth().year }
        }
    }
    val efficiency = rememberEfficiency(m?.rides)
    val isNow = InsightMonths.back == 0
    InsightScaffold("Insights", "insights", modifier, shown = shown, trailing = {
        // The month's card so far. The demo's rides never go on one, so it needs a real ride.
        val month = m != null && scope != null && m.rides.orEmpty().any { MonthCard.counts(scope, it) }
        val over = yearOver.takeIf { isNow }
        if (month || over != null) {
            val what = if (month) MonthCard.name(m!!.month) else "$over"
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Share $what", role = Role.Button) { if (month) onShareMonth(m!!.month, false) else onShareMonth(YearMonth.of(over!!, 12), true) }.testTag("share-month-button"),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.IosShare, contentDescription = "Share $what", tint = c.text1, modifier = Modifier.size(20.dp)) }
        }
    }) {
        if (isNow) {
            ready?.let { r ->
                GroupCard {
                    NavRow(
                        "${MonthCard.name(r.month)} is ready to share", "${MonthCard.distance(r.km)} ${Units.distUnit} over ${r.rides} ${if (r.rides == 1) "ride" else "rides"}",
                        Icons.Outlined.IosShare, "month-ready", onClick = { onShareMonth(r.month, false) }, first = true,
                    )
                }
            }
            yearReady?.let { r ->
                GroupCard {
                    NavRow(
                        if (r.soFar) "Your ${r.year} so far" else "Your ${r.year} is ready to share",
                        "${MonthCard.distance(r.km)} ${Units.distUnit} over ${if (r.rides == 1) "1 ride" else "${num.format(r.rides)} rides"}",
                        Icons.Outlined.IosShare, "year-ready", onClick = { onShareMonth(YearMonth.of(r.year, 12), true) }, first = true,
                    )
                }
            }
        }
        // Until the month is worked out, its first card holds its place rather than the page filling in from the top.
        val d = m?.data
        if (d == null) { LoadingBlock(420.dp); LoadingBlock(130.dp); return@InsightScaffold }
        val last = m.month.minusMonths(1)
        ScoreHero(d, m.previous, shortMonth(last).uppercase(), MonthCard.name(last))
        GroupLabel("Your bike")
        BikeCare(onOpenHealth)
        GroupLabel("Fuel", "▲ ▼ against your usual".takeIf { m.trends?.values?.any { it.orNull != null } == true })
        if (d.rides > 0) Tiles(fuelTiles(d, m, onOpen))
        efficiency.forEachIndexed { i, bike -> EfficiencyRow(bike, i, named = efficiency.size > 1) { onOpen(InsightPage.EFFICIENCY) } }
        if (d.rides == 0) {
            BasicText(
                if (isNow) "The rest fills in as you ride." else "No rides in ${MonthCard.name(m.month)}.", Modifier.fillMaxWidth().padding(top = 12.dp).testTag("insights-empty"),
                style = small().copy(textAlign = TextAlign.Center),
            )
            return@InsightScaffold
        }
        GroupLabel("Technique")
        Tiles(techniqueTiles(d, m, onOpen))
        GroupLabel("On the road")
        Tiles(roadTiles(d, m, onOpen))
        BasicText(
            "Worked out on your phone from ${d.rides} ${if (d.rides == 1) "ride" else "rides"} of bike data.",
            Modifier.fillMaxWidth().padding(top = 12.dp), style = small().copy(textAlign = TextAlign.Center),
        )
    }
}

/** What changed against the usual, or nothing when it is as usual. [goodUp] says which way is better, or null for neither. */
internal fun Trend?.delta(goodUp: Boolean?, unit: String, text: (Double) -> String): Delta? {
    val t = this?.takeIf { it.change != Trend.Change.AS_USUAL } ?: return null
    val up = t.change == Trend.Change.HIGHER
    val by = text(abs(t.now - t.usual.middle))
    return Delta(by, up, goodUp == up, "$by${if (unit.isEmpty()) "" else " $unit"} ${if (up) "over" else "under"} your usual")
}

/** Economy, with the arrow following the figure as it is shown: in litres per 100 km, less is better. */
internal fun economyDelta(t: Trend?): Delta? {
    if (t == null || t.change == Trend.Change.AS_USUAL) return null
    val by = EconomyText.convert(t.now) - EconomyText.convert(t.usual.middle)
    val text = "%.1f".format(java.util.Locale.US, abs(by))
    return Delta(text, by > 0, t.change == Trend.Change.HIGHER, "$text ${if (by > 0) "over" else "under"} your usual")
}

/** Why there is no cheapest speed when the gauge has been read at several. */
internal const val LEVEL = "Much the same at any speed"

private val STUBS = List<Float?>(14) { null }

/**
 * Bars that show a difference, not a share: the lowest still stands a quarter high. Values within a fifth of the highest
 * don't fill the scale, so a difference too small to matter doesn't look like one.
 */
internal fun spread(values: List<Double>): List<Float> {
    val high = values.maxOrNull() ?: return emptyList()
    val range = maxOf(high - values.min(), high / 5)
    return values.map { if (range <= 0) 1f else 1f - 0.75f * ((high - it) / range).toFloat() }
}

/** The month's economy: every ride the gauge was read on, and [each] ride long enough for a figure of its own. */
internal class MonthEconomy(val kmpl: Double?, val each: List<Each>) {
    class Each(val ride: Ride, val kmpl: Double)

    companion object {
        fun of(rides: List<Ride>): MonthEconomy {
            val each = rides.mapNotNull { r -> EconomyText.ofRide(r)?.takeIf { r.distanceKm >= 1 }?.let { Each(r, it) } }
            val all = EconomyText.ofRides(rides.filter { it.fuelUsedPct != null })
            return MonthEconomy(all ?: if (each.isEmpty()) null else each.sumOf { it.ride.distanceKm } / each.sumOf { it.ride.distanceKm / it.kmpl }, each)
        }
    }
}

@Composable
private fun fuelTiles(d: Insights, m: MonthInsights, onOpen: (InsightPage) -> Unit): List<Tile> {
    val c = Pitwall.colors
    val rides = m.rides.orEmpty()
    val gauges = GaugePoint.points
    val eco = remember(rides, gauges) { MonthEconomy.of(rides) }
    val each = eco.each.takeLast(14)
    val best = each.indices.maxByOrNull { each[it].kmpl }
    val sweet = d.sweet
    val fromGear = d.sweetFromGearKmh
    val economy = Tile(
        "Economy", "insight-economy", eco.kmpl?.let { EconomyText.value(it) }, EconomyText.unit, economyDelta(m.trend(TrendTile.ECONOMY)),
        said = eco.kmpl?.let { EconomyText.spoken(it) }, foot = if (eco.kmpl == null) "After a longer ride" else null,
        onClick = if (eco.kmpl == null) null else ({ onOpen(InsightPage.ECONOMY) }),
    ) { Bars(if (each.isEmpty()) STUBS else spread(each.map { it.kmpl }), { if (it == best) c.accent else c.text2 }, fill = if (each.size < 5) 0.4f else 0.68f) }
    val speed = when {
        sweet != null -> {
            val bands = d.econBands
            val at = bands.indexOfFirst { it.fromKmh == sweet.fromKmh }
            fun x(i: Int) = (i + 0.5f) / bands.size
            val feet = listOf(0, at, bands.lastIndex).filter { it >= 0 }.distinct().map { i -> Foot(x(i), "${Units.speed(bands[i].fromKmh)}") }
            Tile(
                "Cheapest speed", "insight-sweet", "${Units.speed(sweet.fromKmh)}–${Units.speed(sweet.fromKmh + 10)}", Units.speedUnit,
                m.trend(TrendTile.CHEAPEST_SPEED).delta(null, Units.speedSpoken) { "${Units.speed(it.roundToInt())}" },
                said = "Best economy between ${Units.speed(sweet.fromKmh)} and ${Units.speed(sweet.fromKmh + 10)} ${Units.speedSpoken}", onClick = { onOpen(InsightPage.ECONOMY) },
            ) { Bars(spread(bands.map { it.kmpl }), { if (it == at) c.accent else c.text2 }, feet = feet) }
        }
        d.level -> Tile("Cheapest speed", "insight-sweet", null, foot = LEVEL, onClick = { onOpen(InsightPage.ECONOMY) }) {
            Bars(spread(d.econBands.map { it.kmpl }), { c.text2 }, height = 24.dp)
        }
        fromGear != null -> Tile(
            "Cheapest speed", "insight-sweet", "~${Units.speed(fromGear)}", Units.speedUnit, said = "About ${Units.speed(fromGear)} ${Units.speedSpoken}", foot = "From top gear for now",
        ) { Bars(List(8) { null }, { c.bg3 }) }
        else -> Tile("Cheapest speed", "insight-sweet", null, foot = "After more riding") { Bars(List(8) { null }, { c.bg3 }) }
    }
    return listOf(economy, speed)
}

@Composable
private fun techniqueTiles(d: Insights, m: MonthInsights, onOpen: (InsightPage) -> Unit): List<Tile> {
    val c = Pitwall.colors
    val context = LocalContext.current
    val light = remember { Settings(context).shiftRpm }
    val braking = { onOpen(InsightPage.BRAKING) }
    val engine = d.enginePct
    val brakes = d.brakePct
    val slowing = Tile(
        "Engine braking", "insight-braking", engine?.toString(), "%", m.trend(TrendTile.ENGINE_BRAKING).delta(true, "points") { "${it.roundToInt()}" },
        said = engine?.let { "The engine does $it percent of your slowing" }, foot = if (engine == null) "After more riding" else null, onClick = braking,
    ) {
        if (engine != null && brakes != null) {
            Shares(listOf(engine to c.accent, brakes to c.coolant, (100 - engine - brakes).coerceAtLeast(0) to c.bg4))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Key("Engine", c.accent); Key("Brakes", c.coolant) }
        } else Shares(listOf(1 to c.bg3))
    }
    val shifts = d.shiftPoints
    val up = d.upshiftRpm
    val shift = Tile(
        "Shift up at", "insight-shifts", up?.let { num.format(it) }, "rpm", m.trend(TrendTile.SHIFT_UP).delta(null, "rpm") { num.format((it / 100).roundToInt() * 100) },
        said = up?.let { "Typical upshift at ${num.format(it)} rpm" }, foot = if (up == null) "After more riding" else null, onClick = { onOpen(InsightPage.SHIFTING) },
    ) {
        val counts = IntArray(SHIFT_BARS)
        shifts.forEach { (_, rpm) -> counts[((rpm - SHIFT_FROM) / SHIFT_STEP).coerceIn(0, SHIFT_BARS - 1)]++ }
        val most = counts.max()
        val lit = ((light - SHIFT_FROM).toFloat() / (SHIFT_STEP * SHIFT_BARS)).coerceIn(0f, 1f).takeIf { light > 0 }
        val feet = listOf(3_000, 5_000, 7_000).map { Foot((it - SHIFT_FROM).toFloat() / (SHIFT_STEP * SHIFT_BARS), "${it / 1000}K") }
            .filter { lit == null || kotlin.math.abs(it.at - lit) > 0.28f } + listOfNotNull(lit?.let { Foot(it, "LIGHT", color = c.warn) })
        Bars(counts.map { if (it == 0 || most == 0) null else it.toFloat() / most }, { if (counts[it] == most) c.accent else c.text2 }, feet = feet, fill = 0.76f) { bottom ->
            if (lit != null) (size.width * lit).coerceAtMost(size.width - 1.dp.toPx()).let { x -> drawLine(c.warn, Offset(x, 0f), Offset(x, bottom), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))) }
        }
    }
    val stop = d.stopsToZero.filter { it.fromKmh in 50..69 }.sortedBy { it.distanceM }.let { it.getOrNull(it.size / 2) }
    val range = "${Units.speed(50)}–${Units.speed(70)}"
    val stopping = Tile(
        "Stop from $range", "insight-stopping", stop?.let { height(it.distanceM.roundToInt()) }, heightUnit,
        m.trend(TrendTile.STOP_FROM_50).delta(false, "") { height(it.roundToInt()) }, said = stop?.let { stopSaid(range, it.distanceM, it.idealM) },
        foot = if (stop == null) "No stops from there yet" else null, onClick = braking,
    ) {
        if (stop != null) {
            StopBar(stop.idealM, stop.distanceM, maxOf(stop.idealM, stop.distanceM))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                BasicText("Hard stop ${height(stop.idealM.roundToInt())}", style = small()); BasicText("You", style = small(c.accent))
            }
        }
    }
    val figure = m.figures?.cold
    val cold = figure?.orNull
    val engineTile = Tile(
        "Ended cold", "insight-cold", if (m.figures == null) "" else cold?.endedCold?.toString(), cold?.let { "of ${it.starts} starts" },
        said = cold?.let { "${it.endedCold} of ${it.starts} cold starts ended before the engine was warm" }, foot = (figure as? Figure.NotYet)?.waits(),
        onClick = if (cold == null) null else ({ onOpen(InsightPage.ENGINE) }),
    ) {
        if (cold != null) {
            val n = cold.starts.coerceAtMost(24)
            val bad = (cold.endedCold.toFloat() * n / cold.starts).roundToInt()
            Bars(List(n) { 0.7f }, { if (it >= n - bad) c.warn else c.text2 })
            BasicText(cold.minutesToWarm?.let { "Warm in ${it.roundToInt()} min" } ?: " ", Modifier.padding(top = 6.dp), style = small())
        }
    }
    return listOf(slowing, shift, stopping, engineTile)
}

private const val SHIFT_FROM = 2_000
private const val SHIFT_STEP = 500
private const val SHIFT_BARS = 14

internal fun stopSaid(range: String, distanceM: Double, idealM: Double) =
    "From $range ${Units.speedSpoken} you typically stop in ${height(distanceM.roundToInt())} ${if (Units.miles) "feet" else "metres"}; a hard stop needs ${height(idealM.roundToInt())}"

@Composable
private fun roadTiles(d: Insights, m: MonthInsights, onOpen: (InsightPage) -> Unit): List<Tile> {
    val c = Pitwall.colors
    val f = m.figures
    val hills = f?.hills?.orNull
    val climbed = Tile(
        "Climbed", "insight-climb", if (f == null) "" else hills?.let { height(it.climbM) }, heightUnit, foot = (f?.hills as? Figure.NotYet)?.waits(),
        onClick = if (hills == null) null else ({ onOpen(InsightPage.CLIMB) }),
    ) { if (hills != null) Profile(m.profile, foot = hills.highest?.let { "LOW TO HIGH ${height(it.aboveLowestM)} ${heightUnit.uppercase()}" }) }
    val roads = m.roads?.orNull
    val newRoads = Tile(
        "New roads", "insight-roads", if (m.roads == null) "" else roads?.let { MonthCard.distance(it.newKm) }, Units.distUnit, foot = (m.roads as? Figure.NotYet)?.waits(),
        onClick = if (roads == null) null else ({ onOpen(InsightPage.ROADS) }),
    ) { m.road?.let { RoadLine(it) } }
    val still = f?.standing?.orNull
    val standing = Tile(
        "Standing still", "insight-standing", if (f == null) "" else still?.let { hmBig(it.standingS).first }, still?.let { hmBig(it.standingS).second }, note = still?.let { "${it.pct}%" },
        foot = (f?.standing as? Figure.NotYet)?.waits(), onClick = if (still == null) null else ({ onOpen(InsightPage.BREAKS) }),
    ) { if (still != null) StandingBars(still) }
    val each = m.breaks.takeLast(16)
    val longest = each.indices.maxByOrNull { each[it] }
    val breaks = Tile(
        "Breaks", "insight-breaks", "${d.breaks}", null, said = "${d.breaks} ${if (d.breaks == 1) "break" else "breaks"}", foot = if (d.breaks == 0) "None this month" else "${hm(d.breakS)} off the bike",
        onClick = { onOpen(InsightPage.BREAKS) },
    ) { Bars(if (each.isEmpty()) STUBS else each.map { it.toFloat() / each.max() }, { if (it == longest) c.accent else c.text2 }, height = 30.dp, fill = if (each.size < 5) 0.4f else 0.68f) }
    val peak = d.hourS.indices.maxBy { d.hourS[it] }
    val night = f?.night?.orNull
    val hours = Tile(
        "When you ride", "insight-when", hourSpan(peak), null, note = night?.let { "${it.pct}% after dark" }, said = "Mostly at ${hourSpan(peak)}", wide = true, onClick = { onOpen(InsightPage.HOURS) },
    ) { DayBars(d.hourS, m.daylight) }
    return listOf(climbed, newRoads, standing, breaks, hours)
}

/** Standing by hour of the day, from five in the morning to ten at night unless some was outside it. The worst hour stands out. */
@Composable
internal fun StandingBars(still: InsightFigures.Standing, height: androidx.compose.ui.unit.Dp = 38.dp) {
    val c = Pitwall.colors
    val s = still.byHour.map { it.standingS }
    val from = minOf(5, s.indexOfFirst { it > 0 }.takeIf { it >= 0 } ?: 5)
    val to = maxOf(21, s.indexOfLast { it > 0 })
    val hours = (from..to).toList()
    val most = s.max().coerceAtLeast(1)
    val feet = listOf(6, 12, 18).filter { it in hours }.map { Foot((it - from + 0.5f) / hours.size, hourShort(it)) }
    Bars(hours.map { h -> if (s[h] == 0L) null else s[h].toFloat() / most }, { if (s[hours[it]] == most) c.accent else c.text2 }, height = height, feet = feet, fill = 0.76f)
}

/** One bike's 90-day efficiency, which a month doesn't change. */
@Composable
private fun EfficiencyRow(bike: BikeEfficiency, index: Int, named: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val score = bike.score?.score
    val sub = when {
        named -> bikeName(bike)
        score == null -> efficiencyWaits(bike)
        !bike.tested -> "Provisional"
        else -> null
    }
    InsightCard(Modifier.clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick).testTag(if (index == 0) "insight-efficiency" else "insight-efficiency-$index")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                com.arunprakashg.pitwall.designsystem.component.DataLabel("Efficiency · 90 days")
                sub?.let { BasicText(it, Modifier.padding(top = 2.dp), style = small()) }
            }
            if (!largeText()) Meter((score ?: 0) / 100f, Modifier.width(120.dp), if (score == null) c.bg4 else c.text2)
            Figures(score?.toString() ?: "--", null, Modifier.padding(start = 14.dp), size = 28, color = if (score == null) c.text4 else c.text1)
        }
    }
}
