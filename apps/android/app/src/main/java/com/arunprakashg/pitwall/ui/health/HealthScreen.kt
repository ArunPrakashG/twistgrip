package com.arunprakashg.pitwall.ui.health

import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.data.BikeRepository
import android.os.SystemClock
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.health.EngineTempCheck
import com.arunprakashg.pitwall.protocol.EngineTemp
import com.arunprakashg.pitwall.ui.common.StepButton
import androidx.compose.foundation.background
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.Sample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import com.arunprakashg.pitwall.data.ServicePlan
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseKind
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.ui.costs.ExpenseSheet
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Charge
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.SensorFaults
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.FactRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Panel

private const val UNKNOWN = Telemetry.UNKNOWN

private enum class State { Ok, Warn, Unknown }

/** One of the five systems on the overview dial. */
private class Part(val label: String, val state: State, val words: String)

@Composable
private fun systems(): List<Part> {
    val context = LocalContext.current
    val plan = remember(ServicePlan.changes.intValue, Bikes.active.longValue) { ServicePlan.of(Settings(context)) }
    val v = Live.batteryV.intValue
    val charge = Live.charge
    val t = Live.engineTempC.intValue
    val faults = Live.sensorFaults.intValue
    val flag = Live.serviceDueKm.intValue
    val odo = bikeOdo()
    val toGo = if (plan != null && odo != UNKNOWN) plan.toGoKm(odo / 10.0) else null
    return listOf(
        Part("SERVICE", when { flag != UNKNOWN && flag != 0 -> State.Warn; toGo != null && toGo <= 0 -> State.Warn; toGo != null || flag == 0 -> State.Ok; else -> State.Unknown },
            when { toGo != null && toGo > 0 -> "${shown(toGo)} ${Units.distUnit} to go"; toGo != null || (flag != UNKNOWN && flag != 0) -> "due"; flag == 0 -> "not due"; else -> "unknown" }),
        Part("BATTERY", when (charge) { Charge.Unknown, Charge.Running -> State.Unknown; Charge.Low, Charge.NotCharging -> State.Warn; else -> State.Ok },
            when (charge) {
                Charge.Unknown -> "unknown"
                Charge.Resting -> "$v V, at key-off"
                Charge.Low -> "$v V, low at key-off"
                Charge.Running -> "$v V, engine running"
                Charge.Charging -> "$v V, charging"
                Charge.NotCharging -> "$v V, not charging"
            }),
        Part("TEMPERATURE", when { t == UNKNOWN -> State.Unknown; t > 105 -> State.Warn; else -> State.Ok },
            when { t == UNKNOWN -> "unknown"; t < WARM_C -> "cold"; t <= 105 -> "normal"; else -> "hot" }),
        Part("SENSORS", when { faults == UNKNOWN -> State.Unknown; faults > 0 -> State.Warn; else -> State.Ok },
            when { faults == UNKNOWN -> "unknown"; faults == 0 -> "no faults"; else -> "fault, ${SensorFaults.words(faults)}" }),
        Part("ENGINE LIGHT", when (Live.mil.intValue) { UNKNOWN -> State.Unknown; 0 -> State.Ok; else -> State.Warn },
            when (Live.mil.intValue) { UNKNOWN -> "unknown"; 0 -> "off"; else -> "on" }),
    )
}

/** Everything the cluster says about the bike's condition, decoded and explained. */
@Composable
fun HealthScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val live = Live.source != Source.None && Live.lastFrameMs.longValue != 0L
    val sys = if (live) systems() else emptyList()
    DetailScaffold("Bike health", "health", onBack, modifier, subtitle = "Decoded from what the cluster reports.", trailing = {
        if (live) Row(
            Modifier.height(44.dp).clip(Shapes.pill).background(c.bg2)
                .clickable(onClickLabel = "Share a report for a mechanic") { shareReport(context, sys) }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.IosShare, contentDescription = null, tint = c.text1, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            BasicText("Report", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
        }
    }) {
        if (!live) {
            Panel(null) {
                BasicText(
                    "Nothing from the bike yet. Health fills in once the bike is connected, or with the demo bike.",
                    style = Pitwall.type.body.copy(color = c.text2),
                )
            }
            return@DetailScaffold
        }
        Overview(sys)
        Spacer(Modifier.height(16.dp))
        Battery()
        Spacer(Modifier.height(12.dp))
        EngineTemp()
        Spacer(Modifier.height(12.dp))
        Sensors()
        Spacer(Modifier.height(12.dp))
        key(Bikes.active.longValue) { Service() }
        Spacer(Modifier.height(12.dp))
        key(Bikes.active.longValue) { Chain() }
        BatteryTrend()
        // About this bike (VIN, cluster software, Bluetooth) lives on Your bike now; the demo marker stays here.
        if (Live.source == Source.Demo) Note("Demo bike: every value here is invented.")
    }
}

