package com.arunprakashg.pitwall.ui.garage

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material3.Icon
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.logbook.RideRow
import com.arunprakashg.pitwall.ui.logbook.km
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The home, on one screen: the bike with its see-through tank, the range, three chips (battery, engine,
 * odometer), the way into the cockpit, four tools and the last ride. Everything else has one home elsewhere:
 * fuel and health details open from the tank and the chips, the week is in the Logbook, the parking spot on
 * Find my bike, and the demo bike is stopped from its banner.
 */
@Composable
fun GarageScreen(
    paired: Boolean,
    link: LinkState,
    demoOn: Boolean,
    onOpenCockpit: () -> Unit,
    onDemoToggle: (Boolean) -> Unit,
    onOpenRide: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenYourBike: () -> Unit,
    onOpenTrips: () -> Unit,
    onOpenRecords: () -> Unit,
    onOpenFuel: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenLaunch: () -> Unit,
    onOpenFindBike: () -> Unit,
    onOpenCluster: () -> Unit,
    onOpenLearn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val db = remember { PitwallDb.get(context) }
    val every by remember { db.rides().finished() }.collectAsState(initial = emptyList())
    val bikes = rememberBikeScope()
    val last = remember(every, bikes) { every.firstOrNull { bikes.own(it.bikeId) } }
    val alerts by remember { db.garage().alerts() }.collectAsState(initial = emptyList())
    val spot = remember { db.garage().spots() }.collectAsState(initial = emptyList()).value.firstOrNull()
    val unread = alerts.count { it.atMs > settings.alertsSeenMs }
    val model by BikeRepository.model.collectAsState()
    val owned by remember { db.bikes().all() }.collectAsState(initial = emptyList())
    val bikeName = (owned.firstOrNull { it.id == settings.bikeId } ?: owned.lastOrNull())?.name ?: model.name
    val initial = remember { settings.riderName.trim().take(1).uppercase(Locale.UK).ifEmpty { "R" } }

    Column(
        modifier
            .fillMaxSize()
            .background(c.bg0)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.m)
            .testTag("garage"),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(paired, link)
            Spacer(Modifier.width(Space.xs))
            BasicText(
                bikeName,
                Modifier.weight(1f).semantics { heading() }.testTag("garage-bike-name"),
                style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = c.text1),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(Space.xs))
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2)
                    .clickable(onClickLabel = "Open alerts", onClick = onOpenAlerts)
                    .semantics { contentDescription = if (unread > 0) "Alerts, $unread new" else "Alerts" }
                    .testTag("garage-alerts"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.NotificationsNone, contentDescription = null, tint = c.text1, modifier = Modifier.size(20.dp))
                if (unread > 0) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 11.dp).size(9.dp).clip(CircleShape).background(c.warn).border(2.dp, c.bg2, CircleShape))
            }
            Spacer(Modifier.width(Space.xs))
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg3).border(1.5.dp, c.accent, CircleShape)
                    .clickable(onClickLabel = "Profile and settings", onClick = onOpenSettings)
                    .semantics { contentDescription = "Profile and settings" },
                contentAlignment = Alignment.Center,
            ) { BasicText(initial, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1)) }
        }
        if (model.support != ModelProfile.Support.VERIFIED) {
            Chip("${model.shortName} · ${if (model.support == ModelProfile.Support.UNTESTED) "Not tested yet" else "Needs a capture"}", c.warn, Modifier.testTag("garage-model-chip"))
            Spacer(Modifier.height(Space.xs))
        }

        Tank(model, onOpenFuel)
        Range()
        Spacer(Modifier.height(14.dp))
        Chips(onOpenHealth, onOpenYourBike)

        Spacer(Modifier.height(Space.s))
        RideStatus(paired, link, demoOn, onOpenCockpit)

        Spacer(Modifier.height(Space.s))
        Row(Modifier.fillMaxWidth()) {
            Tool(Icons.Outlined.Timer, "Launch", null, onOpenLaunch, Modifier.weight(1f).testTag("tool-launch"))
            Tool(Icons.Outlined.Route, "Trips", null, onOpenTrips, Modifier.weight(1f).testTag("tool-trips"))
            Tool(Icons.Outlined.EmojiEvents, "Records", null, onOpenRecords, Modifier.weight(1f).testTag("tool-records"))
            Tool(Icons.Outlined.PinDrop, "Find bike", spot?.let { Clock.time(it.atMs) }, onOpenFindBike, Modifier.weight(1f).testTag("tool-find-bike"))
        }

        val learned = remember(model.id) { settings.learn(model.id) }
        val teach = model.support != ModelProfile.Support.VERIFIED && !learned.complete
        if (teach || !model.clusterFeatures) {
            Spacer(Modifier.height(Space.s))
            GroupCard {
                if (teach) {
                    NavRow("Teach Twistgrip your bike", "Check what your ${model.shortName} sends", Icons.AutoMirrored.Outlined.FactCheck, "garage-learn", onOpenLearn, first = true, trailing = "${learned.total} CHECKS")
                }
                if (!model.clusterFeatures) {
                    NavRow("Cluster extras", "Off for this model", Icons.Outlined.ViewDay, "garage-cluster-off", onOpenCluster, first = !teach)
                }
            }
        }

        Spacer(Modifier.height(Space.s))
        if (last == null) {
            BasicText(
                "No rides yet. Rides record themselves once the bike moves.",
                Modifier.padding(vertical = Space.xs).testTag("garage-no-rides"),
                style = Pitwall.type.callout.copy(color = c.text3),
            )
        } else {
            Box(Modifier.testTag("garage-last-ride")) { RideRow(last, fresh = true, onClick = { onOpenRide(last.id) }) }
        }
        // While the demo runs, the banner above the tabs stops it; this row only starts it. It sits below the
        // one screen, so the bike's own numbers come first.
        if (!demoOn) {
            Spacer(Modifier.height(Space.s))
            DemoRow(onDemoToggle)
        }
        Spacer(Modifier.height(Space.xl + LocalBarClearance.current))   // room for the floating nav
    }
}

