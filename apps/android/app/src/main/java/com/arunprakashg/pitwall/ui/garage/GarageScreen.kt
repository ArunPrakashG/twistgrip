package com.arunprakashg.pitwall.ui.garage

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import kotlinx.coroutines.delay
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.rides.Recorder
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.EmojiEvents
import com.arunprakashg.pitwall.data.Trips
import androidx.compose.material.icons.outlined.PriorityHigh
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.ViewDay
import androidx.compose.runtime.collectAsState
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.ServicePlan
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.ui.findbike.distance
import com.arunprakashg.pitwall.ui.findbike.distanceText
import com.arunprakashg.pitwall.ui.findbike.lastKnown
import com.arunprakashg.pitwall.ui.findbike.walkMinutes
import com.arunprakashg.pitwall.ui.logbook.RideRow
import com.arunprakashg.pitwall.ui.logbook.km
import com.arunprakashg.pitwall.data.Units
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GarageScreen(
    paired: Boolean,
    link: LinkState,
    demoOn: Boolean,
    onOpenCockpit: () -> Unit,
    onDemoToggle: (Boolean) -> Unit,
    onOpenLogbook: () -> Unit,
    onOpenRide: (Long) -> Unit,
    onOpenSettings: () -> Unit,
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
    val ridesFlow = remember { PitwallDb.get(context).rides().finished() }
    val every by ridesFlow.collectAsState(initial = emptyList())
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { every.filter { bikes.own(it.bikeId) } }
    val price = rememberFuelPrice()
    val alertsFlow = remember { PitwallDb.get(context).garage().alerts() }
    val alerts by alertsFlow.collectAsState(initial = emptyList())
    val spotsFlow = remember { PitwallDb.get(context).garage().spots() }
    val spot = spotsFlow.collectAsState(initial = emptyList()).value.firstOrNull()
    val unread = alerts.count { it.atMs > settings.alertsSeenMs }
    val model by BikeRepository.model.collectAsState()
    val name = remember { settings.riderName.trim().substringBefore(' ').lowercase().replaceFirstChar { it.titlecase(Locale.UK) } }

    Column(
        modifier
            .fillMaxSize()
            .background(c.bg0)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .testTag("garage"),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            DataLabel(Clock.format("EEE d MMM · ${Clock.hm}", System.currentTimeMillis()))
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2)
                    .clickable(onClickLabel = "Open alerts", onClick = onOpenAlerts)
                    .semantics { contentDescription = if (unread > 0) "Alerts, $unread new" else "Alerts" }
                    .testTag("garage-alerts"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.NotificationsNone, contentDescription = null, tint = c.text1, modifier = Modifier.size(22.dp))
                if (unread > 0) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).size(9.dp).clip(CircleShape).background(c.warn).border(2.dp, c.bg2, CircleShape))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(Touch.standard).clip(CircleShape).background(c.bg3).border(1.5.dp, c.accent, CircleShape)
                    .clickable(onClickLabel = "Profile and settings", onClick = onOpenSettings)
                    .semantics { contentDescription = "Profile and settings" },
                contentAlignment = Alignment.Center,
            ) { BasicText(name.take(1).ifEmpty { "R" }, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1)) }
        }
        Spacer(Modifier.height(Space.xs))
        BasicText(
            greeting() + if (name.isNotEmpty()) ", $name" else "",
            Modifier.semantics { heading() },
            style = Pitwall.type.heading.copy(color = c.text1),
        )
        Spacer(Modifier.height(Space.xs))
        StatusLine(paired, link, spot?.atMs ?: 0L, settings.linkEndMs)
        if (model.support != ModelProfile.Support.VERIFIED) {
            Spacer(Modifier.height(Space.xs))
            Chip("${model.shortName} · ${if (model.support == ModelProfile.Support.UNTESTED) "Not tested yet" else "Needs a capture"}", c.warn, Modifier.testTag("garage-model-chip"))
        }

        Hero(model, rides, onOpenHealth, onOpenFuel)

        RideStatus(paired, link, demoOn, onOpenCockpit)
        Spacer(Modifier.height(8.dp))
        // Live data is a debug tool (Settings, debug builds) and the cluster link lives in Settings.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val best = settings.launchBestMs("0-60")
            val running = Trips.list.count { it.running }
            Tile(Icons.Outlined.Timer, "Launch timer", if (best > 0) String.format(Locale.US, "BEST %.1fS", best / 1000.0) else "NO RUNS", onOpenLaunch, Modifier.weight(1f).testTag("tile-launch"))
            Tile(Icons.Outlined.Route, "Trips", if (running > 0) "$running RUNNING" else "AUTOMATIC", onOpenTrips, Modifier.weight(1f).testTag("tile-trips"))
            Tile(Icons.Outlined.EmojiEvents, "Records", "BESTS", onOpenRecords, Modifier.weight(1f).testTag("tile-records"))
        }
        // While the demo runs, the banner above the tabs stops it; this row only starts it.
        if (!demoOn) {
            Spacer(Modifier.height(8.dp))
            DemoRow(demoOn, onDemoToggle)
        }
        if (model.support != ModelProfile.Support.VERIFIED || !model.clusterFeatures) {
            Spacer(Modifier.height(8.dp))
            GroupCard {
                if (model.support != ModelProfile.Support.VERIFIED) {
                    val learned = remember(model.id) { settings.learn(model.id) }
                    NavRow("Teach Twistgrip your bike", "Check what your ${model.shortName} sends", Icons.Outlined.FactCheck, "garage-learn", onOpenLearn, first = true, trailing = "${learned.total} CHECKS")
                }
                if (!model.clusterFeatures) {
                    NavRow("Cluster extras", "Off for this model", Icons.Outlined.ViewDay, "garage-cluster-off", onOpenCluster, first = model.support == ModelProfile.Support.VERIFIED)
                }
            }
        }

        Spacer(Modifier.height(Space.m))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FuelCard(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Open fuel", onClick = onOpenFuel).testTag("fuel-card"))
            HealthCard(Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Open bike health", onClick = onOpenHealth).testTag("health-card"))
        }

        Spacer(Modifier.height(Space.m))
        WeekCard(rides, price)

        Spacer(Modifier.height(Space.m))
        ParkedCard(spot, onOpenFindBike)

        Spacer(Modifier.height(Space.l))
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText("Recent rides", Modifier.semantics { heading() }, style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.height(44.dp).clip(Shapes.pill).clickable(onClick = onOpenLogbook).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("Logbook", style = Pitwall.type.callout.copy(color = c.text2))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text2)
            }
        }
        if (rides.isEmpty()) {
            BasicText(
                "No rides yet. Rides record themselves once the bike moves.",
                Modifier.padding(vertical = Space.s),
                style = Pitwall.type.callout.copy(color = c.text3),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val kmpl = remember(rides) { FuelCost.longRunKmpl(rides) }
            rides.take(3).forEachIndexed { i, r -> RideRow(r, fresh = i == 0, onClick = { onOpenRide(r.id) }, costRs = FuelCost.rupees(r, kmpl, price)) }
        }
        Spacer(Modifier.height(24.dp + LocalBarClearance.current))   // room for the floating nav
    }
}

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    in 17..22 -> "Good evening"
    else -> "Up late"
}

