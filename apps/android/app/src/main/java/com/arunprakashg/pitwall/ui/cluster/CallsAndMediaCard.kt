package com.arunprakashg.pitwall.ui.cluster

import android.Manifest
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.SectionHeader
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PhoneMissed
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.LastButton
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle

private fun Context.has(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** The call switches that need the phone permissions, by the key the launcher result applies to. */
private enum class CallSwitch { Who, Handlebar, Missed }

/**
 * Calls, the voice button and the helmet volume. What nobody has confirmed on a bike is on [ExperimentalScreen].
 * A switch stays as the rider set it when Android takes a permission away; a row under it says what's
 * missing and fixes it, so a feature never goes quiet without saying why.
 */
@Composable
private fun CallsAndMediaCard(settings: Settings, onOpenExperimental: () -> Unit) {
    val context = LocalContext.current
    val c = Pitwall.colors
    var who by remember { mutableStateOf(settings.callsOnCluster) }
    var handlebar by remember { mutableStateOf(settings.clusterHandlebar) }
    var missed by remember { mutableStateOf(settings.clusterMissed) }
    var voice by remember { mutableStateOf(settings.clusterVoice) }
    var helmet by remember { mutableStateOf(settings.helmetVolume) }
    var phoneOk by remember { mutableStateOf(Calls.PERMISSIONS.all { context.has(it) }) }
    var asking by remember { mutableStateOf<CallSwitch?>(null) }

    fun setCall(which: CallSwitch, on: Boolean) {
        when (which) {
            CallSwitch.Who -> { who = on; settings.callsOnCluster = on }
            CallSwitch.Handlebar -> { handlebar = on; settings.clusterHandlebar = on }
            CallSwitch.Missed -> { missed = on; settings.clusterMissed = on }
        }
        BikeService.watchCalls(context)
    }

    LifecycleResumeEffect(Unit) {
        phoneOk = Calls.PERMISSIONS.all { context.has(it) }
        if (phoneOk) BikeService.watchCalls(context)
        onPauseOrDispose { }
    }

    val callsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val ok = context.has(Manifest.permission.READ_PHONE_STATE)
        phoneOk = Calls.PERMISSIONS.all { context.has(it) }
        // Refused for good, Android shows no prompt any more: only the app's own settings page can turn it on.
        val refused = !ok && context.activity()?.shouldShowRequestPermissionRationale(Manifest.permission.READ_PHONE_STATE) == false
        asking?.let { setCall(it, ok || refused) }
        asking = null
        when {
            refused -> context.startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
            !ok -> Toast.makeText(context, "Calls need the Phone permission", Toast.LENGTH_LONG).show()
        }
    }

    fun askPhone() = callsLauncher.launch(Calls.PERMISSIONS.filterNot { context.has(it) }.toTypedArray())

    fun toggleCall(which: CallSwitch, on: Boolean) {
        if (on && !phoneOk) {
            asking = which
            askPhone()
        } else {
            setCall(which, on)
        }
    }

    SectionHeader("CALLS")
    GroupCard {
        SwitchRow("Call alert", null, who, "calls-toggle", first = true, icon = Icons.Outlined.Call) { toggleCall(CallSwitch.Who, it) }
        SwitchRow("Answer from the handlebar", "Shows the call on the bike too", handlebar, "handlebar-toggle", icon = Icons.Outlined.TouchApp) { toggleCall(CallSwitch.Handlebar, it) }
        SwitchRow(
            "Missed calls",
            if (Cluster.missedCalls > 0) "${Cluster.missedCalls} right now" else null,
            missed, "missed-toggle", icon = Icons.AutoMirrored.Outlined.PhoneMissed,
        ) { toggleCall(CallSwitch.Missed, it) }
        NavRow("Caller’s name on the cluster", "In Experimental", Icons.Outlined.Science, "calls-name-experimental", onOpenExperimental)
        SwitchRow("Voice button", "Opens your phone’s assistant", voice, "voice-toggle", icon = Icons.Outlined.Mic) { voice = it; settings.clusterVoice = it }
    }

    SectionHeader("MUSIC")
    GroupCard {
        SwitchRow("Helmet volume follows speed", null, helmet, "helmet-volume-toggle", first = true, icon = Icons.AutoMirrored.Outlined.VolumeUp) {
            helmet = it; settings.helmetVolume = it
            BikeService.syncHelmetVolume(context)
        }
        if (helmet) {
            HeadsetPicker(settings)
            HelmetVolumeRanges(settings)
        }
        NavRow("Now playing on the cluster", "In Experimental", Icons.Outlined.Science, "calls-music-experimental", onOpenExperimental)
    }

    SectionHeader("THE BIKE’S BUTTONS")
    GroupCard { ButtonGuide() }

    SectionHeader("BUTTON CHECK")
    GroupCard { ButtonCheck() }

    // Says whether it is on; when it is missing it is one tap from the fix, and the switches keep the rider's choice.
    SectionHeader("PERMISSIONS")
    GroupCard {
        val needPhone = !phoneOk && (who || handlebar || missed)
        NavRow(
            "Phone", if (phoneOk) "Allowed. Calls reach the bike." else "Calls can’t reach the bike without it", Icons.Outlined.PhoneAndroid, "calls-permission",
            { if (!phoneOk) askPhone() }, first = true, trailing = if (phoneOk) "ON" else "ALLOW",
            trailingColor = when { phoneOk -> c.accent; needPhone -> c.warn; else -> c.text3 }, chevron = false,
        )
    }
}

