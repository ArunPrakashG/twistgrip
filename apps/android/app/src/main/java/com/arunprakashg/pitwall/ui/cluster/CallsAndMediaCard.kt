package com.arunprakashg.pitwall.ui.cluster

import android.Manifest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.SectionHeader
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PhoneMissed
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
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
 * What reaches the bike from the phone: calls, the voice button, the playing track and directions.
 * A switch stays as the rider set it when Android takes a permission away; a row under it says what's
 * missing and fixes it, so a feature never goes quiet without saying why.
 */
@Composable
internal fun CallsAndMediaCard(settings: Settings) {
    val context = LocalContext.current
    val c = Pitwall.colors
    var who by remember { mutableStateOf(settings.callsOnCluster) }
    var handlebar by remember { mutableStateOf(settings.clusterHandlebar) }
    var missed by remember { mutableStateOf(settings.clusterMissed) }
    var voice by remember { mutableStateOf(settings.clusterVoice) }
    var music by remember { mutableStateOf(settings.labsMusic) }
    var nav by remember { mutableStateOf(settings.labsNav) }
    var helmet by remember { mutableStateOf(settings.helmetVolume) }
    var phoneOk by remember { mutableStateOf(Calls.PERMISSIONS.all { context.has(it) }) }
    var listenerOn by remember { mutableStateOf(Labs.isListenerEnabled(context)) }
    var showDisclosure by remember { mutableStateOf(false) }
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
        listenerOn = Labs.isListenerEnabled(context)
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
        SwitchRow("Answer from the handlebar", null, handlebar, "handlebar-toggle", icon = Icons.Outlined.TouchApp) { toggleCall(CallSwitch.Handlebar, it) }
        SwitchRow(
            "Missed calls",
            if (Cluster.missedCalls > 0) "${Cluster.missedCalls} right now" else null,
            missed, "missed-toggle", icon = Icons.AutoMirrored.Outlined.PhoneMissed,
        ) { toggleCall(CallSwitch.Missed, it) }
        SwitchRow("Voice button", "Opens your phone’s assistant", voice, "voice-toggle", icon = Icons.Outlined.Mic) { voice = it; settings.clusterVoice = it }
    }

    SectionHeader("MUSIC")
    GroupCard {
        SwitchRow("Now playing", null, music, "labs-music", first = true, icon = Icons.Outlined.MusicNote, badge = "EXPERIMENTAL") {
            music = it; settings.labsMusic = it
            if (it && !listenerOn) showDisclosure = true
        }
        SwitchRow("Helmet volume follows speed", null, helmet, "helmet-volume-toggle", icon = Icons.AutoMirrored.Outlined.VolumeUp) {
            helmet = it; settings.helmetVolume = it
            BikeService.syncHelmetVolume(context)
        }
        if (helmet) HelmetVolumeRanges(settings)
    }

    SectionHeader("DIRECTIONS")
    GroupCard {
        SwitchRow("Turn-by-turn arrows", "From Google Maps", nav, "labs-nav", first = true, icon = Icons.Outlined.TurnRight, badge = "EXPERIMENTAL") {
            nav = it; settings.labsNav = it
            if (!it) Guidance.stop()
            if (it && !listenerOn) showDisclosure = true
        }
    }

    // Each permission says whether it is on; a missing one is one tap from the fix, and the switches keep the rider's choice.
    SectionHeader("PERMISSIONS")
    GroupCard {
        val needPhone = !phoneOk && (who || handlebar || missed)
        NavRow(
            "Phone", if (phoneOk) "Allowed. Calls reach the bike." else "Calls can’t reach the bike without it", Icons.Outlined.PhoneAndroid, "calls-permission",
            { if (!phoneOk) askPhone() }, first = true, trailing = if (phoneOk) "ON" else "ALLOW",
            trailingColor = when { phoneOk -> c.accent; needPhone -> c.warn; else -> c.text3 }, chevron = false,
        )
        val needListener = !listenerOn && (music || nav)
        NavRow(
            "Notification access", if (listenerOn) "Allowed. Now playing and directions work." else "Needed for now playing and directions", Icons.Outlined.Notifications, "media-permission",
            { if (!listenerOn) showDisclosure = true }, trailing = if (listenerOn) "ON" else "ALLOW",
            trailingColor = when { listenerOn -> c.accent; needListener -> c.warn; else -> c.text3 }, chevron = false,
        )
    }

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Notification access") },
            text = {
                Text(
                    "Twistgrip reads Google Maps’ navigation notification and the playing track so it can show them on the " +
                        "cluster. It ignores your other notifications. Nothing is stored, and nothing leaves this phone except the line sent to your bike.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDisclosure = false
                    context.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }) { Text("Open settings") }
            },
            dismissButton = { TextButton(onClick = { showDisclosure = false }) { Text("Not now") } },
        )
    }
}

/** Calls and music on a page of their own, under what the cluster shows right now. */
@Composable
fun CallsMusicScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    DetailScaffold(
        title = "Calls and music",
        tag = "calls-music",
        onBack = onBack,
        modifier = modifier,
    ) {
        OnClusterNow(settings)
        CallsAndMediaCard(settings)
    }
}

@Composable
private fun OnClusterNow(settings: Settings) {
    val c = Pitwall.colors
    val track = Labs.nowPlaying.value?.takeIf { settings.labsMusic }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp)) {
        DataLabel("ON THE CLUSTER NOW")
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.Black)
                .border(1.dp, c.text1.copy(alpha = 0.12f), RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) {}.testTag("cluster-now"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = if (track != null) c.accent else c.text4, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText(track?.first ?: "Nothing playing", style = rowTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(
                    track?.second?.takeIf { it.isNotBlank() } ?: if (settings.labsMusic) "Play a song and it shows here" else "Turn on Now playing below",
                    style = rowSub().copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (track != null) DataLabel("LIVE", color = c.accent)
        }
        Spacer(Modifier.height(10.dp))
        BasicText("This is what the bike shows. Calls take over the same spot while they ring.", style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2))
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
