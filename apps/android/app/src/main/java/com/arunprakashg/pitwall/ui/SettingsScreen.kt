package com.arunprakashg.pitwall.ui

import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MusicNote
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.surfaces.Surfaces
import com.arunprakashg.pitwall.ui.common.ModelPicker
import androidx.compose.material.icons.outlined.TwoWheeler
import com.arunprakashg.pitwall.data.BikeRepository
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.FuelPrice
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Flare
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RegularRoutes
import com.arunprakashg.pitwall.rides.RidePlaces
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessRow
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.IconTile
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.firstrun.Segments
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.EconomyUnit
import com.arunprakashg.pitwall.ui.insights.RideSumsStore
import com.arunprakashg.pitwall.ui.logbook.RideFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

internal const val UNDO_MS = 5_000L

@Composable
fun SettingsScreen(
    bikeName: String?,
    bikeAddress: String?,
    link: LinkState,
    theme: CockpitTheme,
    onPair: () -> Unit,
    onOpenYourBike: () -> Unit,
    onOpenCallsMusic: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenExperimental: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onOpenFuelPrices: () -> Unit,
    onOpenLeftOutRoutes: () -> Unit,
    onOpenPersonalize: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val paired = bikeAddress != null
    val model by BikeRepository.model.collectAsState()

    var autoConnect by remember { mutableStateOf(settings.autoConnect) }
    var fastConnect by remember { mutableStateOf(settings.fastConnect) }
    // Allowed while the bike may already be on: watch for it again, which links to it as opening the app does.
    val nearby = rememberAccess(Access.Nearby) { Pairing.refreshObserving(context) }
    // Same Nearby devices group as the connect permission, so this is normally granted without a prompt.
    val nearbyScan = rememberAccess(Access.NearbyScan) { com.arunprakashg.pitwall.ble.FastScan.arm(context) }
    var recordRides by remember { mutableStateOf(settings.rideLogging) }
    var gpsLogging by remember { mutableStateOf(settings.gpsLogging) }
    var joinStop by remember { mutableStateOf(settings.joinStopMin) }
    var keepOn by remember { mutableStateOf(settings.keepScreenOn) }
    var shift by remember { mutableFloatStateOf(settings.shiftRpm.toFloat()) }
    val speedAlert = remember { settings.speedAlertKmh }
    // Read again on return: the price and the usual fuel are set on Fuel prices.
    var resumed by remember { mutableIntStateOf(0) }
    val usualFuel = remember(resumed) { settings.usualFuel }
    val lastPriced by remember(usualFuel) { PitwallDb.get(context).garage().lastPriced(usualFuel) }.collectAsState(initial = null)
    val fuelPrice = remember(lastPriced, resumed) { FuelPrice.current(settings, lastPriced) }
    var showBgDisclosure by remember { mutableStateOf(false) }
    // On Android 11+ the background request sends the user to system settings ("Allow all the time").
    val background = rememberAccess(Access.BackgroundLocation, onRefused = {
        Toast.makeText(context, "Choose \"Allow all the time\" in the app's location permission", Toast.LENGTH_LONG).show()
    })
    // Continue on the disclosure needs plain location first; the background request follows once that is allowed.
    var wantsBackground by rememberSaveable { mutableStateOf(false) }
    val location = rememberAccess(Access.Location, onRefused = {
        if (wantsBackground) Toast.makeText(context, "Precise location is needed first", Toast.LENGTH_LONG).show()
        wantsBackground = false
    }) {
        if (wantsBackground) { wantsBackground = false; background.ask() }
    }
    val rides by remember { PitwallDb.get(context).rides().finished() }.collectAsState(initial = emptyList())
    val wiping by HistoryWipe.pending.collectAsState()
    val shown = if (wiping) emptyList() else rides
    val bikes = rememberBikeScope()
    val learned = remember(model.id, Bikes.active.longValue) { settings.learn(model.id) }
    val monthStart = remember {
        Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    }

    LifecycleResumeEffect(Unit) {
        autoConnect = settings.autoConnect   // the Quick Settings tile can change it
        resumed++
        onPauseOrDispose { }
    }

    Box(modifier.fillMaxSize()) {
        DetailScaffold(
            title = "Settings",
            tag = "settings",
            onBack = null,
            trailing = { DataLabel(remember { SimpleDateFormat("EEE d MMM", Locale.UK).format(Date()) }) },
        ) {
            BikeCard(paired, bikeAddress, link, model, learned, onOpen = if (paired) onOpenYourBike else onPair)

            SectionHeader("FEATURES")
            GroupCard {
                IntegrationsRow(onOpenIntegrations)
                NavRow(
                    "Your bike", null, Icons.Outlined.TwoWheeler, "open-your-bike",
                    onOpenYourBike, trailing = if (model.sendsBars) null else "${learned.done}/${learned.total}",
                )
                if (model.clusterFeatures) {
                    NavRow("Calls and music", null, Icons.Outlined.MusicNote, "open-calls-music", onOpenCallsMusic)
                }
                // One row for every alert: the speed alert's controls sit in the alert settings, behind the gear on Alerts.
                NavRow(
                    "Alerts", "${if (speedAlert > 0) "Speed alert at ${Units.speedText(speedAlert)}" else "Speed alert off"} · indicator, fuel, battery and more",
                    Icons.Outlined.NotificationsActive, "open-alerts", onOpenAlerts,
                )
                NavRow("Your data", historyCount(shown.size), Icons.Outlined.FileDownload, "open-your-data", onOpenYourData)
                ExperimentalRow(onOpenExperimental)
                // Live data, in debug builds, opens from Diagnostics.
                NavRow("Diagnostics", null, Icons.Outlined.Terminal, "open-diagnostics", onOpenDiagnostics)
            }

            SectionHeader("RIDING")
            GroupCard {
                SwitchRow("Record rides", null, recordRides, "record-rides", first = true, icon = Icons.Outlined.FiberManualRecord) {
                    recordRides = it; settings.rideLogging = it
                }
                SwitchRow("Add GPS to rides", null, gpsLogging, "gps-rides", icon = Icons.Outlined.Route) {
                    gpsLogging = it; settings.gpsLogging = it
                    if (it) location.ask()
                }
                if (recordRides && gpsLogging) AccessRow(location, "Rides save no route or parking spot", "gps-permission")
                NavRow(
                    "Background location",
                    if (background.allowed) "Allowed all the time" else "Not allowed",
                    Icons.Outlined.MyLocation, "background-location",
                    { if (!background.allowed) showBgDisclosure = true }, chevron = !background.allowed,
                )
                AnimatedVisibility(showBgDisclosure) {
                    // Play's prominent disclosure, shown before any system prompt.
                    Confirm(
                        "Twistgrip collects location data to add GPS tracks to your ride logs, even when the app is closed " +
                            "or not in use. It also saves where you park and shows how far away the bike is. Location stays on this phone, except for rides " +
                            "you take on a group ride, whose route that group sees. It's never used for ads. On the next " +
                            "screen, choose \"Allow all the time\".",
                        "Continue", "background-continue", cancel = "No thanks", danger = false,
                        onCancel = { showBgDisclosure = false },
                    ) {
                        showBgDisclosure = false
                        if (location.allowed) background.ask() else { wantsBackground = true; location.ask() }
                    }
                }
                RowDivider()
                JoinStopRow(joinStop) { joinStop = it; settings.joinStopMin = it }
                // The price lives on Fuel prices; this row says what rides are costed at and opens it.
                NavRow(
                    "Petrol price",
                    if (fuelPrice.source == FuelPrice.Source.Default) {
                        "${FuelPrice.DEFAULT_PLACE}'s, ${SimpleDateFormat("d MMM", Locale.UK).format(Date(fuelPrice.atMs))}. Set yours"
                    } else {
                        null
                    },
                    Icons.Outlined.LocalGasStation, "open-fuel-prices", onOpenFuelPrices,
                    trailing = "₹ %.2f".format(Locale.US, fuelPrice.perLitre),
                )
                // Only there once a route has been left out, so there is always a way back to it.
                val out = RegularRoutes.saved.count { it.out }
                if (out > 0) NavRow("Routes left out", null, Icons.Outlined.Route, "open-routes-left-out", onOpenLeftOutRoutes, trailing = "$out")
                RowDivider()
                ShiftLight(shift, onChange = { shift = it; settings.shiftRpm = it.roundToInt() })
            }

            SectionHeader("UNITS AND DISPLAY")
            GroupCard {
                SwitchRow("Miles and mph", null, Units.miles, "units-miles", first = true, icon = Icons.Outlined.Straighten) {
                    settings.miles = it
                    RidePlaces.unitsChanged(context)
                    Surfaces.refreshNow(context)
                }
                SwitchRow("24-hour time", null, Clock.twentyFour, "clock-24h", icon = Icons.Outlined.Schedule) {
                    settings.clock24 = it
                    Surfaces.refreshNow(context)
                }
                RowDivider()
                EconomyRow(bikes?.let { b -> EconomyText.ofRides(shown.filter { it.startMs >= monthStart && b.counts(it) }) })
                // Cockpit theme and accent live on Personalize, with the preview; this row says which are on.
                NavRow(
                    "Theme and accent", null, Icons.Outlined.Palette, "open-personalize", onOpenPersonalize,
                    trailing = "${theme.name} · ${Appearance.accent.name}".uppercase(Locale.UK),
                )
                SwitchRow("Keep the cockpit screen on", null, keepOn, "keep-screen-on", icon = Icons.Outlined.ScreenLockPortrait) {
                    keepOn = it; settings.keepScreenOn = it
                }
            }

            if (paired) {
                SectionHeader("CONNECTION")
                GroupCard {
                    SwitchRow("Auto-connect", null, autoConnect, "auto-connect", first = true, icon = Icons.Outlined.Bluetooth) {
                        autoConnect = it; settings.autoConnect = it
                        com.arunprakashg.pitwall.ble.FastScan.arm(context)
                        if (it) nearby.ask()
                    }
                    // Not only for auto-connect: the bike can't be reached at all without it.
                    AccessRow(nearby, "Twistgrip can't connect to your bike", "nearby-permission")
                    if (autoConnect) {
                        SwitchRow("Faster connect", "Uses a little battery while parked", fastConnect, "fast-connect", icon = Icons.Outlined.Bolt) {
                            fastConnect = it; settings.fastConnect = it
                            if (!it) com.arunprakashg.pitwall.ble.FastScan.disarm(context)
                            else if (nearbyScan.allowed) com.arunprakashg.pitwall.ble.FastScan.arm(context)
                            else nearbyScan.ask()
                        }
                        if (fastConnect && nearby.allowed) AccessRow(nearbyScan, "Faster connect does nothing without it", "scan-permission")
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
            BasicText(
                "Twistgrip ${appVersion(context)} · not made by or affiliated with TVS Motor. Ride within the law; never handle the phone while riding. Place names from GeoNames, CC BY 4.0.",
                Modifier.fillMaxWidth(),
                style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text4),
            )
        }

        WipeUndo(Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * The bike at the top of Settings: its link, name, how much Twistgrip has learned, and three readings.
 * Unpaired, it asks to pair instead.
 */
@Composable
private fun BikeCard(paired: Boolean, address: String?, link: LinkState, model: ModelProfile, learned: Learn.Results, onOpen: () -> Unit) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1)
            .clickable(role = Role.Button, onClickLabel = if (paired) "Open your bike" else "Pair your bike", onClick = onOpen)
            .padding(18.dp).testTag(if (paired) "bike-card" else "pair-bike"),
    ) {
        val (status, tone) = when {
            !paired -> "NO BIKE PAIRED" to c.text4
            link == LinkState.STREAMING -> "CONNECTED" to c.ok
            link == LinkState.CONNECTING -> "CONNECTING" to c.warn
            else -> "NOT CONNECTED" to c.text4
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
            Spacer(Modifier.width(8.dp))
            DataLabel(if (address != null) "$status · ••:${address.takeLast(5)}" else status)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(if (paired) model.name else "Pair your bike", style = Pitwall.type.titleM.copy(color = if (paired) c.text1 else c.accent))
                BasicText(
                    if (!paired) "Turn the bike on, then pair once" else if (model.sendsBars) model.support.label else "Taught ${learned.done} of ${learned.total} controls",
                    style = rowSub().copy(fontSize = 13.sp),
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
        }
        if (paired) {
            Spacer(Modifier.height(14.dp))
            val odo = Live.odoOrLast(); val fuel = Live.fuelOrLast(); val range = Live.rangeOrLast()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // ODO, as on the cluster: the full word breaks in two on a narrow phone with large text.
                Reading("ODO", if (odo == Telemetry.UNKNOWN) "--" else String.format(Locale.US, "%,d", odo / 10), Modifier.weight(1f))
                val scooter = com.arunprakashg.pitwall.ui.common.rememberScooter()
                if (scooter != null) Reading("FUEL", Live.barsOrLast().let { if (it == Telemetry.UNKNOWN) "--" else "$it of ${scooter.fuelBars}" }, Modifier.weight(1f))
                else Reading("FUEL", if (fuel == Telemetry.UNKNOWN) "--" else "$fuel%", Modifier.weight(1f))
                if (scooter == null) Reading("RANGE", if (range == Telemetry.UNKNOWN) "--" else "$range", Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun Reading(label: String, value: String, modifier: Modifier = Modifier, unit: String? = null) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg2).padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 22.sp, lineHeight = 24.sp, color = c.text1), maxLines = 1)
            if (unit != null) { Spacer(Modifier.width(3.dp)); DataLabel(unit) }
        }
    }
}

/** The bar that offers undo while a history delete waits, on whichever page the rider is on. */
@Composable
internal fun WipeUndo(modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val wiping by HistoryWipe.pending.collectAsState()
    AnimatedVisibility(
        wiping,
        modifier.padding(16.dp).padding(bottom = LocalBarClearance.current),
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.bg3).padding(start = 18.dp, end = 8.dp).height(56.dp).testTag("undo-toast"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("Ride history deleted", Modifier.weight(1f), style = rowTitle())
            BasicText(
                "Undo",
                Modifier.clip(Shapes.pill).clickable(role = Role.Button) { HistoryWipe.undo() }.padding(horizontal = 14.dp, vertical = 10.dp).testTag("undo-delete"),
                style = Pitwall.type.bodyStrong.copy(color = c.accent),
            )
        }
    }
}

