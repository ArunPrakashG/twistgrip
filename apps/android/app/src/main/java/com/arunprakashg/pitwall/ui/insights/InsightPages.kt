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

/** What slows the bike down, and how far it takes to stop. */
@Composable
internal fun BrakingScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Braking", "braking-page", onBack, modifier) { m, d ->
    val c = Pitwall.colors
    val engine = d.enginePct
    InsightCard(Modifier.testTag("braking-split")) {
        if (engine != null) {
            val brakes = d.brakePct ?: 0
            DataLabel("What slows you down")
            Spacer(Modifier.height(12.dp))
            Slowing(listOf(Slow("Engine", engine, c.accent, c.onAccent), Slow("Brakes", brakes, c.coolant, c.bg0), Slow("Wind, hills", (100 - engine - brakes).coerceAtLeast(0), c.bg4, c.text1)))
            CardLine(16)
        }
        Facts(
            listOf(
                Fact("Presses", num.format(d.presses), null, d.pressesPer10Km?.let { String.format(Locale.US, "%.1f per 10 %s", Units.perDist(it), Units.distUnit) }),
                Fact("Roll-off", d.rollOffS?.let { String.format(Locale.US, "%.1f", it) } ?: "--", if (d.rollOffS == null) null else "s", "before braking"),
                Fact("Hard stops", "${d.hardStops}", null, d.hardestStop?.let { String.format(Locale.US, "hardest %.2f\u00A0g", it.peakG) } ?: "over 0.5\u00A0g"),
            ),
        )
    }
    m.trend(TrendTile.ENGINE_BRAKING)?.let { t ->
        TrendCard(t, t.delta(true, "points") { "${it.roundToInt()}" }, "braking-months") { "${it.roundToInt()}%" }
    }
    // The bands are cut in km/h whatever the units, so the same stops stay together.
    val bands = listOf(30..49, 50..69, 70..400).mapNotNull { range ->
        val xs = d.stopsToZero.filter { it.fromKmh in range }
        if (xs.isEmpty()) null else Triple(range, xs.size, xs.sortedBy { it.distanceM }[xs.size / 2])
    }
    if (bands.isNotEmpty()) InsightCard(Modifier.testTag("braking-stops")) {
        DataLabel("Stopping distance")
        Spacer(Modifier.height(8.dp))
        val most = bands.maxOf { maxOf(it.third.distanceM, it.third.idealM) }
        bands.forEach { (range, n, mid) ->
            val label = if (range.last == 400) "${Units.speed(range.first)} and over" else "${Units.speed(range.first)}–${Units.speed(range.last + 1)}"
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) { contentDescription = stopSaid(label, mid.distanceM, mid.idealM) }.testTag("stop-band-${range.first}")) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    BasicText(label, style = Pitwall.type.callout.copy(color = c.text1))
                    BasicText("  $n ${if (n == 1) "stop" else "stops"}", Modifier.weight(1f), style = small())
                    BasicText(height(mid.idealM.roundToInt()), Modifier.padding(end = 12.dp), style = Pitwall.type.numM.copy(fontSize = 18.sp, lineHeight = 22.sp, color = c.text2))
                    Figures(height(mid.distanceM.roundToInt()), heightUnit, size = 18)
                }
                StopBar(mid.idealM, mid.distanceM, most)
            }
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Key("A hard stop, 0.8\u00A0g on dry road", c.text2); Key("You, usually", c.accent)
        }
    }
    d.rider?.grip?.let { grip ->
        InsightCard(Modifier.testTag("braking-grip")) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Stat("Grip used in emergencies", "$grip", "%", Modifier.weight(1f), said = "In emergency stops you used $grip percent")
                HalfDial(grip, Modifier.size(width = 120.dp, height = 66.dp))
            }
        }
    }
}

private class Slow(val name: String, val pct: Int, val tone: Color, val on: Color)

