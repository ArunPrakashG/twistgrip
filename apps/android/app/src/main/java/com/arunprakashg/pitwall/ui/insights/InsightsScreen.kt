package com.arunprakashg.pitwall.ui.insights

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.InfoButton
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.logbook.rideTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.YearMonth
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun InsightsScreen(
    modifier: Modifier = Modifier, onShareMonth: (month: YearMonth, year: Boolean) -> Unit = { _, _ -> },
    onOpenHealth: () -> Unit = {},
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val dao = remember { PitwallDb.get(context).rides() }
    val from = remember { InsightMath.monthStart() }
    val every = rememberLast("rides.since.$from") { dao.finishedSince(from) }
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter(b::counts) } }
    // What this screen worked out last time for the same rides shows at once; the sums then run again.
    val gauges = GaugePoint.points
    val ridesKey = rides?.let { r -> r.map { it.id to it.endMs } to gauges }
    var data by remember { mutableStateOf(lastInsights?.takeIf { it.first == ridesKey }?.second) }
    var previous by remember { mutableStateOf(lastPrevious?.takeIf { it.first == bikes?.active }?.second) }
    val lastFrom = remember { InsightMath.monthStart(from - 1) }
    LaunchedEffect(rides, gauges) {
        val r = rides ?: return@LaunchedEffect
        val settings = Settings(context)
        val sweetNow = settings.sweetKmh.takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH
        data = withContext(Dispatchers.Default) { InsightMath.of(r, RideSumsStore.of(context, r), sweetNow) }
        lastInsights = (r.map { it.id to it.endMs } to gauges) to data!!
        // The live economy bar aims at the band this month's riding says is best. The demo's riding says nothing about it.
        if (r.none { it.origin == RideOrigin.DEMO }) data?.sweet?.let { settings.setSweetKmh(bikes?.active, it.fromKmh + 5) }
    }
    // Last month only for comparing the rider score; it never sets the economy band. Worked out again only when the bike changes.
    LaunchedEffect(bikes) {
        val bikeScope = bikes ?: return@LaunchedEffect
        val sweetNow = Settings(context).sweetKmh.takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH
        previous = withContext(Dispatchers.Default) {
            val both = dao.finishedBetween(lastFrom, Long.MAX_VALUE)
            // The trends look back further than this page does, and would have to read those rides again.
            RideSumsStore.keepOnly(context, dao.finishedBetween(InsightTrends.from(from), lastFrom).mapTo(HashSet()) { it.id }.apply { both.mapTo(this) { it.id } })
            InsightMath.rider(RideSumsStore.of(context, both.filter { it.startMs < from && bikeScope.counts(it) }).values, sweetNow)
        }
        lastPrevious = bikeScope.active to previous
    }
    // Last month's card, offered in the first week of a new one until it is opened, or around New Year the year's.
    var ready by remember { mutableStateOf<MonthCard.Ready?>(null) }
    var yearReady by remember { mutableStateOf<YearCard.Ready?>(null) }
    // In January, the year that just ended: the share button leads to it until this month has a ride.
    var yearOver by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(bikes) {
        ready = bikes?.let { withContext(Dispatchers.IO) { MonthCard.ready(context, it) } }
        yearReady = bikes?.let { withContext(Dispatchers.IO) { YearCard.ready(context, it) } }
        yearOver = bikes?.let { withContext(Dispatchers.IO) { YearCard.current(context, it) } }?.takeIf { it < MonthCard.thisMonth().year }
    }
    // The efficiency score looks back 90 days, so it shows even in a month with no riding yet.
    var efficiency by remember { mutableStateOf(lastEfficiency) }
    LaunchedEffect(rides) { if (rides != null) efficiency = withContext(Dispatchers.IO) { EfficiencyStore.load(context) }.also { lastEfficiency = it } }
    val d = data
    val month = remember { SimpleDateFormat("MMMM", Locale.UK).format(Date()) }
    val lastMonth = remember { SimpleDateFormat("MMMM", Locale.UK).format(Date(lastFrom)) }
    val sub = when (d?.rides) {
        null -> " "
        0 -> "Nothing to go on yet this month. Insights fill in as you ride."
        1 -> "What 1 ride in $month says about how you ride."
        else -> "What ${d.rides} rides in $month say about how you ride."
    }
    var info by rememberSaveable { mutableStateOf(false) }
    DetailScaffold("Insights", "insights", onBack = null, modifier = modifier, subtitle = sub, leading = { DataLabel(SimpleDateFormat("EEE d MMM", Locale.UK).format(Date())) }, trailing = {
        // This month's card so far. The demo's rides never go on one, so it needs a real ride.
        val thisMonth = bikes != null && rides.orEmpty().any { MonthCard.counts(bikes, it) }
        val over = yearOver
        if (thisMonth || over != null) {
            val what = if (thisMonth) month else "$over"
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Share $what") { if (thisMonth) onShareMonth(MonthCard.thisMonth(), false) else onShareMonth(YearMonth.of(over!!, 12), true) }.testTag("share-month-button"),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.IosShare, contentDescription = "Share $what", tint = c.accent, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(8.dp))
        }
        Box(
            Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "How insights work") { info = !info },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Info, contentDescription = "How insights work", tint = c.text1, modifier = Modifier.size(20.dp)) }
    }) {
        if (info) Note("Everything here is worked out on your phone from the bike's own speed, rpm, gear, throttle and brake data, plus the fuel gauge. Nothing leaves the phone.")
        ready?.let { r ->
            GroupCard {
                NavRow(
                    "${MonthCard.name(r.month)} is ready to share", "${MonthCard.distance(r.km)} ${Units.distUnit} over ${r.rides} ${if (r.rides == 1) "ride" else "rides"}",
                    Icons.Outlined.IosShare, "month-ready", onClick = { onShareMonth(r.month, false) }, first = true,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        yearReady?.let { r ->
            GroupCard {
                NavRow(
                    if (r.soFar) "Your ${r.year} so far" else "Your ${r.year} is ready to share",
                    "${MonthCard.distance(r.km)} ${Units.distUnit} over ${if (r.rides == 1) "1 ride" else "${num.format(r.rides)} rides"}",
                    Icons.Outlined.IosShare, "year-ready", onClick = { onShareMonth(YearMonth.of(r.year, 12), true) }, first = true,
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        // Until the month is worked out, the first two cards hold their places rather than the page filling in from the top.
        if (d == null) { LoadingBlock(220.dp); Spacer(Modifier.height(12.dp)); LoadingBlock(160.dp); return@DetailScaffold }
        if (d.rides == 0) { EfficiencyScoreCard(efficiency); Upkeep(onOpenHealth); return@DetailScaffold }
        RiderScore(d, previous, lastMonth)
        EfficiencyScoreCard(efficiency)
        Upkeep(onOpenHealth)
        Economy(rides.orEmpty(), month)
        EconomySpeed(d)
        Shifts(d)
        Braking(d)
        Stopping(d)
        Breaks(d)
        When(d, rides.orEmpty())
        BasicText(
            "Worked out on your phone from ${d.rides} ${if (d.rides == 1) "ride" else "rides"} of bike data.",
            Modifier.fillMaxWidth().padding(top = 20.dp),
            style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3, textAlign = TextAlign.Center),
        )
    }
}

private val num = NumberFormat.getIntegerInstance(Locale.UK)

/** What the screen last worked out, with the rides (or bike) it was for, so a return visit draws at once. */
@Volatile private var lastInsights: Pair<Pair<List<Pair<Long, Long?>>, Map<Long, GaugePoint.Point>>, Insights>? = null
@Volatile private var lastPrevious: Pair<Long?, RiderMetrics?>? = null
@Volatile private var lastEfficiency: List<BikeEfficiency> = emptyList()

internal fun forgetLastInsights() { lastInsights = null; lastPrevious = null; lastEfficiency = emptyList() }

/**
 * A labelled card. [info] is the explanation behind the ⓘ beside the label, shown at the top of the
 * card while it's open; [infoTopic] finishes "About …" for a screen reader.
 */
@Composable
internal fun Section(
    label: String,
    tag: String,
    info: (@Composable ColumnScope.() -> Unit)? = null,
    infoTopic: String = label.lowercase(Locale.UK),
    infoTag: String = "$tag-info",
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Pitwall.colors
    var open by rememberSaveable(infoTag) { mutableStateOf(false) }
    if (info == null) {
        Spacer(Modifier.height(20.dp))
        DataLabel(label)
        Spacer(Modifier.height(10.dp))
    } else {
        // The ⓘ's 48 dp target sets the row's height, so the gaps above and below shrink to match.
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DataLabel(label, Modifier.weight(1f))
            InfoButton(infoTopic, open, { open = it }, Modifier.testTag(infoTag))
        }
    }
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp).testTag(tag)) {
        if (open && info != null) {
            Column(Modifier.testTag("$infoTag-text"), content = info)
            Spacer(Modifier.height(12.dp))
        }
        content()
    }
}

/** One paragraph of explanation, as shown behind an ⓘ. */
@Composable
internal fun InfoText(text: String) =
    BasicText(text, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = Pitwall.colors.text2))