internal const val UNDO_S = (UNDO_MS / 1000).toInt()

internal fun historyCount(count: Int): String = if (count == 1) "1 ride" else "$count rides"

internal fun historyLine(count: Int, bytes: Long): String = when (count) {
    0 -> "No rides yet"
    1 -> "1 ride · ${sizeText(bytes)}"
    else -> "$count rides · ${sizeText(bytes)}"
}

internal fun sizeText(bytes: Long): String = when {
    bytes >= 1_000_000 -> String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0)
    else -> "${(bytes / 1_000).coerceAtLeast(1)} KB"
}

/** Where the shift lights start to flash, with the rpm they start filling from. */
@Composable
private fun ShiftLight(rpm: Float, onChange: (Float) -> Unit) {
    val c = Pitwall.colors
    val shown = (rpm / 100f).roundToInt() * 100
    Column(Modifier.padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.Flare)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText("Shift light", style = rowTitle())
                BasicText("Flashes here; fills from ${String.format(Locale.US, "%,d", shown - Settings.SHIFT_FILL_RPM)}", style = rowSub())
            }
            Spacer(Modifier.width(8.dp))
            BasicText(
                String.format(Locale.US, "%,d", shown),
                Modifier.testTag("shift-rpm-value"),
                style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.accent),
                maxLines = 1,
            )
            Spacer(Modifier.width(4.dp))
            DataLabel("RPM")
        }
        Slider(
            value = rpm,
            onValueChange = { onChange((it / 100f).roundToInt() * 100f) },
            valueRange = 4_000f..9_500f,
            steps = 54,
            colors = SliderDefaults.colors(
                thumbColor = c.accentFill, activeTrackColor = c.accentFill, inactiveTrackColor = c.bg3,
                activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = "$shown rpm" }.testTag("shift-rpm"),
        )
    }
}

