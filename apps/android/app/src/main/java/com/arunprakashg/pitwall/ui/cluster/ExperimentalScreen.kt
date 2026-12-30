package com.arunprakashg.pitwall.ui.cluster

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.TurnLeft
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.alerts.CrashCheck
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Side
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessRow
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.TextEntry
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import java.util.Locale

/**
 * Everything that nobody has confirmed on a bike, in one place: the crash check, and what is sent to the cluster.
 * That part's card says what is being sent, so the rider can hold it against what the bike shows.
 */
@Composable
fun ExperimentalScreen(onBack: () -> Unit, onOpenDiagnostics: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var nav by remember { mutableStateOf(settings.labsNav) }
    var route by remember { mutableStateOf(settings.labsRoute) }
    var music by remember { mutableStateOf(settings.labsMusic) }
    var caller by remember { mutableStateOf(settings.labsCaller) }
    var whatsApp by remember { mutableStateOf(settings.labsWhatsApp) }
    val buttons = remember { settings.clusterHandlebar }
    val showsCalls = remember { settings.callsOnCluster || settings.clusterHandlebar }
    var message by remember { mutableStateOf(settings.labsMessage) }
    var messageText by remember { mutableStateOf(settings.customMessage) }
    var access by remember { mutableStateOf(Labs.isListenerEnabled(context)) }
    var showDisclosure by remember { mutableStateOf(false) }
    val blocked = !access && (nav || music || caller || whatsApp)
    var crash by remember { mutableStateOf(settings.crashCheck) }
    val notifications = rememberAccess(Access.Notifications)
    val feels = remember { CrashCheck.hasSensor(context) }
    val model by BikeRepository.model.collectAsState()

    LifecycleResumeEffect(Unit) {
        access = Labs.isListenerEnabled(context)
        onPauseOrDispose { }
    }

    DetailScaffold(
        title = "Experimental",
        tag = "experimental",
        onBack = onBack,
        modifier = modifier,
        subtitle = "Not yet confirmed on a bike. They may not work, or get it wrong.",
    ) {
        // The page's own gap above and this heading's together would leave a hole at the top.
        BasicText("ON A RIDE", Modifier.padding(start = 8.dp, bottom = 8.dp), style = Pitwall.type.label.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = Pitwall.colors.text3))
        GroupCard {
            SwitchRow(
                "Crash check",
                if (feels) "Asks if you came off after a hard knock and a sudden stop. Logs your answer with the ride."
                else "This phone has no motion sensor to feel a knock with, so it can’t ask.",
                crash, "labs-crash", first = true, icon = Icons.Outlined.WarningAmber,
            ) {
                crash = it; settings.crashCheck = it
                CrashCheck.refresh()
                if (it && !notifications.allowed) notifications.ask()
            }
            if (crash) AccessRow(notifications, "It can only ask while Twistgrip is open", "crash-permission")
        }
        Spacer(Modifier.height(12.dp))
        CanAndCant()

        // The rest is for a cluster that can show it.
        if (!model.clusterFeatures) return@DetailScaffold
        Spacer(Modifier.height(32.dp))
        SentNow(nav, route, music, caller || whatsApp, message, access)

        // The fix comes up to the top while something that is on can't work without it.
        if (blocked) NotificationAccess(access, needed = true) { showDisclosure = true }

        SectionHeader("ON THE CLUSTER")
        GroupCard {
            SwitchRow(
                "Turn-by-turn directions", "Start a route in Google Maps and the next turn shows on the cluster",
                nav, "labs-nav", first = true, icon = Icons.Outlined.TurnRight,
            ) {
                nav = it; settings.labsNav = it
                if (!it) Guidance.stop()
                if (it && !access) showDisclosure = true
            }
            SwitchRow("Planned route", "The next turn of a route file you follow shows on the cluster", route, "labs-route", icon = Icons.Outlined.Route) {
                route = it; settings.labsRoute = it
                if (!it) Guidance.onRoute(null)
            }
            SwitchRow("Now playing", "The song, for a few seconds at each change", music, "labs-music", icon = Icons.Outlined.MusicNote) {
                music = it; settings.labsMusic = it
                if (it) Labs.resend()
                if (it && !access) showDisclosure = true
            }
            SwitchRow(
                "Caller’s name",
                if (caller && !showsCalls) "Turn on Call alert in Calls and music too" else "Who’s calling, instead of “Call”",
                caller, "labs-caller", icon = Icons.Outlined.Call,
            ) {
                caller = it; settings.labsCaller = it
                if (it && !access) showDisclosure = true
            }
            SwitchRow(
                "WhatsApp calls",
                if (whatsApp && !buttons) "Who’s calling. To use the bike’s buttons, turn on answering in Calls and music"
                else "Who’s calling, and the bike’s buttons to answer, reject and end it",
                whatsApp, "labs-whatsapp", icon = Icons.Outlined.Call,
            ) {
                whatsApp = it; settings.labsWhatsApp = it
                if (it && !access) showDisclosure = true
            }
            SwitchRow("Custom message", "A line of your own at switch-on", message, "labs-message", icon = Icons.AutoMirrored.Outlined.Notes) {
                message = it; settings.labsMessage = it
            }
            if (message) {
                TextEntry(
                    value = messageText,
                    onChange = { v ->
                        messageText = v.filter { it.isLetterOrDigit() && it.code < 128 || it == ' ' }.take(ClusterFrames.TEXT_MAX)
                        settings.customMessage = messageText
                    },
                    placeholder = "Ride safe",
                    tag = "custom-message",
                )
                Spacer(Modifier.height(16.dp))
            }
        }

        SectionHeader("CHECK IT ON YOUR BIKE")
        GroupCard {
            NavRow(
                "Try the arrows", "In Diagnostics. Each one stays for 5 seconds", Icons.Outlined.MonitorHeart, "experimental-diagnostics",
                onOpenDiagnostics, first = true,
            )
        }

        if (!blocked) NotificationAccess(access, needed = false) { showDisclosure = true }
    }

    if (showDisclosure) {
        AlertDialog(
            onDismissRequest = { showDisclosure = false },
            title = { Text("Notification access") },
            text = {
                Text(
                    "Twistgrip reads Google Maps’ navigation notification, the playing track, and the call notifications of your phone and WhatsApp, so it " +
                        "can show directions, songs and who’s calling on the cluster. Each only while its switch is on. It ignores your other notifications. Nothing is stored, and nothing leaves this phone except the line sent to your bike.",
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

@Composable
private fun CanAndCant() {
    val c = Pitwall.colors
    val words = Pitwall.type.callout.copy(lineHeight = 21.sp, color = c.text2)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp).testTag("crash-limits")) {
        BasicText("What it can and can’t do", style = rowTitle())
        Spacer(Modifier.height(6.dp))
        BasicText("It asks you, and keeps a record. It doesn’t call or message anyone.", style = words)
        Spacer(Modifier.height(8.dp))
        BasicText("It hasn’t been tried in a real crash. It can miss one, and it can ask after a pothole or a dropped phone.", style = words)
    }
}

@Composable
private fun NotificationAccess(access: Boolean, needed: Boolean, onAsk: () -> Unit) {
    val c = Pitwall.colors
    SectionHeader("PERMISSIONS")
    GroupCard {
        NavRow(
            "Notification access",
            if (access) "Allowed. Reads Google Maps directions, the playing song and who’s calling" else "Needed for directions, now playing and the caller’s name",
            Icons.Outlined.Notifications, "media-permission",
            { if (!access) onAsk() }, first = true, trailing = if (access) "ON" else "ALLOW",
            trailingColor = when { access -> c.accent; needed -> c.warn; else -> c.text3 }, chevron = false,
        )
    }
}

/** What is going to the cluster this moment, or why nothing is. */
@Composable
private fun SentNow(nav: Boolean, route: Boolean, music: Boolean, caller: Boolean, message: Boolean, access: Boolean) {
    val c = Pitwall.colors
    val link by BikeRepository.link.collectAsState()
    val guiding by Guidance.step.collectAsState()
    val step = guiding?.takeIf { nav || route }
    val track = Labs.nowPlaying.value?.takeIf { music }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp)) {
        DataLabel("SENT TO THE CLUSTER NOW")
        Spacer(Modifier.height(10.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.Black)
                .border(1.dp, c.text1.copy(alpha = 0.12f), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 14.dp)
                .semantics(mergeDescendants = true) {}.testTag("cluster-now"),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Without a bike on the link these are worked out but go nowhere, so they aren't called live.
            val live = link == LinkState.STREAMING
            if (step != null) {
                Sent(
                    when {
                        step.arriving -> Icons.Outlined.Flag
                        step.maneuver.side == Side.LEFT -> Icons.Outlined.TurnLeft
                        step.maneuver.side == Side.RIGHT -> Icons.Outlined.TurnRight
                        else -> Icons.Outlined.Navigation
                    },
                    distance(step.distanceM), Pitwall.type.numM, if (step.arriving) "Arriving" else step.maneuver.label, live,
                )
            }
            if (track != null) Sent(Icons.Outlined.MusicNote, track.first, rowTitle(), track.second, live)
            if (step == null && track == null) {
                Column {
                    BasicText("Nothing", style = rowTitle())
                    BasicText(
                        when {
                            nav && !access -> "Twistgrip can’t see Google Maps yet. Allow notification access."
                            music && !access -> "Twistgrip can’t see what’s playing yet. Allow notification access."
                            caller && !access -> "Twistgrip can’t see who’s calling yet. Allow notification access."
                            nav && music -> "Start a route in Google Maps, or play a song."
                            nav -> "Start a route in Google Maps."
                            route -> "Follow a route file that has turns in it. It's under Trips."
                            music -> "Play a song."
                            caller -> "The caller’s name goes when the phone rings."
                            message -> "Your message goes when the bike switches on."
                            else -> "Everything below is off."
                        },
                        style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
                    )
                }
            }
        }
    }
}

@Composable
private fun Sent(icon: ImageVector, title: String, titleStyle: TextStyle, sub: String, live: Boolean) {
    val c = Pitwall.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = if (live) c.accent else c.text2, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText(title, style = titleStyle.copy(color = c.text1), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) {
                BasicText(sub, style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        DataLabel(if (live) "LIVE" else "NO BIKE", color = if (live) c.accent else c.text2)
    }
}

/** In metres and kilometres, as the frame carries it, whatever units the rest of the app shows. */
private fun distance(m: Int) = if (m < 1000) "$m m" else String.format(Locale.UK, "%.1f km", m / 1000f)
