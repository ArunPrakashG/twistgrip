package com.arunprakashg.pitwall.ui.records

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TRACE_MS = 6 * 60_000L
private const val CLIMB_ROWS = 6
/** Samples either side each point of the speed trace is averaged over. */
private const val SMOOTH = 15

/** One record: when and how it was set, the speed trace at the moment for top speed, and every best it beat on the way. */
@Composable
fun RecordDetailScreen(
    kind: Kind,
    onBack: () -> Unit,
    onOpenRide: (Long) -> Unit,
    onShareRide: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val every by remember { db.rides().finished() }.collectAsState(initial = null)
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter { b.own(it.bikeId) } } }
    val book = rememberBook(rides)
    val record = book?.records?.get(kind)
    val counted = remember(rides) { RecordBook.counted(rides.orEmpty()) }
    val ride = record?.best?.rideId?.let { id -> counted.firstOrNull { it.id == id } }
    var samples by remember { mutableStateOf<List<Sample>?>(null) }
    LaunchedEffect(ride?.id, kind) { samples = if (kind == Kind.TopSpeed && ride != null) db.rides().samples(ride.id) else null }

    Column(modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).testTag("record-detail")) {
        Row(
            Modifier.height(56.dp).clip(RoundedCornerShape(22.dp)).clickable(onClickLabel = "Back", role = Role.Button, onClick = onBack).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            BasicText("Logbook", style = Pitwall.type.body.copy(fontSize = 16.sp, color = c.text1))
        }
        Spacer(Modifier.height(16.dp))
        DataLabel("RECORD · ${kind.label}")
        if (record == null) {
            Spacer(Modifier.height(12.dp))
            BasicText(if (book == null) "Working it out..." else "Not set yet.", style = Pitwall.type.body.copy(color = c.text2))
            return@Column
        }
        val best = record.best
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(
                RecordText.value(kind, best.value), Modifier.semantics { heading() }.testTag("record-value"),
                style = Pitwall.type.numL.copy(fontSize = 96.sp, lineHeight = 96.sp, color = c.accent),
            )
            Spacer(Modifier.width(8.dp))
            DataLabel(RecordText.unit(kind, best.value), Modifier.padding(bottom = 14.dp))
        }
        Spacer(Modifier.height(12.dp))
        BasicText(dateLine(kind, best), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
        Spacer(Modifier.height(4.dp))
        BasicText(
            how(kind, best, ride, samples, counted), Modifier.testTag("record-how"),
            style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text2),
        )
        val trace = samples?.let { s -> peakWindow(s) }
        if (trace != null) {
            Spacer(Modifier.height(20.dp))
            SpeedAtPeak(trace, Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(20.dp)).background(c.bg1).testTag("record-trace"))
        }
        Spacer(Modifier.height(24.dp))
        DataLabel("HOW IT CLIMBED", Modifier.padding(horizontal = 4.dp))
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("record-climb")) {
            if (record.climb.size > 1) {
                Steps(record.climb.map { it.value }, Modifier.fillMaxWidth().height(80.dp))
                Spacer(Modifier.height(14.dp))
            }
            val first = counted.firstOrNull()?.id
            record.climb.reversed().take(CLIMB_ROWS).forEachIndexed { i, e ->
                Row(Modifier.fillMaxWidth().heightIn(min = 30.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(climbLabel(kind, e, first, counted), Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 15.sp, color = if (i == 0) c.text1 else c.text2))
                    BasicText(RecordText.value(kind, e.value), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (i == 0) c.accent else c.text2))
                }
            }
            if (record.climb.size == 1) {
                Spacer(Modifier.height(6.dp))
                BasicText("The first best. Each time it's beaten, the new one joins this list.", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
            }
        }
        if (ride != null) {
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Open the ride", { onOpenRide(ride.id) }, Modifier.weight(1f).testTag("record-open-ride"), style = PillStyle.Secondary)
                PillButton("Share", { onShareRide(ride.id) }, Modifier.weight(1f).testTag("record-share"), style = PillStyle.Secondary)
            }
        } else if (kind == Kind.Day) {
            Spacer(Modifier.height(20.dp))
            DataLabel("THE RIDES", Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(10.dp))
            val day = RecordBook.day(best.fromMs)
            counted.filter { RecordBook.day(it.startMs) == day }.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(c.bg1)
                        .clickable(role = Role.Button) { onOpenRide(r.id) }.padding(horizontal = 16.dp, vertical = 14.dp).testTag("record-day-ride"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(RecordText.rideName(r).replaceFirstChar { it.uppercase() }, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                        BasicText(RecordText.time(r.startMs), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                    }
                    BasicText("${RecordText.km(r.distanceKm)} ${Units.distUnit}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                }
            }
        }
        Spacer(Modifier.height(32.dp + LocalBarClearance.current))
    }
}

