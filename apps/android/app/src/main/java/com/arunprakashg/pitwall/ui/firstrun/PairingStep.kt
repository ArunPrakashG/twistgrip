package com.arunprakashg.pitwall.ui.firstrun

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.ModelPicker
import com.arunprakashg.pitwall.ui.common.NEEDS_NEARBY
import com.arunprakashg.pitwall.ui.common.rememberAccess
import androidx.compose.animation.AnimatedVisibility
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.live.Live

private enum class PairPhase { Ready, Connecting, Done }

/**
 * Step 2. Connect opens Android's companion-device picker (filtered to the TVS service), which
 * does the finding; this screen then follows the real link until the first live frame.
 * [step] 0 is the same screen opened from Settings.
 */
@Composable
internal fun PairingStep(step: Int, onBack: () -> Unit, onDone: () -> Unit, onSkip: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val link by BikeRepository.link.collectAsState()
    var paired by remember { mutableStateOf(settings.bikeAddress != null) }
    var associating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var connectingAt by remember { mutableLongStateOf(0L) }
    var firstFrameMs by remember { mutableLongStateOf(-1L) }
    var changing by remember { mutableStateOf(false) }   // the model list open: the radar steps aside for it

    LaunchedEffect(link) {
        paired = settings.bikeAddress != null
        if (link == LinkState.CONNECTING && connectingAt == 0L) connectingAt = SystemClock.elapsedRealtime()
        if (link == LinkState.STREAMING && connectingAt != 0L && firstFrameMs < 0) {
            val last = Live.lastFrameMs.longValue
            if (last > connectingAt) firstFrameMs = last - connectingAt
        }
    }
    val phase = when {
        paired && link == LinkState.STREAMING -> PairPhase.Done
        paired || associating -> PairPhase.Connecting
        else -> PairPhase.Ready
    }

    fun associate() {
        val activity = context as? ComponentActivity ?: return
        error = null
        associating = true
        Pairing.associate(activity) { ok, msg ->
            associating = false
            if (ok) paired = true else error = msg ?: "Pairing failed"
        }
    }
    // Opened from Settings, this can be reached without the permission first run asks for.
    val nearby = rememberAccess(Access.Nearby, onRefused = { error = NEEDS_NEARBY }) { asked -> if (asked) associate() }
    fun connect() { if (nearby.allowed) associate() else nearby.ask() }

    val (title, sub) = when (phase) {
        PairPhase.Ready -> "Find your bike" to "Keep your phone close to the bike."
        PairPhase.Connecting -> "Connecting" to "This takes a few seconds the first time."
        PairPhase.Done -> "Connected" to "The cluster is streaming live data."
    }

    Column(Modifier.fillMaxSize().background(c.bg0).statusBarsPadding().testTag("firstrun-pairing")) {
        StepHeader(step, onBack)
        Spacer(Modifier.height(28.dp))
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { StepTitle(title, sub) }
        val picking = changing && phase == PairPhase.Ready
        if (!picking) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val side = min(min(maxWidth - 48.dp, maxHeight - 24.dp), 300.dp)
                Radar(phase, Modifier.size(side))
            }
        } else Spacer(Modifier.height(16.dp))
        // The sheet scrolls when it is taller than the room left, so the buttons under the model list stay reachable.
        // The sheet: what to do now, then progress, then the first figures.
        Column(
            Modifier.then(if (picking) Modifier.weight(1f) else Modifier).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(c.bg1)
                .navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(c.bg4))
            Spacer(Modifier.height(20.dp))
            AnimatedContent(phase, transitionSpec = { fadeIn(tween(Motion.LONG)) togetherWith fadeOut(tween(Motion.SHORT)) }, label = "sheet") { p ->
                when (p) {
                    PairPhase.Ready -> ReadySheet(error, ::connect, onSkip, step == 0, changing) { changing = it }
                    PairPhase.Connecting -> ConnectingSheet(paired, associating, link, firstFrameMs, onSkip, step == 0)
                    PairPhase.Done -> DoneSheet(firstFrameMs, if (step == 0) "Done" else "Meet your bike", onDone)
                }
            }
        }
    }
}

