package com.arunprakashg.pitwall.ui.cockpit

import com.arunprakashg.pitwall.data.Units
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.withContext
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.animation.core.animateFloatAsState
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import com.arunprakashg.pitwall.rides.Recorder
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.ui.Appearance
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.PitwallTheme
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.alerts.SpeedAlert
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.SensorFaults
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.ThisRide
import com.arunprakashg.pitwall.ui.common.FuelBars
import com.arunprakashg.pitwall.ui.common.barsText
import com.arunprakashg.pitwall.ui.common.barsTone
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.ui.common.rememberStaleSeconds
import com.arunprakashg.pitwall.ui.common.scooterMode
import com.arunprakashg.pitwall.ui.common.voltsText
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

enum class CockpitLayout { Full, Focus }

/** The 10 s throttle trace: one sample every 300 ms, like the board. */
private class Trace {
    val throttle = FloatArray(SAMPLES)
    val brake = BooleanArray(SAMPLES)
    var head = 0
    val tick = mutableIntStateOf(0)

    fun push(t: Int, b: Boolean) {
        head = (head + 1) % SAMPLES
        throttle[head] = t.toFloat()
        brake[head] = b
        tick.intValue++
    }

    /** i = 0 is the oldest sample. */
    fun at(i: Int) = (head + 1 + i) % SAMPLES

    companion object { const val SAMPLES = 34 }
}

@Composable
fun CockpitScreen(
    layout: CockpitLayout,
    theme: CockpitTheme,
    onLayoutChange: (CockpitLayout) -> Unit,
    onThemeChange: (CockpitTheme) -> Unit,
    onLeave: () -> Unit,
) {
    val context = LocalContext.current
    val shiftRpm = remember { Settings(context).shiftRpm }
    val awake = remember { Settings(context).keepScreenOn }
    if (theme == CockpitTheme.Auto) AmbientLight()
    val sunlight = when (theme) {
        CockpitTheme.Night -> false
        CockpitTheme.Sunlight -> true
        CockpitTheme.Auto -> AutoTheme.sunlight
    }
    // The top-bar button picks the other colours outright, leaving Auto until Settings turns it back on.
    val onSunlightChange = { on: Boolean -> onThemeChange(if (on) CockpitTheme.Sunlight else CockpitTheme.Night) }
    SystemBarIcons(dark = sunlight)
    PitwallTheme(night = !sunlight, accent = Appearance.accent) {
        val reduced = ReduceMotion.on()
        val rpmAnim = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            // The needle glides even under Reduce Motion: one that teleports is harder to read.
            withContext(FullSpeed) {
                snapshotFlow { Live.rpm.intValue }.collectLatest {
                    rpmAnim.animateTo(it.toFloat(), tween(Motion.STREAM, easing = Motion.Stream))
                }
            }
        }
        // The economy bar: the live score, smoothed over about a second of frames.
        LaunchedEffect(Bikes.active.longValue) {
            val meter = Eco.Meter()
            val sweet = Settings(context).sweetKmh.takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH
            // A steady tick, not a change flow: a steady cruise sends the same numbers and must keep the average settling.
            while (true) {
                delay(300)
                EcoLive.level.floatValue = meter.push(android.os.SystemClock.elapsedRealtime(), Live.speed.intValue, Live.rpm.intValue, Live.gear.intValue.coerceAtLeast(0), Live.throttle.intValue, Live.brake.intValue != 0, sweet)
                    ?: -1f.also { meter.reset() }
            }
        }
        // The cluster's self-test when a bike or the demo connects: out to the limiter and back.
        val selfTest = remember { Animatable(0f) }
        var testing by remember { mutableStateOf(false) }
        LaunchedEffect(Live.source, reduced) {
            if (Live.source == Source.None || reduced) return@LaunchedEffect
            testing = true
            selfTest.snapTo(0f)
            selfTest.animateTo(MAX_RPM.toFloat(), tween(SWEEP_OUT_MS, easing = Motion.Out))
            selfTest.animateTo(0f, tween(SWEEP_BACK_MS, easing = Motion.Standard))
            testing = false
        }
        // Only at a standstill: when a lost link comes back mid-ride, the revs have to be the revs.
        val rpm = { if (testing && Live.speed.intValue == 0) maxOf(selfTest.value, rpmAnim.value) else rpmAnim.value }
        val scooter = rememberScooter()
        val stale = rememberStaleSeconds()
        val dim by animateFloatAsState(if (stale != null) STALE_ALPHA else 1f, tween(Motion.LONG, easing = Motion.Standard), label = "stale")
        val trace = remember { Trace() }
        LaunchedEffect(Unit) {
            while (true) {
                delay(300)
                trace.push(Live.throttle.intValue, Live.brake.intValue != 0)
            }
        }

        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(Pitwall.colors.bg0)
                .then(if (awake) Modifier.keepScreenOn() else Modifier)
                .systemBarsPadding()
                .testTag("cockpit"),
        ) {
            val landscape = maxWidth > maxHeight
            val group = rememberCockpitGroup()
            var opened by remember { mutableStateOf(false) }
            val telling = opened && group != null
            var noteHeight by remember { mutableIntStateOf(0) }
            val note = @Composable { SignalNote(group, Modifier.onSizeChanged { noteHeight = it.height }) }
            if (group != null && telling && landscape) {
                SignalPanel(group, { opened = false }, Modifier.fillMaxSize().padding(horizontal = 44.dp), wide = true)
            } else if (landscape) {
                LandscapeCockpit(rpm, shiftRpm, onLeave, scooter, steady = reduced, dim = { dim }, note = note, noteHeight = { noteHeight }) {
                    if (group != null) GroupButton(group, open = false) { opened = true }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                    TopBar(layout.takeIf { scooter == null }, sunlight, onLayoutChange, onSunlightChange, group, telling) { opened = !telling }
                    if (group != null && telling) {
                        SignalPanel(group, { opened = false }, Modifier.weight(1f))
                        return@Column
                    }
                    note()
                    Spacer(Modifier.height(8.dp))
                    if (scooter == null) ShiftLights(rpm, shiftRpm, Modifier.graphicsLayer { alpha = dim }, thick = layout == CockpitLayout.Focus, steady = reduced)
                    Box(Modifier.weight(1f).fillMaxWidth().shrunkBy { noteHeight }.graphicsLayer { alpha = dim }) {
                        if (scooter != null) ScooterBody(scooter) else if (layout == CockpitLayout.Full) FullBody(rpm, trace, testing) else FocusBody(rpm)
                    }
                    Spacer(Modifier.height(12.dp))
                    HoldButton("Hold to leave cockpit", "Keep holding", onLeave, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(16.dp))
                }
            }
            val under = (if (landscape) 40.dp else 92.dp) + with(LocalDensity.current) { if (telling) 0.dp else noteHeight.toDp() }
            if (stale != null) StaleNote(stale, Modifier.align(Alignment.TopCenter).padding(top = under))
            IndicatorAlert(Modifier.align(Alignment.TopCenter).padding(top = under))
            SpeedFlash()
        }
    }
}