private fun f(p: String, ms: Long) = SimpleDateFormat(p, Locale.UK).format(Date(ms))

private fun dateLine(k: Kind, e: Entry): String = when (k) {
    Kind.TopSpeed, Kind.Longest, Kind.Smoothest -> Clock.format("EEE d MMM, ${Clock.hm}", e.fromMs)
    Kind.Day -> f("EEEE d MMMM", e.fromMs)
    Kind.Month -> f("MMMM yyyy", e.fromMs)
    Kind.Streak -> RecordText.span(e)
}

/** One sentence on how the record was set, from the ride itself. */
private fun how(k: Kind, e: Entry, ride: Ride?, samples: List<Sample>?, counted: List<Ride>): String {
    val name = ride?.let { "the ${RecordText.rideName(it.startMs)}" } ?: ""
    return when (k) {
        Kind.TopSpeed -> {
            val source = if (ride?.origin == RideOrigin.IMPORT) "From the imported ride log." else "From the bike's own speed reading."
            val into = samples?.let { s ->
                val peak = s.maxByOrNull { it.speedKmh ?: 0 } ?: return@let null
                val start = s.firstNotNullOfOrNull { it.odoKm } ?: return@let null
                peak.odoKm?.let { it - start }?.takeIf { it >= 0.1 }
            }
            if (into != null) "${RecordText.km(into)} ${Units.distUnit} into $name. $source" else "On $name. $source"
        }
        Kind.Longest -> ride?.let {
            val s = it.durationS
            val t = if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60} min" else "${(s + 30) / 60} min"
            "$t on $name, at ${Units.speed(RideMath.averageKmh(it))} ${Units.speedUnit} on average."
        } ?: ""
        Kind.Smoothest -> "The rider score of $name, over ${RecordText.km(ride?.distanceKm ?: 0.0)} ${Units.distUnit}. It weighs how smoothly you rode, shifted, braked and used fuel."
        Kind.Day -> {
            val day = RecordBook.day(e.fromMs)
            val rs = counted.filter { RecordBook.day(it.startMs) == day }
            val end = rs.maxOfOrNull { it.endMs ?: it.startMs } ?: e.toMs
            "${RecordText.rides(e.rides).replaceFirstChar { it.uppercase() }} between ${RecordText.time(e.fromMs)} and ${RecordText.time(end)}."
        }
        Kind.Month -> {
            val m = java.time.YearMonth.from(RecordBook.day(e.fromMs))
            val days = counted.filter { java.time.YearMonth.from(RecordBook.day(it.startMs)) == m }.map { RecordBook.day(it.startMs) }.distinct().size
            "${RecordText.rides(e.rides).replaceFirstChar { it.uppercase() }} on $days ${if (days == 1) "day" else "days"}."
        }
        Kind.Streak -> "${RecordText.rides(e.rides).replaceFirstChar { it.uppercase() }} over ${e.value.toInt()} days in a row."
    }
}