/** What each press does, from the RTR 310 owner's manual: one press for calls, two for music. */
@Composable
private fun ButtonGuide() {
    Column(Modifier.fillMaxWidth().testTag("button-guide")) {
        listOf(
            "Music: press twice" to "ENT for the next song, Return for the one before, Down to pause or play.",
            "Calls: press once" to "ENT to answer, Return to reject. Turn on Answer from the handlebar above, and Display call on the bike, in My vehicle, Connectivity, Mobile phone. The bike turns calls off in Track mode.",
            "Voice: Down" to "From the home screen. If a short press does nothing, hold it.",
        ).forEachIndexed { i, (title, words) ->
            if (i > 0) RowDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 14.dp).semantics(mergeDescendants = true) {}) {
                BasicText(title, style = rowTitle())
                BasicText(words, style = rowSub())
            }
        }
    }
}

/** The last button the bike sent and what came of it, so a rider can tell a bike that sends nothing from a switch that is off. */
@Composable
private fun ButtonCheck() {
    val context = LocalContext.current
    val c = Pitwall.colors
    LaunchedEffect(Unit) { LastButton.load(context) }
    val p = LastButton.press
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp).semantics(mergeDescendants = true) {}.testTag("button-check")) {
        if (p == null) {
            BasicText("No button heard yet", style = rowTitle())
            BasicText(
                "With the bike linked, start a song and press ENT twice, quickly. If nothing shows here, turn on Now playing and try again: the bike may need to show a song first.",
                style = rowSub(),
            )
        } else {
            val at = if (DateUtils.isToday(p.atMs)) Clock.time(p.atMs) else Clock.format("d MMM, ${Clock.hm}", p.atMs)
            BasicText(p.name, style = rowTitle())
            BasicText("Heard from the bike, $at", style = rowSub())
            BasicText(p.problem.ifEmpty { "Passed on to your phone." }, style = rowSub().copy(color = if (p.problem.isEmpty()) c.text2 else c.warn))
        }
    }
}

/** Calls and music on a page of their own. */
@Composable
fun CallsMusicScreen(onBack: () -> Unit, onOpenExperimental: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    DetailScaffold(
        title = "Calls and music",
        tag = "calls-music",
        onBack = onBack,
        modifier = modifier,
        subtitle = "What reaches the cluster and your helmet while you ride.",
    ) {
        CallsAndMediaCard(settings, onOpenExperimental)
    }
}