@Composable
private fun TopBar(
    /** Null on a scooter, which has one layout. */
    layout: CockpitLayout?,
    sunlight: Boolean,
    onLayoutChange: (CockpitLayout) -> Unit,
    onSunlightChange: (Boolean) -> Unit,
    group: CockpitGroup?,
    telling: Boolean,
    onTell: () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    val barWidth = maxWidth
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("cockpit-bar"), verticalAlignment = Alignment.CenterVertically) {
        val cam = cameraMark()
        // The pills share what the two buttons leave, so a long one never squeezes them.
        Row(Modifier.weight(1f).padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            SessionPill(showRate = cam == null, showClock = cam == null || Live.source != Source.None)
            if (cam != null) CameraMark(cam)
        }
        if (group != null) {
            GroupButton(group, telling, onTell)
            Spacer(Modifier.width(8.dp))
        }
        RoundButton(
            if (sunlight) Icons.Outlined.DarkMode else Icons.Outlined.LightMode,
            if (sunlight) "Night colours" else "Sunlight colours",
        ) { onSunlightChange(!sunlight) }
        if (layout == null) return@Row
        // During a group ride a small phone has no room for a third button beside the clock.
        if (group != null && (cam != null || barWidth < 236.dp + 90.dp * LocalDensity.current.fontScale)) return@Row
        Spacer(Modifier.width(8.dp))
        RoundButton(
            if (layout == CockpitLayout.Full) Icons.Outlined.Fullscreen else Icons.Outlined.GridView,
            if (layout == CockpitLayout.Full) "Focus layout" else "Full layout",
        ) { onLayoutChange(if (layout == CockpitLayout.Full) CockpitLayout.Focus else CockpitLayout.Full) }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(Touch.cockpit).clip(CircleShape).background(c.bg2).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = c.text1) }
}

/** What the cockpit says about the action camera: connected, recording with the minutes left, about to start or stop ([plan]), or lost mid-ride. */
private class CamMark(val lost: Boolean, val recording: Boolean, val minutesLeft: Long?, val plan: com.arunprakashg.pitwall.cameras.CameraPlan?)

