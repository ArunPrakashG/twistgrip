package com.arunprakashg.pitwall.ui

import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoMode
import androidx.compose.material.icons.outlined.MusicNote
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.ui.common.ModelPicker
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.TwoWheeler
import com.arunprakashg.pitwall.data.BikeRepository
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewDay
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
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.FuelPrice
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.outlined.LocalGasStation
import com.arunprakashg.pitwall.designsystem.Accent
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.IconTile
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.firstrun.Segments
import com.arunprakashg.pitwall.ui.firstrun.Swatch
import com.arunprakashg.pitwall.ui.cockpit.CockpitTheme
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.EconomyUnit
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

internal fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

internal const val UNDO_MS = 5_000L

@Composable
fun SettingsScreen(
    bikeName: String?,
    bikeAddress: String?,
    link: LinkState,
    theme: CockpitTheme,
    onTheme: (CockpitTheme) -> Unit,
    onPair: () -> Unit,
    onOpenYourBike: () -> Unit,
    onOpenCallsMusic: () -> Unit,
    onOpenSpeedAlert: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenAutomations: () -> Unit,
    onOpenAlerts: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onOpenLiveData: () -> Unit,
    onOpenCluster: () -> Unit,
    onOpenGroups: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val paired = bikeAddress != null
    val model by BikeRepository.model.collectAsState()

    var autoConnect by remember { mutableStateOf(settings.autoConnect) }
    var fastConnect by remember { mutableStateOf(settings.fastConnect) }
    // Same Nearby devices group as the connect permission, so this is normally granted without a prompt.
    val scanPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) com.arunprakashg.pitwall.ble.FastScan.arm(context)
    }
    var recordRides by remember { mutableStateOf(settings.rideLogging) }
    var gpsLogging by remember { mutableStateOf(settings.gpsLogging) }
    var joinStop by remember { mutableStateOf(settings.joinStopMin) }
    var keepOn by remember { mutableStateOf(settings.keepScreenOn) }
    var shift by remember { mutableFloatStateOf(settings.shiftRpm.toFloat()) }
    val speedAlert = remember { settings.speedAlertKmh }
    val lastPriced by remember { PitwallDb.get(context).garage().lastPriced(settings.usualFuel) }.collectAsState(initial = null)
    var fuelSet by remember { mutableStateOf(settings.fuelPrice) }
    val fuelPrice = remember(lastPriced, fuelSet) { FuelPrice.current(settings, lastPriced) }
    var showBgDisclosure by remember { mutableStateOf(false) }
    var bgGranted by remember { mutableStateOf(context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) }
    val rides by remember { PitwallDb.get(context).rides().finished() }.collectAsState(initial = emptyList())
    val wiping by HistoryWipe.pending.collectAsState()
    val shown = if (wiping) emptyList() else rides
    val learned = remember(model.id) { settings.learn(model.id) }
    val monthStart = remember {
        Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    }

    LifecycleResumeEffect(Unit) {
        bgGranted = context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        autoConnect = settings.autoConnect   // the Quick Settings tile can change it
        onPauseOrDispose { }
    }

    // On Android 11+ the background request sends the user to system settings ("Allow all the time").
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        bgGranted = granted || context.has(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        if (!bgGranted) {
            Toast.makeText(context, "Choose \"Allow all the time\" in the app's location permission", Toast.LENGTH_LONG).show()
        }
    }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else Toast.makeText(context, "Location permission is needed first", Toast.LENGTH_LONG).show()
    }

    Box(modifier.fillMaxSize()) {
        DetailScaffold(
            title = "Settings",
            tag = "settings",
            onBack = null,
            subtitle = "Your bike and its features first, then the preferences.",
            trailing = { DataLabel(remember { SimpleDateFormat("EEE d MMM", Locale.UK).format(Date()) }) },
        ) {
            BikeCard(paired, bikeAddress, link, model, learned, onOpen = if (paired) onOpenYourBike else onPair)

            SectionHeader("FEATURES")
            GroupCard {
                NavRow(
                    "Your bike", "Profile, pairing and the controls Twistgrip learned", Icons.Outlined.TwoWheeler, "open-your-bike",
                    onOpenYourBike, first = true, trailing = "${learned.done}/${learned.total}",
                )
                if (model.clusterFeatures) {
                    NavRow("Calls and music", "Call alert, handlebar answer, now playing", Icons.Outlined.MusicNote, "open-calls-music", onOpenCallsMusic)
                }
                NavRow(
                    "Speed alert", if (speedAlert > 0) "Chime and flash at $speedAlert km/h" else "Off", Icons.Outlined.Speed, "open-speed-alert",
                    onOpenSpeedAlert, trailing = if (speedAlert > 0) "$speedAlert" else "OFF", trailingColor = if (speedAlert > 0) c.accent else c.text3,
                )
                NavRow("Group ride", "Your groups and rides together", Icons.Outlined.Groups, "open-groups", onOpenGroups)
                NavRow(
                    "Your data", "${historyCount(shown.size)} · export or delete", Icons.Outlined.FileDownload, "open-your-data", onOpenYourData,
                )
                NavRow("Cluster display", "Rider name, preview and Labs", Icons.Outlined.ViewDay, "open-cluster", onOpenCluster)
                NavRow("Alerts", "Indicator, battery, engine light and fuel", Icons.Outlined.NotificationsActive, "open-alerts", onOpenAlerts)
                NavRow("Automations", "Things your phone does when the bike connects", Icons.Outlined.AutoMode, "open-automations", onOpenAutomations)
                NavRow("Diagnostics", "Every frame to and from the bike, decoded", Icons.Outlined.Terminal, "open-diagnostics", onOpenDiagnostics)
                if (com.arunprakashg.pitwall.BuildConfig.DEBUG) {
                    NavRow("Live data", "Raw frames as they arrive. Debug builds only", Icons.Outlined.MonitorHeart, "open-live-data", onOpenLiveData)
                }
            }

            SectionHeader("RIDING")
            GroupCard {
                SwitchRow("Record rides", "Save every ride to the logbook", recordRides, "record-rides", first = true) {
                    recordRides = it; settings.rideLogging = it
                }
                SwitchRow("Add GPS to rides", "Draws the route; needs location", gpsLogging, "gps-rides") {
                    gpsLogging = it; settings.gpsLogging = it
                }
                NavRow(
                    "Background location",
                    if (bgGranted) "Allowed all the time" else "GPS for rides that start with the screen off",
                    null, "background-location",
                    { if (!bgGranted) showBgDisclosure = true }, chevron = !bgGranted,
                )
                AnimatedVisibility(showBgDisclosure) {
                    // Play's prominent disclosure, shown before any system prompt.
                    Confirm(
                        "Twistgrip collects location data to add GPS tracks to your ride logs, even when the app is closed " +
                            "or not in use. Location is used only while a ride records. It stays on this phone, except for rides " +
                            "you take on a group ride, whose route that group sees. It's never used for ads. On the next " +
                            "screen, choose \"Allow all the time\".",
                        "Continue", "background-continue", cancel = "No thanks", danger = false,
                        onCancel = { showBgDisclosure = false },
                    ) {
                        showBgDisclosure = false
                        if (!context.has(Manifest.permission.ACCESS_FINE_LOCATION)) fineLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        else bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                }
                RowDivider()
                JoinStopRow(joinStop) { joinStop = it; settings.joinStopMin = it }
                RowDivider()
                FuelPriceRow(fuelPrice, lastPriced) { fuelSet = it; settings.fuelPrice = it }
                RowDivider()
                ShiftLight(shift, onChange = { shift = it; settings.shiftRpm = it.roundToInt() })
            }

            SectionHeader("UNITS AND DISPLAY")
            GroupCard {
                SwitchRow("Miles and mph", "Show distance and speed in miles", Units.miles, "units-miles", first = true) { settings.miles = it }
                RowDivider()
                EconomyRow(EconomyText.ofRides(shown.filter { it.startMs >= monthStart }))
                RowDivider()
                Column(Modifier.padding(vertical = 14.dp)) {
                    BasicText("Cockpit theme", style = rowTitle())
                    BasicText("Auto switches to Sunlight in bright light.", style = rowSub())
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ThemeTile("Night", "Dark, for most rides", Icons.Outlined.DarkMode, theme == CockpitTheme.Night, Modifier.weight(1f)) { onTheme(CockpitTheme.Night) }
                        ThemeTile("Sunlight", "Ink on paper, for glare", Icons.Outlined.LightMode, theme == CockpitTheme.Sunlight, Modifier.weight(1f)) { onTheme(CockpitTheme.Sunlight) }
                        ThemeTile("Auto", "By the light sensor", Icons.Outlined.BrightnessAuto, theme == CockpitTheme.Auto, Modifier.weight(1f)) { onTheme(CockpitTheme.Auto) }
                    }
                }
                RowDivider()
                Column(Modifier.padding(vertical = 14.dp)) {
                    BasicText("Accent", style = rowTitle())
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Accent.entries.forEach { a -> Swatch(a, a == Appearance.accent, size = 36) { Appearance.setAccent(context, a) } }
                    }
                }
                SwitchRow("Keep the screen on", "While the cockpit is open", keepOn, "keep-screen-on") {
                    keepOn = it; settings.keepScreenOn = it
                }
            }

            if (paired) {
                SectionHeader("CONNECTION")
                GroupCard {
                    SwitchRow("Auto-connect", "Link whenever the bike turns on", autoConnect, "auto-connect", first = true) {
                        autoConnect = it; settings.autoConnect = it
                        com.arunprakashg.pitwall.ble.FastScan.arm(context)
                    }
                    if (autoConnect) {
                        SwitchRow("Faster connect", "Notices the bike sooner with the phone locked. Uses a little battery while parked", fastConnect, "fast-connect") {
                            fastConnect = it; settings.fastConnect = it
                            if (!it) com.arunprakashg.pitwall.ble.FastScan.disarm(context)
                            else if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) com.arunprakashg.pitwall.ble.FastScan.arm(context)
                            else scanPermission.launch(Manifest.permission.BLUETOOTH_SCAN)
                        }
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
                    if (paired) "Taught ${learned.done} of ${learned.total} controls" else "Turn the bike on, then pair once",
                    style = rowSub().copy(fontSize = 13.sp),
                )
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
        }
        if (paired) {
            Spacer(Modifier.height(14.dp))
            val odo = Live.odoOrLast(); val fuel = Live.fuelOrLast(); val range = Live.rangeOrLast()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Reading("ODOMETER", if (odo == Telemetry.UNKNOWN) "--" else String.format(Locale.US, "%,d", odo / 10), Modifier.weight(1f))
                Reading("FUEL", if (fuel == Telemetry.UNKNOWN) "--" else "$fuel%", Modifier.weight(1f))
                Reading("RANGE", if (range == Telemetry.UNKNOWN) "--" else "$range", Modifier.weight(1f))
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

/** Avatar, rider name and the paired bike; opens the accent and name screen. */
@Composable
private fun ShiftLight(rpm: Float, onChange: (Float) -> Unit) {
    val c = Pitwall.colors
    val shown = (rpm / 100f).roundToInt() * 100
    Column(Modifier.padding(vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("Shift light", style = rowTitle())
                BasicText("Flashes here; fills from ${String.format(Locale.US, "%,d", shown - Settings.SHIFT_FILL_RPM)}", style = rowSub())
            }
            BasicText(
                String.format(Locale.US, "%,d", shown),
                Modifier.testTag("shift-rpm-value"),
                style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.accent),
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

/** How long a break (fuel, tea) can be before the next ride counts as a new one. */
@Composable
private fun JoinStopRow(min: Int, onChange: (Int) -> Unit) {
    val c = Pitwall.colors
    val steps = Settings.JOIN_STOP_STEPS
    val at = steps.indexOf(min).let { if (it < 0) steps.indexOfFirst { s -> s >= min }.coerceAtLeast(0) else it }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText("Join stops", style = rowTitle())
            BasicText(if (min > 0) "A break up to $min min stays one ride" else "Every start is a new ride", style = rowSub())
        }
        Row(Modifier.testTag("join-stops"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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

/**
 * The ₹ a litre every ride is costed at, filled in with the price in use: the last fill-up's, the
 * rider's own, or Bengaluru's until either exists. A price typed here counts once it is sensible.
 */
@Composable
private fun FuelPriceRow(price: FuelPrice, lastPriced: FillUp?, onSet: (Double) -> Unit) {
    val c = Pitwall.colors
    var text by remember(lastPriced) { mutableStateOf("%.2f".format(Locale.US, price.perLitre)) }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText("Petrol price", style = rowTitle())
            val day = SimpleDateFormat("d MMM", Locale.UK).format(Date(price.atMs))
            BasicText(
                when (price.source) {
                    FuelPrice.Source.FillUp -> "Your fill-up, $day"
                    FuelPrice.Source.Settings -> "Yours, set $day"
                    FuelPrice.Source.Default -> "${FuelPrice.DEFAULT_PLACE}, $day. Type yours"
                },
                Modifier.testTag("fuel-price-source"), style = rowSub(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(c.bg2).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("₹ ", style = Pitwall.type.numM.copy(fontSize = 17.sp, color = c.text2))
            BasicTextField(
                text,
                { v ->
                    text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
                    text.replace(',', '.').toDoubleOrNull()?.takeIf { it in FuelPrice.MIN..FuelPrice.MAX }?.let(onSet)
                },
                Modifier.width(66.dp).testTag("fuel-price").semantics { contentDescription = "Petrol price in rupees a litre" },
                singleLine = true,
                textStyle = Pitwall.type.numM.copy(fontSize = 17.sp, color = c.text1, textAlign = TextAlign.End),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                cursorBrush = SolidColor(c.accent),
            )
            BasicText(" /L", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
    }
}

internal fun speedAlertNote(kmh: Int, clusterLimit: Int?): String = when {
    clusterLimit == null -> "The bike keeps its own over-speed warning too. Only the bike can change that."
    kmh > clusterLimit -> "Your bike warns first, at $clusterLimit km/h. Only the bike can change that."
    else -> "The bike's own warning stays at $clusterLimit km/h. Only the bike can change that."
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
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText("Economy", style = rowTitle())
            BasicText(
                monthKmpl?.let { "${SimpleDateFormat("MMMM", Locale.UK).format(Date())}: ${EconomyText.text(it, unit)}" } ?: "For every economy figure",
                Modifier.testTag("economy-sub"),
                style = rowSub(),
            )
        }
        Segments(EconomyUnit.entries.map { it.label }, unit.ordinal, tagPrefix = "economy", width = 82) {
            Appearance.setEconomy(context, EconomyUnit.entries[it])
        }
    }
}

@Composable
private fun ThemeTile(title: String, sub: String, icon: ImageVector, on: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val c = Pitwall.colors
    val ring by animateColorAsState(if (on) c.accent else Color.Transparent, tween(200), label = "ring")
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(c.bg2).border(1.5.dp, ring, shape)
            .selectable(on, role = Role.RadioButton, onClick = onPick).padding(14.dp).testTag("theme-$title"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (on) c.accent else c.text2, modifier = Modifier.size(20.dp))
        BasicText(title, style = rowTitle())
        BasicText(sub, style = rowSub())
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
            w.write("date,start,end,title,bike,distance_km,moving_min,avg_kmh,top_kmh,top_rpm,fuel_used_pct\n")
            for (r in rides) {
                val bike = r.modelId?.let { com.arunprakashg.pitwall.protocol.Models.byId(it).shortName }.orEmpty()
                val cells = listOf(
                    day.format(Date(r.startMs)), time.format(Date(r.startMs)), r.endMs?.let { time.format(Date(it)) }.orEmpty(),
                    com.arunprakashg.pitwall.ui.logbook.rideTitle(r), bike,
                    String.format(Locale.US, "%.1f", r.distanceKm), (r.durationS / 60).toString(),
                    r.avgSpeedKmh.toString(), r.maxSpeedKmh.toString(), r.maxRpm.toString(), r.fuelUsedPct?.toString().orEmpty(),
                )
                w.write(cells.joinToString(",") { if (it.contains(',') || it.contains('"')) "\"" + it.replace("\"", "\"\"") + "\"" else it })
                w.write("\n")
            }
        }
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