@Composable
private fun StatusLine(paired: Boolean, link: LinkState, spotMs: Long, linkEndMs: Long) {
    val c = Pitwall.colors
    val since = maxOf(spotMs, linkEndMs)
    val (text, dot) = when {
        Live.source == Source.Demo -> "Demo bike running · invented data" to c.accent
        link == LinkState.STREAMING -> "Connected · streaming" to c.ok
        link == LinkState.CONNECTING -> "Connecting to the bike" to c.warn
        paired && since > 0 -> "Parked for ${agoWords(since)} · synced at ${hhmm(since)}" to c.text3
        paired -> "Parked · waiting for the bike" to c.text3
        else -> "No bike paired yet" to c.text4
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("garage-status")) {
        Box(Modifier.size(8.dp).clip(CircleShape).border(1.5.dp, dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        BasicText(text, style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text2))
    }
}

private fun hhmm(ms: Long) = Clock.time(ms)

/** "41 min", "3 h", "2 days". */
private fun agoWords(ms: Long): String {
    val min = ((System.currentTimeMillis() - ms) / 60_000).coerceAtLeast(0)
    return when {
        min < 60 -> "$min min"
        min < 48 * 60 -> "${min / 60} h"
        else -> "${min / 1440} days"
    }
}

/** Lamp, light cone, the outlined 310 and the bike, with four callouts tied to the parts they describe. */
@Composable
private fun Hero(model: ModelProfile, rides: List<Ride>, onOpenHealth: () -> Unit, onOpenFuel: () -> Unit) {
    val c = Pitwall.colors
    val lamp = c.text1
    val battery = Live.batteryOrLast()
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val odo = Live.odoOrLast()
    val lastRead = if (Live.showingLast()) com.arunprakashg.pitwall.live.LastKnown.ago() else null
    val running = Live.rpm.intValue > 0
    val fuelTone = if (fuel in 0..15) c.warn else c.accent
    val today = remember(rides) {
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        rides.filter { it.startMs >= start }.sumOf { it.distanceKm }
    }
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(900)) }
    Box(Modifier.fillMaxWidth().height(384.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2
            drawRoundRect(c.bg2, Offset(cx - 32.dp.toPx(), 4.dp.toPx()), Size(64.dp.toPx(), 6.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            drawLine(lamp, Offset(cx - 28.dp.toPx(), 7.dp.toPx()), Offset(cx + 28.dp.toPx(), 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
            val floor = 122.dp.toPx() + BikeArt.H * size.width / BikeArt.W
            val cone = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx - 0.09f * size.width, 8.dp.toPx()); lineTo(cx + 0.09f * size.width, 8.dp.toPx())
                lineTo(size.width, floor); lineTo(0f, floor); close()
            }
            drawPath(cone, Brush.verticalGradient(0f to lamp.copy(alpha = 0.075f), 0.72f to lamp.copy(alpha = 0.02f), 1f to Color.Transparent))
            drawOval(
                Brush.radialGradient(listOf(lamp.copy(alpha = 0.075f), Color.Transparent), Offset(cx, floor - 10.dp.toPx()), size.width / 2),
                Offset(0f, floor - 34.dp.toPx()), Size(size.width, 48.dp.toPx()),
            )
        }
        BasicText(
            Regex("\\d+").find(model.shortName)?.value ?: model.shortName.uppercase(),
            Modifier.align(Alignment.TopCenter).padding(top = 116.dp).fillMaxWidth(),
            style = Pitwall.type.titleL.copy(
                fontSize = 150.sp, lineHeight = 150.sp, letterSpacing = (-0.02).em, textAlign = TextAlign.Center,
                color = c.text1.copy(alpha = 0.06f), drawStyle = Stroke(1.5f),
            ),
        )
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Your ${BikeRepository.model.value.shortName}" }) {
            val top = 122.dp.toPx()
            val k = size.width / BikeArt.W
            with(BikeArt) { drawBike(Offset(0f, top), size.width, shown.value, withFairing = model.id == Models.RR_310.id) }
            val dash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()))
            val lead = c.text4
            fun at(o: Offset) = Offset(o.x * k, top + o.y * k)
            val chipBottom = 133.dp.toPx()
            val chipTop = 336.dp.toPx()
            listOf(
                Triple(at(BikeArt.BATTERY), chipBottom, c.accent),
                Triple(at(BikeArt.FUEL), chipBottom, fuelTone),
                Triple(at(BikeArt.ENGINE), chipTop, c.accent),
            ).forEach { (dot, y, tone) ->
                drawLine(lead, Offset(dot.x, y), dot, 1.dp.toPx(), pathEffect = dash, alpha = shown.value)
                drawCircle(c.bg0, 7.dp.toPx(), dot, alpha = shown.value)
                drawCircle(tone, 4.dp.toPx(), dot, alpha = shown.value)
            }
        }
        Callout(
            "BATTERY", if (battery == Telemetry.UNKNOWN) "--" else "$battery V",
            if (battery == Telemetry.UNKNOWN) null else if (running) "charging" else "at key-off",
            Modifier.align(Alignment.TopStart).padding(top = 85.dp).width(136.dp), onOpenHealth,
        )
        Callout(
            if (fuel in 0..15) "FUEL · LOW" else "FUEL",
            if (fuel == Telemetry.UNKNOWN) "--" else "$fuel% · ${fmt(range)} km", null,
            Modifier.align(Alignment.TopEnd).padding(top = 85.dp).width(152.dp), onOpenFuel,
            labelColor = if (fuel in 0..15) c.warn else c.text3,
        )
        Column(Modifier.align(Alignment.TopStart).padding(top = 336.dp).height(48.dp), verticalArrangement = Arrangement.Center) {
            Row {
                DataLabel("ODOMETER")
                lastRead?.let { Spacer(Modifier.width(8.dp)); DataLabel("LAST READ ${it.uppercase()}") }
                if (today > 0) { Spacer(Modifier.width(8.dp)); DataLabel(String.format(Locale.US, "+%.1f TODAY", today), color = c.accent) }
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                BasicText(
                    if (odo == Telemetry.UNKNOWN) "--" else String.format(Locale.US, "%,.1f", odo / 10.0),
                    style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1, fontFeatureSettings = "tnum"),
                )
                BasicText(" km", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
            }
        }
        val (engine, engineNote) = engineWords()
        Callout("ENGINE", engine, engineNote, Modifier.align(Alignment.TopEnd).padding(top = 336.dp).width(164.dp), onOpenHealth)
    }
    Spacer(Modifier.height(20.dp))
}