/**
 * A section folded to one line: [summary] (a big number and a sentence) with a chevron, and [details]
 * below it once that line is tapped. Only the line toggles, so the controls in [details] keep their own taps.
 */
@Composable
internal fun Fold(tag: String, topic: String, summary: @Composable ColumnScope.() -> Unit, details: @Composable ColumnScope.() -> Unit) {
    val c = Pitwall.colors
    var open by rememberSaveable(tag) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            // No rounded clip here: the summary sits flush to the corner, and a clip would cut its first letter.
            .clickable(onClickLabel = if (open) "Hide $topic" else "Show $topic") { open = !open }
            .semantics { stateDescription = if (open) "Open" else "Folded" }
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), content = summary)
        Spacer(Modifier.width(8.dp))
        Icon(if (open) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = c.text3, modifier = Modifier.size(22.dp))
    }
    if (open) {
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth(), content = details)
    }
}

/** The one sentence under a folded section's number. */
@Composable
internal fun Line(text: String, modifier: Modifier = Modifier) =
    BasicText(text, modifier.padding(top = 4.dp), style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = Pitwall.colors.text2))

@Composable
internal fun Big(value: String, unit: String, description: String, size: Int = 44) {
    val c = Pitwall.colors
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        BasicText(value, style = Pitwall.type.numL.copy(fontSize = size.sp, lineHeight = size.sp, color = c.text1))
        // The unit wraps beside the number rather than pushing past the card at a large font size.
        if (unit.isNotEmpty()) BasicText(" $unit", Modifier.weight(1f, fill = false).padding(bottom = 4.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
    }
}

private class Economy(val ride: Ride, val kmpl: Double)

/** Economy for the month, then each ride by its average speed; step through them with the arrows. */
@Composable
private fun Economy(rides: List<Ride>, month: String) {
    val c = Pitwall.colors
    val list = remember(rides, GaugePoint.points) {
        rides.mapNotNull { r -> EconomyText.ofRide(r)?.takeIf { r.distanceKm >= 1 }?.let { Economy(r, it) } }
    }
    Section("ECONOMY", "insight-economy") {
        // Every ride the gauge was read on, not only the ones long enough for a figure of their own.
        val read = rides.filter { it.fuelUsedPct != null }
        val kmpl = EconomyText.ofRides(read) ?: if (list.isEmpty()) null else list.sumOf { it.ride.distanceKm } / list.sumOf { it.ride.distanceKm / it.kmpl }
        if (kmpl == null) {
            BasicText("Economy needs the fuel gauge to drop during a ride. It shows up after a longer one, or a few short ones.", style = Pitwall.type.callout.copy(color = c.text2))
            return@Section
        }
        // The month's fuel cost lives on Fuel (Burned riding, Per km); here only the economy.
        val summary: @Composable ColumnScope.() -> Unit = {
            Big(EconomyText.value(kmpl), "${EconomyText.unit.replace(' ', '\u00A0')} in $month", "${EconomyText.spoken(kmpl)} in $month", 52)
            Line("From ${read.size} ${if (read.size == 1) "ride" else "rides"} with a fuel reading.")
        }
        // Rides too short for a figure each still give the month one.
        if (list.isEmpty()) summary() else Fold("insight-economy-open", "each ride's economy", summary = summary) { EconomyRides(list, read) }
    }
}

/** Fast against slow rides, then each ride by its average speed; step through them with the arrows. */
@Composable
private fun EconomyRides(list: List<Economy>, read: List<Ride>) {
    val c = Pitwall.colors
    Column {
        // Distance over fuel for each group, so a long ride counts for more than a short one.
        val (fast, slow) = read.partition { it.avgSpeedKmh >= 45 }
        val f = EconomyText.ofRides(fast); val s = EconomyText.ofRides(slow)
        if (f != null && s != null) {
            BasicText(
                if (f >= s) "Open roads return the most. Slower rides average ${EconomyText.text(s)}, faster ones ${EconomyText.value(f)}."
                else "Town riding returns the most: ${EconomyText.text(s)}, against ${EconomyText.value(f)} on faster rides.",
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
            )
        }
        var pick by rememberSaveable(list.size) { mutableIntStateOf(list.indices.maxBy { list[it].kmpl }) }
        val sel = list[pick.coerceIn(0, list.lastIndex)]
        Spacer(Modifier.height(16.dp))
        Scatter(list, sel)
        Spacer(Modifier.height(12.dp))
        val order = list.indices.sortedBy { list[it].ride.startMs }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Arrow(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier ride") { pick = order[(order.indexOf(pick) - 1 + order.size) % order.size] }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                BasicText(rideTitle(sel.ride), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The best ride's chip sits with the date, so the title keeps the width.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        "${SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(sel.ride.startMs))} · ${Units.distText(sel.ride.distanceKm, " ")}",
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                    )
                    if (sel === list.maxBy { it.kmpl }) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.clip(Shapes.pill).background(c.accent.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                            BasicText("BEST", style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.accent), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            BasicText(EconomyText.value(sel.kmpl), style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.accent))
            BasicText(" ${EconomyText.unit}", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3))
            Spacer(Modifier.width(10.dp))
            Arrow(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Later ride") { pick = order[(order.indexOf(pick) + 1) % order.size] }
        }
    }
}