/** Which headset it is: the one row says, and opens the list of what is paired with the phone. */
@Composable
private fun HeadsetPicker(settings: Settings) {
    val context = LocalContext.current
    val c = Pitwall.colors
    var chosen by remember { mutableStateOf(settings.helmetHeadset) }
    var paired by remember { mutableStateOf(Helmet.paired(context)) }
    var open by remember { mutableStateOf(false) }
    // Back from Android's Bluetooth page, or after a ride picked one.
    LifecycleResumeEffect(Unit) {
        chosen = settings.helmetHeadset
        paired = Helmet.paired(context)
        onPauseOrDispose { }
    }
    NavRow(
        "Headset", chosen?.name ?: "The first one you ride with", Icons.Outlined.Headphones, "helmet-headset", { open = !open },
        trailing = if (open) "CLOSE" else if (chosen == null) "CHOOSE" else "CHANGE", chevron = false,
    )
    if (!open) return
    Column(Modifier.selectableGroup()) {
        paired.forEach { h ->
            val on = chosen?.same(h) == true
            RowDivider()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(on, role = Role.RadioButton) {
                    settings.helmetHeadset = h; chosen = h; open = false
                }.testTag("helmet-headset-option"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(h.name, Modifier.weight(1f).padding(vertical = 10.dp), style = rowTitle())
                if (on) Icon(Icons.Outlined.Check, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
            }
        }
        NavRow(
            "Pair another", if (paired.isEmpty()) "No headset is paired with this phone yet" else null, Icons.Outlined.Bluetooth, "helmet-headset-pair",
            { runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) } },
        )
    }
}

/** The two ends of the helmet volume line: how loud, and between which speeds. */
@Composable
private fun HelmetVolumeRanges(settings: Settings) {
    var volume by remember { mutableStateOf(settings.helmetVolumeMin.toFloat()..settings.helmetVolumeMax.toFloat()) }
    var speed by remember { mutableStateOf(settings.helmetSpeedLow.toFloat()..settings.helmetSpeedHigh.toFloat()) }
    RangeRow("Volume", null, "${volume.start.toInt()}–${volume.endInclusive.toInt()}%", volume, 0f..100f, 5, "helmet-volume-range") {
        volume = it; settings.helmetVolumeMin = it.start.toInt(); settings.helmetVolumeMax = it.endInclusive.toInt()
    }
    RangeRow(
        "Speed", "Lowest volume below, highest above",
        "${Units.speed(speed.start.toInt())}–${Units.speed(speed.endInclusive.toInt())} ${Units.speedUnit}",
        speed, 0f..150f, 5, "helmet-speed-range",
    ) {
        speed = it; settings.helmetSpeedLow = it.start.toInt(); settings.helmetSpeedHigh = it.endInclusive.toInt()
    }
}

@Composable
private fun RangeRow(
    title: String, subtitle: String?, shown: String, value: ClosedFloatingPointRange<Float>, range: ClosedFloatingPointRange<Float>,
    step: Int, tag: String, onChange: (ClosedFloatingPointRange<Float>) -> Unit,
) {
    val c = Pitwall.colors
    Column(Modifier.padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(title, style = rowTitle())
                if (subtitle != null) BasicText(subtitle, style = rowSub())
            }
            Spacer(Modifier.width(8.dp))
            BasicText(shown, Modifier.testTag("$tag-value"), style = Pitwall.type.bodyStrong.copy(color = c.accent))
        }
        RangeSlider(
            value = value,
            onValueChange = { v ->
                val snap = { x: Float -> (x / step).toInt().let { n -> if (x - n * step >= step / 2f) n + 1 else n } * step.toFloat() }
                val low = snap(v.start)
                val high = snap(v.endInclusive)
                if (high > low) onChange(low..high)
            },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = c.accentFill, activeTrackColor = c.accentFill, inactiveTrackColor = c.bg3,
                activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = shown }.testTag(tag),
        )
    }
}