private fun fmt(v: Int) = if (v == Telemetry.UNKNOWN) "--" else v.toString()

/** "Normal · no faults". The temperature itself stays on Health, since its offset is unconfirmed. */
private fun engineWords(): Pair<String, String?> {
    val t = Live.engineTempC.intValue
    val faults = Live.sensorFaults.intValue
    return when {
        Live.mil.intValue != 0 -> "Check" to "· engine light"
        t == Telemetry.UNKNOWN -> "--" to null
        t > 110 -> "Hot" to "· let it cool"
        faults > 0 -> "Normal" to "· sensor fault"
        else -> "Normal" to "· no faults"
    }
}

@Composable
private fun Callout(label: String, value: String, note: String?, modifier: Modifier, onClick: () -> Unit, labelColor: Color = Pitwall.colors.text3) {
    val c = Pitwall.colors
    Column(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(c.bg1)
            .border(1.dp, c.text1.copy(alpha = 0.1f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        DataLabel(label, color = labelColor)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1, fontFeatureSettings = "tnum"), maxLines = 1)
            note?.let { BasicText(" $it", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = 1) }
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, title: String, sub: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Column(
        modifier.height(84.dp).clip(RoundedCornerShape(16.dp)).background(c.bg1)
            .border(1.dp, c.text1.copy(alpha = 0.06f), RoundedCornerShape(16.dp))
            .clickable(onClickLabel = "Open $title", onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = c.text1, modifier = Modifier.size(20.dp))
        Spacer(Modifier.weight(1f))
        BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, lineHeight = 16.sp, color = c.text1), maxLines = 1)
        BasicText(sub.uppercase(Locale.UK), style = Pitwall.type.label.copy(fontSize = 10.sp, letterSpacing = 0.06.em, color = c.text3), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * What the bike link is doing. There is nothing to start: the app connects when the bike turns on and records
 * once it moves. Live states (connected, recording) are lit; the rest are quiet. A tap opens the cockpit.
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
    val sub: String
    when {
        riding -> {
            val secs = ((now - Recorder.currentRideStartMs) / 1000).coerceAtLeast(0)
            val odo = Live.odoDeciKm.intValue; val startOdo = Recorder.currentRideStartOdo
            val km = if (odo != Telemetry.UNKNOWN && startOdo != Telemetry.UNKNOWN) " · ${km((odo - startOdo).coerceAtLeast(0) / 10.0)} ${Units.distUnit}" else ""
            title = if (recording == Source.Demo) "Recording the demo ride" else "Recording"
            sub = String.format(Locale.US, "%d:%02d", secs / 60, secs % 60) + km
        }
        demoOn -> { title = "Demo bike on"; sub = if (logging) "Records once it pulls away" else "Ride recording is off in Settings" }
        link == LinkState.STREAMING -> { title = "Connected"; sub = if (logging) "Records once you ride off" else "Ride recording is off in Settings" }
        link == LinkState.CONNECTING -> { title = "Connecting"; sub = "Found the bike, linking up" }
        paired -> { title = "Waiting for the bike"; sub = "Turn the key. Twistgrip connects on its own" }
        else -> { title = "No bike paired"; sub = "Pair one in Settings, or try the demo below" }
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
            .height(Touch.cockpit)
            .clip(Shapes.pill)
            .background(if (live) c.accentFill else c.bg1)
            .border(1.dp, if (live) Color.Transparent else c.text1.copy(alpha = 0.08f), Shapes.pill)
            .clickable(role = Role.Button, onClickLabel = "Open the cockpit", onClick = onOpenCockpit)
            .semantics(mergeDescendants = true) { stateDescription = "$title. $sub" }
            .padding(start = 12.dp, end = 20.dp)
            .testTag("ride-status"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(if (live) c.onAccent.copy(alpha = 0.12f) else c.bg3), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).graphicsLayer { alpha = pulse }.clip(CircleShape).background(dot))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(lineHeight = 19.sp, color = fg))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 15.sp, color = fg.copy(alpha = 0.72f), fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.Speed, contentDescription = null, tint = fg.copy(alpha = 0.8f), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = fg)
    }
}

