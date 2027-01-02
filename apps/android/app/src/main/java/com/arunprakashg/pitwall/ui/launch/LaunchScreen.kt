package com.arunprakashg.pitwall.ui.launch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.arunprakashg.pitwall.designsystem.Shapes
import java.util.Locale
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.launch.Launch
import com.arunprakashg.pitwall.launch.LaunchState
import com.arunprakashg.pitwall.launch.LaunchTarget
import com.arunprakashg.pitwall.launch.TracePoint
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.gearText
import com.arunprakashg.pitwall.ui.common.rememberScooter
import kotlinx.coroutines.delay

@Composable
fun LaunchScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val state by Launch.state.collectAsState()
    val live by Launch.live.collectAsState()
    var target by rememberSaveable { mutableStateOf(LaunchTarget.ZeroTo60) }
    val busy = state is LaunchState.Armed || state is LaunchState.Ready || state is LaunchState.Running
    val shown = when (val s = state) {
        is LaunchState.Armed -> s.target; is LaunchState.Ready -> s.target; is LaunchState.Running -> s.target
        is LaunchState.Done -> s.target; is LaunchState.Cancelled -> s.target; LaunchState.Idle -> target
    }
    val settings = remember { Settings(context) }
    val best = remember(state, shown, Bikes.active.longValue) { settings.launchBestMs(shown.key) }
    val bestTrace = remember(state, shown, Bikes.active.longValue) { parseTrace(settings.launchBestTrace(shown.key)) }

    Column(modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag("launch")) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(14.dp))
            BasicText("Launch timer", style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, color = c.text1))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().clip(Shapes.pill).background(c.bg1).padding(4.dp)) {
            LaunchTarget.entries.forEach { t ->
                val on = t == shown
                Row(
                    Modifier.weight(1f).height(40.dp).clip(Shapes.pill).background(if (on) c.bg3 else c.bg1)
                        .selectable(on, enabled = !busy, role = Role.Tab) { target = t; Launch.cancel() },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(t.label, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = if (on) c.text1 else c.text3))
                    BasicText(" km/h", style = Pitwall.type.callout.copy(fontSize = 10.sp, color = c.text3))
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row {
            DataLabel("${shown.label} km/h", Modifier.weight(1f))
            if (best > 0) DataLabel("Best ${secs(best)} s")
        }

        // Each speed reading starts the wait again. Without one for a second, the bike has gone quiet.
        LaunchedEffect(state is LaunchState.Running, live) {
            if (state !is LaunchState.Running) return@LaunchedEffect
            do delay(Launch.QUIET_MS) while (!Launch.lostIfQuiet(System.currentTimeMillis()))
        }

        // The clock ticks every frame while running, from the frame-timed start.
        var elapsed by remember { mutableLongStateOf(0L) }
        val running = state as? LaunchState.Running
        LaunchedEffect(running) {
            if (running == null) return@LaunchedEffect
            while (true) withFrameMillis { elapsed = (System.currentTimeMillis() - running.startMs).coerceAtLeast(0) }
        }
        val big = when (val s = state) {
            is LaunchState.Done -> secs(s.ms)
            is LaunchState.Running -> secs(elapsed)
            else -> secs(0)
        }
        val tone = when (state) { is LaunchState.Done -> c.accent; is LaunchState.Running -> c.text1; else -> c.text3 }
        Row(
            Modifier.fillMaxWidth().testTag("launch-time").semantics(mergeDescendants = true) {
                contentDescription = if (state is LaunchState.Done) "Run took $big seconds" else "Timer $big seconds"
            },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom,
        ) {
            BasicText(big, style = Pitwall.type.numL.copy(fontSize = 104.sp, lineHeight = 108.sp, color = tone))
            BasicText(" s", Modifier.padding(bottom = 16.dp), style = Pitwall.type.numM.copy(fontSize = 28.sp, color = c.text3))
        }
        Row(
            Modifier.align(Alignment.CenterHorizontally).clip(Shapes.pill).background(c.bg1).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor(state)))
            Spacer(Modifier.width(8.dp))
            DataLabel(status(state), Modifier.testTag("launch-status"), color = statusColor(state))
        }
        Spacer(Modifier.height(20.dp))

        val speed = Live.speed.intValue
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText("$speed", style = Pitwall.type.numM.copy(fontSize = 26.sp, color = c.text1))
            BasicText(" km/h", Modifier.padding(bottom = 3.dp).weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
            if (rememberScooter() == null) DataLabel("Gear ${gearText(Live.gear.intValue)}", color = c.text2)
        }
        Spacer(Modifier.height(8.dp))
        val frac = ((speed - shown.from).toFloat() / (shown.to - shown.from)).coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth().height(6.dp).clip(Shapes.pill).background(c.bg3)) {
            Box(Modifier.fillMaxWidth(frac).height(6.dp).clip(Shapes.pill).background(c.accent))
        }
        Spacer(Modifier.height(4.dp))
        Row { DataLabel("${shown.from}", Modifier.weight(1f)); DataLabel("${shown.to}") }
        Spacer(Modifier.height(14.dp))

        val trace = (state as? LaunchState.Done)?.trace ?: live
        Chart(trace, bestTrace, shown)
        Spacer(Modifier.height(10.dp))
        Splits(trace, shown, (state as? LaunchState.Done)?.ms)
        Spacer(Modifier.height(14.dp))
        (state as? LaunchState.Done)?.clusterZeroTo60Ms?.let { Note("The cluster's own 0–60 timer says ${secs(it)} s.") }
        if (Live.source == Source.None) Note("Connect the bike or start the demo bike; the timer runs on the bike's own speed.")
        BasicText(
            "Closed roads or a track only. Braking cancels the run.",
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.height(10.dp))
        if (busy) {
            PillButton("Cancel run", onClick = { Launch.cancel() }, Modifier.fillMaxWidth(), style = PillStyle.Secondary)
        } else {
            PillButton(if (state is LaunchState.Done || state is LaunchState.Cancelled) "Arm again" else "Arm the timer", onClick = { Launch.arm(context, shown) }, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Ten speed readings a second don't tell a hundredth apart. */
private fun secs(ms: Long) = "%.1f".format(Locale.US, ms / 1000.0)

private fun parseTrace(s: String): List<TracePoint> =
    s.split(',').mapNotNull { p -> p.split(':').takeIf { it.size == 2 }?.let { (a, b) -> a.toLongOrNull()?.let { ms -> b.toIntOrNull()?.let { TracePoint(ms, it) } } } }

private fun status(s: LaunchState): String = when (s) {
    LaunchState.Idle -> "Ready · stop, then arm"
    is LaunchState.Armed -> if (s.target.from == 0) "Armed · come to a stop" else "Armed · drop under ${s.target.from} km/h"
    is LaunchState.Ready -> if (s.target.from == 0) "Ready · go when you are" else "Rolling · timer starts at ${s.target.from}"
    is LaunchState.Running -> "Timing"
    is LaunchState.Done -> when {
        s.demo -> "Demo run · not saved"
        s.newBest -> "New best"
        else -> "+${secs(s.ms - s.bestMs)} s off your best"
    }
    is LaunchState.Cancelled -> s.reason
}

@Composable
private fun statusColor(s: LaunchState) = when (s) {
    is LaunchState.Done -> Pitwall.colors.accent
    is LaunchState.Cancelled -> Pitwall.colors.warn
    is LaunchState.Running, is LaunchState.Ready -> Pitwall.colors.accent
    else -> Pitwall.colors.text3
}

/** This run against the best one, on a grid of seconds. */
@Composable
private fun Chart(trace: List<TracePoint>, best: List<TracePoint>, target: LaunchTarget) {
    val c = Pitwall.colors
    val maxMs = maxOf(trace.maxOfOrNull { it.ms } ?: 0, best.maxOfOrNull { it.ms } ?: 0, 5_000)
    val ticks = ((maxMs + 999) / 1000).toInt()
    val lo = target.from.toFloat()
    val top = (target.to + 5).toFloat()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DataLabel("Speed vs time", Modifier.weight(1f))
            Box(Modifier.size(12.dp, 2.dp).background(c.accent))
            Spacer(Modifier.width(6.dp))
            DataLabel("This run")
            Spacer(Modifier.width(12.dp))
            Canvas(Modifier.size(12.dp, 2.dp)) { drawLine(c.text2, Offset(0f, 1f), Offset(size.width, 1f), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))) }
            Spacer(Modifier.width(6.dp))
            DataLabel("Best")
        }
        Spacer(Modifier.height(12.dp))
        Canvas(Modifier.fillMaxWidth().height(130.dp).semantics { contentDescription = "Speed against time for this run" }) {
            fun x(ms: Long) = size.width * ms / (ticks * 1000f)
            fun y(kmh: Int) = size.height * (1 - ((kmh - lo) / (top - lo)).coerceIn(0f, 1f))
            for (k in 0..3) {
                val yy = size.height * k / 3f
                drawLine(c.text1.copy(alpha = 0.06f), Offset(0f, yy), Offset(size.width, yy), 1.dp.toPx())
            }
            for (k in 1 until ticks) drawLine(c.text1.copy(alpha = 0.06f), Offset(x(k * 1000L), 0f), Offset(x(k * 1000L), size.height), 1.dp.toPx())
            fun path(pts: List<TracePoint>) = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.ms), y(p.kmh)) else lineTo(x(p.ms), y(p.kmh)) } }
            if (best.size >= 2) drawPath(path(best), c.text2, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
            if (trace.size >= 2) drawPath(path(trace), c.accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        }
        Spacer(Modifier.height(6.dp))
        Row {
            for (k in 0..ticks) {
                DataLabel("$k s")
                if (k < ticks) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** When [trace] passed [kmh], between the two readings either side of it as the run itself is timed; null before it has. */
private fun reached(trace: List<TracePoint>, kmh: Int): Long? {
    val i = trace.indexOfFirst { it.kmh >= kmh }
    if (i <= 0) return trace.getOrNull(i)?.ms
    val a = trace[i - 1]; val b = trace[i]
    return a.ms + (b.ms - a.ms) * (kmh - a.kmh) / (b.kmh - a.kmh)
}

/** When the run passed each step on the way to the target, and [doneMs] for the target itself. */
@Composable
private fun Splits(trace: List<TracePoint>, target: LaunchTarget, doneMs: Long?) {
    val c = Pitwall.colors
    val span = target.to - target.from
    val marks = listOf(target.from + span / 3, target.from + span * 2 / 3, target.to)
        .map { (it + 5) / 10 * 10 }.distinct().let { if (it.last() != target.to) it.dropLast(1) + target.to else it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        marks.forEach { m ->
            val hit = if (m == target.to && doneMs != null) doneMs else reached(trace, m)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(c.bg1).padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {}.testTag("launch-split"),
            ) {
                DataLabel("${target.from}–$m")
                Spacer(Modifier.height(4.dp))
                BasicText(hit?.let { "${secs(it)} s" } ?: "—", style = Pitwall.type.numM.copy(fontSize = 18.sp, color = if (hit != null) c.text1 else c.text3))
            }
        }
    }
}