@Composable
private fun Arrow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = c.text1)
    }
}

/** Each ride as a dot, average speed while moving across and km/l up (better is higher in either unit), with the trend dashed. */
@Composable
private fun Scatter(list: List<Economy>, sel: Economy) {
    val c = Pitwall.colors
    val minX = (list.minOf { it.ride.avgSpeedKmh } / 10) * 10.0
    val maxX = ((list.maxOf { it.ride.avgSpeedKmh } + 9) / 10) * 10.0
    val minY = kotlin.math.floor(list.minOf { it.kmpl }) - 0.5
    val maxY = kotlin.math.ceil(list.maxOf { it.kmpl }) + 0.5
    Column {
        Canvas(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = "Economy by average speed while moving, ${list.size} rides" }) {
            val left = 28.dp.toPx()
            fun x(v: Double) = left + ((v - minX) / (maxX - minX).coerceAtLeast(1.0) * (size.width - left)).toFloat()
            fun y(v: Double) = ((1 - (v - minY) / (maxY - minY)) * size.height).toFloat()
            for (k in 0..3) {
                val yy = size.height * k / 3
                drawLine(c.text1.copy(alpha = 0.05f), Offset(left, yy), Offset(size.width, yy), 1.dp.toPx())
            }
            if (list.size >= 2) {
                val xs = list.map { it.ride.avgSpeedKmh.toDouble() }; val ys = list.map { it.kmpl }
                val mx = xs.average(); val my = ys.average()
                val den = xs.sumOf { (it - mx) * (it - mx) }
                if (den > 0) {
                    val b = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / den
                    drawLine(c.accent.copy(alpha = 0.6f), Offset(x(minX), y(my + b * (minX - mx))), Offset(x(maxX), y(my + b * (maxX - mx))), 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                }
            }
            list.forEach { e ->
                val o = Offset(x(e.ride.avgSpeedKmh.toDouble()), y(e.kmpl))
                val r = (3 + e.ride.distanceKm / 20).coerceAtMost(9.0).dp.toPx()
                drawCircle(c.text3, r, o, style = Stroke(1.dp.toPx()))
            }
            val o = Offset(x(sel.ride.avgSpeedKmh.toDouble()), y(sel.kmpl))
            drawLine(c.accent.copy(alpha = 0.5f), Offset(left, o.y), o, 1.dp.toPx())
            drawLine(c.accent.copy(alpha = 0.5f), o, Offset(o.x, size.height), 1.dp.toPx())
            drawCircle(c.accent.copy(alpha = 0.25f), 14.dp.toPx(), o)
            drawCircle(c.accent, 9.dp.toPx(), o)
        }
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, top = 4.dp)) {
            BasicText("${Units.speed(minX.toInt())}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
            Spacer(Modifier.weight(1f))
            BasicText("MOVING AVERAGE, ${Units.speedUnit.uppercase()}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
            Spacer(Modifier.weight(1f))
            BasicText("${Units.speed(maxX.toInt())}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
        }
    }
}

private val ORD = listOf("", "1st", "2nd", "3rd", "4th", "5th", "6th")
private fun ord(g: Int) = ORD.getOrNull(g) ?: "${g}th"

/** Where you change up, against the shift light, with each gear's line on an rpm-against-speed chart. */
/** The speed that returns the most, from the gauge steps in the month's rides. */
@Composable
private fun EconomySpeed(d: Insights) {
    val c = Pitwall.colors
    val price = rememberFuelPrice()
    val sweet = d.sweet
    val fromGear = d.sweetFromGearKmh
    if (sweet == null && fromGear == null) return
    Section("ECONOMY SPEED", "insight-sweet", infoTopic = "economy speed", info = {
        InfoText(
            if (sweet != null) "Worked out from stretches where the fuel gauge stepped down, grouped by average speed. ${d.econBands.sumOf { it.stretches }} stretches so far; it sharpens with every ride."
            else "Top gear at about 4,000 rpm, where the engine is out of its busiest band. Ride a few longer stretches and this replaces it with what your fuel gauge actually saw.",
        )
    }) {
        if (sweet != null) {
            Fold("insight-sweet-open", "economy by speed", summary = {
                Big(
                    "${Units.speed(sweet.fromKmh)}–${Units.speed(sweet.fromKmh + 10)}", Units.speedUnit,
                    "Best economy between ${Units.speed(sweet.fromKmh)} and ${Units.speed(sweet.fromKmh + 10)} ${Units.speedSpoken}", 44,
                )
                Line("The cheapest speed to ride, at about ${CostText.perKm(price.perLitre / sweet.kmpl)}.", Modifier.testTag("insight-sweet-cost"))
            }) {
                // The band's own economy is in the bars; here only what the summary doesn't say.
                val worst = d.econBands.filter { it.km >= 5.0 }.minByOrNull { it.kmpl }
                if (worst != null && worst.fromKmh != sweet.fromKmh) {
                    BasicText(
                        "The dearest is ${Units.speed(worst.fromKmh)}–${Units.speedText(worst.fromKmh + 10)}, at about ${CostText.perKm(price.perLitre / worst.kmpl)}.",
                        style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                val top = d.econBands.maxOf { it.kmpl }
                d.econBands.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText("${Units.speed(b.fromKmh)}", Modifier.width(34.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                        Box(Modifier.weight(1f).height(8.dp)) {
                            Box(Modifier.fillMaxWidth((b.kmpl / top).toFloat().coerceIn(0.05f, 1f)).fillMaxHeight().clip(CircleShape).background(if (b === sweet) c.accent else c.bg3))
                        }
                        BasicText(EconomyText.value(b.kmpl), Modifier.width(48.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2, textAlign = TextAlign.End))
                    }
                }
            }
        } else {
            Big("~${Units.speed(fromGear!!)}", Units.speedUnit, "About ${Units.speed(fromGear)} ${Units.speedSpoken}", 44)
            Line("A starting point from your top gear, not a measurement.")
        }
    }
}

@Composable
private fun Shifts(d: Insights) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var shift by remember { mutableIntStateOf(settings.shiftRpm) }
    var editing by remember { mutableStateOf(false) }
    Section("SHIFT POINTS", "insight-shifts") {
        val rpm = d.upshiftRpm
        if (rpm == null) {
            val none = "No gear changes recorded yet."
            // Where the revs go still has a home when no upshift was seen.
            if (d.revBands.isEmpty()) BasicText(none, style = Pitwall.type.body.copy(color = c.text2))
            else Fold("insight-shifts-open", "where the revs go", summary = { BasicText(none, style = Pitwall.type.body.copy(color = c.text2)) }) { Revs(d) }
            return@Section
        }
        Fold("insight-shifts-open", "shift details", summary = {
            DataLabel("TYPICAL UPSHIFT")
            Big(num.format(rpm), "rpm", "Typical upshift at ${num.format(rpm)} rpm", 44)
            Line(
                "From ${d.upshiftCount} upshifts." + when {
                    shift > 0 && d.shiftPoints.isNotEmpty() -> " ${d.shiftPoints.count { it.second < shift } * 100 / d.shiftPoints.size}% came before the shift light."
                    shift > 0 -> ""
                    else -> " Set the shift light to compare."
                },
            )
        }) { ShiftDetails(d, shift, { shift = it; settings.shiftRpm = it }, editing, { editing = it }) }
    }
}

private const val CHART_DOTS = 300

@Composable
private fun ShiftDetails(d: Insights, shift: Int, setShift: (Int) -> Unit, editing: Boolean, setEditing: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Column {
        ShiftChart(d, shift)
        if (d.upshiftsTotal >= 10) {
            val qs = d.clutchlessUpshifts * 100 / d.upshiftsTotal
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().testTag("insight-qs"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    DataLabel("WITHOUT THE CLUTCH")
                    Big("$qs%", "of upshifts", "$qs percent of upshifts without the clutch", 30)
                }
                BasicText(
                    "${d.clutchlessUpshifts} of ${d.upshiftsTotal} went up with the throttle held open, as the quickshifter does.",
                    Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                )
            }
            Note("An estimate. The bike never reports the clutch, so this counts upshifts made without lifting off.")
        }
        if (d.ratios.isNotEmpty()) {
            var gear by rememberSaveable { mutableIntStateOf(d.ratios.keys.max()) }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..maxOf(Settings(LocalContext.current).model.gears, d.ratios.keys.max())).forEach { g ->
                    val known = g in d.ratios
                    Box(
                        Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp)).background(if (g == gear) c.accentFill else c.bg2)
                            .let { if (known) it.clickable(onClickLabel = "${ord(g)} gear") { gear = g } else it },
                        contentAlignment = Alignment.Center,
                    ) { BasicText("$g", style = Pitwall.type.bodyStrong.copy(color = if (g == gear) c.onAccent else if (known) c.text1 else c.text4)) }
                }
            }
            val ratio = d.ratios[gear] ?: d.ratios.values.first()
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText("${ord(gear)} gear", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                DataLabel(String.format(Locale.US, "%.1f ${Units.speedUnit.uppercase()} PER 1,000 RPM", Units.dist(ratio)))
            }
            Spacer(Modifier.height(4.dp))
            val mark = if (Units.miles) 50 else 80
            val atMark = Units.toKm(mark.toDouble()) * 1000 / ratio
            BasicText(
                buildString {
                    append(if (gear == d.ratios.keys.max()) "Top gear. " else "")
                    append("$mark ${Units.speedUnit} is ${num.format(Math.round(atMark / 10.0) * 10)} rpm")
                    if (shift > 0) append(", and the shift light comes on at ${Units.dist(shift * ratio / 1000).toInt()} ${Units.speedUnit}") else append("")
                    append(".")
                },
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2)
                .clickable(onClickLabel = "Change the shift light rpm") { setEditing(!editing) }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (shift > 0) c.warn else c.text4))
            Spacer(Modifier.width(10.dp))
            BasicText(if (shift > 0) "Shift light at ${num.format(shift)} rpm" else "Shift light not set", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
            BasicText(if (shift > 0) "Change" else "Set", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
        }
        if (editing) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Step("−") { setShift(((if (shift == 0) 6_000 else shift) - 100).coerceAtLeast(4_000)) }
                BasicText(num.format(if (shift == 0) 6_000 else shift) + " rpm", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1, textAlign = TextAlign.Center))
                Step("+") { setShift(((if (shift == 0) 6_000 else shift) + 100).coerceAtMost(9_500)) }
            }
            Note("Match the rpm your cluster's shift light is set to. The bike doesn't send it.")
        }
        if (d.revBands.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Revs(d)
        }
    }
}