@Composable
private fun DemoRow(demoOn: Boolean, onToggle: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier
            .fillMaxWidth()
            .height(Touch.standard + 8.dp)
            .clip(Shapes.pill)
            .border(1.dp, c.bg3, Shapes.pill)
            .toggleable(value = demoOn, role = Role.Switch, onValueChange = onToggle)
            .padding(horizontal = 20.dp)
            .testTag("demo-toggle"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            if (demoOn) "Stop the demo bike" else "Explore with a demo bike",
            Modifier.weight(1f),
            style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1),
        )
        Box(
            Modifier.size(40.dp, 24.dp).clip(Shapes.pill).background(if (demoOn) c.accentFill else c.bg3).padding(3.dp),
            contentAlignment = if (demoOn) Alignment.CenterEnd else Alignment.CenterStart,
        ) { Box(Modifier.size(18.dp).clip(CircleShape).background(if (demoOn) c.onAccent else c.text3)) }
    }
}

@Composable
private fun FuelCard(modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val fuel = Live.fuelOrLast()
    val range = Live.rangeOrLast()
    val low = fuel in 0..15
    val ring = if (low) c.warn else c.accent
    Column(
        modifier.height(176.dp).clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(14.dp)
            .semantics(mergeDescendants = true) { contentDescription = if (fuel < 0) "Fuel unknown" else "Fuel $fuel percent, ${fmt(range)} km range" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CardHead("FUEL")
        Spacer(Modifier.height(4.dp))
        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 6.dp.toPx()
                val inset = Offset(sw / 2, sw / 2)
                val sz = Size(size.width - sw, size.height - sw)
                drawArc(c.bg3, 0f, 360f, false, inset, sz, style = Stroke(sw))
                if (fuel > 0) drawArc(ring, -90f, 3.6f * fuel, false, inset, sz, style = Stroke(sw, cap = StrokeCap.Round))
            }
            BasicText(if (fuel < 0) "--" else "$fuel%", style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1))
        }
        Spacer(Modifier.height(8.dp))
        BasicText("${fmt(range)} km range", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        BasicText(if (low) "Refuel soon" else "Range from the cluster", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = if (low) c.warn else c.text3))
    }
}