private fun shareReport(context: android.content.Context, sys: List<Part>) {
    val text = buildString {
        appendLine("${BikeRepository.model.value.shortName} health report, ${Clock.format("d MMM yyyy, ${Clock.hm}", System.currentTimeMillis())}")
        appendLine("From the cluster, read by Twistgrip.")
        appendLine()
        sys.forEach { appendLine("${it.label.lowercase().replaceFirstChar { ch -> ch.uppercase() }}: ${it.words}") }
        val odo = Live.odoDeciKm.intValue
        if (odo != UNKNOWN) appendLine("Odometer: ${Units.distText(odo / 10.0, " ")}")
        if (Live.source == Source.Demo) appendLine("\nDemo bike: every value here is invented.")
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "${BikeRepository.model.value.shortName} health report").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share health report"))
}

/** Five segments, one per system, with the count of normal ones in the middle. */
@Composable
private fun Overview(sys: List<Part>) {
    val c = Pitwall.colors
    val ok = sys.count { it.state == State.Ok }
    val warn = sys.count { it.state == State.Warn }
    // Quiet when fine: only a system that needs a look takes a colour.
    val tone = { s: State -> when (s) { State.Ok -> c.text1.copy(alpha = 0.22f); State.Warn -> c.warn; State.Unknown -> c.text1.copy(alpha = 0.08f) } }
    val dot = { s: State -> when (s) { State.Ok -> c.text3; State.Warn -> c.warn; State.Unknown -> c.bg3 } }
    Box(
        Modifier.fillMaxWidth().height(270.dp).semantics(mergeDescendants = true) { contentDescription = "$ok of 5 normal" }.testTag("health-overview"),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(184.dp)) {
            val ctr = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension / 2
            for (k in 0 until 72) {
                val a = Math.toRadians(k * 5.0)
                val d = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                drawLine(c.text1.copy(alpha = if (k % 6 == 0) 0.22f else 0.08f), ctr + d * (r - 5.dp.toPx()), ctr + d * r, 1.dp.toPx())
            }
            val stroke = 13.dp.toPx()
            val inset = 11.dp.toPx() + stroke / 2
            sys.forEachIndexed { i, s ->
                drawArc(tone(s.state), -90f - 36f + i * 72f + 2.5f, 67f, false, Offset(inset, inset), Size(size.width - inset * 2, size.height - inset * 2), style = Stroke(stroke))
            }
            drawCircle(c.text1.copy(alpha = 0.08f), r - inset - stroke / 2 - 8.dp.toPx(), ctr, style = Stroke(1.dp.toPx()))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DataLabel("$ok OF 5 NORMAL")
            Spacer(Modifier.height(4.dp))
            BasicText(
                when { warn > 0 -> "Needs a look"; ok == 5 -> "All clear"; else -> "Waiting" },
                style = Pitwall.type.titleL.copy(fontSize = 24.sp, lineHeight = 28.sp, color = c.text1),
            )
            Spacer(Modifier.height(2.dp))
            BasicText("Report from ${Clock.time(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - Live.lastFrameMs.longValue))}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2))
        }
        // Labels sit outside their segment: service top left, then clockwise.
        val spots = listOf(-72 to -110, 72 to -110, 116 to 76, 0 to 118, -116 to 76)
        sys.forEachIndexed { i, s ->
            Row(Modifier.offset(spots[i].first.dp, spots[i].second.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dot(s.state)))
                Spacer(Modifier.width(6.dp))
                DataLabel(s.label, color = if (s.state == State.Warn) c.warn else c.text3)
            }
        }
    }
}