/** Null when no camera is paired, or it isn't connected and wasn't lost on this ride. */
@Composable
private fun cameraMark(): CamMark? {
    val context = androidx.compose.ui.platform.LocalContext.current
    val paired = remember { com.arunprakashg.pitwall.cameras.CameraSettings(context).paired }
    if (!paired) return null
    val state by com.arunprakashg.pitwall.cameras.ActionCamera.state.collectAsState()
    val status = (state as? com.arunprakashg.pitwall.cameras.CameraState.Ready)?.status
    val lost = state is com.arunprakashg.pitwall.cameras.CameraState.Failed && com.arunprakashg.pitwall.cameras.CameraRide.riding
    val plan by com.arunprakashg.pitwall.cameras.CameraRide.plan.collectAsState()
    return if (status != null || lost) CamMark(lost, status?.recording == true, status?.freeMinutes, plan.takeIf { !lost }) else null
}

/**
 * CAM with a filled dot while the camera records and a ring while it's only connected, grey "CAM LOST" when its
 * link dropped during a ride. "CAM IN" and "CAM STOPS" count down to what it does by itself next. It says as much
 * as fits in the room it's given, down to the dot alone; TalkBack always hears the state in full.
 */
@Composable
private fun CameraMark(mark: CamMark) {
    val c = Pitwall.colors
    val starting = mark.plan is com.arunprakashg.pitwall.cameras.CameraPlan.Start
    // A label and the time beside it, the fullest first.
    val options: List<Pair<String, String?>> = when {
        mark.lost -> listOf("CAM LOST" to null, "LOST" to null)
        mark.plan != null -> {
            val left = com.arunprakashg.pitwall.ui.rememberCountdown(mark.plan)
            if (starting) listOf("CAM IN" to left) else listOf("CAM STOPS" to left, "CAM STOPS" to null)
        }
        // Connected or recording: what the card still holds.
        else -> listOf("CAM" to mark.minutesLeft?.let { com.arunprakashg.pitwall.ui.videoLeft(it) })
    } + ("CAM" to null)
    val labelStyle = Pitwall.type.label.copy(color = if (mark.lost) c.text3 else c.text2)
    val timeStyle = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1, fontFeatureSettings = "tnum")
    val measurer = rememberTextMeasurer()
    Spacer(Modifier.width(8.dp))
    BoxWithConstraints {
        val density = LocalDensity.current
        val (label, time) = options.firstOrNull { (label, time) ->
            val text = measurer.measure(label, labelStyle, maxLines = 1).size.width + (time?.let { measurer.measure(it, timeStyle, maxLines = 1).size.width } ?: 0)
            text + with(density) { (if (time == null) 36.dp else 42.dp).roundToPx() } <= constraints.maxWidth   // the ends, the dot and the gaps
        } ?: ("" to null)
        Row(
            Modifier.height(36.dp).clip(CircleShape).background(c.bg2).padding(start = 10.dp, end = 12.dp)
                .semantics(mergeDescendants = true) {
                    stateDescription = when {
                        mark.lost -> "Camera lost"
                        starting -> "Camera waiting to start"
                        mark.plan != null -> "Camera recording, about to stop"
                        mark.recording -> "Camera recording"
                        else -> "Camera connected"
                    }
                }
                .testTag("cockpit-camera"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val dot = Modifier.size(8.dp).clip(CircleShape)
            Box(
                when {
                    mark.lost -> dot.border(1.5.dp, c.text4, CircleShape)
                    mark.recording -> dot.background(c.accent)
                    else -> dot.border(1.5.dp, c.accent, CircleShape)
                },
            )
            if (label.isNotEmpty()) BasicText(label, style = labelStyle, maxLines = 1, softWrap = false)
            if (time != null) BasicText(time, style = timeStyle, maxLines = 1, softWrap = false)
        }
    }
}