@Composable
private fun Step(label: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(Modifier.size(48.dp).clip(CircleShape).background(c.bg3).clickable(onClickLabel = if (label == "+") "Raise" else "Lower", onClick = onClick), contentAlignment = Alignment.Center) {
        BasicText(label, style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, color = c.text1))
    }
}

@Composable
private fun ShiftChart(d: Insights, shift: Int) {
    val c = Pitwall.colors
    // Marks a third of the way apart, on round speeds in the rider's units.
    val marks = if (Units.miles) listOf(0, 25, 50, 75) else listOf(0, 40, 80, 120)
    val maxSpeed = Units.toKm(marks.last().toDouble())
    // A busy month has thousands of shifts: draw an even spread of them.
    val dots = remember(d) { d.shiftPoints.let { all -> if (all.size <= CHART_DOTS) all else List(CHART_DOTS) { all[(it.toLong() * all.size / CHART_DOTS).toInt()] } } }
    val maxRpm = ((maxOf(10_000, shift + 1_000, (d.shiftPoints.maxOfOrNull { it.second } ?: 0) + 500) + 999) / 1000 * 1000).toDouble()
    Column {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).semantics { contentDescription = "Upshifts by speed and rpm" }) {
            val left = 26.dp.toPx(); val bottom = size.height - 2.dp.toPx()
            fun x(v: Double) = left + (v / maxSpeed * (size.width - left)).toFloat()
            fun y(r: Double) = (bottom - r / maxRpm * bottom).toFloat()
            for (k in 1..4) drawLine(c.text1.copy(alpha = 0.05f), Offset(left, y(maxRpm * k / 5)), Offset(size.width, y(maxRpm * k / 5)), 1.dp.toPx())
            d.ratios.forEach { (g, ratio) ->
                val end = minOf(maxSpeed, maxRpm * ratio / 1000)
                drawLine(c.text1.copy(alpha = 0.18f), Offset(x(0.0), y(0.0)), Offset(x(end), y(end * 1000 / ratio)), 1.dp.toPx())
            }
            if (shift > 0) drawLine(c.warn, Offset(left, y(shift.toDouble())), Offset(size.width, y(shift.toDouble())), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            dots.forEach { (v, r) -> drawCircle(c.accent.copy(alpha = 0.7f), 2.5.dp.toPx(), Offset(x(v.toDouble()), y(r.toDouble()))) }
            drawLine(c.text1.copy(alpha = 0.15f), Offset(left, bottom), Offset(size.width, bottom), 1.dp.toPx())
        }
        Box(Modifier.fillMaxWidth().padding(start = 26.dp, top = 4.dp)) {
            marks.forEachIndexed { i, v ->
                BasicText(
                    if (i == marks.lastIndex) "$v ${Units.speedUnit.uppercase()}" else "$v",
                    Modifier.align(BiasAlignment(-1f + 2f * i / marks.lastIndex, 0f)), style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3),
                )
            }
        }
        if (shift > 0) BasicText("SHIFT LIGHT ${num.format(shift)}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.warn))
    }
}