/** The last ride's samples, for the battery chart and the warm-up time. */
@Composable
private fun lastRide(): Pair<Ride, List<Sample>>? {
    val context = LocalContext.current
    val dao = remember { PitwallDb.get(context).rides() }
    val rides = rememberLast(Reads.RIDES) { dao.finished() }
    val bikes = rememberBikeScope()
    val last = remember(rides, bikes) { bikes?.let { b -> rides?.firstOrNull { b.own(it.bikeId) } } }
    val samples by produceState<List<Sample>>(emptyList(), last?.id) {
        value = last?.let { r -> withContext(Dispatchers.IO) { dao.samples(r.id) } } ?: emptyList()
    }
    return last?.let { it to samples }
}

@Composable
private fun Battery() {
    val c = Pitwall.colors
    val v = Live.batteryV.intValue
    val running = Live.rpm.intValue > 0
    val charge = Live.charge
    val (state, tone) = when (charge) {
        Charge.Unknown -> "WAITING" to c.text3
        Charge.Charging -> "CHARGING" to c.ok
        Charge.NotCharging -> "NOT CHARGING" to c.danger
        Charge.Resting -> "HEALTHY" to c.ok
        Charge.Low -> "LOW" to c.warn
        Charge.Running -> "RUNNING" to c.text2
    }
    val last = lastRide()
    Panel("Battery", trailing = { Chip(state, tone) }, bold = true) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = if (v == UNKNOWN) "Battery unknown" else "Battery $v volts, ${state.lowercase()}"
        }) {
            BasicText(if (v == UNKNOWN) "--" else "$v V", style = Pitwall.type.numL.copy(fontSize = 44.sp, lineHeight = 44.sp, color = c.text1))
            BasicText(if (running) "  engine running · whole volts only" else "  at key-off · whole volts only", Modifier.padding(bottom = 6.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2))
        }
        if (charge == Charge.Running) Note("Under ${Watch.CHARGED_V} V at idle or while starting says little. Above ${String.format(Locale.US, "%,d", Watch.CHARGING_RPM)} rpm for half a minute shows whether it charges.")
        if (charge == Charge.NotCharging && !running) Note("It wasn't charging when the engine last ran.")
        val pts = last?.second?.filter { it.batteryV != null }.orEmpty()
        if (pts.size >= 2) {
            Spacer(Modifier.height(14.dp))
            VoltChart(pts)
            Spacer(Modifier.height(4.dp))
            Note("Last ride, ${Clock.format("EEE ${Clock.hm}", last!!.first.startMs)}. The dip as the engine cranks comes before recording starts, so it isn't shown.")
        }
    }
}