/**
 * How long a break (fuel, tea) can be before the next ride counts as a new one. The stepper sits under the
 * words, so neither is squeezed on a narrow phone with large text.
 */
@Composable
private fun JoinStopRow(min: Int, onChange: (Int) -> Unit) {
    val c = Pitwall.colors
    val steps = Settings.JOIN_STOP_STEPS
    val at = steps.indexOf(min).let { if (it < 0) steps.indexOfFirst { s -> s >= min }.coerceAtLeast(0) else it }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.LocalCafe)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText("Join stops", style = rowTitle())
                BasicText(if (min > 0) "A break up to $min min stays one ride" else "Every start is a new ride", style = rowSub())
            }
        }
        Row(
            Modifier.align(Alignment.End).testTag("join-stops"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            StepButton(Icons.Outlined.Remove, "Shorter", enabled = at > 0, tag = "join-stops-lower") { onChange(steps[at - 1]) }
            Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText(
                    if (min > 0) "$min" else "OFF",
                    Modifier.testTag("join-stops-value"),
                    style = Pitwall.type.numM.copy(fontSize = 17.sp, lineHeight = 20.sp, color = c.text1),
                )
                if (min > 0) DataLabel("MIN")
            }
            StepButton(Icons.Outlined.Add, "Longer", enabled = at < steps.lastIndex, tag = "join-stops-raise") { onChange(steps[at + 1]) }
        }
    }
}