@Composable
private fun Braking(d: Insights) {
    val c = Pitwall.colors
    Section("BRAKING", "insight-braking") {
        val pct = d.enginePct
        Fold("insight-braking-open", "braking details", summary = {
            if (pct != null) {
                DataLabel("ENGINE BRAKING")
                Big("$pct", "%", "$pct percent of your slowing was engine braking")
                // Only the split: how early the throttle shuts is Anticipation's to judge, in the rider score.
                Line("of your slowing was on the engine: throttle shut, in gear, no brake.")
            } else {
                DataLabel("PRESSES")
                Big(num.format(d.presses), "", "${num.format(d.presses)} brake presses")
                Line(d.pressesPer10Km?.let { "Brake presses this month, ${pressesPer10(it)}." } ?: "Brake presses this month.")
            }
        }) {
            if (pct != null) {
                val brakes = d.brakePct ?: 0
                val rest = (100 - pct - brakes).coerceAtLeast(0)
                Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                    val r = CornerRadius(size.height / 2)
                    val gap = 3.dp.toPx()
                    var x = 0f
                    listOf(pct to c.accent, brakes to c.coolant, rest to c.text3).filter { it.first > 0 }.forEach { (share, tone) ->
                        val w = size.width * share / 100f
                        drawRoundRect(tone, topLeft = Offset(x, 0f), size = Size((w - gap).coerceAtLeast(1f), size.height), cornerRadius = r)
                        x += w
                    }
                }
                FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("slowing-split"), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Engine $pct%" to c.accent, "Brakes $brakes%" to c.coolant, "Wind, hills, coasting $rest%" to c.text3).forEach { (label, tone) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(tone); BasicText(" $label", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Fact("PRESSES", num.format(d.presses), d.pressesPer10Km?.let(::pressesPer10), Modifier.weight(1f))
                VRule()
                Fact("ROLL-OFF", d.rollOffS?.let { String.format(Locale.US, "%.1f\u00A0s", it) } ?: "--", "before braking", Modifier.weight(1f).padding(start = 10.dp))
                VRule()
                Fact("HARD STOPS", "${d.hardStops}", d.hardestStop?.let { String.format(Locale.US, "hardest %.2f\u00A0g", it.peakG) } ?: "over 0.5\u00A0g", Modifier.weight(1f).padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Breaks(d: Insights) {
    if (d.breaks == 0) return
    Section("BREAKS", "insight-breaks", info = {
        InfoText("A stop of up to your Join stops setting keeps the ride in one piece. Riding time and averages leave the break out.")
    }) {
        Fold("insight-breaks-open", "break details", summary = {
            Big("${d.breaks}", if (d.breaks == 1) "break" else "breaks", "${d.breaks} ${if (d.breaks == 1) "break" else "breaks"}")
            Line("${hm(d.breakS)} off the bike, in ${d.ridesWithBreaks} ${if (d.ridesWithBreaks == 1) "ride" else "rides"}.")
        }) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Fact("A BREAK", hm(d.breakS / d.breaks), "on average", Modifier.weight(1f))
                VRule()
                Fact("LONGEST", hm(d.longestBreakS), null, Modifier.weight(1f).padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(7.dp).clip(CircleShape).background(color))

@Composable
private fun VRule() = Box(Modifier.width(1.dp).fillMaxHeight().background(Pitwall.colors.text1.copy(alpha = 0.08f)))

@Composable
private fun Fact(label: String, value: String, sub: String?, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1))
        sub?.let { BasicText(it, style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3)) }
    }
}

@Composable
private fun Revs(d: Insights) {
    val c = Pitwall.colors
    if (d.revBands.isEmpty()) return
    val tones = listOf(c.text4, c.coolant, c.accent, c.warn, c.danger)
    // Part of Shift points now: the time spent in each rev band, under the shift details.
    Column(Modifier.fillMaxWidth().testTag("shift-revs")) {
        DataLabel("WHERE THE REVS GO")
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            var x = 0f
            val gap = 3.dp.toPx()
            val total = d.revBands.sumOf { it.seconds }.coerceAtLeast(1)
            d.revBands.forEachIndexed { i, b ->
                val w = size.width * b.seconds / total
                if (w > gap) drawRoundRect(tones[i], Offset(x, 0f), Size(w - gap, size.height), CornerRadius(3.dp.toPx()))
                x += w
            }
        }
        Spacer(Modifier.height(10.dp))
        d.revBands.forEachIndexed { i, b ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 30.dp).semantics(mergeDescendants = true) {}.testTag("rev-band"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(tones[i])
                BasicText("  ${b.label}", Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
                BasicText(hm(b.seconds), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text1))
                BasicText("${b.pct}%", Modifier.width(44.dp), style = Pitwall.type.label.copy(fontSize = 11.sp, color = c.text3, textAlign = TextAlign.End))
            }
        }
    }
}

