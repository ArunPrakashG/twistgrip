package com.arunprakashg.pitwall.ui.live

import com.arunprakashg.pitwall.data.Units
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.Link
import com.arunprakashg.pitwall.designsystem.component.LinkStatus
import com.arunprakashg.pitwall.designsystem.component.MetricTile
import com.arunprakashg.pitwall.designsystem.component.Tone
import com.arunprakashg.pitwall.live.Charge
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.ThisRide
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.barsText
import com.arunprakashg.pitwall.ui.common.gearText
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.ui.common.scooterMode
import com.arunprakashg.pitwall.ui.common.voltsText
import kotlinx.coroutines.delay
import java.util.Locale

private const val RPM_MAX = 12_000
private const val RPM_RED = 10_000

/** Every value the bike streams, decoded, as it arrives. Reads [Live], so the demo bike fills it too. */
@Composable
fun LiveDataScreen(onBack: () -> Unit, onOpenInspector: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val link by BikeRepository.link.collectAsStateWithLifecycle()
    val state by BikeRepository.state.collectAsStateWithLifecycle()
    val demo = Live.source == Source.Demo
    val bike = Live.source == Source.Bike
    val price = rememberFuelPrice()
    // Ticks once a second so "updated 4 s ago" and staleness stay honest between frames.
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1_000); now.longValue = System.currentTimeMillis() } }
    val stale = Live.staleSeconds(now.longValue)

    DetailScaffold(
        "Live data", "live-data", onBack, modifier,
        trailing = {
            when {
                demo -> Chip("DEMO", c.accent)
                else -> LinkStatus(
                    when (link) {
                        LinkState.STREAMING -> Link.Connected
                        LinkState.CONNECTING -> Link.Connecting
                        LinkState.WAITING_FOR_BIKE, LinkState.DISCONNECTED -> Link.Searching
                        LinkState.NOT_PAIRED -> Link.Off
                    },
                )
            }
        },
    ) {
        val scooter = rememberScooter()
        Hero(stale, gears = scooter == null)

        SectionHeader("RIDER INPUTS")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Off is a reading too: nothing lights or reads off until the bike has sent its switches.
            val said = Live.sideStand.intValue != Telemetry.UNKNOWN
            Lamp("Brake", if (said) Live.brake.intValue == 1 else null, c.danger, Modifier.weight(1f))
            Lamp("Side stand", if (said) Live.sideStand.intValue == 1 else null, c.warn, Modifier.weight(1f))
            Lamp("Kill switch", if (bike) state.killSwitchOff else if (said) false else null, c.danger, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Throttle", if (Live.source != Source.None) Live.throttle.intValue.text() else "--", Modifier.weight(1f), unit = "%")
            MetricTile("Ride mode", if (scooter != null) scooterMode(Live.rideMode.intValue) else Live.rideMode.intValue.known()?.let { "$it" } ?: "--", Modifier.weight(1f))
        }

        SectionHeader("ENGINE AND ELECTRICS")
        val temp = Live.engineTempC.intValue.known()
        val volts = Live.batteryV.intValue.known()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Engine", temp?.let { "$it" } ?: "--", Modifier.weight(1f), unit = "°C", tone = if (temp != null && temp > 110) Tone.Warn else Tone.Coolant)
            MetricTile("Battery", if (scooter != null) voltsText(Live.batteryDeciV.intValue) else volts?.let { "$it" } ?: "--", Modifier.weight(1f), unit = "V", tone = if (Live.charge == Charge.Low || Live.charge == Charge.NotCharging) Tone.Warn else Tone.Normal)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Lamp("Engine light", Live.mil.intValue.known()?.let { it == 1 }, c.warn, Modifier.weight(1f))
            Lamp("Sensor fault", Live.sensorFaults.intValue.known()?.let { it != 0 }, c.warn, Modifier.weight(1f))
        }

        SectionHeader("FUEL AND TRIP")
        GroupCard {
            // What the bike says now, so on the stand it says so: every other page keeps the upright reading.
            val onStand = if (Live.sideStand.intValue == 1) " on the stand" else ""
            if (scooter != null) Fact("Fuel", Live.fuelBars.intValue.known()?.let { barsText(it, scooter.fuelBars) }, first = true)
            else Fact("Fuel", Live.fuelPct.intValue.known()?.let { "$it %$onStand" }, first = true)
            if (scooter == null) Fact("Range", Live.rangeKm.intValue.known()?.let { "${Units.dist(it)} ${Units.distUnit}$onStand" })
            val avg = Live.avgKmpl.intValue.known()?.takeIf { it > 0 }
            val tripEco = Live.tripKmpl.intValue.known()?.takeIf { it > 0 }
            val tripKm = state.tripKm?.takeIf { bike }
            Fact("Average economy", avg?.let { "${EconomyText.value(it)} ${EconomyText.unit} · ${CostText.perKm(price.perLitre / it)}" })
            Fact("Trip economy", tripEco?.let { "${EconomyText.value(it)} ${EconomyText.unit}" })
            val flow = Live.fuelFlowMlH.intValue.known()?.takeIf { Live.source != Source.None }
            Fact("Fuel burn (estimate)", flow?.let { String.format(Locale.UK, "%.1f L/h", it / 1000.0) })
            Fact("Instant economy (estimate)", flow?.takeIf { it > 0 && Live.speed.intValue >= 5 }?.let { "${EconomyText.value(Live.speed.intValue * 1000.0 / it)} ${EconomyText.unit}" })
            Fact("Fuel used this ride (estimate)", ThisRide.usedMl()?.takeIf { flow != null }?.let { String.format(Locale.UK, "%.2f L", it / 1000.0) })
            Fact("Trip", tripKm?.let { String.format(Locale.UK, "%.1f ${Units.distUnit}", Units.dist(it)) })
            Fact("Trip fuel cost", if (tripKm != null && tripEco != null) CostText.about(tripKm / tripEco * price.perLitre) else null)
            Fact("Trip time", state.tripTime?.takeIf { bike })
            Fact("Odometer", Live.odoDeciKm.intValue.known()?.let { String.format(Locale.UK, "%,.1f ${Units.distUnit}", Units.dist(it / 10.0)) })
            Fact("Top speed this ride", ThisRide.topKmh()?.takeIf { it > 0 }?.let { "${Units.speed(it)} ${Units.speedUnit}" })
        }

        if (scooter == null) {
            SectionHeader("TYRES")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tyre("Front", Live.tpmsFrontPsi.intValue.known(), Live.tpmsFrontTempC.intValue.known(), Modifier.weight(1f))
                Tyre("Rear", Live.tpmsRearPsi.intValue.known(), Live.tpmsRearTempC.intValue.known(), Modifier.weight(1f))
            }
        }

        SectionHeader("UNDER THE HOOD")
        GroupCard {
            NavRow("Frame inspector", "Every frame to and from the bike, byte by byte", Icons.Outlined.DataObject, "live-inspector", onOpenInspector, first = true)
        }
        when {
            demo -> Note("Demo bike: every value here is invented.")
            Live.source == Source.None -> Note("Turn the key and the values fill in as the bike sends them.")
        }
    }
}