internal fun speedAlertNote(kmh: Int, clusterLimit: Int?): String = when {
    clusterLimit == null -> "The bike keeps its own over-speed warning too. Only the bike can change that."
    kmh > clusterLimit -> "Your bike warns first, at ${Units.speedText(clusterLimit, " ")}. Only the bike can change that."
    else -> "The bike's own warning stays at ${Units.speedText(clusterLimit, " ")}. Only the bike can change that."
}

@Composable
internal fun StepButton(icon: ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(c.bg2)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = if (enabled) c.text1 else c.text4, modifier = Modifier.size(16.dp)) }
}

/** km/l or L/100 km for every economy figure in the app, with this month's figure in the chosen unit. */
@Composable
private fun EconomyRow(monthKmpl: Double?) {
    val context = LocalContext.current
    val unit = Appearance.economy
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Outlined.WaterDrop)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText("Economy", style = rowTitle())
                monthKmpl?.let {
                    BasicText(
                        "${SimpleDateFormat("MMMM", Locale.UK).format(Date())}: ${EconomyText.text(it, unit)}",
                        Modifier.testTag("economy-sub"),
                        style = rowSub(),
                    )
                }
            }
        }
        // Under the words, so the label keeps its width on a narrow phone with large text.
        Box(Modifier.align(Alignment.End).padding(top = 8.dp)) {
            Segments(EconomyUnit.entries.map { it.label }, unit.ordinal, tagPrefix = "economy", width = 82) {
                Appearance.setEconomy(context, EconomyUnit.entries[it])
            }
        }
    }
}