private val MAX_BIKE_HEIGHT = 156.dp

/** The top row's dot, with words for TalkBack: connected, connecting, parked, demo, or no bike yet. */
@Composable
private fun StatusDot(paired: Boolean, link: LinkState) {
    val c = Pitwall.colors
    val (words, color, lit) = when {
        Live.source == Source.Demo -> Triple("Demo bike, invented data", c.accent, true)
        link == LinkState.STREAMING -> Triple("Connected", c.ok, true)
        link == LinkState.CONNECTING -> Triple("Connecting", c.warn, true)
        paired -> Triple("Parked", c.text3, false)
        else -> Triple("No bike paired yet", c.text4, false)
    }
    Box(
        Modifier.size(8.dp).clip(CircleShape)
            .then(if (lit) Modifier.background(color) else Modifier.border(1.5.dp, color, CircleShape))
            .semantics { contentDescription = words }
            .testTag("garage-status"),
    )
}

/** Whether the numbers are last read at key-off rather than live. Read once per change, not per frame. */
@Composable
private fun rememberShowingLast() = remember { derivedStateOf { Live.showingLast() } }

/**
 * The bike in line art with a glass tank: the fuel shows as a level inside it. With no reading the tank is
 * dashed and empty; parked, the drawing dims and the level is the one read at key-off. Opens Fuel.
 */
