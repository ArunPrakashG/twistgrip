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
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PinDrop
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.bike3d.BikeGl
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.ui.common.barsTone
import com.arunprakashg.pitwall.ui.common.barsText
import com.arunprakashg.pitwall.ui.common.LOW_BARS
import com.arunprakashg.pitwall.ui.common.FuelBars
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Charge
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.live.Tyre
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.alerts.RainHeadsUp
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Status
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rememberAlerts
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberSpots
import com.arunprakashg.pitwall.ui.logbook.RideRow
import com.arunprakashg.pitwall.ui.logbook.km
import kotlinx.coroutines.delay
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
    onAddBike: () -> Unit,
    onBikeChanged: () -> Unit,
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
    onOpenCamera: () -> Unit = {},
    onOpenLook: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val db = remember { PitwallDb.get(context) }
    val every = rememberLast(Reads.RIDES) { db.rides().finished() }
    val bikes = rememberBikeScope()
    // Until the rides and the bike are both read, the last-ride slot holds its space instead of saying "no rides".
    val loaded = every != null && bikes != null
    val last = remember(every, bikes) { bikes?.let { b -> every?.firstOrNull { b.own(it.bikeId) } } }
    val rideBikes = remember(every) { every.orEmpty().associate { it.id to it.bikeId } }
    val allAlerts = rememberAlerts(bikes)
    val alerts = remember(allAlerts, bikes, rideBikes) { bikes?.let { b -> allAlerts.orEmpty().filter { b.keeps(it, rideBikes) } }.orEmpty() }
    val allSpots = rememberSpots(bikes)
    val spot = remember(allSpots, bikes, rideBikes) { bikes?.let { b -> allSpots.orEmpty().firstOrNull { b.keeps(it, rideBikes) } } }
    val unread = alerts.count { it.atMs > settings.alertsSeenMs }
    val model by BikeRepository.model.collectAsState()
    val owned = rememberLast(Reads.BIKES) { db.bikes().all() }
    // A forgotten bike's name goes with it: with no bike paired, the model picked is all there is to say.
    // Blank for the moment before the bikes are read, rather than the model's name flicking to the bike's.
    val bikeName = if (owned == null || bikes == null) "" else owned.firstOrNull { it.id == bikes.active }?.name ?: model.name
    // Without it nothing here can go live, whatever the key does. Allowed again, watch for the bike as opening the app does.
    val nearby = rememberAccess(Access.Nearby) { Pairing.refreshObserving(context) }
    val unreachable = paired && !nearby.allowed
    // The bikes to switch between, as Your bike lists them: a forgotten one isn't there until it is paired again.
    val switchable = owned.orEmpty().filter { it.paired || it.address == null }
    val several = switchable.size > 1
    var switching by rememberSaveable { mutableStateOf(false) }
    if (switching) BikeSwitcher(switchable, Bikes.active.longValue, link, onAddBike, onBikeChanged) { switching = false }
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
            StatusDot(paired, link, unreachable)
            Spacer(Modifier.width(Space.xs))
            Row(Modifier.weight(1f)) {
                Row(
                    Modifier.heightIn(min = Touch.standard).clip(Shapes.pill)
                        .clickable(role = Role.Button, onClickLabel = if (several) "Switch bike" else "Open your bike") { if (several) switching = true else onOpenYourBike() }
                        .padding(end = Space.xs).testTag("garage-bike"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        bikeName,
                        Modifier.weight(1f, fill = false).semantics { heading() }.testTag("garage-bike-name"),
                        style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = c.text1),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (several) {
                        Spacer(Modifier.width(Space.xxs))
                        Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = c.text2, modifier = Modifier.size(20.dp).testTag("garage-bike-more"))
                    }
                }
            }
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
        SwitchedStrip()
        com.arunprakashg.pitwall.ui.UpdateStrip()
        RainHeadsUp()
        if (model.support != ModelProfile.Support.VERIFIED) {
            Chip("${model.shortName} · ${if (model.support == ModelProfile.Support.UNTESTED) "Not tested yet" else "Needs a capture"}", c.warn, Modifier.testTag("garage-model-chip"))
            Spacer(Modifier.height(Space.xs))
        }

        val scooter = rememberScooter()
        if (scooter != null) {
            Scooter(onOpenFuel, scooter)
            Bars(scooter)
        } else {
            // The 3D model is of the RTR 310; the others keep their drawings.
            val in3d = model.id == Models.RTR_310.id && BikeGl.supported(context)
            if (in3d) Tank3d(tankReading(), onOpenFuel, onOpenHealth) else Tank(model, onOpenFuel, onOpenHealth)
            Range(onOpenLook.takeIf { in3d })
        }
        Spacer(Modifier.height(14.dp))
        Chips(onOpenHealth, onOpenYourBike)

        Spacer(Modifier.height(Space.s))
        RideStatus(paired, link, demoOn, unreachable, nearby::ask, onOpenCockpit)
        CameraRow(onOpenCamera)

        Spacer(Modifier.height(Space.s))
        Row(Modifier.fillMaxWidth()) {
            Tool(Icons.Outlined.Timer, "Launch", null, onOpenLaunch, Modifier.weight(1f).testTag("tool-launch"))
            Tool(Icons.Outlined.Route, "Trips", null, onOpenTrips, Modifier.weight(1f).testTag("tool-trips"))
            Tool(Icons.Outlined.EmojiEvents, "Records", null, onOpenRecords, Modifier.weight(1f).testTag("tool-records"))
            Tool(Icons.Outlined.PinDrop, "Find bike", spot?.let { Clock.day(it.atMs)?.replaceFirstChar(Char::uppercase) ?: Clock.time(it.atMs) }, onOpenFindBike, Modifier.weight(1f).testTag("tool-find-bike"), spot?.let { "parked ${Clock.at(it.atMs)}" })
        }

        val learned = remember(model.id, Bikes.active.longValue) { settings.learn(model.id) }
        val teach = model.support != ModelProfile.Support.VERIFIED && !model.sendsBars && !learned.complete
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
        if (!loaded) {
            LoadingBlock(68.dp, Modifier.padding(bottom = 6.dp))
        } else if (last == null) {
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
private fun StatusDot(paired: Boolean, link: LinkState, unreachable: Boolean) {
    val c = Pitwall.colors
    val (words, color, lit) = when {
        Live.source == Source.Demo -> Triple("Demo bike, invented data", c.accent, true)
        link == LinkState.STREAMING -> Triple("Connected", c.ok, true)
        link == LinkState.CONNECTING -> Triple("Connecting", c.warn, true)
        unreachable -> Triple("Nearby devices not allowed", c.warn, true)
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

/** The fuel is older than this connection: the bike is on its stand, and the gauge reads high there. */
@Composable
private fun rememberBeforeStand() = remember { derivedStateOf { Live.fuelFromBeforeStand() } }

/** The fuel now, or the last one read, and what TalkBack says of it. */
@Composable
private fun tankReading(): TankReading {
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val keyOff by rememberShowingLast()
    val beforeStand by rememberBeforeStand()
    val words = when {
        fuel == Telemetry.UNKNOWN -> "Fuel tank, no reading yet"
        else -> "Fuel $fuel percent${if (fuel in 0..15) ", low" else ""}, ${if (range == Telemetry.UNKNOWN) "range unknown" else "${Units.distText(range, " ")} range"}${if (keyOff) ", last read at key-off" else if (beforeStand) ", last read upright" else ""}"
    }
    return TankReading(fuel, keyOff || beforeStand, words)
}

/**
 * The bike in line art with a glass tank: the fuel shows as a level inside it. With no reading the tank is
 * dashed and empty; parked, the drawing dims and the level is the one read at key-off. Opens Fuel. Beside each wheel
 * is its tyre's pressure, on a bike that sends one; those open Bike health.
 */
@Composable
private fun Tank(model: ModelProfile, onOpenFuel: () -> Unit, onOpenHealth: () -> Unit) {
    val c = Pitwall.colors
    val reading = tankReading()
    val fuel = reading.fuel
    val stale = reading.stale
    val known = reading.known
    val low = reading.low
    val words = reading.words
    val tone = if (low) c.warn else c.accent
    val level by animateFloatAsState(
        if (known) fuel.coerceIn(0, 100) / 100f else 0f,
        if (ReduceMotion.on()) snap() else tween(Motion.LONG, easing = Motion.Standard),
        label = "fuel",
    )
    val fairing = model.id == Models.RR_310.id
    WithTyres(onOpenHealth) {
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
            val k = bikeScale(maxWidth)
            val left = (maxWidth - k * BikeArt.W) / 2
            // The stage: a soft glow and floor rings under the bike, on its own layer so the fade at its edges (see
            // drawStage) masks only the stage.
            Canvas(
                Modifier.fillMaxWidth().height(k * BikeArt.H)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .testTag("garage-bike-stage"),
            ) {
                val u = k.toPx()
                drawStage(Offset(left.toPx() + u * BikeArt.W / 2, u * BikeArt.FLOOR_Y), u * BikeArt.W, c.accent, c.text2, if (stale) 0.55f else 1f)
            }
            Canvas(Modifier.padding(start = left).width(k * BikeArt.W).height(k * BikeArt.H).graphicsLayer { alpha = if (stale) 0.55f else 1f }) {
                val s = size.width / BikeArt.W
                with(BikeArt) { drawBikeAround(Offset.Zero, size.width, c.accent) {
                    val tank = BikeArt.tank
                    val l = BikeArt.TANK_LEFT
                    val r = BikeArt.TANK_RIGHT
                    drawPath(tank, c.bg1, alpha = 0.6f)
                    if (known) {
                        val y = BikeArt.TANK_BOTTOM - (BikeArt.TANK_BOTTOM - BikeArt.TANK_TOP) * level
                        clipPath(tank) {
                            drawRect(
                                Brush.verticalGradient(
                                    0f to tone.copy(alpha = 0.75f),
                                    1f to tone.copy(alpha = 0.28f),
                                    startY = y, endY = BikeArt.TANK_BOTTOM + 2f,
                                ),
                                Offset(l, y), androidx.compose.ui.geometry.Size(r - l, BikeArt.H - y),   // the clip keeps it in the tank
                            )
                            val w = r - l
                            val surface = Path().apply {
                                moveTo(l, y); quadraticTo(l + w * 0.25f, y - 2.2f, l + w * 0.5f, y); quadraticTo(l + w * 0.75f, y + 2.2f, r, y)
                            }
                            drawPath(surface, tone, style = Stroke(1.4f))
                        }
                    }
                    drawPath(tank, Brush.linearGradient(0f to c.text1.copy(alpha = 0.08f), 0.5f to Color.Transparent, start = Offset(l, BikeArt.TANK_TOP), end = Offset(r, BikeArt.TANK_BOTTOM)))
                    drawPath(
                        tank, if (known) c.text2 else c.text4,
                        style = Stroke(1.5f, join = StrokeJoin.Round, pathEffect = if (known) null else PathEffect.dashPathEffect(floatArrayOf(3f, 3f))),
                    )
                    if (known) {
                        // The leader from the tank's top up to the percentage, to the left, clear of the bars.
                        val f = BikeArt.FUEL
                        val lead = Path().apply { moveTo(f.x, f.y); lineTo(f.x - 12f, f.y - 18f); lineTo(f.x - 32f, f.y - 18f) }
                        drawPath(lead, tone, alpha = 0.55f, style = Stroke(1f / s * 1.dp.toPx()))
                    }
                } }
                if (fairing) with(BikeArt) { drawFairing(Offset.Zero, size.width, c.accent) }
            }
            if (known) {
                val f = BikeArt.FUEL
                // Ends where the leader turns and grows to the left, over the seat, when it is long or the text is large.
                val end = left + k * (f.x - 12f)
                Layout(
                    content = {
                        BasicText(
                            reading.label,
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
                    val x = (end.roundToPx() - p.width).coerceAtLeast(0)
                    val h = maxOf(constraints.minHeight, p.height)
                    layout(constraints.maxWidth, h) { p.place(x, h - p.height) }
                }
            }
        }
    }
}

/** A scooter in the bike's place. Its fuel is bars, so there is no level to draw in it: they are under it. Opens Fuel. */
@Composable
private fun Scooter(onOpenFuel: () -> Unit, scooter: ModelProfile) {
    val c = Pitwall.colors
    val bars = Live.barsOrLast()
    val keyOff by rememberShowingLast()
    val words = if (bars == Telemetry.UNKNOWN) "Fuel, no reading yet" else "Fuel, ${barsText(bars, scooter.fuelBars)}${if (bars <= LOW_BARS) ", low" else ""}${if (keyOff) ", last read at key-off" else ""}"
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(top = Space.xxs).clip(Shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Open fuel", onClick = onOpenFuel)
            .semantics(mergeDescendants = true) { contentDescription = words }
            .testTag("garage-tank"),
    ) {
        val k = bikeScale(maxWidth)
        val left = (maxWidth - k * BikeArt.W) / 2
        Canvas(Modifier.fillMaxWidth().height(k * BikeArt.H).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            val u = k.toPx()
            drawStage(Offset(left.toPx() + u * BikeArt.W / 2, u * BikeArt.FLOOR_Y), u * BikeArt.W, c.accent, c.text2, if (keyOff) 0.55f else 1f)
        }
        Canvas(Modifier.padding(start = left).width(k * BikeArt.W).height(k * BikeArt.H).graphicsLayer { alpha = if (keyOff) 0.55f else 1f }) {
            with(BikeArt) { drawScooter(Offset.Zero, size.width, c.accent) }
        }
    }
}

/** A scooter's fuel in the bars it sends, in the place of the range. */
@Composable
private fun Bars(scooter: ModelProfile) {
    val c = Pitwall.colors
    val bars = Live.barsOrLast()
    val keyOff by rememberShowingLast()
    val known = bars != Telemetry.UNKNOWN
    Column(Modifier.fillMaxWidth().padding(top = 6.dp, start = Space.xxs, end = Space.xxs).testTag("garage-bars")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = if (known && !keyOff) barsTone(bars, c.accent, c.warn) else c.text3, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
            BasicText(if (known) "$bars" else "—", style = Pitwall.type.numL.copy(color = if (keyOff) c.text2 else barsTone(bars, c.text1, c.warn)), maxLines = 1)
            Spacer(Modifier.width(6.dp))
            BasicText(
                if (known) "of ${scooter.fuelBars} bars of fuel" else "No fuel reading yet",
                Modifier.weight(1f, fill = false), style = Pitwall.type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, color = c.text2),
            )
        }
        Spacer(Modifier.height(6.dp))
        FuelBars(bars, scooter.fuelBars, Modifier.graphicsLayer { alpha = if (keyOff) 0.55f else 1f }, height = 8.dp)
    }
    if (keyOff) { Spacer(Modifier.height(6.dp)); KeyOffNote() }
}

/** The drawing's size and place in the width it is given: capped in height, centred. */
private fun bikeScale(width: Dp) = minOf(width / BikeArt.W, MAX_BIKE_HEIGHT / BikeArt.H)

/**
 * [bike] with each tyre's pressure outside its wheel, on the floor's line. Where the text is too wide for the space
 * there, on a narrow phone or at a large text size, both go in a row under the wheels.
 */
@Composable
private fun WithTyres(onOpenHealth: () -> Unit, bike: @Composable () -> Unit) {
    val rear = Tyre.of(rear = true)
    val front = Tyre.of(rear = false)
    val context = LocalContext.current
    val alertPsi = Settings(context).tyreLowPsi
    Layout(
        content = {
            bike()
            if (rear != null) TyreLabel("Rear", rear, alertPsi, onOpenHealth, Modifier.layoutId("rear"))
            if (front != null) TyreLabel("Front", front, alertPsi, onOpenHealth, Modifier.layoutId("front"))
        },
    ) { measurables, constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth / 2)
        val labels = measurables.drop(1).map { it.layoutId to it.measure(loose) }
        val drawn = measurables.first().measure(constraints.copy(minHeight = 0))
        val w = constraints.maxWidth
        val k = bikeScale(w.toDp())
        val left = (w.toDp() - k * BikeArt.W) / 2
        val floor = (Space.xxs + k * BikeArt.FLOOR_Y).roundToPx()
        val gap = 4.dp.roundToPx()
        val room = (left + k * BikeArt.REAR_LEFT).roundToPx() - gap
        val beside = labels.all { it.second.width <= room }
        val under = if (beside || labels.isEmpty()) 0 else labels.maxOf { it.second.height } + gap
        layout(w, drawn.height + under) {
            drawn.place(0, 0)
            labels.forEach { (id, p) ->
                val isRear = id == "rear"
                val centre = (left + k * (if (isRear) BikeArt.REAR_X else BikeArt.FRONT_X)).roundToPx()
                val x = if (beside) (if (isRear) room - p.width else w - room) else (centre - p.width / 2).coerceIn(0, w - p.width)
                p.place(x, if (beside) floor - p.height else drawn.height + gap)
            }
        }
    }
}

/** "REAR", "33 psi", and a word when it's low or older than what is live around it. */
@Composable
internal fun TyreLabel(name: String, t: Tyre, alertPsi: Int, onOpen: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val low = t.low(alertPsi)
    val said = "$name tyre ${t.psi} psi${if (low) ", low" else ""}${if (t.live) "" else ", last read ${Clock.at(t.atMs)}"}"
    Column(
        modifier.heightIn(min = Touch.standard).clip(Shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Open bike health", onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = said }
            .testTag("garage-tyre-${name.lowercase(Locale.UK)}")
            .graphicsLayer { alpha = if (t.live) 1f else 0.7f }
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        DataLabel(name, color = c.text3)
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText("${t.psi}", style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 22.sp, color = if (low) c.warn else if (t.live) c.text1 else c.text2), maxLines = 1)
            BasicText("\u00A0psi", Modifier.padding(bottom = 2.dp), style = Pitwall.type.callout.copy(fontSize = 11.sp, lineHeight = 14.sp, color = c.text3), maxLines = 1)
        }
        if (low) DataLabel("Low", color = c.warn)
        else if (!t.live && Live.source == Source.Bike) DataLabel("Earlier", color = c.text3)
    }
}