/** The morning share of the month's riding, then a 24-hour dial of riding time with the earliest start beside it. */
@Composable
private fun When(d: Insights, rides: List<Ride>) {
    val c = Pitwall.colors
    val before = d.before10Pct ?: return
    Section("WHEN YOU RIDE", "insight-when") {
        Fold("insight-when-open", "riding by hour", summary = {
            DataLabel("BEFORE ${hourLabel(10).uppercase()}")
            Big("$before%", "", "$before% of your riding before ${hourLabel(10)}")
            Line("of your riding was before ${hourLabel(10)}.")
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dial(d.hourS, Modifier.weight(1f).aspectRatio(1f))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    d.earliestStartMs?.let {
                        DataLabel("EARLIEST START")
                        BasicText(Clock.time(it), style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1))
                        BasicText(SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(it)), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                    }
                }
            }
            longestLine(rides)?.let { line ->
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.WbTwilight, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    BasicText(line, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
                }
            }
        }
    }
}

/** "Your three longest rides all started before 7:30 am." when they share a time of day. */
private fun longestLine(rides: List<Ride>): String? {
    if (rides.size < 3) return null
    val cal = Calendar.getInstance()
    val mins = rides.sortedByDescending { it.distanceKm }.take(3).map { cal.timeInMillis = it.startMs; cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE) }
    val latest = mins.max()
    val earliest = mins.min()
    if (latest - earliest > 180) return null
    return if (latest < 12 * 60) {
        val by = (latest / 30 + 1) * 30
        "Your three longest rides all started before ${hourMin(by)}."
    } else {
        val after = (earliest / 30) * 30
        "Your three longest rides all started after ${hourMin(after)}."
    }
}