@Composable
private fun Tank(model: ModelProfile, onOpenFuel: () -> Unit) {
    val c = Pitwall.colors
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val stale by rememberShowingLast()
    val known = fuel != Telemetry.UNKNOWN
    val low = fuel in 0..15
    val tone = if (low) c.warn else c.accent
    val level by animateFloatAsState(
        if (known) fuel.coerceIn(0, 100) / 100f else 0f,
        if (ReduceMotion.on()) snap() else tween(Motion.LONG, easing = Motion.Standard),
        label = "fuel",
    )
    val fairing = model.id == Models.RR_310.id
    val words = when {
        !known -> "Fuel tank, no reading yet"
        else -> "Fuel $fuel percent${if (low) ", low" else ""}, ${if (range == Telemetry.UNKNOWN) "range unknown" else "$range km range"}${if (stale) ", last read at key-off" else ""}"
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.xxs)
            .clip(Shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Open fuel", onClick = onOpenFuel)
            .semantics(mergeDescendants = true) { contentDescription = words }
            .testTag("garage-tank"),
    ) {
        // Capped in height so the last ride still clears the floating bar on a normal phone, even with the
        // demo banner showing; the drawing centres in the width it leaves.
        val k = minOf(maxWidth / BikeArt.W, MAX_BIKE_HEIGHT / BikeArt.H)
        val left = (maxWidth - k * BikeArt.W) / 2
        // The 3D bike where Filament can run, the line drawing while it loads and wherever it can't (Robolectric
        // included). The RR 310 keeps the drawing: the model is the naked RTR, and the drawing has its fairing.
        val context = LocalContext.current
        val reduce = ReduceMotion.on()
        val can3d by produceState(false, fairing) { value = !fairing && withContext(Dispatchers.Default) { Bike3d.available(context) } }
        var failed by remember { mutableStateOf(false) }
        var shown by remember { mutableStateOf(false) }
        val anchor = remember { mutableStateOf<Offset?>(null) }
        val ground = remember { mutableStateOf<Offset?>(null) }
        val in3d = can3d && !failed
        // Leaving the Garage, or the app going to the background, before the bike drew isn't a crash: clear the
        // start-up mark (see Bike3d). A native abort never gets this far, so a real crash still leaves it set.
        if (in3d) {
            val owner = LocalLifecycleOwner.current
            DisposableEffect(owner) {
                // Composed only while the app is in front, so the mark is set only when the 3D view really starts.
                Bike3d.starting(context)
                val stopped = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) Bike3d.settled(context) }
                owner.lifecycle.addObserver(stopped)
                onDispose { owner.lifecycle.removeObserver(stopped); Bike3d.settled(context) }
            }
        }
        val reveal by animateFloatAsState(if (in3d && shown) 1f else 0f, if (reduce) snap() else tween(Motion.MEDIUM), label = "bike-3d")
        // The stage, behind whichever bike is showing: the 3D one's projected ground once it has drawn, else the
        // drawing's floor line. Read in draw, so it never recomposes the Garage.
        Canvas(
            Modifier.fillMaxWidth().height(k * BikeArt.H)
                // Its own layer, so the fade at the edges (see drawStage) masks only the stage.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .testTag("garage-bike-stage"),
        ) {
            val u = k.toPx()
            val g = (if (in3d && shown) ground.value else null) ?: Offset(left.toPx() + u * BikeArt.W / 2, u * BikeArt.FLOOR_Y)
            drawStage(g, u * BikeArt.W, c.accent, c.text2, if (stale) 0.55f else 1f)
        }
        if (in3d) {
            Bike3dScene.View(
                level = { level }, known = known, tone = tone, stale = stale, reduceMotion = reduce, turnable = shown,
                onShown = { shown = true; Bike3d.settled(context) }, onFailed = { failed = true; Bike3d.failed(); Bike3d.settled(context) }, anchor = anchor, ground = ground,
                // Not faded in: a TextureView in a layer at alpha 0 may never be drawn, so never get its surface.
                // The scene is clear until the bike is in it, and the drawing on top fades out once it is.
                modifier = Modifier.fillMaxWidth().height(k * BikeArt.H).testTag("garage-bike-3d"),
            )
        }
        // Whether the label follows the 3D tank. Derived, so a turning bike doesn't recompose the Garage.
        val placed by remember { derivedStateOf { anchor.value != null } }
        val drawn = in3d && shown && placed
        if (reveal < 1f) Canvas(
            Modifier.padding(start = left).width(k * BikeArt.W).height(k * BikeArt.H)
                .graphicsLayer { alpha = 1f - reveal }.testTag("garage-bike-art"),
        ) {
            val s = size.width / BikeArt.W
            val alpha = if (stale) 0.55f else 1f
            with(BikeArt) { drawBike(Offset.Zero, size.width, alpha, withTank = false) }
            withTransform({ scale(s, s, Offset.Zero) }) {
                val tank = BikeArt.tank
                drawPath(tank, c.bg1, alpha = 0.6f * alpha)
                if (known) {
                    val y = BikeArt.TANK_BOTTOM - (BikeArt.TANK_BOTTOM - BikeArt.TANK_TOP) * level
                    clipPath(tank) {
                        drawRect(
                            Brush.verticalGradient(
                                0f to tone.copy(alpha = if (stale) 0.35f else 0.75f),
                                1f to tone.copy(alpha = if (stale) 0.12f else 0.28f),
                                startY = y, endY = BikeArt.TANK_BOTTOM + 2f,
                            ),
                            Offset(180f, y), androidx.compose.ui.geometry.Size(90f, BikeArt.TANK_BOTTOM + 2f - y),
                        )
                        val surface = Path().apply {
                            moveTo(180f, y); quadraticTo(200f, y - 2.2f, 220f, y); quadraticTo(240f, y + 2.2f, 262f, y)
                        }
                        drawPath(surface, tone, alpha = if (stale) 0.45f else 1f, style = Stroke(1.4f))
                    }
                }
                drawPath(tank, Brush.linearGradient(0f to c.text1.copy(alpha = 0.08f), 0.5f to Color.Transparent, start = Offset(186f, 48f), end = Offset(262f, 108f)))
                drawPath(
                    tank, if (known) c.text2 else c.text4,
                    style = Stroke(1.5f, join = StrokeJoin.Round, pathEffect = if (known) null else PathEffect.dashPathEffect(floatArrayOf(3f, 3f))),
                )
                drawPath(Path().apply { moveTo(200f, 64f); cubicTo(214f, 56f, 230f, 55f, 242f, 62f) }, c.text1, alpha = 0.18f, style = Stroke(1.2f, cap = StrokeCap.Round))
                if (known && !drawn) {
                    // The leader from the tank's top up to the percentage.
                    val f = BikeArt.FUEL
                    val lead = Path().apply { moveTo(f.x, f.y); lineTo(f.x + 12f, f.y - 18f); lineTo(f.x + 32f, f.y - 18f) }
                    drawPath(lead, tone, alpha = 0.55f * alpha, style = Stroke(1f / s * 1.dp.toPx()))
                }
            }
            if (fairing) with(BikeArt) { drawFairing(Offset.Zero, size.width, alpha) }
        }
        if (known && drawn) {
            // On the 3D bike the same leader starts at the tank's top wherever the bike has been turned to.
            Canvas(Modifier.matchParentSize()) {
                val a = anchor.value ?: return@Canvas
                val u = k.toPx()
                val lead = Path().apply { moveTo(a.x, a.y); lineTo(a.x + 12f * u, a.y - 18f * u); lineTo(a.x + 32f * u, a.y - 18f * u) }
                drawPath(lead, tone, alpha = 0.55f * (if (stale) 0.55f else 1f), style = Stroke(1.dp.toPx()))
            }
        }
        if (known) {
            val f = BikeArt.FUEL
            // Sits on the leader's end, sliding left when large text needs more room than is left beside it.
            val start = left + k * (f.x + 12f)
            Layout(
                content = {
                    BasicText(
                        "$fuel%" + if (low) " · low" else "",
                        Modifier.testTag("garage-tank-level"),
                        style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 22.sp, color = tone),
                        maxLines = 1,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = k * (f.y - 19f))
                    .graphicsLayer { this.alpha = if (stale) 0.7f else 1f },
            ) { measurables, constraints ->
                // Measured at its own height: on a small drawing with large text it may reach a little below the
                // leader's end rather than be cut.
                val p = measurables.first().measure(Constraints(maxWidth = constraints.maxWidth))
                val h = maxOf(constraints.minHeight, p.height)
                layout(constraints.maxWidth, h) {
                    // Read here, in placement, so a turning bike moves the label without recomposing anything.
                    val a = if (drawn) anchor.value else null
                    val x = if (a == null) start.roundToPx() else (a.x + 12f * k.toPx()).toInt()
                    val y = if (a == null) h - p.height else (a.y - 19f * k.toPx()).toInt() - p.height
                    p.place(minOf(x, constraints.maxWidth - p.width).coerceAtLeast(0), y.coerceAtLeast(0))
                }
            }
        }
    }
}

