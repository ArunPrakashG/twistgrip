package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.InfoButton
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.logbook.rideTitle
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.YearMonth
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Economy by ride, by speed and by month, and where the fuel went. */
@Composable
internal fun EconomyScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Economy", "economy-page", onBack, modifier) { m, d ->
    val gauges = GaugePoint.points
    val eco = remember(m.rides, gauges) { MonthEconomy.of(m.rides.orEmpty()) }
    val kmpl = eco.kmpl
    InsightCard(Modifier.testTag("economy-rides")) {
        if (kmpl == null) { Stat("Economy", "--", null, color = Pitwall.colors.text4); Quiet("After a longer ride") }
        else {
            Stat(if (Appearance.economy == EconomyUnit.KmPerLitre) "Km per litre by ride" else "Litres per 100 km by ride", EconomyText.value(kmpl), null, size = 56, said = EconomyText.spoken(kmpl))
            if (eco.each.isNotEmpty()) ByRide(eco.each)
        }
    }
    SpeedCard(d)
    m.trend(TrendTile.ECONOMY)?.let { t ->
        TrendCard(t, economyDelta(t), "economy-months", { EconomyText.convert(it) }) { "%.1f".format(Locale.US, it) }
    }
    m.figures?.fuel?.orNull?.let { FuelCard(it) }
}

/** Every ride as a dot, and a row that steps through them. */
@Composable
private fun ByRide(list: List<MonthEconomy.Each>) {
    val c = Pitwall.colors
    val best = list.indices.maxBy { list[it].kmpl }
    var pick by rememberSaveable(list.size) { mutableIntStateOf(best) }
    val sel = list[pick.coerceIn(0, list.lastIndex)]
    Spacer(Modifier.height(10.dp))
    Scatter(list, sel)
    Spacer(Modifier.height(12.dp))
    val order = list.indices.sortedBy { list[it].ride.startMs }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Arrow(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier ride") { pick = order[(order.indexOf(pick) - 1 + order.size) % order.size] }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            BasicText(rideTitle(sel.ride), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText("${rideDay(sel.ride.startMs)} · ${Units.distText(sel.ride.distanceKm.roundToInt())}", style = small())
        }
        Figures(EconomyText.value(sel.kmpl), null, Modifier.semantics(mergeDescendants = true) { contentDescription = EconomyText.spoken(sel.kmpl) }.testTag("economy-picked"), size = 26, color = c.accent)
        Spacer(Modifier.width(12.dp))
        Arrow(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Later ride") { pick = order[(order.indexOf(pick) + 1) % order.size] }
    }
}

internal fun rideDay(ms: Long): String = SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(ms))

@Composable
private fun SpeedCard(d: Insights) {
    val c = Pitwall.colors
    val sweet = d.sweet
    val fromGear = d.sweetFromGearKmh
    if (sweet == null && fromGear == null) return
    val price = rememberFuelPrice()
    InsightCard(Modifier.testTag("economy-speed")) {
        if (sweet == null) {
            Stat("Cheapest speed", "~${Units.speed(fromGear!!)}", Units.speedUnit, said = "About ${Units.speed(fromGear)} ${Units.speedSpoken}")
            BasicText("From top gear for now", style = small())
            return@InsightCard
        }
        val money = CostText.perKm(price.perLitre / sweet.kmpl)
        Pair2({ Stat("Cheapest speed", "${Units.speed(sweet.fromKmh)}–${Units.speed(sweet.fromKmh + 10)}", Units.speedUnit, it) }) { mod, end ->
            Stat("Costs", money.substringBefore('/'), "/" + money.substringAfter('/'), mod.testTag("economy-cost"), end = end)
        }
        Spacer(Modifier.height(16.dp))
        val ink = rememberInk()
        val bands = d.econBands
        val at = bands.indexOfFirst { it.fromKmh == sweet.fromKmh }
        val tall = spread(bands.map { it.kmpl })
        Box(Modifier.semantics { contentDescription = "Economy by speed: " + bands.joinToString { "${Units.speed(it.fromKmh)}, ${EconomyText.value(it.kmpl)}" } }) {
            // The figure stands on its bar, so the tallest leaves room for it.
            Bars(tall.map { it * 0.82f }, { if (it == at) c.accent else c.bg4 }, height = 104.dp, feet = bands.mapIndexed { i, b -> Foot((i + 0.5f) / bands.size, "${Units.speed(b.fromKmh)}") }) { bottom ->
                bands.forEachIndexed { i, b -> write(ink, EconomyText.value(b.kmpl), size.width * (i + 0.5f) / bands.size, bottom * (1 - tall[i] * 0.82f) - 3.dp.toPx(), style = ink.number.copy(color = if (i == at) c.accent else c.text2), above = true) }
            }
        }
        BasicText("${EconomyText.unit.replaceFirstChar { it.uppercase() }} at each speed", Modifier.fillMaxWidth().padding(top = 6.dp), style = small().copy(textAlign = TextAlign.Center))
    }
}