/** Volts over the ride, with the charging stretch picked out. */
@Composable
private fun VoltChart(pts: List<Sample>) {
    val c = Pitwall.colors
    val t0 = pts.first().tMs
    val span = (pts.last().tMs - t0).coerceAtLeast(1)
    Column {
        Row {
            Column(Modifier.height(100.dp), verticalArrangement = Arrangement.SpaceBetween) {
                listOf("14 V", "12 V", "10 V").forEach { DataLabel(it) }
            }
            Spacer(Modifier.width(8.dp))
            Canvas(Modifier.weight(1f).height(100.dp).semantics { contentDescription = "Battery over the last ride" }) {
                fun y(v: Int) = size.height * (1 - (v - 9.5f) / 5f)
                drawLine(c.text1.copy(alpha = 0.08f), Offset(0f, y(12)), Offset(size.width, y(12)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
                val line = androidx.compose.ui.graphics.Path()
                var lastY = 0f
                pts.forEachIndexed { i, s ->
                    val x = size.width * (s.tMs - t0) / span
                    val yy = y(s.batteryV!!)
                    if (i == 0) line.moveTo(x, yy) else { line.lineTo(x, lastY); line.lineTo(x, yy) }
                    lastY = yy
                }
                val area = androidx.compose.ui.graphics.Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                drawPath(area, c.accent.copy(alpha = 0.08f))
                drawPath(line, c.accent, style = Stroke(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 42.dp, top = 4.dp)) {
            DataLabel(Clock.time(t0))
            Spacer(Modifier.weight(1f))
            DataLabel("KEY-OFF " + Clock.time(pts.last().tMs))
        }
    }
}

/** Where the cold band ends. */
private const val WARM_C = 60

private enum class Band(val label: String) { Cold("COLD"), Normal("NORMAL"), Hot("HOT") }

@Composable
private fun EngineTemp() {
    val c = Pitwall.colors
    val t = Live.engineTempC.intValue
    val band = when {
        t == UNKNOWN -> null
        t < WARM_C -> Band.Cold
        t <= 105 -> Band.Normal
        else -> Band.Hot
    }
    val tone = when (band) { Band.Cold -> c.coolant; Band.Normal -> c.ok; Band.Hot -> c.danger; null -> c.text3 }
    val last = lastRide()
    Panel("Engine temperature", trailing = { Chip(band?.label ?: "WAITING", tone) }, bold = true) {
        Box(Modifier.fillMaxWidth().height(22.dp).semantics(mergeDescendants = true) { contentDescription = "Engine temperature ${band?.label?.lowercase() ?: "unknown"}" }) {
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val h = 8.dp.toPx(); val top = (size.height - h) / 2; val gap = 4.dp.toPx()
                // 0–60 cold, 60–105 normal, 105–130 hot.
                val stops = listOf(0f, 60f / 130, 105f / 130, 1f)
                val tones = listOf(c.coolant.copy(alpha = 0.45f), c.accent, c.danger.copy(alpha = 0.45f))
                for (k in 0..2) {
                    val x0 = size.width * stops[k] + if (k > 0) gap / 2 else 0f
                    val x1 = size.width * stops[k + 1] - if (k < 2) gap / 2 else 0f
                    drawRoundRect(tones[k], Offset(x0, top), Size(x1 - x0, h), CornerRadius(h / 2))
                }
                if (t != UNKNOWN) {
                    val x = size.width * (t.coerceIn(0, 130) / 130f)
                    drawRoundRect(c.text1, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height), CornerRadius(2.dp.toPx()))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Band.entries.forEach { b ->
                DataLabel(b.label, Modifier.weight(1f), color = if (b == band) c.text1 else c.text3)
            }
        }
        // Only a cold start has a warm-up to time: a ride that began warm says nothing about it.
        val samples = last?.second.orEmpty().filter { it.engineTempRaw != null }
        val warm = samples.firstOrNull { EngineTemp.celsius(it.engineTempRaw!!) >= WARM_C }
        if (warm != null && warm !== samples.first()) {
            Spacer(Modifier.height(8.dp))
            BasicText("Warmed up in ${((warm.tMs - samples.first().tMs) / 60_000).coerceAtLeast(1)} min on the last ride", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        }
        key(Bikes.active.longValue) { OffsetCheck() }
    }
}

/**
 * The cold-start check that settles the offset. What the reading is based on (the raw value and
 * the two offsets) is on Diagnostics, under Open questions.
 */
@Composable
private fun OffsetCheck() {
    val c = Pitwall.colors
    val context = LocalContext.current
    val raw = Live.engineTempRaw.intValue
    var confirmed by remember { mutableStateOf(EngineTemp.confirmed) }
    var checking by remember { mutableStateOf(false) }
    if (!checking) {
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { checking = true }.testTag("temp-confirm"),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicText(
                if (confirmed) "Check again" else "Help confirm it",
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.accent, fontWeight = FontWeight.SemiBold),
            )
        }
    } else {
        Spacer(Modifier.height(10.dp))
        ColdStartCheck(
            raw = raw,
            onConfirmed = { offset, air -> EngineTempCheck.confirm(context, offset, raw, air); confirmed = true; checking = false },
            onCancel = { checking = false },
        )
    }
}

/** The line that says what the engine temperature reading is based on, for Diagnostics. */
internal fun engineTempNote(context: android.content.Context): String {
    val raw = Live.engineTempRaw.intValue
    val last = if (EngineTemp.confirmed) EngineTempCheck.last(context) else null
    return when {
        EngineTemp.confirmed && last != null -> "The cluster sends °C + %d. Confirmed by a cold start on %s: raw 0x%02X with %d °C air.".format(
            EngineTemp.offset, SimpleDateFormat("d MMM", Locale.UK).format(Date(last.first)), last.second, last.third)
        raw == UNKNOWN -> "A band, not a number: the cluster sends a raw value and its offset is unconfirmed."
        else -> "A band, not a number: the cluster sends raw 0x%02X and its offset is unconfirmed (%d or %d °C).".format(
            raw, raw - EngineTemp.OFFSET_A, raw - EngineTemp.OFFSET_B)
    }
}

@Composable
private fun ColdStartCheck(raw: Int, onConfirmed: (offset: Int, airC: Int) -> Unit, onCancel: () -> Unit) {
    val c = Pitwall.colors
    var air by remember { mutableStateOf(EngineTempCheck.DEFAULT_AIR_C) }
    var miss by remember { mutableStateOf(false) }
    val running = Live.rpm.intValue > 0
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.bg2).padding(14.dp).testTag("cold-start-check")) {
        BasicText("Cold-start check", style = Pitwall.type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.text1))
        Spacer(Modifier.height(4.dp))
        BasicText(
            "After the bike has stood for six hours or more, the engine is at air temperature. Turn the key on without starting it, then set the air temperature from a weather app.",
            style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text2),
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(Icons.Outlined.Remove, "Colder", Modifier.testTag("temp-air-lower")) { air = (air - 1).coerceAtLeast(EngineTempCheck.AIR_MIN_C); miss = false }
            BasicText("$air °C", Modifier.widthIn(min = 84.dp).testTag("temp-air"), style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1, textAlign = TextAlign.Center))
            StepButton(Icons.Outlined.Add, "Warmer", Modifier.testTag("temp-air-raise")) { air = (air + 1).coerceAtMost(EngineTempCheck.AIR_MAX_C); miss = false }
            Spacer(Modifier.width(12.dp))
            BasicText(
                when {
                    raw == UNKNOWN -> "Turn the key on to read the cluster."
                    running -> "Stop the engine first."
                    else -> "The cluster sends 0x%02X.".format(raw)
                },
                Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
        }
        if (miss) {
            Spacer(Modifier.height(10.dp))
            BasicText(
                "Neither fits: 0x%02X reads %d or %d °C against %d °C air. The engine may still be warm; try again after it has stood overnight.".format(
                    raw, raw - EngineTemp.OFFSET_A, raw - EngineTemp.OFFSET_B, air),
                Modifier.testTag("temp-check-miss"), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.warn),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Not now", onClick = onCancel, modifier = Modifier.weight(1f), style = PillStyle.Secondary)
            PillButton("Check", onClick = {
                val offset = EngineTempCheck.judge(raw, air)
                if (offset != null) onConfirmed(offset, air) else miss = true
            }, modifier = Modifier.weight(1f), enabled = raw != UNKNOWN && !running)
        }
    }
}