private fun hourMin(m: Int): String = Clock.minuteOfDay(m)

@Composable
private fun Dial(hourS: LongArray, modifier: Modifier) {
    val c = Pitwall.colors
    val now = remember { Calendar.getInstance() }
    val nowH = now.get(Calendar.HOUR_OF_DAY) + now.get(Calendar.MINUTE) / 60f
    Box(modifier.semantics { contentDescription = "Riding by hour of day" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val ctr = Offset(size.width / 2, size.height / 2)
            val inner = size.minDimension * 0.27f
            val outer = size.minDimension * 0.48f
            val max = hourS.max().coerceAtLeast(1)
            for (h in 0 until 24) {
                val a = (h / 24f) * 2 * PI - PI / 2
                val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
                val start = ctr + dir * inner
                if (hourS[h] > 0) {
                    val len = (outer - inner) * (0.25f + 0.75f * hourS[h] / max)
                    drawLine(c.accent, start, ctr + dir * (inner + len), 5.dp.toPx(), StrokeCap.Round)
                } else drawCircle(c.bg3, 2.dp.toPx(), start + dir * 4.dp.toPx())
            }
            val a = (nowH / 24f) * 2 * PI - PI / 2
            drawCircle(c.text1, 3.dp.toPx(), ctr + Offset(cos(a).toFloat(), sin(a).toFloat()) * (inner - 8.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText("NOW", style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.accent))
            BasicText(Clock.time(now.timeInMillis), style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1))
        }
        listOf("00" to Alignment.TopCenter, "06" to Alignment.CenterEnd, "12" to Alignment.BottomCenter, "18" to Alignment.CenterStart).forEach { (t, al) ->
            BasicText(t, Modifier.align(al), style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.text3))
        }
    }
}

