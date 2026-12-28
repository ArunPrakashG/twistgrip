package com.arunprakashg.pitwall.ui.logbook

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.fuel.fillWords
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a list row draws from a ride's samples: its route thumbnail and its legs. */
internal class RowFacts(val route: List<Offset>?, val legs: List<RideMath.Leg>)

/** Keyed by id and revision, so a ride that was joined or split since is worked out again. */
private val rowCache = android.util.LruCache<String, RowFacts>(512)

private fun rowKey(r: Ride) = "${r.id}:${r.rev}"

/** The row's facts, loaded once per ride off the main thread; null until then, and for a ride with nothing to draw. */
@Composable
internal fun rememberRowFacts(r: Ride): RowFacts? {
    val context = LocalContext.current
    val facts by produceState(rowCache.get(rowKey(r)), rowKey(r)) {
        if (value == null && (r.hasRoute || RideMath.maybeJoined(r))) value = loadRowFacts(context, r)
    }
    return facts
}

/** Two at a time, so a fling past many rides leaves the phone room to draw. */
private val rowLoads = Dispatchers.IO.limitedParallelism(2)

/** Only a joined ride has more than one leg to draw, so only its readings are read whole. */
private suspend fun loadRowFacts(context: Context, r: Ride): RowFacts = withContext(rowLoads) {
    val dao = PitwallDb.get(context).rides()
    RowFacts(
        if (r.hasRoute) routePoints(dao.line(r.id)) else null,
        if (RideMath.maybeJoined(r)) RideMath.legs(dao.samples(r.id)) else emptyList(),
    ).also { rowCache.put(rowKey(r), it) }
}

internal fun stoppedSeconds(legs: List<RideMath.Leg>) = RideMath.between(legs).sumOf { it.seconds }

/** "7 LEGS · 39 MIN STOPPED". */
internal fun legsLabel(legs: List<RideMath.Leg>) = "${legs.size} LEGS · ${duration(stoppedSeconds(legs)).uppercase(Locale.UK)} STOPPED"

/**
 * The legs as bars in time order, with a dotted gap for each stop and a pump in the gap of each stop in
 * [fuel] (where the rider filled up). A long stop is drawn no wider than a short leg would need, so a
 * lunch break doesn't squeeze the riding into a sliver.
 */
@Composable
internal fun LegStrip(legs: List<RideMath.Leg>, modifier: Modifier = Modifier, color: Color = Pitwall.colors.accent, fuel: Set<Int> = emptySet()) {
    val dots = Pitwall.colors.text3
    val pumpTint = Pitwall.colors.warn
    val pump = rememberVectorPainter(Icons.Outlined.LocalGasStation)
    Canvas(modifier) {
        val gaps = RideMath.between(legs)
        val riding = legs.sumOf { it.seconds }.coerceAtLeast(1).toFloat()
        val minGap = 8.dp.toPx(); val maxGap = 24.dp.toPx(); val minLeg = 4.dp.toPx()
        val pumpPx = 12.dp.toPx()
        val gapW = gaps.mapIndexed { i, g ->
            val w = (g.seconds / riding * size.width).coerceIn(minGap, maxGap)
            if (i in fuel) maxOf(w, pumpPx + 8.dp.toPx()) else w
        }
        val room = (size.width - gapW.sum()).coerceAtLeast(legs.size * minLeg)
        val legW = legs.map { (it.seconds / riding * room).coerceAtLeast(minLeg) }
        val scale = room / legW.sum()
        val y = size.height / 2
        val thick = size.height
        var x = 0f
        legs.forEachIndexed { i, _ ->
            val w = legW[i] * scale
            // Round caps reach past the ends by half the thickness, so the line is drawn that much shorter.
            val inset = minOf(thick / 2, w / 2)
            drawLine(color, Offset(x + inset, y), Offset(x + w - inset, y), strokeWidth = thick, cap = StrokeCap.Round)
            x += w
            if (i < gapW.size && i in fuel) {
                val g = gapW[i]
                translate(x + (g - pumpPx) / 2, y - pumpPx / 2) {
                    with(pump) { draw(Size(pumpPx, pumpPx), colorFilter = ColorFilter.tint(pumpTint)) }
                }
                x += g
            } else if (i < gapW.size) {
                val g = gapW[i]
                val step = 4.dp.toPx()
                val n = ((g - 2 * step) / step).toInt().coerceAtLeast(1)
                val start = x + (g - (n - 1) * step) / 2
                repeat(n) { k -> drawCircle(dots, 1.dp.toPx(), Offset(start + k * step, y)) }
                x += g
            }
        }
    }
}

private fun hm(ms: Long) = Clock.time(ms)

/**
 * The ride page's legs: a strip for the whole ride, then each leg with the stop after it, where the ride can
 * be split in two. A stop where the rider filled up ([fuel], by stop) is a fuel stop instead, which opens
 * the fill-up with [onFill].
 */