@Composable
private fun HealthCard(modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val battery = Live.batteryOrLast()
    val temp = Live.engineTempC.intValue
    val service = Live.serviceOrLast()
    val context = LocalContext.current
    val plan = remember(ServicePlan.changes.intValue) { ServicePlan.of(Settings(context)) }
    val mil = Live.mil.intValue != 0
    val batteryLow = battery != Telemetry.UNKNOWN && battery < 12
    val known = battery != Telemetry.UNKNOWN || temp != Telemetry.UNKNOWN
    val good = known && !mil && !batteryLow && (temp == Telemetry.UNKNOWN || temp <= 110)
    Column(modifier.height(176.dp).clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(14.dp)) {
        CardHead(if (Live.showingLast()) "HEALTH · LAST READ" else "HEALTH")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(if (!known) c.bg3 else if (good) c.accentFill else c.warn), contentAlignment = Alignment.Center) {
                if (known) Icon(if (good) Icons.Outlined.Check else Icons.Outlined.PriorityHigh, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(8.dp))
            BasicText(
                when { !known -> "No data yet"; good -> "All good"; else -> "Needs a look" },
                style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, lineHeight = 24.sp, color = c.text1),
            )
        }
        Spacer(Modifier.height(10.dp))
        HealthRow("Battery", if (battery == Telemetry.UNKNOWN) "--" else "$battery V")
        HealthRow("Engine", engineWords().first)
        HealthRow("Service", serviceText(service, plan, Live.odoOrLast()))
    }
}