/** REC (or DEMO) with the session clock, and how many frames a second the bike is sending. */
@Composable
private fun SessionPill(showRate: Boolean = true, showClock: Boolean = true) {
    val c = Pitwall.colors
    var sec by remember { mutableLongStateOf(ThisRide.seconds()) }
    var rate by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        // A two-second window, so the rate settles instead of flickering between whole numbers.
        val seen = ArrayDeque<Pair<Long, Long>>()
        while (true) {
            val now = SystemClock.elapsedRealtime()
            sec = ThisRide.seconds()
            seen.addLast(now to Live.frames)
            while (seen.size > 3) seen.removeFirst()
            val (t0, f0) = seen.first()
            rate = if (now > t0) (Live.frames - f0) * 1000f / (now - t0) else 0f
            delay(1_000)
        }
    }
    val recording = Recorder.currentRideId != null
    val label = when (Live.source) { Source.Demo -> "DEMO"; Source.Bike -> if (recording) "REC" else "LIVE"; Source.None -> "NO BIKE" }
    val dot = when (Live.source) { Source.Demo -> c.gaugeFill; Source.Bike -> c.danger; Source.None -> c.text4 }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.height(36.dp).clip(CircleShape).background(c.bg2).padding(start = 12.dp, end = 14.dp)
                .semantics(mergeDescendants = true) { stateDescription = label },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            DataLabel(label, color = c.text2)
            if (showClock) BasicText(clock(sec), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1, fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
        }
        if (showRate && Live.source != Source.None) {
            Row(
                Modifier.onlyIfItFits().padding(start = 10.dp).semantics(mergeDescendants = true) { contentDescription = "%.1f frames a second".format(Locale.US, rate) },
                verticalAlignment = Alignment.Bottom,
            ) {
                // Four signal bars: lit by how close the link is to its usual rate.
                val lit = when { rate >= 3f -> 4; rate >= 2f -> 3; rate >= 1f -> 2; rate > 0f -> 1; else -> 0 }
                for (k in 0 until 4) {
                    Box(Modifier.padding(end = 1.5.dp).size(2.5.dp, (4 + k * 2.5f).dp).background(if (k < lit) c.gaugeFill else c.text4))
                }
                Spacer(Modifier.width(6.dp))
                DataLabel("%.1f/s".format(Locale.US, rate), color = c.text3)
            }
        }
    }
}

/** Leaves the content out, rather than cutting it, when the row has no room left for all of it. */
private fun Modifier.onlyIfItFits() = layout { measurable, constraints ->
    if (measurable.maxIntrinsicWidth(constraints.maxHeight) > constraints.maxWidth) layout(0, 0) {}
    else measurable.measure(constraints).let { layout(it.width, it.height) { it.place(0, 0) } }
}

private fun clock(sec: Long): String {
    val h = sec / 3600; val m = (sec / 60) % 60; val s = sec % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

@Composable
private fun FullBody(rpm: () -> Float, trace: Trace, testing: Boolean) = BoxWithConstraints {
    val c = Pitwall.colors
    val short = maxHeight < 440.dp
    Column(Modifier.shrunkToFit().fillMaxWidth(), verticalArrangement = Arrangement.SpaceBetween) {
        // Readouts stack in one column inside the arc, so speed and gear can never overlap.
        Box(Modifier.fillMaxWidth()) {
            RevArc(rpm, Modifier.fillMaxWidth().aspectRatio(390f / 300f))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.fillMaxWidth().aspectRatio(390f / 66f))
                if (testing) MonoText("SELF-TEST", c.text2, modifier = Modifier.testTag("self-test")) else MonoText("× 1000 RPM", c.text3)
                Spacer(Modifier.height(8.dp))
                ModeChip()
                Spacer(Modifier.height(4.dp))
                SpeedReadout(88.sp)
                MonoText(Units.speedUnit.uppercase(), c.text3, size = 11.sp)
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.size(56.dp, 60.dp).clip(RoundedCornerShape(16.dp)).background(c.bg1).border(1.dp, c.bg3, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) { GearReadout(42.sp) }
                Spacer(Modifier.height(6.dp))
                MonoText("GEAR", c.text3)
            }
        }
        // On a very short screen the graph goes, so the figures stay large enough to read at a glance.
        if (!short) {
            Spacer(Modifier.height(8.dp))
            ThrottleTrace(trace)
        }
        Spacer(Modifier.height(8.dp))
        EcoBar()
        Spacer(Modifier.height(8.dp))
        StatGrid()
    }
}