/**
 * "210 km to empty" under the bike, "—" with no reading, and the key-off cue when the bike is off. [onOpenLook] puts the
 * button that paints the bike at its end.
 */
@Composable
private fun Range(onOpenLook: (() -> Unit)?) {
    val c = Pitwall.colors
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val keyOff by rememberShowingLast()
    val beforeStand by rememberBeforeStand()
    val stale = keyOff || beforeStand
    val known = fuel != Telemetry.UNKNOWN
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, start = Space.xxs, end = Space.xxs).testTag("garage-range"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = if (known && !stale) c.accent else c.text3, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(6.dp))
        BasicText(
            if (!known || range == Telemetry.UNKNOWN) "—" else "${Units.dist(range)}",
            style = Pitwall.type.numL.copy(color = if (stale) c.text2 else c.text1),
            maxLines = 1,
        )
        Spacer(Modifier.width(6.dp))
        BasicText(
            if (known) "${Units.distUnit} to empty" else "No fuel reading yet",
            Modifier.weight(1f, fill = false),
            style = Pitwall.type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, color = c.text2),
        )
        if (onOpenLook != null) {
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.padding(start = Space.xs).size(Touch.standard).clip(CircleShape).background(c.bg2)
                    .clickable(role = Role.Button, onClick = onOpenLook)
                    .semantics { contentDescription = "Your bike's look" }
                    .testTag("garage-look"),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Palette, contentDescription = null, tint = c.text1, modifier = Modifier.size(22.dp)) }
        }
    }
    if (keyOff) {
        KeyOffNote()
    } else if (beforeStand) {
        BasicText(
            "On the side stand. Last upright reading",
            Modifier.padding(horizontal = Space.xxs).testTag("garage-last-read"),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3),
        )
    }
}