@Composable
private fun ReadySheet(error: String?, onConnect: () -> Unit, onSkip: () -> Unit, standalone: Boolean, changing: Boolean, onChanging: (Boolean) -> Unit) {
    val c = Pitwall.colors
    val model by BikeRepository.model.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(c.bg2), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.TwoWheeler, contentDescription = null, tint = c.accent, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(14.dp))
            // The name gives way at large text, so Change keeps its one line.
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(model.name, style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, lineHeight = 24.sp, color = c.text1))
                Mono("TVS CLUSTER · BLUETOOTH LE", tracking = 0.8f)
            }
            Spacer(Modifier.width(8.dp))
            TextLink(if (changing) "Done" else "Change", { onChanging(!changing) }, tag = "pair-change-model")
        }
        AnimatedVisibility(changing) { ModelPicker(onPicked = { onChanging(false) }) }
        BasicText(
            "Turn the key to ON first: the cluster only streams with the ignition on. Android then lists the bikes it " +
                "finds; pick yours once, and Twistgrip wakes up on its own whenever the bike is near.",
            style = Pitwall.type.callout.copy(lineHeight = 20.sp, color = c.text3),
        )
        if (error != null) BasicText(error, Modifier.testTag("pair-error"), style = Pitwall.type.callout.copy(color = c.danger))
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Cta("Connect", onConnect, tag = "pair-connect", arrow = false)
            TextLink(if (standalone) "Not now" else "Skip for now", onSkip, tag = "pair-skip")
        }
    }
}

@Composable
private fun ConnectingSheet(paired: Boolean, associating: Boolean, link: LinkState, firstFrameMs: Long, onSkip: () -> Unit, standalone: Boolean) {
    val inRange = link == LinkState.CONNECTING || link == LinkState.STREAMING
    val live = link == LinkState.STREAMING
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StepRow("Linking with Android", "LINKED", done = paired, active = associating)
        StepRow("Waiting for the bike", "IN RANGE", done = inRange, active = paired && !inRange)
        StepRow("Waking the cluster", "LINK UP", done = live, active = link == LinkState.CONNECTING)
        StepRow("First live frame", if (firstFrameMs >= 0) "IN $firstFrameMs MS" else "LIVE", done = live, active = false)
        if (paired && !inRange) {
            BasicText(
                "Turn the key to ON. The cluster only streams live data with the ignition on.",
                Modifier.padding(top = 8.dp),
                style = Pitwall.type.callout.copy(color = Pitwall.colors.text3),
            )
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            TextLink(if (standalone) "Close" else "Skip for now", onSkip, tag = "pair-skip")
        }
    }
}

@Composable
private fun StepRow(label: String, detail: String, done: Boolean, active: Boolean) {
    val c = Pitwall.colors
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart), label = "spin",
    )
    val doneScale by animateFloatAsState(if (done) 1f else 0f, tween(Motion.MEDIUM, easing = Motion.Out), label = "done")
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (active && !done) {
                val track = c.bg3; val head = c.accent
                Canvas(Modifier.size(28.dp).rotate(spin)) {
                    drawCircle(track, style = Stroke(2.dp.toPx()), radius = size.minDimension / 2 - 1.dp.toPx())
                    drawArc(head, -90f, 90f, false, topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width - 2.dp.toPx(), size.height - 2.dp.toPx()), style = Stroke(2.dp.toPx()))
                }
            } else if (!done) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c.bg4))
            }
            Box(Modifier.size(20.dp).scale(doneScale).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.width(14.dp))
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(color = if (done || active) c.text1 else c.text3))
        Mono(detail, Modifier.alpha(doneScale), tracking = 0.8f)
    }
}