@Composable
private fun ThrottleTrace(trace: Trace) {
    val c = Pitwall.colors
    val braking = Live.brake.intValue != 0
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonoText("THROTTLE", c.text3)
            Spacer(Modifier.width(8.dp))
            BasicText(if (Live.source == Source.None) "--" else "${Live.throttle.intValue}%", Modifier.testTag("cockpit-throttle"), style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1, fontFeatureSettings = "tnum"))
            Spacer(Modifier.weight(1f))
            MonoText("LAST 10 S", c.text3)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(2.dp)).background(if (braking) c.danger else c.bg3))
            Spacer(Modifier.width(6.dp))
            MonoText("BRAKE", if (braking) c.danger else c.text3)
        }
        Spacer(Modifier.height(8.dp))
        val fill = c.gaugeFill
        val areaAlpha = if (c.isNight) 0.14f else 0.08f
        Canvas(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).background(c.bg1).semantics { contentDescription = "Throttle and brake over the last 10 seconds" }) {
            trace.tick.intValue   // redraw on every new sample
            val n = Trace.SAMPLES
            val dx = (size.width - 8.dp.toPx()) / (n - 1)
            val top = 7.dp.toPx(); val bottom = size.height - 5.dp.toPx()
            fun y(i: Int) = bottom - trace.throttle[trace.at(i)] / 100f * (bottom - top)
            drawLine(c.bg4, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4f, 8f)))
            for (i in 0 until n) if (trace.brake[trace.at(i)]) {
                drawRect(c.danger.copy(alpha = 0.18f), Offset(i * dx - dx / 2, 0f), Size(dx, size.height))
                drawRect(c.danger, Offset(i * dx - dx / 2, size.height - 4.dp.toPx()), Size(dx, 4.dp.toPx()))
            }
            if (Live.source == Source.None) return@Canvas   // a line along the bottom would say the throttle is shut
            val line = Path().apply { moveTo(0f, y(0)); for (i in 1 until n) lineTo(i * dx, y(i)) }
            val area = Path().apply { addPath(line); lineTo((n - 1) * dx, size.height); lineTo(0f, size.height); close() }
            drawPath(area, fill, alpha = areaAlpha)
            drawPath(line, fill, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawCircle(fill, 3.5.dp.toPx(), Offset((n - 1) * dx, y(n - 1)))
        }
    }
}

/**
 * This ride, Range, Fuel and Top speed, two by two. Engine and Battery join only while something is wrong,
 * in the warning colour, and the grid goes three by two to make room; it never grows taller.
 */
