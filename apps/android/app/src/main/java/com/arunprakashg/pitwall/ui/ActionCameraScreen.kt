package com.arunprakashg.pitwall.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.cameras.ActionCamera
import com.arunprakashg.pitwall.cameras.CameraKind
import com.arunprakashg.pitwall.cameras.CameraPairing
import com.arunprakashg.pitwall.cameras.CameraPlan
import com.arunprakashg.pitwall.cameras.CameraRide
import com.arunprakashg.pitwall.cameras.CameraSettings
import com.arunprakashg.pitwall.cameras.CameraState
import com.arunprakashg.pitwall.cameras.CameraStatus
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessRow
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.ValuePill
import com.arunprakashg.pitwall.ui.common.ValueRow
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.delay

/** Card space in GB once there's more than one, else MB. */
internal fun cardSpace(mb: Long): String = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"

/** Minutes of video as "1 h 52" or "38 min". */
internal fun videoLeft(min: Long): String = if (min >= 60) "${min / 60} h ${"%02d".format(min % 60)}" else "$min min"

/** What is left of a wait as "4:32", from [CameraRide.clock]. */
@Composable
internal fun rememberCountdown(plan: CameraPlan): String {
    var now by remember(plan) { mutableLongStateOf(CameraRide.clock()) }
    LaunchedEffect(plan) {
        while (true) {
            now = CameraRide.clock()
            delay(((plan.atMs - now) % 1000).coerceIn(0, 999) + 1)
        }
    }
    val s = (plan.atMs - now + 999).coerceAtLeast(0) / 1000
    return "${s / 60}:${"%02d".format(s % 60)}"
}

private fun minutes(min: Int, none: String) = if (min == 0) none else "$min min"

/** The step after [now], round to the first. */
private fun List<Int>.after(now: Int) = this[(indexOf(now) + 1) % size]

/**
 * The rider's action camera: pair a DJI or a GoPro, then when it records with rides. Opening this page connects
 * the camera, so its battery and card show and Record now can check it works. It stays connected after the page
 * closes, and the Garage shows it, until the app has been off the screen for a few minutes.
 */