@Composable
internal fun LegsSection(
    legs: List<RideMath.Leg>,
    onLeg: (RideMath.Leg) -> Unit,
    onSplit: ((RideMath.Stop) -> Unit)? = null,
    fuel: Map<Int, FillUp> = emptyMap(),
    onFill: (FillUp, RideMath.Stop) -> Unit = { _, _ -> },
) {
    val c = Pitwall.colors
    val stops = RideMath.between(legs)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DataLabel("LEGS")
        Spacer(Modifier.weight(1f))
        DataLabel(
            listOf(
                "${legs.size} LEGS",
                "${stops.size} ${if (stops.size == 1) "STOP" else "STOPS"}",
                if (fuel.isEmpty()) duration(stoppedSeconds(legs)).uppercase(Locale.UK) else "${fuel.size} FUEL",
            ).joinToString(" · "),
            Modifier.testTag("legs-summary"),
        )
    }
    Spacer(Modifier.height(10.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 14.dp, vertical = 12.dp)) {
        LegStrip(legs, Modifier.fillMaxWidth().height(6.dp), fuel = fuel.keys)
        Spacer(Modifier.height(8.dp))
        Row {
            BasicText(hm(legs.first().fromMs), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
            Spacer(Modifier.weight(1f))
            BasicText(hm(legs.last().toMs), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
    }
    Spacer(Modifier.height(12.dp))
    Column(Modifier.testTag("legs")) {
        legs.forEachIndexed { i, leg ->
            LegRow(i + 1, leg, last = i == legs.lastIndex) { onLeg(leg) }
            stops.getOrNull(i)?.let { stop ->
                val f = fuel[i]
                if (f != null) FuelStopRow(i + 1, stop, f) { onFill(f, stop) } else StopRow(i + 1, stop, onSplit)
            }
        }
    }
}

private val RAIL = 28.dp

@Composable
private fun LegRow(n: Int, leg: RideMath.Leg, last: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val words = "Leg $n, ${hm(leg.fromMs)} to ${hm(leg.toMs)}, ${km(leg.km)} ${Units.distUnit}"
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) {
            if (!last) Rail(Modifier.align(Alignment.TopCenter).padding(top = 14.dp))
            Box(Modifier.align(Alignment.TopCenter).padding(top = 6.dp).size(22.dp).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
                BasicText("$n", style = Pitwall.type.label.copy(fontSize = 11.sp, color = c.onAccent, textAlign = TextAlign.Center))
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).padding(bottom = 2.dp).clip(RoundedCornerShape(14.dp)).background(c.bg1)
                .clickable(onClickLabel = "Replay this leg", onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) { contentDescription = words }.testTag("leg-$n"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText("${hm(leg.fromMs)} to ${hm(leg.toMs)}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                BasicText(
                    "${duration(leg.seconds)} · top ${Units.speed(leg.topKmh)} ${Units.speedUnit}",
                    style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                )
            }
            BasicText(km(leg.km), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
            BasicText(" ${Units.distUnit}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
    }
}

/** The stop after leg [n]; with [onSplit], the join there can be undone, asking first. */
@Composable
private fun StopRow(n: Int, stop: RideMath.Stop, onSplit: ((RideMath.Stop) -> Unit)?) {
    val c = Pitwall.colors
    var asking by remember(stop.fromMs) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) { Rail(Modifier.align(Alignment.TopCenter)) }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).testTag("leg-stop")) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
                Icon(Icons.Outlined.Pause, contentDescription = null, tint = c.warn, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                BasicText("Stopped ${duration(stop.seconds)}", Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
                if (onSplit != null && !asking) {
                    BasicText(
                        "Split here",
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Split the ride after leg $n") { asking = true }
                            .padding(horizontal = 4.dp, vertical = 12.dp).testTag("split-$n"),
                        style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text1, textDecoration = TextDecoration.Underline),
                    )
                }
            }
            if (onSplit != null && asking) {
                Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(14.dp)).background(c.bg1).padding(14.dp).testTag("split-ask")) {
                    BasicText(
                        "Make the legs after this stop a ride of their own? The logbook will show two rides.",
                        style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Keep as one", onClick = { asking = false }, Modifier.weight(1f), style = PillStyle.Secondary)
                        PillButton("Split", onClick = { asking = false; onSplit(stop) }, Modifier.weight(1f).testTag("split-confirm"))
                    }
                }
            }
        }
    }
}

/** The stop after leg [n] where the rider filled up: how long, what the gauge saw, which fuel and what it cost. */
@Composable
private fun FuelStopRow(n: Int, stop: RideMath.Stop, fill: FillUp, onClick: () -> Unit) {
    val c = Pitwall.colors
    val paid = CostText.of(fill)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) { Rail(Modifier.align(Alignment.TopCenter)) }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.weight(1f).padding(vertical = 8.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, c.text3.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                .clickable(onClickLabel = "Correct this fill-up", onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) {}.testTag("fuel-stop-$n"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = c.warn, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText("Fuel stop · ${duration(stop.seconds)}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                BasicText(fillWords(fill), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
            }
            if (paid != null) {
                Spacer(Modifier.width(8.dp))
                BasicText(paid, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            }
        }
    }
}

/** The dotted line down the left that ties the legs together. */
@Composable
private fun Rail(modifier: Modifier) {
    val dots = Pitwall.colors.text3
    Canvas(modifier.width(2.dp).fillMaxHeight()) {
        val step = 5.dp.toPx()
        var y = step / 2
        while (y < size.height) { drawCircle(dots, 1.dp.toPx(), Offset(size.width / 2, y)); y += step }
    }
}