@Composable
private fun StatGrid() {
    // A new source starts with nothing known: an old warning must not linger over values the bike hasn't sent.
    val warnings = key(Live.source) { cockpitWarnings() }
    val reduced = ReduceMotion.on()
    Crossfade(warnings, animationSpec = if (reduced) snap() else tween(Motion.MEDIUM, easing = Motion.Standard), label = "stat-grid") { w ->
        val tiles = buildList<@Composable (Modifier) -> Unit> {
            add { StatCard("THIS RIDE", rideKm(), it, unit = Units.distUnit) }
            add { StatCard("RANGE", fmtUnknown(Live.uprightRangeKm.intValue, true), it, unit = Units.distUnit) }
            add { FuelCard(it) }
            w.engine?.let { e -> add { EngineCard(e, it) } }
            w.battery?.let { b -> add { BatteryCard(b, it) } }
            add { StatCard("TOP SPEED", ThisRide.topKmh()?.let { t -> Units.speed(t).toString() } ?: "--", it, unit = Units.speedUnit) }
        }
        val perRow = if (w.any) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in tiles.chunked(perRow)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (tile in row) tile(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun FuelCard(modifier: Modifier) {
    val c = Pitwall.colors
    val fuel = Live.uprightFuelPct.intValue
    StatCard("FUEL", fmtUnknown(fuel), modifier, unit = "%", valueColor = if (fuel in 0..15) c.warn else c.text1) {
        fractionBar(if (fuel < 0) 0f else fuel / 100f, c.bg3, if (fuel in 0..15) c.warn else c.gaugeFill)
    }
}

/** Engine light, a fault code or a hot engine: amber, like those alerts. The code itself is on Health. */
@Composable
private fun EngineCard(why: EngineWarning, modifier: Modifier) {
    val (value, says) = when (why) {
        EngineWarning.Light -> "Check" to "Engine light on"
        EngineWarning.Fault -> "Fault" to "Sensor fault, ${SensorFaults.words(Live.sensorFaults.intValue)}"
        EngineWarning.Hot -> "Hot" to "Engine hot"
    }
    WarningCard("ENGINE", value, null, Pitwall.colors.warn, says, "cockpit-engine", modifier)
}

/** Not charging is red, as on Health; a weak battery with the engine off is amber. Whole volts only. */
@Composable
private fun BatteryCard(why: BatteryWarning, modifier: Modifier) {
    val c = Pitwall.colors
    val v = Live.batteryV.intValue
    val (tone, state) = when (why) {
        BatteryWarning.NotCharging -> c.danger to "not charging"
        BatteryWarning.Weak -> c.warn to "weak"
    }
    WarningCard("BATTERY", fmtUnknown(v), "V", tone, if (v == Telemetry.UNKNOWN) "Battery $state" else "Battery $v volts, $state", "cockpit-battery", modifier)
}

@Composable
private fun WarningCard(label: String, value: String, unit: String?, tone: Color, says: String, tag: String, modifier: Modifier) {
    val shape = RoundedCornerShape(16.dp)
    StatCard(
        label, value,
        modifier.border(1.dp, tone, shape).semantics(mergeDescendants = true) { contentDescription = says }.testTag(tag),
        unit = unit, valueColor = tone,
    ) { drawRoundRect(tone, cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())) }
}

private fun rideKm(): String = ThisRide.deciKm()?.let { String.format(Locale.US, "%.1f", Units.dist(it / 10.0)) } ?: "--"

/** The revs in figures, or -- with no bike to read them from. */
private fun rpmText(): String = if (Live.source == Source.None) "--" else String.format(Locale.US, "%,d", Live.rpm.intValue)

@Composable
private fun FocusBody(rpm: () -> Float) = BoxWithConstraints {
    val c = Pitwall.colors
    // A small phone gives up the air and some of each tile first; what is still missing, everything shrinks by.
    val snug = maxHeight < 600.dp
    val tile = if (snug) 64.dp else 74.dp
    val figure = if (snug) 24.sp else 28.sp
    val speed = if (maxHeight < 440.dp) 120.sp else 180.sp
    Column(Modifier.shrunkToFit().fillMaxWidth(), verticalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.fillMaxWidth().padding(top = if (snug) 0.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            SpeedReadout(speed)
            MonoText(Units.speedUnit.uppercase(), c.text3, size = 12.sp)
        }
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                BasicText(rpmText(), style = Pitwall.type.numM.copy(color = c.text1))
                Spacer(Modifier.width(8.dp))
                MonoText("RPM", c.text3)
                Spacer(Modifier.weight(1f))
                ModeChip()
            }
            Spacer(Modifier.height(10.dp))
            RevBar(rpm)
            Spacer(Modifier.height(10.dp))
            EcoBar()
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = if (snug) 0.dp else 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(tile * 3 + 18.dp).clip(RoundedCornerShape(24.dp)).background(c.bg1)) {
                MonoText("GEAR", c.text3, modifier = Modifier.padding(start = 18.dp, top = 16.dp))
                GearReadout(if (snug) 130.sp else 150.sp, Modifier.align(Alignment.Center).padding(top = 20.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                StatCard("RANGE", fmtUnknown(Live.uprightRangeKm.intValue, true), Modifier.fillMaxWidth(), unit = Units.distUnit, height = tile, valueSize = figure)
                val fuel = Live.uprightFuelPct.intValue
                StatCard("FUEL", fmtUnknown(fuel), Modifier.fillMaxWidth(), unit = "%", height = tile, valueSize = figure) {
                    fractionBar(if (fuel < 0) 0f else fuel / 100f, c.bg3, if (fuel in 0..15) c.warn else c.gaugeFill)
                }
                StatCard("THIS RIDE", rideKm(), Modifier.fillMaxWidth(), unit = Units.distUnit, height = tile, valueSize = figure)
            }
        }
    }
}

/**
 * A scooter's cockpit: the speed, the fuel in the bars it sends, and what else it says. No gear, no shift lights and
 * no range, because it sends none of them.
 */
@Composable
private fun ScooterBody(scooter: ModelProfile) = BoxWithConstraints {
    val c = Pitwall.colors
    val snug = maxHeight < 560.dp
    val tile = if (snug) 72.dp else 88.dp
    val battery = key(Live.source) { cockpitWarnings() }.battery
    Column(Modifier.shrunkToFit().fillMaxWidth().testTag("cockpit-scooter"), verticalArrangement = Arrangement.SpaceBetween) {
        BasicText(scooter.name, style = Pitwall.type.body.copy(color = c.text2), maxLines = 1)
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            MonoText("SPEED", c.text3, size = 11.sp)
            SpeedReadout(if (snug) 120.sp else 160.sp)
            MonoText(Units.speedUnit.uppercase(), c.text3, size = 12.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScooterFuel(scooter)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("REVS", rpmText(), Modifier.weight(1f).testTag("scooter-revs"), unit = "rpm", height = tile, valueSize = 28.sp)
                StatCard("MODE", scooterMode(Live.rideMode.intValue), Modifier.weight(1f).testTag("scooter-mode"), height = tile, valueSize = 28.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("TRIP", rideKm(), Modifier.weight(1f), unit = Units.distUnit, height = tile, valueSize = 28.sp)
                val volts = voltsText(Live.batteryDeciV.intValue)
                val (tone, says) = when (battery) {
                    BatteryWarning.NotCharging -> c.danger to ", not charging"
                    BatteryWarning.Weak -> c.warn to ", weak"
                    null -> c.text1 to ""
                }
                StatCard(
                    "BATTERY", volts,
                    Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = if (volts == "--") "Battery unknown" else "Battery $volts volts$says" }.testTag("scooter-battery"),
                    unit = "V", height = tile, valueSize = 28.sp, valueColor = tone,
                )
            }
        }
    }
}