/** Speed, gear and revs: the numbers that move fastest, with the stream's freshness under them. */
@Composable
private fun Hero(stale: Int?, gears: Boolean) {
    val c = Pitwall.colors
    val live = Live.source != Source.None && Live.lastFrameMs.longValue != 0L
    val speed = Units.speed(Live.speed.intValue)
    val rpm = Live.rpm.intValue
    val gear = Live.gear.intValue
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(20.dp).testTag("live-hero")) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                DataLabel("SPEED")
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(if (live) "$speed" else "--", style = Pitwall.type.numL.copy(fontSize = 64.sp, lineHeight = 64.sp, color = c.text1))
                    Spacer(Modifier.width(6.dp))
                    BasicText(Units.speedUnit, Modifier.padding(bottom = 10.dp), style = Pitwall.type.label.copy(color = c.text2))
                }
            }
            if (gears) Column(horizontalAlignment = Alignment.End) {
                DataLabel("GEAR")
                BasicText(if (live) gearText(gear) else "--", style = Pitwall.type.numL.copy(fontSize = 48.sp, lineHeight = 52.sp, color = c.accent))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            DataLabel("RPM")
            Spacer(Modifier.weight(1f))
            BasicText(if (live) String.format(Locale.UK, "%,d", rpm) else "--", style = Pitwall.type.numM.copy(color = if (rpm >= RPM_RED) c.danger else c.text1))
        }
        Spacer(Modifier.height(8.dp))
        val track = c.bg3
        val fill = c.accentFill
        val red = c.danger
        Canvas(Modifier.fillMaxWidth().height(10.dp).semantics { contentDescription = "Revs $rpm of $RPM_MAX" }) {
            val r = CornerRadius(size.height / 2)
            val redX = size.width * RPM_RED / RPM_MAX
            drawRoundRect(track, cornerRadius = r)
            drawRoundRect(red.copy(alpha = 0.25f), topLeft = Offset(redX, 0f), size = Size(size.width - redX, size.height), cornerRadius = r)
            val w = size.width * rpm.coerceIn(0, RPM_MAX) / RPM_MAX
            if (w > 0f) drawRoundRect(if (rpm >= RPM_RED) red else fill, size = Size(w, size.height), cornerRadius = r)
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Indicator(left = true, on = Live.indicator.intValue == 2 || Live.indicator.intValue == 3)
            Spacer(Modifier.width(8.dp))
            Indicator(left = false, on = Live.indicator.intValue == 1 || Live.indicator.intValue == 3)
            Spacer(Modifier.weight(1f))
            DataLabel(
                when {
                    !live -> "NO DATA YET"
                    stale != null -> "LAST FRAME ${stale} S AGO"
                    else -> "LIVE"
                },
                color = if (live && stale == null) c.ok else c.text3,
            )
        }
    }
}