/** An inline yes/no under a row, in place of a dialog. */
@Composable
internal fun Confirm(
    text: String, confirm: String, tag: String, cancel: String = "Cancel", danger: Boolean = true,
    onCancel: () -> Unit, onConfirm: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp).semantics { contentDescription = text }) {
        BasicText(text, style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp, color = Pitwall.colors.text2))
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(cancel, onCancel, Modifier.weight(1f), style = PillStyle.Secondary)
            PillButton(confirm, onConfirm, Modifier.weight(1f).testTag(tag), style = if (danger) PillStyle.Danger else PillStyle.Primary)
        }
    }
}

/** Ride history to one zip of GPX (rides with a route) and CSV files, in the shared exports folder. */
internal object RideExport {
    fun zip(context: Context): File {
        val dao = PitwallDb.get(context).rides()
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val out = File(dir, "twistgrip-rides.zip")
        val names = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US)
        kotlinx.coroutines.runBlocking {
            val rides = dao.finished().first()
            ZipOutputStream(out.outputStream().buffered()).use { zip ->
                for (r in rides) {
                    val samples = dao.samples(r.id)
                    val base = "ride-${names.format(Date(r.startMs))}-${r.id}"
                    zip.putNextEntry(ZipEntry("$base.csv")); RideFiles.writeCsv(samples, NoClose(zip)); zip.closeEntry()
                    if (r.hasRoute) { zip.putNextEntry(ZipEntry("$base.gpx")); RideFiles.writeGpx(r, samples, NoClose(zip)); zip.closeEntry() }
                }
                spendingCsv(context)?.let { zip.putNextEntry(ZipEntry("fill-ups-and-expenses.csv")); zip.write(it.toByteArray()); zip.closeEntry() }
            }
        }
        return out
    }

    /** One line per ride, for a spreadsheet: when, how far, how fast. */
    fun summary(context: Context): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val out = File(dir, "twistgrip-logbook.csv")
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val time = SimpleDateFormat("HH:mm", Locale.US)
        val rides = kotlinx.coroutines.runBlocking { PitwallDb.get(context).rides().finished().first() }.sortedBy { it.startMs }
        out.bufferedWriter().use { w ->
            w.write("date,start,end,title,bike,distance_km,riding_min,avg_kmh,top_kmh,top_rpm,fuel_used_pct\n")
            for (r in rides) {
                val bike = r.modelId?.let { com.arunprakashg.pitwall.protocol.Models.byId(it).shortName }.orEmpty()
                val cells = listOf(
                    day.format(Date(r.startMs)), time.format(Date(r.startMs)), r.endMs?.let { time.format(Date(it)) }.orEmpty(),
                    com.arunprakashg.pitwall.ui.logbook.rideTitle(r), bike,
                    String.format(Locale.US, "%.1f", r.distanceKm), (r.durationS / 60).toString(),
                    RideMath.averageKmh(r).toString(), r.maxSpeedKmh.toString(), r.maxRpm.toString(), r.fuelUsedPct?.toString().orEmpty(),
                )
                w.write(cells.joinToString(",") { if (it.contains(',') || it.contains('"')) "\"" + it.replace("\"", "\"\"") + "\"" else it })
                w.write("\n")
            }
        }
        return out
    }

    /** One line per fill-up and expense, oldest first, whichever bike it was for; null with nothing to write. */
    private suspend fun spendingCsv(context: Context): String? {
        val db = PitwallDb.get(context)
        val names = db.bikes().list().associate { it.id to it.name }
        val zone = java.time.ZoneId.systemDefault()
        fun n(v: Double?) = v?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        val fills = db.garage().fillUps().first().map { f ->
            val day = java.time.Instant.ofEpochMilli(f.atMs).atZone(zone).toLocalDate()
            day to listOf(day.toString(), names[f.bikeId].orEmpty(), "Fuel", n(f.pricePerLitre?.let { it * f.litres }), f.fuel, n(f.litres), n(f.pricePerLitre),
                f.odoKm?.let { String.format(Locale.US, "%.1f", it) }.orEmpty(), if (f.auto) "from the gauge" else "", "", "")
        }
        val expenses = db.expenses().all().first().map { e ->
            e.paidOn to listOf(e.paidOn.toString(), names[e.bikeId].orEmpty(), e.what.label, n(e.amountRs), "", "", "", "", e.note.orEmpty(),
                e.startDay?.let { java.time.LocalDate.ofEpochDay(it).toString() }.orEmpty(), e.months?.toString().orEmpty())
        }
        if (fills.isEmpty() && expenses.isEmpty()) return null
        return buildString {
            append("date,bike,type,amount_rs,fuel,litres,rs_per_litre,odometer_km,note,covers_from,covers_months\n")
            for ((_, cells) in (fills + expenses).sortedBy { it.first }) {
                append(cells.joinToString(",") { if (it.contains(',') || it.contains('"')) "\"" + it.replace("\"", "\"\"") + "\"" else it }).append('\n')
            }
        }
    }

    fun spending(context: Context): File {
        val out = File(File(context.cacheDir, "exports").apply { mkdirs() }, "twistgrip-fill-ups-and-expenses.csv")
        out.writeText(checkNotNull(kotlinx.coroutines.runBlocking { spendingCsv(context) }))
        return out
    }

    /** What the history takes on this phone: the database plus each ride's raw frames. */
    fun size(context: Context, rides: Int): Long {
        if (rides == 0) return 0
        val db = context.getDatabasePath("pitwall.db").length()
        val frames = Recorder.ridesDir(context).listFiles()?.sumOf { it.length() } ?: 0
        return db + frames
    }

    private class NoClose(out: java.io.OutputStream) : java.io.FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }
}

/** Delete-all with a grace period: rides hide at once and go [UNDO_MS] later unless undone. Outlives the screen. */
internal object HistoryWipe {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    val pending = MutableStateFlow(false)

    fun start(context: Context) {
        val app = context.applicationContext
        job?.cancel()
        pending.value = true
        job = scope.launch {
            delay(UNDO_MS)
            val dao = PitwallDb.get(app).rides()
            val frames = dao.finished().first().mapNotNull { it.framesFile }
            dao.deleteFinished()   // a ride still recording stays
            frames.forEach { File(Recorder.ridesDir(app), it).delete() }
            RideSumsStore.clear(app)
            // Where those rides began and ended goes with them.
            RidePlaces.clear(app)
            RegularRoutes.clear(app)
            PitwallDb.get(app).longTrips().deleteAll()
            com.arunprakashg.pitwall.alerts.CrashChecks.historyDeleted(app)
            pending.value = false
        }
    }

    fun undo() { job?.cancel(); job = null; pending.value = false }
}

private fun appVersion(context: Context): String = try {
    (if (Build.VERSION.SDK_INT >= 33) context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    else @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0)).versionName ?: "?"
} catch (e: PackageManager.NameNotFoundException) {
    "?"
}