@Composable
private fun ScooterFuel(scooter: ModelProfile) {
    val c = Pitwall.colors
    val bars = Live.fuelBars.intValue
    val text = barsText(bars, scooter.fuelBars)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(12.dp)
            .semantics(mergeDescendants = true) { contentDescription = if (bars == Telemetry.UNKNOWN) "Fuel unknown" else "Fuel, $text" }.testTag("scooter-fuel"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonoText("FUEL", c.text3, size = 11.sp)
            Spacer(Modifier.weight(1f))
            BasicText(text, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = barsTone(bars, c.text1, c.warn), fontFeatureSettings = "tnum"))
        }
        Spacer(Modifier.height(10.dp))
        FuelBars(bars, scooter.fuelBars)
    }
}

@Composable
private fun LandscapeCockpit(rpm: () -> Float, shiftRpm: Int, onLeave: () -> Unit, scooter: ModelProfile?, steady: Boolean, dim: () -> Float, note: @Composable () -> Unit, noteHeight: () -> Int, group: @Composable () -> Unit) {
    val c = Pitwall.colors
    val faded = Modifier.graphicsLayer { alpha = dim() }
    Column(Modifier.fillMaxSize().padding(horizontal = 44.dp, vertical = 16.dp)) {
        note()
        if (scooter == null) {
            ShiftLights(rpm, shiftRpm, faded, thick = true, steady = steady)
            Spacer(Modifier.height(16.dp))
        }
        Row(Modifier.weight(1f).fillMaxWidth().shrunkBy(noteHeight).then(faded), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.width(176.dp).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(c.bg1)) {
                MonoText(if (scooter == null) "GEAR" else "MODE", c.text3, modifier = Modifier.padding(start = 18.dp, top = 16.dp))
                if (scooter == null) GearReadout(130.sp, Modifier.align(Alignment.Center).padding(top = 16.dp))
                else BasicText(scooterMode(Live.rideMode.intValue), Modifier.align(Alignment.Center), style = Pitwall.type.numL.copy(fontSize = 44.sp, lineHeight = 44.sp, color = c.text1), maxLines = 1)
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().drawBehind {
                    if (c.isNight) drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.07f), Color.Transparent), center, size.minDimension * 0.7f), size.minDimension * 0.7f)
                },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                SpeedReadout(150.sp)
                MonoText(Units.speedUnit.uppercase(), c.text3, size = 11.sp)
            }
            Column(
                Modifier.width(176.dp).fillMaxHeight().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                RecRow()
                LandscapeRow("RIDE", rideKm(), Units.distUnit)
                if (scooter == null) {
                    LandscapeRow("RANGE", fmtUnknown(Live.uprightRangeKm.intValue, true), Units.distUnit)
                    // The board has lean here; the bike doesn't send it, so fuel keeps the slot.
                    LandscapeRow("FUEL", fmtUnknown(Live.uprightFuelPct.intValue), "%", last = true)
                } else {
                    LandscapeRow("BATTERY", voltsText(Live.batteryDeciV.intValue), "V")
                    LandscapeRow("FUEL", fmtUnknown(Live.fuelBars.intValue), "of ${scooter.fuelBars} bars", last = true)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f).then(faded)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    MonoText("× 1000 RPM", c.text3)
                    Spacer(Modifier.weight(1f))
                    BasicText(rpmText(), style = Pitwall.type.numM.copy(fontSize = 18.sp, lineHeight = 18.sp, color = c.text1))
                    Spacer(Modifier.width(6.dp))
                    MonoText("RPM", c.text3)
                }
                Spacer(Modifier.height(8.dp))
                RevBar(rpm, height = 12.dp, labels = 0..12)
                if (scooter == null) {
                    Spacer(Modifier.height(6.dp))
                    EcoBar(height = 8.dp)
                }
            }
            group()
            HoldButton("Hold to leave", "Keep holding", onLeave, Modifier.width(176.dp))
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.RecRow() {
    val c = Pitwall.colors
    var sec by remember { mutableLongStateOf(ThisRide.seconds()) }
    LaunchedEffect(Unit) { while (true) { sec = ThisRide.seconds(); delay(1_000) } }
    val label = when (Live.source) { Source.Demo -> "DEMO"; Source.Bike -> if (Recorder.currentRideId != null) "REC" else "LIVE"; Source.None -> "NO BIKE" }
    Row(Modifier.weight(1f).fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(when (Live.source) { Source.Bike -> c.danger; Source.Demo -> c.gaugeFill; Source.None -> c.text4 }))
        Spacer(Modifier.width(8.dp))
        MonoText(label, c.text3)
        Spacer(Modifier.weight(1f))
        BasicText(clock(sec), style = Pitwall.type.numM.copy(fontSize = 22.sp, lineHeight = 22.sp, color = c.text1))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.bg2))
}