private class SensorRow(val label: String, val value: String, val ok: Boolean?)

/** All fine: one line that opens to the rows. A row that isn't OK always shows on its own, above it. */
@Composable
private fun Sensors() {
    val c = Pitwall.colors
    val mil = Live.mil.intValue
    val faults = Live.sensorFaults.intValue
    val stand = Live.sideStand.intValue
    val last = lastRide()
    val front = Live.tpmsFrontPsi.intValue
    val rear = Live.tpmsRearPsi.intValue
    val context = LocalContext.current
    val lowPsi = remember { Settings(context).tyreLowPsi }
    val fault = mil == 1 || faults > 0
    val presses = last?.first?.brakeCount ?: 0
    val code = SensorFaults.code(faults)
    val rows = buildList {
        add(SensorRow("Engine light", when (mil) { UNKNOWN -> "--"; 1 -> "On"; else -> "Off" }, if (mil == UNKNOWN) null else mil != 1))
        add(SensorRow("Diagnostic codes", when { faults == UNKNOWN -> "--"; code == 0 -> "None"; else -> "Code $code" }, if (faults == UNKNOWN) null else code == 0))
        add(when {
            stand == UNKNOWN || faults == UNKNOWN -> SensorRow("Side-stand sensor", "--", null)
            SensorFaults.sideStand(faults) -> SensorRow("Side-stand sensor", "Fault", false)
            else -> SensorRow("Side-stand sensor", "OK", true)
        })
        // The bike never says the brake switch is fine; only a press proves it.
        add(when {
            presses > 0 -> SensorRow("Brake switch", "OK · $presses ${if (presses == 1) "press" else "presses"}", true)
            Live.brakeSeen -> SensorRow("Brake switch", "OK", true)
            else -> SensorRow("Brake switch", "Not pressed yet", null)
        })
        if (front == UNKNOWN && rear == UNKNOWN) add(SensorRow("Tyre pressure", if (Live.tpmsSensors.intValue == UNKNOWN) "--" else "The bike sends none", null))
        else {
            add(SensorRow("Front tyre", tyre(front, Live.tpmsFrontTempC.intValue), if (front == UNKNOWN) null else front >= lowPsi))
            add(SensorRow("Rear tyre", tyre(rear, Live.tpmsRearTempC.intValue), if (rear == UNKNOWN) null else rear >= lowPsi))
        }
    }
    val ok = rows.filter { it.ok == true }
    var open by remember { mutableStateOf(false) }
    Panel("Sensors & lamps", bold = true) {
        if (fault) BasicText("The cluster is reporting a fault", Modifier.padding(bottom = 6.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.warn))
        rows.filter { it.ok != true }.forEach { CheckRow(it.label, it.value, it.ok) }
        if (ok.isNotEmpty()) {
            val words = "${ok.size} ${if (ok.size == 1) "sensor" else "sensors"} OK"
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClickLabel = if (open) "Hide them" else "Show them") { open = !open }
                    .semantics(mergeDescendants = true) { stateDescription = if (open) "Expanded" else "Collapsed" }
                    .testTag("sensors-ok"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(c.ok.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = c.ok, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(12.dp))
                BasicText(words, Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1))
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
            }
            if (open) ok.forEach { CheckRow(it.label, it.value, it.ok) }
        }
    }
}