/** "210 km to empty" under the bike, "—" with no reading, and the key-off cue when the bike is off. */
@Composable
private fun Range() {
    val c = Pitwall.colors
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val stale by rememberShowingLast()
    val known = fuel != Telemetry.UNKNOWN
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = Space.xxs, end = Space.xxs).testTag("garage-range"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = if (known && !stale) c.accent else c.text3, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        BasicText(
            if (!known || range == Telemetry.UNKNOWN) "—" else "$range",
            style = Pitwall.type.numL.copy(color = if (stale) c.text2 else c.text1),
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            if (known) "km to empty" else "No fuel reading yet",
            Modifier.weight(1f, fill = false),
            style = Pitwall.type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, color = c.text2),
        )
    }
    if (stale) {
        val at = LastKnown.atMs.longValue
        val words = if (at > 0 && System.currentTimeMillis() - at < 24 * 3_600_000L) Clock.time(at) else LastKnown.ago()
        BasicText(
            "Last read at key-off" + (words?.let { ", $it" } ?: ""),
            Modifier.padding(horizontal = Space.xxs).testTag("garage-last-read"),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3),
        )
    }
}

/** Battery and engine open Health; the odometer opens Your bike. Each is an icon and its value, with the unit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(onOpenHealth: () -> Unit, onOpenYourBike: () -> Unit) {
    val c = Pitwall.colors
    val battery = Live.batteryOrLast()
    val stale by rememberShowingLast()
    val running by remember { derivedStateOf { Live.rpm.intValue > 0 } }
    val odoKm by remember { derivedStateOf { Live.odoOrLast().takeIf { it != Telemetry.UNKNOWN }?.let { it / 10 } } }
    val value = if (stale) c.text2 else c.text1
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        val batteryKnown = battery != Telemetry.UNKNOWN
        val batteryLow = batteryKnown && battery < 12
        GarageChip(
            Icons.Outlined.BatteryStd, if (!batteryKnown) c.text3 else if (batteryLow) c.warn else c.accent,
            when {
                !batteryKnown -> "Battery, no reading yet. Open bike health"
                else -> "Battery $battery volts, ${if (batteryLow) "low" else if (running) "charging" else "at key-off"}. Open bike health"
            },
            onOpenHealth, Modifier.testTag("chip-battery"),
        ) {
            ChipNumber(if (batteryKnown) "$battery" else "—", value)
            ChipUnit(if (batteryLow) "V · low" else "V", if (batteryLow) c.warn else c.text3)
        }
        val engine = engineState()
        GarageChip(
            engineIcon, if (engine == null) c.text3 else if (engine.ok) c.accent else c.warn,
            if (engine == null) "Engine, no reading yet. Open bike health" else "Engine ${engine.spoken}. Open bike health",
            onOpenHealth, Modifier.testTag("chip-engine"),
        ) {
            when {
                engine == null -> ChipNumber("—", value)
                engine.ok -> Icon(Icons.Outlined.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
                else -> BasicText(engine.word, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.warn), maxLines = 1)
            }
        }
        GarageChip(
            Icons.Outlined.Speed, c.text2,
            "Odometer ${odoKm?.let { String.format(Locale.US, "%,d", it) + " km" } ?: "no reading yet"}. Open your bike",
            onOpenYourBike, Modifier.weight(1f).testTag("chip-odometer"),
        ) {
            ChipNumber(odoKm?.let { String.format(Locale.US, "%,d", it) } ?: "—", value)
            ChipUnit("km", c.text3)
        }
    }
}

@Composable
private fun GarageChip(icon: ImageVector, tint: Color, words: String, onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(Shapes.pill)
            .background(Pitwall.colors.bg1)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = words }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        content()
    }
}

@Composable
private fun ChipNumber(text: String, color: Color) =
    BasicText(text, style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 24.sp, color = color), maxLines = 1)

@Composable
private fun ChipUnit(text: String, color: Color) =
    BasicText(text, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = color), maxLines = 1)

private class Engine(val ok: Boolean, val word: String, val spoken: String)

/** The engine's state from the cluster's lamp, temperature band and sensor flags; null before the bike says. */
@Composable
private fun engineState(): Engine? {
    val state by remember {
        derivedStateOf {
            val t = Live.engineTempC.intValue
            when {
                Live.mil.intValue != 0 -> Engine(false, "Check engine", "warning light on")
                t == Telemetry.UNKNOWN -> null
                t > 110 -> Engine(false, "Hot", "hot, let it cool")
                Live.sensorFaults.intValue > 0 -> Engine(false, "Sensor fault", "normal, with a sensor fault")
                else -> Engine(true, "", "normal, no faults")
            }
        }
    }
    return state
}