/** When the reading above was taken. */
@Composable
private fun KeyOffNote() {
    val c = Pitwall.colors
    val at = LastKnown.atMs.longValue
    val words = if (at > 0 && System.currentTimeMillis() - at < 24 * 3_600_000L) Clock.time(at) else LastKnown.ago()
    BasicText(
        "Last read at key-off" + (words?.let { ", $it" } ?: ""),
        Modifier.padding(horizontal = Space.xxs).testTag("garage-last-read"),
        style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3),
    )
}

/** Battery and engine open Health; the odometer opens Your bike. Each is an icon and its value, with the unit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(onOpenHealth: () -> Unit, onOpenYourBike: () -> Unit) {
    val c = Pitwall.colors
    val battery = Live.batteryOrLast()
    val stale by rememberShowingLast()
    val odoKm by remember { derivedStateOf { Live.odoOrLast().takeIf { it != Telemetry.UNKNOWN }?.let { it / 10 } } }
    val value = if (stale) c.text2 else c.text1
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        val batteryKnown = battery != Telemetry.UNKNOWN
        // With no bike connected the reading is from key-off, so it is judged at rest.
        val charge = if (Live.charge != Charge.Unknown) Live.charge else Charge.of(battery, 0)
        val (says, tone) = when (charge) {
            Charge.Low -> "low" to c.warn
            Charge.NotCharging -> "not charging" to c.danger
            Charge.Charging -> "charging" to c.accent
            Charge.Running -> "engine running" to c.accent
            else -> "at key-off" to c.accent
        }
        val bad = charge == Charge.Low || charge == Charge.NotCharging
        GarageChip(
            Icons.Outlined.BatteryStd, if (!batteryKnown) c.text3 else tone,
            when {
                !batteryKnown -> "Battery, no reading yet. Open bike health"
                else -> "Battery $battery volts, $says. Open bike health"
            },
            onOpenHealth, Modifier.testTag("chip-battery"),
        ) {
            ChipNumber(if (batteryKnown) "$battery" else "—", value)
            ChipUnit(if (bad) "V · $says" else "V", if (bad) tone else c.text3)
        }
        val engine = engineState()
        // A scooter sends neither its engine light nor its temperature.
        if (rememberScooter() == null) GarageChip(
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
            "Odometer ${odoKm?.let { Units.distText(it, " ") } ?: "no reading yet"}. Open your bike",
            onOpenYourBike, Modifier.weight(1f).testTag("chip-odometer"),
        ) {
            ChipNumber(odoKm?.let { String.format(Locale.US, "%,d", Units.dist(it)) } ?: "—", value)
            ChipUnit(Units.distUnit, c.text3)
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
                Live.mil.intValue == 1 -> Engine(false, "Check engine", "warning light on")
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
private fun Tool(icon: ImageVector, label: String, note: String?, onClick: () -> Unit, modifier: Modifier, spoken: String? = null) {
    val c = Pitwall.colors
    Column(
        modifier
            .clip(Shapes.card)
            .clickable(role = Role.Button, onClickLabel = "Open $label", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = listOfNotNull(label, spoken).joinToString(", ") },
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
 * With Nearby devices refused it can't connect at all, so it says that and a tap asks for it.
 */