/** "in 1,128 km" once a service is logged; otherwise the cluster's flag. */
private fun serviceText(flag: Int, plan: ServicePlan?, odoDeci: Int): String {
    if (flag != Telemetry.UNKNOWN && flag != 0) return "Due"
    if (plan != null && odoDeci != Telemetry.UNKNOWN) {
        val toGo = plan.toGoKm(odoDeci / 10.0)
        return if (toGo <= 0) "Due" else String.format(Locale.US, "in %,.0f km", toGo)
    }
    return when (flag) { Telemetry.UNKNOWN -> "--"; else -> "Not due" }
}

@Composable
private fun CardHead(label: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        DataLabel(label, Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = Pitwall.colors.text3, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun HealthRow(label: String, value: String) {
    val c = Pitwall.colors
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
    Row(Modifier.fillMaxWidth().height(29.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        BasicText(value, style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1))
    }
}

/** Distance per day for the last 7 days, from the ride logs. */
@Composable
private fun WeekCard(rides: List<Ride>, price: FuelPrice) {
    val c = Pitwall.colors
    val days = remember(rides) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val today = cal.timeInMillis
        val day = 24 * 3600 * 1000L
        (6 downTo 0).map { back ->
            val start = today - back * day
            val km = rides.filter { it.startMs in start until start + day }.sumOf { it.distanceKm }
            val label = SimpleDateFormat("EEEEE", Locale.UK).format(Date(start))
            label to km
        }
    }
    val total = days.sumOf { it.second }
    val count = rides.count { it.startMs >= System.currentTimeMillis() - 7 * 24 * 3600 * 1000L }
    val max = days.maxOf { it.second }.coerceAtLeast(1.0)
    val week = rides.filter { it.startMs >= System.currentTimeMillis() - 7 * 24 * 3600 * 1000L }
    val minutes = week.sumOf { it.durationS } / 60
    val kmpl = EconomyText.ofRides(week)
    val cost = FuelCost.rupees(week, rides, price)
    val range = remember { SimpleDateFormat("d MMM", Locale.UK).let { f -> "${f.format(Date(System.currentTimeMillis() - 6 * 24 * 3600 * 1000L))} – ${f.format(Date())}" } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("Last 7 days", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
            DataLabel(range.uppercase(Locale.UK))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(String.format(Locale.US, "%.1f", total), style = Pitwall.type.numM.copy(fontSize = 36.sp, lineHeight = 36.sp, color = c.text1))
            BasicText(" km", style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text2))
        }
        BasicText(
            listOfNotNull(
                "$count ${if (count == 1) "ride" else "rides"}",
                if (minutes > 0) (if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min") else null,
                kmpl?.let { EconomyText.text(it) },
                cost?.let { CostText.rs(it) },
            ).joinToString(" · "),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().height(80.dp), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, (d, km) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val h = if (km > 0) (4 + (km / max * 52)).dp else 3.dp
                    Box(Modifier.width(26.dp).height(h).clip(RoundedCornerShape(6.dp)).background(if (km > 0) c.accent else c.bg3))
                    Spacer(Modifier.height(6.dp))
                    DataLabel(d, color = if (i == 6) c.text2 else c.text3)
                }
            }
        }
    }
}