/** A row with a tick when fine, a warning when not, and a dash when unknown. */
@Composable
private fun CheckRow(label: String, value: String, ok: Boolean?) {
    val c = Pitwall.colors
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(when (ok) { true -> c.ok.copy(alpha = 0.16f); false -> c.warn.copy(alpha = 0.18f); null -> c.bg2 }),
            contentAlignment = Alignment.Center,
        ) {
            when (ok) {
                true -> Icon(Icons.Outlined.Check, contentDescription = null, tint = c.ok, modifier = Modifier.size(14.dp))
                false -> Icon(Icons.Outlined.PriorityHigh, contentDescription = null, tint = c.warn, modifier = Modifier.size(14.dp))
                null -> Box(Modifier.size(8.dp, 1.5.dp).background(c.text3))
            }
        }
        Spacer(Modifier.width(12.dp))
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1))
        BasicText(value, style = Pitwall.type.callout.copy(fontSize = 14.sp, color = if (ok == false) c.warn else c.text2))
    }
}

private fun tyre(psi: Int, tempC: Int): String = when {
    psi == UNKNOWN -> "No reading"
    tempC == UNKNOWN -> "$psi psi"
    else -> "$psi psi · $tempC °C"
}

@Composable
private fun Service() {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var plan by remember { mutableStateOf(ServicePlan.of(settings)) }
    var editing by remember { mutableStateOf(false) }
    // A service just logged, so what it cost can go straight into the running costs.
    var justLogged by rememberSaveable { mutableStateOf(false) }
    var costing by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var hoursRef by remember { mutableStateOf({ 0 }) }
    val flag = Live.serviceDueKm.intValue   // the cluster sends a flag byte, not a distance
    val odo = bikeOdo().takeIf { it != UNKNOWN }?.let { it / 10.0 }
    val toGo = plan?.let { p -> odo?.let { p.toGoKm(it) } }
    val due = (flag != UNKNOWN && flag != 0) || (toGo != null && toGo <= 0)
    Panel("Service", bold = true, trailing = {
        when {
            due -> Chip("DUE", c.warn)
            toGo != null && toGo <= ServicePlan.SOON_KM -> Chip("SOON", c.warn)
            plan == null && flag == UNKNOWN -> Chip("WAITING", c.text3)
            plan == null -> Chip(if (flag == 0) "NOT DUE" else "DUE", if (flag == 0) c.ok else c.warn)
            toGo == null -> Chip("WAITING", c.text3)   // no odometer yet, so nothing to count from
            else -> Chip("ON TRACK", c.ok)
        }
    }) {
        val p = plan
        if (p == null) {
            BasicText(
                "Log your last service and Twistgrip counts down to the next one.",
                style = Pitwall.type.body.copy(color = c.text2),
            )
        } else {
            BasicText(
                when {
                    toGo == null -> "Next at ${shown(p.nextKm)} ${Units.distUnit}"
                    toGo <= 0 -> "${shown(-toGo)} ${Units.distUnit} overdue"
                    else -> "${shown(toGo)} ${Units.distUnit} to go"
                },
                Modifier.testTag("service-to-go"),
                style = Pitwall.type.numL.copy(fontSize = 32.sp, lineHeight = 36.sp, color = if (due) c.warn else c.text1),
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(Shapes.pill).background(c.bg3)) {
                Box(Modifier.fillMaxWidth(odo?.let { p.progress(it) } ?: 0f).height(6.dp).clip(Shapes.pill).background(if (due) c.warn else c.accentFill))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                DataLabel(
                    shown(p.lastKm) + (if (p.lastMs > 0) " · " + SimpleDateFormat("d MMM", Locale.UK).format(Date(p.lastMs)).uppercase() else ""),
                    Modifier.weight(1f),
                )
                DataLabel("NEXT ${shown(p.nextKm)} ${Units.distUnit.uppercase()}", color = c.text1)
            }
        }
        FactRow("Engine hours since service", String.format(Locale.US, "%.1f h", (com.arunprakashg.pitwall.data.EngineHours.totalMs.longValue - settings.serviceEngineMs).coerceAtLeast(0) / 3_600_000.0) + (settings.serviceIntervalHours.takeIf { it > 0 }?.let { " of $it" } ?: ""))
        Note(
            when {
                flag == UNKNOWN -> "Waiting for the cluster's own service reminder."
                flag == 0 -> "The cluster's own service reminder isn't on yet."
                else -> "The cluster's own service reminder is on."
            },
        )
        Spacer(Modifier.height(12.dp))
        if (!editing) {
            PillButton(if (p == null) "Log last service" else "Log a service", onClick = { editing = true },
                Modifier.fillMaxWidth().testTag("service-log"), style = PillStyle.Secondary)
        } else {
            // Typed in the rider's units, kept in km.
            var odoText by remember { mutableStateOf((odo ?: p?.lastKm)?.let { "%.0f".format(Locale.US, Units.dist(it)) } ?: "") }
            var everyText by remember { mutableStateOf(Units.dist(p?.intervalKm ?: settings.serviceIntervalKm).toString()) }
            val odoIn = odoText.toDoubleOrNull()?.let(Units::toKm)
            val everyIn = everyText.toIntOrNull()?.let(Units::toKm)?.takeIf { it in 500..20_000 }
            NumberField("Odometer at the service, ${Units.distUnit}", odoText, { odoText = it.filter(Char::isDigit).take(6) }, "service-odo")
            Spacer(Modifier.height(8.dp))
            NumberField("Service every, ${Units.distUnit}", everyText, { everyText = it.filter(Char::isDigit).take(5) }, "service-interval")
            Spacer(Modifier.height(8.dp))
            var hoursText by remember { mutableStateOf(settings.serviceIntervalHours.takeIf { it > 0 }?.toString() ?: "") }
            hoursRef = { hoursText.toIntOrNull()?.coerceIn(0, 999) ?: 0 }
            NumberField("Or every, engine hours (blank = off)", hoursText, { hoursText = it.filter(Char::isDigit).take(3) }, "service-hours")
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Cancel", onClick = { editing = false }, Modifier.weight(1f), style = PillStyle.Secondary)
                PillButton("Save", enabled = odoIn != null && everyIn != null, onClick = {
                    settings.serviceLastKm = odoIn!!.toFloat()
                    settings.serviceLastMs = System.currentTimeMillis()
                    settings.serviceEngineMs = com.arunprakashg.pitwall.data.EngineHours.totalMs.longValue
                    settings.serviceIntervalKm = everyIn!!
                    settings.serviceIntervalHours = hoursRef()
                    plan = ServicePlan.of(settings)
                    ServicePlan.changes.intValue++
                    editing = false
                    justLogged = true
                }, modifier = Modifier.weight(1f).testTag("service-save"))
            }
        }
        if (justLogged && !editing) {
            Spacer(Modifier.height(8.dp))
            PillButton("Add what it cost", onClick = { costing = true }, Modifier.fillMaxWidth().testTag("service-cost"))
        }
    }
    if (costing) ExpenseSheet(
        Expense(kind = ExpenseKind.Service.key, amountRs = 0.0, paidDay = DocumentReminders.today().toEpochDay(), bikeId = Bikes.current(context)),
        since = null, onDismiss = { costing = false },
        onSave = { scope.launch { PitwallDb.get(context).expenses().insert(it) }; costing = false; justLogged = false },
    )
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit, tag: String) {
    val c = Pitwall.colors
    DataLabel(label.uppercase())
    Spacer(Modifier.height(6.dp))
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = Pitwall.type.body.copy(fontSize = 17.sp, color = c.text1),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2).testTag(tag),
        decorationBox = { inner -> Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { inner() } },
    )
}