@Composable
private fun RideStatus(paired: Boolean, link: LinkState, demoOn: Boolean, unreachable: Boolean, onAllow: () -> Unit, onOpenCockpit: () -> Unit) {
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
        unreachable -> { title = "Can't reach the bike"; sub = "Tap to allow Nearby devices" }
        link == LinkState.CONNECTING -> { title = "Connecting"; sub = null }
        paired -> { title = "Waiting for the bike"; sub = "Turn the key to connect" }
        else -> { title = "No bike paired yet"; sub = null }
    }
    val live = riding || demoOn || link == LinkState.STREAMING
    val blocked = unreachable && !live
    val fg = if (live) c.onAccent else c.text1
    val dot = when {
        riding -> c.danger
        live -> c.onAccent
        blocked || link == LinkState.CONNECTING -> c.warn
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
            .clickable(role = Role.Button, onClickLabel = if (blocked) "Allow Nearby devices" else "Open the cockpit", onClick = if (blocked) onAllow else onOpenCockpit)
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
        Icon(if (blocked) Icons.Outlined.Bluetooth else Icons.Outlined.Speed, contentDescription = null, tint = fg, modifier = Modifier.size(24.dp))
    }
}

/**
 * The action camera, while it's connected or connecting, or lost during a ride: its state, battery and video
 * left. Hidden the rest of the time, so the Garage stays one screen. Opens the camera page.
 */