/** Three blocks as wide as their share. One too narrow for its words is named underneath. */
@Composable
private fun Slowing(parts: List<Slow>) {
    val shown = parts.filter { it.pct > 0 }
    val room = if (largeText()) 34 else 24
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = parts.joinToString { "${it.name} ${it.pct}%" } }.testTag("slowing-split")) {
        Row(Modifier.fillMaxWidth().height(88.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            shown.forEach { p ->
                Column(Modifier.weight(p.pct.coerceAtLeast(3).toFloat()).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(p.tone).padding(horizontal = if (p.pct >= room) 10.dp else 2.dp, vertical = 10.dp), verticalArrangement = Arrangement.Bottom) {
                    if (p.pct >= room) {
                        Figures("${p.pct}%", null, size = 28, color = p.on)
                        BasicText(p.name, style = small(p.on), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        val rest = shown.filter { it.pct < room }
        if (rest.isNotEmpty()) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { rest.forEach { Key("${it.name} ${it.pct}%", it.tone) } }
    }
}

/** Warming up: how long it takes, and how often a ride ends before it. */
@Composable
internal fun EngineScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Engine", "engine-page", onBack, modifier) { m, _ ->
    val c = Pitwall.colors
    val cold = m.figures?.cold
    val e = cold?.orNull
    if (e == null) { InsightCard { Stat("Ended cold", "--", null, color = c.text4); Quiet((cold as? Figure.NotYet)?.waits() ?: "") }; return@InsightDetail }
    InsightCard {
        Pair2({ Stat("Warm in", e.minutesToWarm?.let { "${it.roundToInt()}" } ?: "--", if (e.minutesToWarm == null) null else "min", it) }) { mod, end ->
            Stat("Ended cold", "${e.endedCold}", "of ${e.starts}", mod.testTag("engine-ended-cold"), color = if (e.endedCold > 0) c.warn else c.text1, said = "${e.endedCold} of ${e.starts} starts", end = end)
        }
        m.warmth?.let { w ->
            Spacer(Modifier.height(16.dp))
            WarmCurve(w.warmed, w.cold)
            BasicText("Minutes from the start", Modifier.fillMaxWidth().padding(top = 6.dp), style = small().copy(textAlign = TextAlign.Center))
        }
        CardLine(16)
        Pair2({ Stat("Highest revs while cold", e.topRpm?.let { num.format(it) } ?: "--", "rpm".takeIf { e.topRpm != null }, it, size = 28) }) { mod, end ->
            Stat("Usually", e.typicalRpm?.let { num.format(it) } ?: "--", "rpm".takeIf { e.typicalRpm != null }, mod, size = 28, end = end)
        }
    }
}

/** Metres climbed, and the ride that reached the highest. */
@Composable
internal fun ClimbScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Climbed", "climb-page", onBack, modifier) { m, _ ->
    val c = Pitwall.colors
    val h = m.figures?.hills?.orNull ?: run { InsightCard { Stat("Climbed", "--", null, color = c.text4); Quiet((m.figures?.hills as? Figure.NotYet)?.waits() ?: "") }; return@InsightDetail }
    InsightCard {
        Pair2({ Stat("Up", height(h.climbM), heightUnit, it) }) { mod, end -> Stat("Down", height(h.descentM), heightUnit, mod, end = end) }
        BasicText("Over ${Units.distText(h.km.roundToInt())} with GPS heights", Modifier.padding(top = 8.dp), style = small())
    }
    h.highest?.let { top ->
        val ride = m.rides.orEmpty().firstOrNull { it.id == top.rideId }
        InsightCard(Modifier.testTag("climb-highest")) {
            Stat("Biggest hill", height(top.aboveLowestM), heightUnit, size = 32)
            BasicText(listOfNotNull(ride?.let(::rideTitle), rideDay(top.atMs)).joinToString(" · "), style = small())
            if (m.profile.size > 1) { Spacer(Modifier.height(14.dp)); Profile(m.profile, height = 120.dp) }
        }
    }
}

/** Kilometres on roads the phone had no earlier ride on. */
@Composable
internal fun RoadsScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("New roads", "roads-page", onBack, modifier) { m, _ ->
    val c = Pitwall.colors
    val r = m.roads?.orNull ?: run { InsightCard { Stat("New roads", "--", null, color = c.text4); Quiet((m.roads as? Figure.NotYet)?.waits() ?: "") }; return@InsightDetail }
    InsightCard {
        Pair2({ Stat("New", MonthCard.distance(r.newKm), Units.distUnit, it) }) { mod, end -> Stat("Of your riding", "${r.pct}", "%", mod, end = end) }
        Spacer(Modifier.height(12.dp))
        Shares(listOf(r.pct to c.accent, (100 - r.pct) to c.bg4))
    }
    m.road?.let { sketch ->
        InsightCard {
            DataLabel("Most new road")
            Spacer(Modifier.height(12.dp))
            RoadLine(sketch, height = 200.dp)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { Key("New", c.accent); Key("Ridden before", c.bg4) }
        }
    }
    val top = r.byRide.entries.sortedByDescending { it.value }.take(5)
    if (top.isNotEmpty()) InsightCard(Modifier.testTag("roads-rides")) {
        DataLabel("By ride")
        Spacer(Modifier.height(4.dp))
        top.forEach { (id, km) ->
            val ride = m.rides.orEmpty().firstOrNull { it.id == id } ?: return@forEach
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText(rideTitle(ride), style = Pitwall.type.callout.copy(color = c.text1), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicText(rideDay(ride.startMs), style = small())
                }
                Figures(MonthCard.distance(km), Units.distUnit, Modifier.padding(start = 12.dp), size = 20)
            }
        }
    }
}

/** Whether a long ride gets less smooth, the breaks taken, and the time spent standing. */
@Composable
internal fun BreaksScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Breaks", "breaks-page", onBack, modifier) { m, d ->
    val c = Pitwall.colors
    m.figures?.holding?.orNull?.let { h ->
        val first = h.hours.first().firstHour
        val drop = h.hours.firstOrNull { it.firstHour - it.smooth >= TIRED }
        InsightCard(Modifier.testTag("breaks-holding")) {
            BasicText(
                if (drop == null) "You stay smooth on long rides" else "Smoothness drops in the ${ord(drop.hour)} hour",
                style = Pitwall.type.titleM.copy(fontSize = 20.sp, lineHeight = 26.sp, color = c.text1),
            )
            Spacer(Modifier.height(14.dp))
            // Each hour is compared at the same speeds as the first, so it is drawn as the first hour less what was lost.
            val shown = listOf(first) + h.hours.map { (first - (it.firstHour - it.smooth)).coerceIn(0, 100) }
            val ink = rememberInk()
            Box(Modifier.semantics { contentDescription = shown.mapIndexed { i, v -> "Hour ${i + 1}, $v out of 100" }.joinToString() }) {
                Bars(
                    shown.map { it / 100f * 0.8f }, { if (it > 0 && first - shown[it] >= TIRED) c.warn else c.text2 }, height = 110.dp, fill = 0.6f,
                    feet = shown.indices.map { Foot((it + 0.5f) / shown.size, "HOUR ${it + 1}") },
                ) { bottom -> shown.forEachIndexed { i, v -> write(ink, "$v", size.width * (i + 0.5f) / shown.size, bottom * (1 - v / 100f * 0.8f) - 3.dp.toPx(), style = ink.number, above = true) } }
            }
            BasicText("At like speeds, from ${h.hours.first().rides} rides past an hour", Modifier.fillMaxWidth().padding(top = 6.dp), style = small().copy(textAlign = TextAlign.Center))
        }
    }
    InsightCard(Modifier.testTag("breaks-taken")) {
        val average = if (d.breaks > 0) hmBig(d.breakS / d.breaks) else "--" to null
        val longest = if (d.breaks > 0) hmBig(d.longestBreakS) else "--" to null
        Facts(listOf(Fact("Breaks", "${d.breaks}"), Fact("Average", average.first, average.second), Fact("Longest", longest.first, longest.second)))
    }
    m.figures?.standing?.orNull?.let { s ->
        InsightCard(Modifier.testTag("breaks-standing")) {
            val (v, unit) = hmBig(s.standingS)
            Pair2({ Stat("Standing still", v, unit, it, size = 32) }) { mod, end -> Stat("Of ${hm(s.riddenS)}", "${s.pct}", "%", mod, size = 32, end = end) }
            Spacer(Modifier.height(14.dp))
            StandingBars(s, height = 84.dp)
            s.worst?.let { w -> BasicText("Worst ${hourSpan(w.hour)} · ${hm(w.standingS)}", Modifier.fillMaxWidth().padding(top = 8.dp), style = small().copy(textAlign = TextAlign.Center)) }
        }
    }
}

/** Points of smoothness lost before it is worth saying. */
private const val TIRED = 8

/** The hours of the day ridden in, as a dial. */
@Composable
internal fun HoursScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("When you ride", "hours-page", onBack, modifier) { m, d ->
    val c = Pitwall.colors
    InsightCard {
        val before = d.before10Pct
        val night = m.figures?.night?.orNull
        Pair2({ Stat("Before ${hourLabel(10)}", before?.toString() ?: "--", "%".takeIf { before != null }, it, said = before?.let { b -> "$b% of your riding before ${hourLabel(10)}" }) }) { mod, end ->
            Stat("After dark", night?.pct?.toString() ?: "--", "%".takeIf { night != null }, mod, end = end)
        }
        Spacer(Modifier.height(16.dp))
        Dial(d.hourS, Modifier.fillMaxWidth(0.72f).aspectRatio(1f).align(Alignment.CenterHorizontally))
        d.earliestStartMs?.let {
            CardLine(16)
            Pair2({ mod -> Stat("Earliest start", Clock.time(it), null, mod, size = 24) }) { mod, end -> Stat("On", rideDay(it), null, mod, size = 24, end = end) }
        }
    }
    longestLine(m.rides.orEmpty())?.let { InsightCard { Quiet(it) } }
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