@Composable
fun ActionCameraScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { CameraSettings(context) }
    var version by remember { mutableIntStateOf(0) }   // bumps when pairing changes, to read settings again
    val paired = remember(version) { settings.paired }
    val state by ActionCamera.state.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(paired) { if (paired) ActionCamera.connect(context, keep = true) }

    DetailScaffold(
        title = "Action camera",
        tag = "action-camera",
        onBack = onBack,
        modifier = modifier,
        subtitle = if (paired) null
        else "Twistgrip starts your camera when a ride starts and stops it when the ride ends. The bike's link and your ride never wait on it.",
    ) {
        if (!paired) {
            fun associate(kind: CameraKind) {
                val activity = context as? ComponentActivity ?: return
                error = null
                CameraPairing.associate(activity, kind) { ok, msg -> if (ok) version++ else error = msg }
            }
            var wanted by rememberSaveable { mutableStateOf(CameraKind.DJI) }
            val nearby = rememberAccess(Access.Nearby, onRefused = { error = "Twistgrip needs Nearby devices to reach the camera" }) { asked -> if (asked) associate(wanted) }
            fun pair(kind: CameraKind) {
                wanted = kind
                if (nearby.allowed) associate(kind) else nearby.ask()
            }
            SectionHeader("PAIR A CAMERA")
            GroupCard {
                NavRow(
                    "DJI Osmo Action", "Action 4, 5 Pro, 6 and Osmo 360", null, "camera-pair-dji", { pair(CameraKind.DJI) },
                    first = true, trailing = "PAIR", trailingColor = Pitwall.colors.accent,
                )
                NavRow(
                    "GoPro", "HERO9 and later", null, "camera-pair-gopro", { pair(CameraKind.GOPRO) },
                    trailing = "PAIR", trailingColor = Pitwall.colors.accent,
                )
            }
            error?.let { Note(it, Modifier.testTag("camera-error")) }
            SectionHeader("BEFORE YOU PAIR")
            GroupCard {
                Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(
                        "DJI: switch the camera on, swipe down, open Settings, then Wireless connection, and make sure it's on.",
                        style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = Pitwall.colors.text2),
                    )
                    BasicText(
                        "GoPro: on the camera, open Preferences, then Wireless connections, then Connect device, and pick GoPro Quik.",
                        style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = Pitwall.colors.text2),
                    )
                }
            }
            Note("Pair opens Android's own device picker, as for the bike. A GoPro then shows Android's pairing prompt once.")
            return@DetailScaffold
        }

        val name = settings.name ?: settings.kind?.label ?: "Camera"
        val plan by CameraRide.plan.collectAsState()
        when (val s = state) {
            is CameraState.Allow -> AllowCard(s.code, onCancel = { ActionCamera.disconnect() })
            else -> StatusCard(name, s, plan)
        }

        var start by remember { mutableStateOf(settings.startWithRide) }
        var stop by remember { mutableStateOf(settings.stopWithRide) }
        var startAfter by remember { mutableIntStateOf(settings.startAfterMin) }
        var stopAfter by remember { mutableIntStateOf(settings.stopAfterMin) }
        var cooldown by remember { mutableIntStateOf(settings.cooldownMin) }
        SectionHeader("ON A RIDE")
        GroupCard {
            SwitchRow(
                "Start with the ride",
                when { !start -> "You start it yourself"; startAfter == 0 -> "Begins as soon as you set off"; else -> "Begins $startAfter min after you set off" },
                start, "camera-start-with-ride", first = true,
                value = if (!start) null else ({
                    ValuePill(minutes(startAfter, "At once"), "Start with the ride", "camera-start-after") {
                        startAfter = CameraSettings.START_STEPS.after(startAfter); settings.startAfterMin = startAfter
                    }
                }),
            ) { start = it; settings.startWithRide = it }
            SwitchRow(
                "Stop with the ride",
                when { !stop -> "You stop it yourself"; stopAfter == 0 -> "Stops as soon as the ride ends"; else -> "Keeps going for $stopAfter min, and carries on if you ride again" },
                stop, "camera-stop-with-ride",
                value = if (!stop) null else ({
                    ValuePill(minutes(stopAfter, "At once"), "Stop with the ride", "camera-stop-after") {
                        stopAfter = CameraSettings.STOP_STEPS.after(stopAfter); settings.stopAfterMin = stopAfter
                    }
                }),
            ) { stop = it; settings.stopWithRide = it }
            ValueRow(
                "Cooldown", if (cooldown == 0) "After a stop, it can start again straight away" else "After a stop, waits $cooldown min before it starts again",
                minutes(cooldown, "Off"), "camera-cooldown", off = cooldown == 0,
            ) { cooldown = CameraSettings.COOLDOWN_STEPS.after(cooldown); settings.cooldownMin = cooldown }
        }

        var low by remember { mutableIntStateOf(settings.lowBatteryPct) }
        var restart by remember { mutableStateOf(settings.restartWhenCool) }
        var tell by remember { mutableStateOf(settings.tellIfStops) }
        val notifications = rememberAccess(Access.Notifications)
        SectionHeader("LOOKING AFTER IT")
        GroupCard {
            ValueRow("Stop at low battery", "Leaves some charge for later", if (low == 0) "Off" else "$low%", "camera-low-battery", off = low == 0, first = true) {
                low = CameraSettings.LOW_BATTERY_STEPS.after(low); settings.lowBatteryPct = low
            }
            if (settings.kind == CameraKind.DJI) {   // a GoPro's heat isn't read yet
                SwitchRow("Start again once it cools down", "If it stopped because it was too hot", restart, "camera-restart-when-cool") {
                    restart = it; settings.restartWhenCool = it
                }
            }
            SwitchRow("Tell me if it stops", "When it stops by itself or drops out on a ride", tell, "camera-tell") {
                tell = it; settings.tellIfStops = it
                if (it && !notifications.allowed) notifications.ask()
            }
            if (tell) AccessRow(notifications, "So nothing tells you when the camera stops", "camera-allow-notifications")
        }

        SectionHeader("CAMERA")
        GroupCard {
            val ready = state as? CameraState.Ready
            val recording = ready?.status?.recording == true
            NavRow(
                "Record now", if (ready == null) "Once the camera is connected" else "What you start or stop here wins over the timers",
                null, "camera-record-now", { if (ready != null) CameraRide.byRider(!recording) },
                first = true, chevron = false,
                trailing = if (ready == null) null else if (recording) "STOP" else "START",
                trailingColor = Pitwall.colors.accent,
            )
            var confirmForget by remember { mutableStateOf(false) }
            NavRow(
                "Forget this camera", null, null, "camera-forget",
                { confirmForget = !confirmForget },
                titleColor = Pitwall.colors.text2, chevron = false,
            )
            AnimatedVisibility(confirmForget) {
                Confirm("Forget $name? To use it again, pair it again.", "Forget", "camera-forget-confirm", onCancel = { confirmForget = false }) {
                    confirmForget = false
                    CameraPairing.forget(context); version++
                }
            }
        }
    }
}

@Composable
private fun AllowCard(code: Int, onCancel: () -> Unit) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp).testTag("camera-allow"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DataLabel("ALLOW ON THE CAMERA", Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        BasicText(
            "%04d".format(code), Modifier.testTag("camera-allow-code"),
            style = Pitwall.type.numL.copy(fontSize = 44.sp, letterSpacing = 8.sp, color = c.accent),
        )
        Spacer(Modifier.height(6.dp))
        BasicText(
            "The camera is asking whether to let this phone connect. Check it shows the same code, then tap allow on the camera.",
            style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2, textAlign = TextAlign.Center),
        )
    }
    Spacer(Modifier.height(16.dp))
    PillButton("Cancel", onCancel, Modifier.fillMaxWidth(), style = PillStyle.Secondary)
    Note("Only the first time. After that the camera remembers this phone and connects without asking.")
}