@Composable
private fun CameraRow(onOpen: () -> Unit) {
    val context = LocalContext.current
    val state by com.arunprakashg.pitwall.cameras.ActionCamera.state.collectAsState()
    val recording by Recorder.recording.collectAsState()
    val s = state
    val lost = s is com.arunprakashg.pitwall.cameras.CameraState.Failed && recording == Source.Bike
    if (s is com.arunprakashg.pitwall.cameras.CameraState.Idle || (s is com.arunprakashg.pitwall.cameras.CameraState.Failed && !lost)) return
    val name = remember(s) { com.arunprakashg.pitwall.cameras.CameraSettings(context).let { it.name ?: it.kind?.label } } ?: "Action camera"
    val (words, status) = when (s) {
        is com.arunprakashg.pitwall.cameras.CameraState.Ready -> {
            val st = s.status
            listOfNotNull(
                when { st.tooHot -> "Too hot"; st.recording -> "Recording"; else -> "Connected" },
                st.batteryPct?.let { "$it% battery" },
                st.freeMinutes?.let { "${com.arunprakashg.pitwall.ui.videoLeft(it)} left" },
            ).joinToString(" · ") to if (st.tooHot) Status.NeedsYou else Status.On
        }
        is com.arunprakashg.pitwall.cameras.CameraState.Allow -> "Allow this phone on the camera" to Status.NeedsYou
        is com.arunprakashg.pitwall.cameras.CameraState.Connecting -> "Connecting" to Status.Off
        else -> "Lost during the ride" to Status.NeedsYou
    }
    Spacer(Modifier.height(Space.s))
    GroupCard(Modifier.testTag("garage-camera")) {
        NavRow(name, words, Icons.Outlined.Videocam, "garage-camera-row", onOpen, first = true, status = status)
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