private fun climbLabel(k: Kind, e: Entry, firstRide: Long?, rides: List<Ride>): String = when (k) {
    Kind.TopSpeed, Kind.Longest, Kind.Smoothest ->
        "${RecordText.dayMonth(e.fromMs)} · ${if (e.rideId == firstRide) "first ride" else rides.firstOrNull { it.id == e.rideId }?.let { RecordText.rideName(it) } ?: RecordText.rideName(e.fromMs)}"
    Kind.Day -> "${RecordText.weekdayDay(e.fromMs)} · ${RecordText.rides(e.rides)}"
    Kind.Month -> f(if (RecordBook.day(e.fromMs).year == java.time.LocalDate.now().year) "MMMM" else "MMMM yyyy", e.fromMs)
    Kind.Streak -> RecordText.span(e)
}

/** The speed trace a few minutes either side of the top speed, with the moment marked. */
private class Trace(val t: List<Long>, val v: List<Int>, val peak: Int)

private fun peakWindow(s: List<Sample>): Trace? {
    val withSpeed = s.filter { it.speedKmh != null }
    val peak = withSpeed.maxByOrNull { it.speedKmh!! } ?: return null
    val w = withSpeed.filter { it.tMs in peak.tMs - TRACE_MS..peak.tMs + TRACE_MS }
    if (w.size < 10) return null
    // Eased over a few seconds so the shape reads, not every flicker of the speed reading.
    val raw = w.map { it.speedKmh!! }
    val eased = raw.indices.map { i -> raw.subList(maxOf(0, i - SMOOTH), minOf(raw.size, i + SMOOTH + 1)).average().toInt() }
    return Trace(w.map { it.tMs }, eased, w.indexOf(peak))
}

@Composable
private fun SpeedAtPeak(tr: Trace, modifier: Modifier) {
    val c = Pitwall.colors
    Box(modifier.padding(horizontal = 18.dp, vertical = 22.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val t0 = tr.t.first(); val span = (tr.t.last() - t0).coerceAtLeast(1).toFloat()
            val top = tr.v.max().coerceAtLeast(1).toFloat()
            fun at(i: Int) = Offset((tr.t[i] - t0) / span * size.width, size.height - tr.v[i] / top * size.height)
            fun path(from: Int, to: Int) = Path().apply { moveTo(at(from).x, at(from).y); for (i in from + 1..to) lineTo(at(i).x, at(i).y) }
            drawPath(path(0, tr.t.lastIndex), c.bg4, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            // The run up to the top speed: the last minute before it.
            val from = tr.t.indexOfFirst { it >= tr.t[tr.peak] - 60_000L }.coerceAtMost(tr.peak)
            if (tr.peak > from) drawPath(path(from, tr.peak), c.accent, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
            drawCircle(c.accent.copy(alpha = 0.25f), 14.dp.toPx(), at(tr.peak))
            drawCircle(c.accent, 6.dp.toPx(), at(tr.peak))
        }
    }
}

/** Each best as a step up, the newest in the accent. */
@Composable
private fun Steps(values: List<Double>, modifier: Modifier) {
    val c = Pitwall.colors
    Canvas(modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
        val lo = values.first(); val hi = values.last()
        val range = (hi - lo).takeIf { it > 0 } ?: 1.0
        val n = values.size
        fun x(i: Int) = if (n == 1) size.width / 2 else i * size.width * 0.92f / (n - 1)
        fun y(v: Double) = (size.height - ((v - lo) / range * size.height)).toFloat()
        val p = Path().apply {
            moveTo(x(0), y(values[0]))
            for (i in 1 until n) { lineTo(x(i), y(values[i - 1])); lineTo(x(i), y(values[i])) }
            lineTo(size.width, y(values.last()))
        }
        drawPath(p, c.accent, style = Stroke(2.dp.toPx()))
        for (i in 0 until n) drawCircle(if (i == n - 1) c.accent else c.text3, (if (i == n - 1) 5 else 4).dp.toPx(), Offset(x(i), y(values[i])))
    }
}