/** A distance in the rider's units, to the whole one, without its label. */
private fun shown(km: Double) = String.format(Locale.US, "%,.0f", Units.dist(km))

/** The odometer while the rider's bike is connected. Service and chain are its own, so the demo's says nothing about them. */
private fun bikeOdo(): Int = if (Live.source == Source.Bike) Live.odoDeciKm.intValue else UNKNOWN

/** Chain lube: log it, see the distance since, get a reminder when the interval runs out. */
@Composable
private fun Chain() {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var lubed by remember { mutableStateOf(settings.chainLubeKm) }
    val odo = bikeOdo().takeIf { it != UNKNOWN }?.let { it / 10.0 }
    val since = lubed?.let { l -> odo?.let { it - l } }
    val interval = settings.chainLubeIntervalKm
    val chip = when {
        lubed == null -> "NOT LOGGED" to c.text3
        since == null -> "WAITING" to c.text3   // no odometer yet
        since >= interval -> "DUE" to c.warn
        since >= interval - 100 -> "SOON" to c.warn
        else -> "ON TRACK" to c.ok
    }
    Panel("Chain", bold = true, trailing = { Chip(chip.first, chip.second) }) {
        FactRow("Since last lube", since?.let { "${shown(it.coerceAtLeast(0.0))} ${Units.distUnit} of ${shown(interval.toDouble())}" } ?: "--")
        Note("Log it when you lube the chain and Twistgrip reminds you every ${Units.distText(interval, " ")}.")
        Spacer(Modifier.height(12.dp))
        PillButton("Lubed it just now", onClick = {
            val now = Live.ownOdoDeciKm().takeIf { it != UNKNOWN }?.let { it / 10.0 }
            if (now != null) { settings.chainLubeKm = now.toFloat(); lubed = now.toFloat() }
        }, Modifier.fillMaxWidth().testTag("chain-log"), style = PillStyle.Secondary, enabled = Live.ownOdoDeciKm() != UNKNOWN)
    }
}