@Composable
private fun StatusCard(name: String, state: CameraState, plan: CameraPlan?) {
    val c = Pitwall.colors
    val status: CameraStatus? = (state as? CameraState.Ready)?.status
    val waiting = status != null && plan is CameraPlan.Start
    val (word, wordColor) = when {
        status?.tooHot == true -> "TOO HOT" to c.warn
        status?.recording == true -> "RECORDING" to c.accent
        waiting -> "WAITING" to c.accent
        status != null -> "READY" to c.accent
        state is CameraState.Connecting -> "CONNECTING" to c.text3
        else -> "NOT CONNECTED" to c.text3
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp).testTag("camera-status")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val dot = Modifier.size(8.dp).clip(CircleShape)
            Box(
                when {
                    waiting -> dot.border(1.5.dp, c.accent, CircleShape)
                    status != null -> dot.background(c.accent)
                    else -> dot.border(1.5.dp, c.text4, CircleShape)
                },
            )
            Spacer(Modifier.width(10.dp))
            BasicText(name, Modifier.weight(1f), style = rowTitle().copy(fontSize = 16.sp))
            DataLabel(word, Modifier.testTag("camera-state"), color = wordColor)
        }
        if (status != null) {
            if (plan != null) PlanBlock(plan)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("BATTERY", status.batteryPct?.let { "$it%" }, Modifier.weight(1f).fillMaxHeight())
                Stat("CARD FREE", status.freeMb?.let(::cardSpace), Modifier.weight(1f).fillMaxHeight())
                if (status.freeMinutes != null) Stat("VIDEO LEFT", videoLeft(status.freeMinutes), Modifier.weight(1f).fillMaxHeight())
            }
            if (status.tooHot) Note("The camera says it's too hot to record. Give it shade and air.")
        } else {
            Spacer(Modifier.height(6.dp))
            BasicText(
                when (state) {
                    is CameraState.Failed -> state.reason
                    is CameraState.Connecting -> "Looking for the camera. Switch it on and keep it close."
                    else -> "Not connected. Twistgrip connects during rides and when you open this page."
                },
                Modifier.testTag("camera-detail"),
                style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
            )
            if (state is CameraState.Failed) {
                val context = LocalContext.current
                // Without Nearby devices, trying again can't work: ask for it, then connect.
                val nearby = rememberAccess(Access.Nearby) { ActionCamera.connect(context, keep = true) }
                Spacer(Modifier.height(12.dp))
                PillButton(
                    if (nearby.allowed) "Try again" else "Allow Nearby devices",
                    { if (nearby.allowed) ActionCamera.connect(context, keep = true) else nearby.ask() },
                    Modifier.fillMaxWidth().testTag("camera-retry"), style = PillStyle.Secondary,
                )
            }
        }
    }
}

/** What the camera does by itself next: the time left, why, and the ways out of it. */
@Composable
private fun PlanBlock(plan: CameraPlan) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val left = rememberCountdown(plan)
    Spacer(Modifier.height(14.dp))
    Column(Modifier.semantics(mergeDescendants = true) {}.testTag("camera-plan")) {
        DataLabel(if (plan is CameraPlan.Stop) "STOPS IN" else "STARTS IN")
        BasicText(left, style = Pitwall.type.numL.copy(fontSize = 52.sp, lineHeight = 54.sp, color = c.text1))
        Spacer(Modifier.height(4.dp))
        BasicText(
            when (plan) {
                is CameraPlan.Stop -> "Ride again before then and it just carries on."
                is CameraPlan.Start -> when (plan.why) {
                    CameraPlan.Why.RideStarted -> "The ride has just started."
                    CameraPlan.Why.Cooldown -> "It stopped less than ${CameraSettings(context).cooldownMin} min ago."
                    CameraPlan.Why.Heat -> "It got too hot and stopped. This gives it time to cool down."
                }
            },
            style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
        )
    }
    Spacer(Modifier.height(14.dp))
    when (plan) {
        // As tall as each other, also where a small screen or large text wraps one of them.
        is CameraPlan.Stop -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Stop now", CameraRide::stopNow, Modifier.weight(1f).fillMaxHeight().testTag("camera-stop-now"), style = PillStyle.Secondary)
            PillButton("Keep recording", CameraRide::keepRecording, Modifier.weight(1f).fillMaxHeight().testTag("camera-keep"), style = PillStyle.Secondary)
        }
        is CameraPlan.Start -> PillButton("Start now", { CameraRide.byRider(true) }, Modifier.fillMaxWidth().testTag("camera-start-now"))
    }
}

/** One number on the status card, with its label above; a dash when the camera doesn't say. */
@Composable
private fun Stat(label: String, value: String?, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(c.bg0).border(1.dp, c.bg3, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
    ) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(value ?: "—", style = Pitwall.type.numM.copy(fontSize = 24.sp, color = if (value == null) c.text3 else c.text1))
    }
}