@Composable
private fun DoneSheet(firstFrameMs: Long, cta: String, onDone: () -> Unit) {
    val c = Pitwall.colors
    // Frames from the bike over the last three seconds.
    val tick by FrameTap.ticks(1_000).collectAsState(0L)
    val fps = remember(tick) {
        val now = System.currentTimeMillis()
        val n = FrameTap.snapshot().count { !it.out && now - it.atMs <= 3_000 }
        if (n == 0) null else n / 3.0
    }
    val mac = Live.clusterMac ?: Settings(LocalContext.current).bikeAddress
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Figure("FIRST FRAME", if (firstFrameMs >= 0) "$firstFrameMs ms" else "Live", Modifier.weight(1f))
            Figure("STREAM", fps?.let { String.format(java.util.Locale.US, "%.1f /s", it) } ?: "—", Modifier.weight(1f).testTag("pair-fps"))
            Figure("CLUSTER", mac?.takeLast(5) ?: "—", Modifier.weight(1f))
        }
        BasicText("From now on Twistgrip connects by itself when you switch the bike on.", style = Pitwall.type.callout.copy(lineHeight = 20.sp, color = c.text3))
        Cta(cta, onDone, tag = "pair-next")
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.bg2).padding(12.dp).semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Mono(label, tracking = 1f)
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 22.sp, lineHeight = 24.sp, color = c.text1), maxLines = 1)
    }
}

/** Range rings and a sweep while looking; they draw in to the phone once a bike is chosen. */
@Composable
private fun Radar(phase: PairPhase, modifier: Modifier) {
    val c = Pitwall.colors
    val docked = phase != PairPhase.Ready
    val ringsA by animateFloatAsState(if (docked) 0f else 1f, tween(Motion.LONG, easing = Motion.Standard), label = "rings")
    val ringsS by animateFloatAsState(if (docked) 0.6f else 1f, tween(600, easing = Motion.Out), label = "ringsS")
    val inf = rememberInfiniteTransition(label = "radar")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val ping by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = Motion.Standard), RepeatMode.Restart), label = "ping")
    val done = phase == PairPhase.Done
    val accent = c.accent
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val ctr = center
            // Static rings and crosshair, scaled in as the bike docks.
            for ((f, a) in listOf(1f to 0.07f, 0.664f to 0.08f)) {
                drawCircle(Color.White.copy(alpha = a * ringsA), radius = r * f * ringsS, style = Stroke(1.dp.toPx()))
            }
            drawCircle(Color.White.copy(alpha = 0.09f), radius = r * 0.33f, style = Stroke(1.dp.toPx()))
            drawLine(Color.White.copy(alpha = 0.04f * ringsA), Offset(0f, ctr.y), Offset(size.width, ctr.y), 1f)
            drawLine(Color.White.copy(alpha = 0.04f * ringsA), Offset(ctr.x, 0f), Offset(ctr.x, size.height), 1f)
            if (!docked) {
                rotate(sweep) {
                    drawCircle(Brush.sweepGradient(0f to Color.Transparent, 0.79f to Color.Transparent, 1f to accent.copy(alpha = 0.2f), center = ctr), radius = r)
                }
                for (k in 0..1) {
                    val p = (ping + k * 0.5f) % 1f
                    drawCircle(accent.copy(alpha = 0.5f * (1 - p)), radius = r * (0.25f + 0.75f * p), style = Stroke(1.dp.toPx()))
                }
            }
        }
        val burst by animateFloatAsState(if (done) 1f else 0f, tween(900, easing = Motion.Standard), label = "burst")
        if (done) Box(Modifier.size(64.dp).scale(1f + burst * 1.4f).alpha(1f - burst).border(2.dp, c.accent, CircleShape))
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(if (done) c.accentFill else c.bg2)
                .border(1.dp, if (done) Color.Transparent else Color.White.copy(alpha = 0.1f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Outlined.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(28.dp))
            else Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = c.text2, modifier = Modifier.size(24.dp))
        }
    }
}