/** Resting and running volts day by day, so a battery on its way out shows weeks ahead. */
@Composable
private fun BatteryTrend() {
    val c = Pitwall.colors
    @Suppress("UNUSED_VARIABLE") val tick = com.arunprakashg.pitwall.data.BatteryLog.changes.longValue
    val days = remember(tick) { com.arunprakashg.pitwall.data.BatteryLog.all().takeLast(14) }
    val drop = remember(tick) { com.arunprakashg.pitwall.data.BatteryLog.restingDrop() }
    val weak = drop != null && drop.first - drop.second >= 1.0
    // Hidden while it is still learning: it shows once a few days give it a trend.
    if (days.size < 3) return
    Spacer(Modifier.height(12.dp))
    Panel("Battery trend", bold = true, modifier = Modifier.testTag("battery-trend"), trailing = { Chip(if (weak) "WEAKENING" else "STEADY", if (weak) c.warn else c.ok) }) {
        days.takeLast(7).reversed().forEach { d ->
            FactRow(d.day.substring(5), listOfNotNull(d.restMin?.let { "rest $it V" }, d.runAvg?.let { String.format(Locale.US, "running %.1f V", it) }).joinToString(" · ").ifEmpty { "--" })
        }
        if (drop != null) {
            Spacer(Modifier.height(6.dp))
            BasicText(
                if (weak) "Resting voltage is down about ${String.format(Locale.US, "%.1f", drop.first - drop.second)} V on the weeks before. Worth testing the battery."
                else "Resting voltage is holding steady.",
                style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1),
            )
        }
        Note("The cluster only sends whole volts, so this spots a drop of about a volt, not small changes.")
    }
}