@Composable
private fun Indicator(left: Boolean, on: Boolean) {
    val c = Pitwall.colors
    Box(
        Modifier.clip(Shapes.pill).background(if (on) c.ok.copy(alpha = 0.18f) else c.bg2).padding(horizontal = 12.dp, vertical = 6.dp)
            .semantics { contentDescription = "${if (left) "Left" else "Right"} indicator ${if (on) "on" else "off"}" },
    ) {
        BasicText(if (left) "◀" else "▶", style = Pitwall.type.label.copy(fontSize = 12.sp, color = if (on) c.ok else c.text4))
    }
}

/** A switch or warning light: dim when off, lit in its colour when on, a dash when the bike hasn't said. */
@Composable
private fun Lamp(label: String, state: Boolean?, color: Color, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val on = state == true
    Row(
        modifier.clip(Shapes.card).background(if (on) color.copy(alpha = 0.14f) else c.bg2)
            .border(1.dp, if (on) color.copy(alpha = 0.5f) else Color.Transparent, Shapes.card)
            .padding(horizontal = 12.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label ${when (state) { null -> "unknown"; true -> "on"; false -> "off" }}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state == null) Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(8.dp, 1.5.dp).background(c.text4)) }
        else Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) color else c.text4))
        Spacer(Modifier.width(8.dp))
        BasicText(label, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = if (on) c.text1 else c.text3), maxLines = 1)
    }
}

@Composable
private fun Tyre(label: String, psi: Int?, tempC: Int?, modifier: Modifier = Modifier) {
    MetricTile(label, psi?.let { "$it" } ?: "--", modifier, unit = if (psi != null) "psi${tempC?.let { " · $it °C" } ?: ""}" else "no reading")
}

@Composable
private fun Fact(label: String, value: String?, first: Boolean = false) {
    val c = Pitwall.colors
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.bg2))
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.body.copy(color = c.text2))
        BasicText(value ?: "--", style = Pitwall.type.bodyStrong.copy(color = if (value == null) c.text4 else c.text1))
    }
}

private fun Int.known(): Int? = takeIf { it != Telemetry.UNKNOWN }
private fun Int.text(): String = known()?.toString() ?: "--"