@Composable
private fun androidx.compose.foundation.layout.ColumnScope.LandscapeRow(label: String, value: String, unit: String, last: Boolean = false) {
    val c = Pitwall.colors
    Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        MonoText(label, c.text3)
        Spacer(Modifier.weight(1f))
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 22.sp, lineHeight = 22.sp, color = c.text1))
        BasicText(" $unit", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
    }
    if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(c.bg2))
}

/** "LAST FRAME 4 S AGO": the values behind it are dimmed, so a stale number never looks live. */
@Composable
private fun StaleNote(seconds: Int, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Row(
        modifier.clip(RoundedCornerShape(50)).background(c.bg2).padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = "No frame from the bike for $seconds seconds" }
            .testTag("stale-note"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).border(1.5.dp, c.text3, CircleShape))
        Spacer(Modifier.width(8.dp))
        MonoText("LAST FRAME $seconds S AGO", c.text2, size = 11.sp)
    }
}

/** Runs animations at full length even when the system has removed animations. */
private val FullSpeed = object : MotionDurationScale { override val scaleFactor = 1f }

private const val SWEEP_OUT_MS = 820
private const val SWEEP_BACK_MS = 640
private const val STALE_ALPHA = 0.45f

/** Amber pill once an indicator has been on as long as the rider's indicator alert allows. */
@Composable
private fun IndicatorAlert(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val after = remember { Settings(context).indicatorAlertS }
    val ind = Live.indicator.intValue
    var since by remember { mutableLongStateOf(0L) }
    var secs by remember { mutableIntStateOf(0) }
    LaunchedEffect(ind) {
        since = SystemClock.elapsedRealtime()
        secs = 0
        while (ind == Indicator.LEFT || ind == Indicator.RIGHT) {
            delay(1_000)
            secs = ((SystemClock.elapsedRealtime() - since) / 1000).toInt()
        }
    }
    val show = (ind == Indicator.LEFT || ind == Indicator.RIGHT) && secs >= after
    AnimatedVisibility(
        show, modifier,
        enter = fadeIn(tween(Motion.MEDIUM)) + slideInVertically(tween(Motion.LONG, easing = Motion.Out)) { -it / 3 },
        exit = fadeOut(tween(Motion.MEDIUM)) + slideOutVertically(tween(Motion.LONG, easing = Motion.Out)) { -it / 3 },
    ) {
        val ink = com.arunprakashg.pitwall.designsystem.Palette.InkOnFill
        Row(
            Modifier.height(36.dp).clip(CircleShape).background(com.arunprakashg.pitwall.designsystem.Palette.Amber).padding(start = 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
            BasicText(
                "${if (ind == Indicator.LEFT) "Left" else "Right"} indicator on · $secs s",
                style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = ink),
            )
        }
    }
}

/** The speed alert: the screen's edge flashes red three times when the rider's own speed is reached. */
@Composable
private fun SpeedFlash() {
    val fired = SpeedAlert.fired.intValue
    val glow = remember { Animatable(0f) }
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(fired) {
        // Only a fresh alert: opening the cockpit later doesn't replay an old one.
        if (fired == 0 || SystemClock.elapsedRealtime() - SpeedAlert.firedAtMs.longValue > SpeedAlert.FRESH_MS) return@LaunchedEffect
        on = true
        repeat(3) {
            glow.animateTo(1f, tween(Motion.SHORT))
            glow.animateTo(0f, tween(Motion.MEDIUM))
        }
        on = false
    }
    if (!on) return
    Box(
        Modifier.fillMaxSize()
            .semantics { contentDescription = "Speed alert, ${Units.speedText(SpeedAlert.firedAtKmh.intValue, " ")}" }
            .testTag("speed-alert-flash")
            .border(10.dp, Pitwall.colors.danger.copy(alpha = glow.value), RoundedCornerShape(28.dp)),
    )
}