/** A block engine, side on, drawn on the 24 dp icon grid in outline like the Material icons beside it. */
private val engineIcon: ImageVector by lazy {
    ImageVector.Builder("Engine", 24.dp, 24.dp, 24f, 24f).addPath(
        PathParser().parsePathString("M4 10h3l2-3h6v3h2l2 2v5h-2l-2 2H9l-2-3H4z M2 12v4").toNodes(),
        fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
    ).build()
}

/** A tool: an icon in a 56 dp circle with its name under it, and a short fact under that when there is one. */
@Composable
private fun Tool(icon: ImageVector, label: String, note: String?, onClick: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    Column(
        modifier
            .clip(Shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Open $label", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = if (note != null) "$label, parked at $note" else label },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(Touch.cockpit).clip(CircleShape).background(c.bg1), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = c.text1, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        BasicText(label, Modifier.fillMaxWidth(), style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text2, textAlign = TextAlign.Center))
        note?.let {
            BasicText(it, Modifier.fillMaxWidth().testTag("tool-note"), style = Pitwall.type.callout.copy(fontSize = 11.sp, lineHeight = 14.sp, color = c.text3, textAlign = TextAlign.Center, fontFeatureSettings = "tnum"))
        }
    }
}

/**
 * The way into the cockpit, and what the link is doing. There is nothing to start: the app connects when the
 * bike turns on and records once it moves. Live states are lit ("Ready to ride", recording); the rest are quiet.
 */
@Composable
private fun RideStatus(paired: Boolean, link: LinkState, demoOn: Boolean, onOpenCockpit: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val recording by Recorder.recording.collectAsState()
    val riding = recording != null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(riding) { while (riding) { now = System.currentTimeMillis(); delay(1_000) } }
    val logging = remember(link, demoOn) { Settings(context).rideLogging }
    val title: String
    val sub: String?
    when {
        riding -> {
            val secs = ((now - Recorder.currentRideStartMs) / 1000).coerceAtLeast(0)
            val odo = Live.odoDeciKm.intValue; val startOdo = Recorder.currentRideStartOdo
            val km = if (odo != Telemetry.UNKNOWN && startOdo != Telemetry.UNKNOWN) " · ${km((odo - startOdo).coerceAtLeast(0) / 10.0)} ${Units.distUnit}" else ""
            title = if (recording == Source.Demo) "Recording the demo ride" else "Recording"
            sub = String.format(Locale.US, "%d:%02d", secs / 60, secs % 60) + km
        }
        demoOn || link == LinkState.STREAMING -> { title = "Ready to ride"; sub = if (logging) null else "Ride recording is off in Settings" }
        link == LinkState.CONNECTING -> { title = "Connecting"; sub = null }
        paired -> { title = "Waiting for the bike"; sub = "Turn the key to connect" }
        else -> { title = "No bike paired yet"; sub = null }
    }
    val live = riding || demoOn || link == LinkState.STREAMING
    val fg = if (live) c.onAccent else c.text1
    val dot = when {
        riding -> c.danger
        live -> c.onAccent
        link == LinkState.CONNECTING -> c.warn
        else -> c.text3
    }
    // The recording dot breathes; with reduced motion it stays still.
    val pulse = if (riding && !ReduceMotion.on()) {
        rememberInfiniteTransition(label = "rec").animateFloat(1f, 0.35f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "rec").value
    } else 1f
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(Shapes.pill)
            .background(if (live) c.accentFill else c.bg1)
            .border(1.dp, if (live) Color.Transparent else c.text1.copy(alpha = 0.08f), Shapes.pill)
            .clickable(role = Role.Button, onClickLabel = "Open the cockpit", onClick = onOpenCockpit)
            .semantics(mergeDescendants = true) { stateDescription = listOfNotNull(title, sub).joinToString(". ") }
            .padding(start = 22.dp, end = 20.dp, top = Space.xs, bottom = Space.xs)
            .testTag("ride-status"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(12.dp).graphicsLayer { alpha = pulse }.clip(CircleShape).background(dot))
        Spacer(Modifier.width(Space.s))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 22.sp, color = fg, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            sub?.let { BasicText(it, style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 15.sp, color = fg.copy(alpha = 0.72f), fontFeatureSettings = "tnum")) }
        }
        Spacer(Modifier.width(Space.xs))
        Icon(Icons.Outlined.Speed, contentDescription = null, tint = fg, modifier = Modifier.size(24.dp))
    }
}