/** Six months of one figure against the usual of the year before. [convert] turns it into what is shown. */
@Composable
internal fun TrendCard(t: Trend, delta: Delta?, tag: String, convert: (Double) -> Double = { it }, text: (Double) -> String) {
    val c = Pitwall.colors
    val months = t.months.takeLast(6)
    InsightCard(Modifier.testTag(tag)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DataLabel("Six months")
            BasicText(delta?.let { "${if (it.up) "▲" else "▼"} ${it.text} on usual" } ?: "As usual", style = small(if (delta?.good == true) c.accent else c.text3))
        }
        Spacer(Modifier.height(12.dp))
        MonthLine(months.map { it.value?.let(convert) }, months.map { shortMonth(it.month).uppercase() }, convert(t.usual.middle), "USUAL ${text(convert(t.usual.middle))}", text(convert(t.now)))
    }
}

@Composable
private fun FuelCard(f: FuelSplit) {
    val c = Pitwall.colors
    fun litres(v: Double) = "%.1f".format(Locale.US, v)
    InsightCard(Modifier.testTag("fuel-split")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { DataLabel("Where the fuel went"); BasicText("Estimate", style = small()) }
        Spacer(Modifier.height(8.dp))
        val most = maxOf(f.open.litres, f.town.litres, 0.01)
        @Composable fun row(name: String, l: Double, tone: Color) = Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            BasicText(name, if (largeText()) Modifier.weight(1f) else Modifier.width(88.dp), style = Pitwall.type.callout.copy(color = c.text1))
            Meter((l / most).toFloat(), if (largeText()) Modifier.width(64.dp) else Modifier.weight(1f), tone)
            Figures(litres(l), "l", Modifier.padding(start = 12.dp), size = 18)
        }
        row("Open road", f.open.litres, c.text2)
        row("Town", f.town.litres, c.coolant)
        val extra = buildList {
            f.short?.let { add(Triple("Short trips", EconomyText.value(it.kmpl), "against ${EconomyText.text(it.restKmpl)}")) }
            if (f.highRevFuelPct > 0) add(Triple("High revs", "${f.highRevFuelPct}%", "of the fuel in ${f.highRevTimePct}% of the time"))
            if (f.standingPct > 0) add(Triple("Standing still", "${f.standingPct}%", "of the fuel"))
        }
        if (extra.isNotEmpty()) CardLine()
        extra.forEach { (name, value, sub) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { BasicText(name, style = Pitwall.type.callout.copy(color = c.text1)); BasicText(sub, style = small()) }
                Figures(value, null, Modifier.padding(start = 12.dp), size = 20)
            }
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
private fun Scatter(list: List<MonthEconomy.Each>, sel: MonthEconomy.Each) {
    val c = Pitwall.colors
    val minX = (list.minOf { it.ride.avgSpeedKmh } / 10) * 10.0
    val maxX = ((list.maxOf { it.ride.avgSpeedKmh } + 9) / 10) * 10.0
    val minY = kotlin.math.floor(list.minOf { it.kmpl }) - 0.5
    val maxY = kotlin.math.ceil(list.maxOf { it.kmpl }) + 0.5
    Column {
        Canvas(Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = "Economy by average speed while moving, ${list.size} rides" }) {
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
                val r = (3 + e.ride.distanceKm / 14).coerceAtMost(9.0).dp.toPx()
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
            BasicText("AVERAGE SPEED, ${Units.speedUnit.uppercase()}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
            Spacer(Modifier.weight(1f))
            BasicText("${Units.speed(maxX.toInt())}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
        }
    }