/** Where the bike was left, from the GPS fix at key-off. Opens Find my bike. */
@Composable
private fun ParkedCard(spot: ParkingSpot?, onClick: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val metres = remember(spot) { spot?.let { s -> lastKnown(context)?.let { distance(it.latitude, it.longitude, s.lat, s.lon) } } }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)
            .clickable(onClickLabel = "Find my bike", onClick = onClick).padding(14.dp)
            .testTag("parked-card"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            DataLabel("LAST PARKED")
            Spacer(Modifier.height(6.dp))
            BasicText(
                when { spot == null -> "Not saved yet"; metres != null -> distanceText(metres); else -> "Parked at ${hhmm(spot.atMs)}" },
                style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, lineHeight = 24.sp, color = c.text1),
            )
            Spacer(Modifier.height(4.dp))
            BasicText(
                when {
                    spot == null -> "Saved when you switch off after a ride"
                    metres != null -> "Saved at ${hhmm(spot.atMs)} at key-off · ${walkMinutes(metres)} min walk"
                    else -> "Saved at ${hhmm(spot.atMs)} at key-off"
                },
                style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3),
            )
        }
        Spacer(Modifier.width(12.dp))
        // A stand-in street grid with the pin; the real map is on Find my bike.
        Canvas(Modifier.size(96.dp, 72.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2)) {
            val road = c.text1.copy(alpha = 0.08f)
            drawLine(road, Offset(0f, size.height * 0.62f), Offset(size.width, size.height * 0.38f), 7.dp.toPx())
            drawLine(road, Offset(size.width * 0.3f, 0f), Offset(size.width * 0.46f, size.height), 5.dp.toPx())
            drawLine(road, Offset(size.width * 0.78f, 0f), Offset(size.width * 0.7f, size.height), 3.dp.toPx())
            val pin = Offset(size.width * 0.56f, size.height * 0.48f)
            drawCircle((if (spot == null) c.text3 else c.accent).copy(alpha = 0.18f), 14.dp.toPx(), pin)
            drawCircle(c.bg0, 7.dp.toPx(), pin)
            drawCircle(if (spot == null) c.text3 else c.accent, 4.5.dp.toPx(), pin)
        }
    }
}