/** Starts the demo bike. Its banner stops it. */
@Composable
private fun DemoRow(onToggle: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Touch.standard + 8.dp)
            .clip(Shapes.pill)
            .border(1.dp, c.bg3, Shapes.pill)
            .toggleable(value = false, role = Role.Switch, onValueChange = onToggle)
            .padding(horizontal = 20.dp, vertical = Space.xs)
            .testTag("demo-toggle"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText("Explore with a demo bike", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.width(Space.xs))
        Box(Modifier.size(40.dp, 24.dp).clip(Shapes.pill).background(c.bg3).padding(3.dp), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(c.text3))
        }
    }
}

/**
 * The stage the Garage's bike stands on, so it doesn't float on the bare background: a soft glow of the rider's
 * accent from above and behind, and a floor in perspective with turntable rings, centred on [ground] and faded
 * out before the card's edge. Still, so it costs nothing after it's drawn and needs nothing for Reduce Motion.
 */
private fun DrawScope.drawStage(ground: Offset, bikeWidth: Float, glow: Color, line: Color, alpha: Float) {
    drawRect(
        Brush.radialGradient(
            0f to glow.copy(alpha = 0.16f * alpha), 0.5f to glow.copy(alpha = 0.05f * alpha), 1f to Color.Transparent,
            center = Offset(ground.x, ground.y - bikeWidth * 0.36f), radius = bikeWidth * 0.72f,
        ),
    )
    // Seen from a little above, a circle on the floor is an ellipse this much flatter.
    val squash = 0.28f
    val rx = bikeWidth * 0.6f
    withTransform({ scale(1f, squash, ground) }) {
        drawCircle(
            Brush.radialGradient(0f to line.copy(alpha = 0.16f * alpha), 0.7f to line.copy(alpha = 0.05f * alpha), 1f to Color.Transparent, center = ground, radius = rx),
            radius = rx, center = ground,
        )
    }
    val stroke = Stroke(1.dp.toPx())
    for ((r, a) in listOf(0.5f to 0.22f, 0.75f to 0.14f, 0.98f to 0.07f)) {
        val w = rx * r
        drawOval(line, Offset(ground.x - w, ground.y - w * squash), Size(2 * w, 2 * w * squash), alpha = a * alpha, style = stroke)
    }
    // Everything fades out before the edges, so the stage has no outline of its own and the card's corner and
    // bottom never cut it off hard.
    drawRect(
        Brush.horizontalGradient(0f to Color.Transparent, 0.18f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
        blendMode = BlendMode.DstIn,
    )
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, 0.15f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent),
        blendMode = BlendMode.DstIn,
    )
}