private fun hourLabel(h: Int) = Clock.minuteOfDay(h * 60)

private fun hm(s: Long): String = if (s < 3600) "${s / 60}\u00A0min" else "${s / 3600}\u00A0h ${(s % 3600) / 60}\u00A0min"

/** How far the bike takes to stop, by the speed the brake went on at, against what a 0.8 g stop would need. */
@Composable
private fun Stopping(d: Insights) {
    if (d.stopsToZero.isEmpty()) return
    val c = Pitwall.colors
    // The bands are cut in km/h whatever the units, so the same stops stay together.
    val bands = listOf(30..49, 50..69, 70..400).mapNotNull { range ->
        val xs = d.stopsToZero.filter { it.fromKmh in range }
        if (xs.isEmpty()) null else Triple(range, xs, xs.sortedBy { it.distanceM }[xs.size / 2])
    }
    fun label(r: IntRange) = if (r.last == 400) "${Units.speed(r.first)} and over" else "${Units.speed(r.first)}–${Units.speed(r.last + 1)}"
    if (bands.isEmpty()) return
    Section("STOPPING DISTANCE", "insight-stopping", info = {
        InfoText("From the moment the brake goes on to a standstill, worked out from speed once a second. The bike sends one brake signal for both brakes, so front and rear cannot be told apart. The hard-stop figure assumes 0.8\u00A0g on dry tarmac.")
    }) {
        val grip = d.rider?.grip
        Fold("insight-stopping-open", "stopping by speed", summary = {
            if (grip != null) {
                DataLabel("GRIP USED")
                Big("$grip", "%", "In emergency stops you used $grip percent of the grip a hard stop can use")
                Line("of the grip an emergency stop can use. " + if (grip >= 85) "That is close to the limit." else "There is stopping power left in the brakes.")
            } else {
                // No emergency stop to judge: the speed band with the most stops speaks for the rest.
                val (range, xs, mid) = bands.maxBy { it.second.size }
                val actual = Math.round(mid.distanceM).toInt()
                DataLabel("TYPICAL STOP")
                Big("$actual", "m", "From ${label(range)} ${Units.speedSpoken} you typically stop in $actual metres")
                Line("From ${label(range)}\u00A0${Units.speedUnit}, across ${xs.size} ${if (xs.size == 1) "stop" else "stops"}.")
            }
        }) {
            bands.forEach { (range, xs, mid) ->
                val ideal = Math.round(mid.idealM).toInt()
                val actual = Math.round(mid.distanceM).toInt()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {
                        contentDescription = "From ${label(range)} ${Units.speedSpoken} you typically stop in $actual metres; a hard stop needs $ideal"
                    }.testTag("stop-band-${range.first}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText("From ${label(range)}\u00A0${Units.speedUnit}", style = Pitwall.type.callout.copy(color = c.text1))
                        BasicText("${xs.size} ${if (xs.size == 1) "stop" else "stops"}, a hard one needs $ideal\u00A0m", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3))
                    }
                    BasicText("$actual\u00A0m", style = Pitwall.type.numM.copy(color = c.text1))
                }
            }
        }
    }
}

private fun pressesPer10(perKm10: Double) = String.format(Locale.US, "%.1f per 10 %s", Units.perDist(perKm10), Units.distUnit)
