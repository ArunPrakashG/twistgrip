package com.arunprakashg.pitwall.ui.cluster

import android.os.BatteryManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.PhoneMissed
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.account.RiderName
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.Switchable
import com.arunprakashg.pitwall.ui.common.TextEntry
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.ClusterSetup
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * What Pitwall puts on the bike's display: a live preview, the rider name, Labs (frames from TVS's
 * code nobody has tried on an RTR 310), and the link's figures. Calls and media are in Settings.
 */
@Composable
fun ClusterScreen(onBack: () -> Unit, onOpenInspector: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = Pitwall.colors
    val settings = remember { Settings(context) }
    val link by BikeRepository.link.collectAsState()
    val version by ClusterSetup.version.collectAsState()
    val model by BikeRepository.model.collectAsState()

    var name by remember { mutableStateOf(settings.riderName) }
    val who = remember { settings.callsOnCluster }
    val handlebar = remember { settings.clusterHandlebar }
    val missed = remember { settings.clusterMissed }
    val voice = remember { settings.clusterVoice }
    var labs by remember { mutableStateOf(settings.labsOn) }
    val nav = remember { settings.labsNav }
    val music = remember { settings.labsMusic }
    var message by remember { mutableStateOf(settings.labsMessage) }
    var messageText by remember { mutableStateOf(settings.customMessage) }

    // Recomputed whenever a setting below changes or the bike confirms a switch-on.
    val pending = remember(version, name, labs, message, messageText) { ClusterSetup.pending(settings) }

    var callPreview by remember { mutableIntStateOf(0) }
    var replay by remember { mutableIntStateOf(0) }

    DetailScaffold(
        "Cluster", "cluster", onBack, modifier,
        subtitle = "What Twistgrip puts on your bike’s display.",
        trailing = { DataLabel("CLUSTER LINK") },
    ) {
        if (!model.clusterFeatures) {
            HeldBack(model.shortName)
            return@DetailScaffold
        }
        StatusRow(link, settings, version, pending)
        Spacer(Modifier.height(16.dp))
        ClusterPreview(
            name = ClusterFrames.clusterText(name).uppercase(),
            showMissed = missed, showVoice = voice,
            slot = when {
                !labs -> null
                nav -> Slot.Nav
                music -> Slot.Music
                message -> Slot.Message(ClusterFrames.clusterText(messageText).uppercase())
                else -> null
            },
            caller = if (who) "HOME" else "CALLING",
            callHint = if (handlebar) "ANSWER OR REJECT ON THE SWITCH" else "ANSWER ON YOUR PHONE",
            callPreview = callPreview,
            replay = replay,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Preview a call", Icons.Outlined.Call, Modifier.weight(1f).testTag("preview-call")) { callPreview++ }
            GhostButton("Replay switch-on", Icons.Outlined.PowerSettingsNew, Modifier.weight(1f).testTag("replay-switch-on")) { replay++ }
        }

        SectionHeader("ON THE DISPLAY")
        GroupCard {
            val shown = ClusterFrames.clusterText(name)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.Bottom) {
                BasicText("Rider name", Modifier.weight(1f), style = rowTitle())
                BasicText(
                    "${shown.length} / ${ClusterFrames.TEXT_MAX}",
                    style = Pitwall.type.label.copy(color = if (shown.length >= ClusterFrames.TEXT_MAX) c.warn else c.text3),
                )
            }
            Spacer(Modifier.height(8.dp))
            TextEntry(
                value = name,
                onChange = { v ->
                    name = RiderName.typed(v)
                    RiderName.set(context, name)
                },
                placeholder = "Your name",
                tag = "rider-name",
            )
            BasicText(
                "Your one name: your groups see it too. The cluster shows its letters and numbers, in capitals, up to ${ClusterFrames.TEXT_MAX}.",
                Modifier.padding(top = 8.dp, bottom = 12.dp),
                style = rowSub(),
            )
            RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText("Clock", style = rowTitle())
                    BasicText("Kept in time by your phone. The cluster takes 12-hour time only.", style = rowSub())
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier.clip(Shapes.pill).background(c.bg2).padding(4.dp),
                ) {
                    Box(Modifier.clip(Shapes.pill).background(c.bg4).padding(horizontal = 18.dp, vertical = 8.dp)) {
                        BasicText("12 h", style = Pitwall.type.callout.copy(fontWeight = FontWeight.SemiBold, color = c.text1))
                    }
                }
            }
        }

        SectionHeader("LABS · UNTESTED", color = c.warn)
        GroupCard(Modifier.border(1.dp, c.warn.copy(alpha = 0.28f), RoundedCornerShape(24.dp))) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(c.warn.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Science, contentDescription = null, tint = c.warn, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(12.dp))
                Switchable(
                    "Try Labs features", null, labs, "labs-toggle", track = c.warn, modifier = Modifier.weight(1f),
                ) {
                    labs = it; settings.labsOn = it
                }
            }
            BasicText(
                "These messages are in the official app’s code but haven’t been tried on an ${model.shortName} yet. " +
                    "Twistgrip won’t send them unless you switch Labs on.",
                Modifier.padding(bottom = 12.dp),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
            )
            val dim = if (labs) 1f else 0.4f
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = false) {}) {
                RowDivider()
                val level = Live.backlight.intValue
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).alpha(dim), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText("Backlight", style = rowTitle())
                        BasicText(
                            if (level == Telemetry.UNKNOWN) "Read from the bike once it’s linked" else "Read from the bike. Change it on the cluster.",
                            style = rowSub(),
                        )
                    }
                    BasicText(
                        if (level == Telemetry.UNKNOWN) "–" else "Level $level",
                        Modifier.testTag("backlight-level"),
                        style = Pitwall.type.bodyStrong.copy(color = c.text1),
                    )
                }
                SwitchRow("Custom message", "A line of your own, like “RIDE SAFE”", labs && message, "labs-message", enabled = labs) {
                    message = it; settings.labsMessage = it
                }
                if (labs && message) {
                    TextEntry(
                        value = messageText,
                        onChange = { v ->
                            messageText = v.filter { it.isLetterOrDigit() && it.code < 128 || it == ' ' }.take(ClusterFrames.TEXT_MAX)
                            settings.customMessage = messageText
                        },
                        placeholder = "Ride safe",
                        tag = "custom-message",
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        SectionHeader("LINK")
        LinkCard(link, settings, version, pending, onOpenInspector)
    }
}

@Composable
private fun StatusRow(link: LinkState, settings: Settings, version: Int, pending: Int) {
    val c = Pitwall.colors
    val hm = remember(Clock.twentyFour) { Clock.formatter(Clock.hm) }
    val (dot, words) = remember(link, version, Live.source) {
        when {
            Live.source == Source.Demo -> c.coolant to "Demo bike: nothing is sent"
            link == LinkState.STREAMING -> c.ok to "Linked since ${hm.format(Date(settings.linkStartMs))}"
            link == LinkState.NOT_PAIRED -> c.text4 to "No bike paired"
            settings.linkEndMs > 0 -> c.warn to "Bike asleep since ${hm.format(Date(settings.linkEndMs))}"
            else -> c.warn to "Waiting for the bike"
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        BasicText(words, Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.height(28.dp).clip(Shapes.pill)
                .background(if (pending > 0) c.accent.copy(alpha = 0.14f) else c.bg2)
                .padding(horizontal = 12.dp)
                .testTag("cluster-pending"),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                if (pending > 0) "$pending ${if (pending > 1) "changes" else "change"} waiting" else "Up to date",
                style = Pitwall.type.callout.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (pending > 0) c.accent else c.text3),
            )
        }
    }
}

private sealed interface Slot {
    data object Nav : Slot
    data object Music : Slot
    data class Message(val text: String) : Slot
}

/** A drawing of the cluster's phone screen with what Pitwall would put on it. Not a mirror of the bike. */
@Composable
private fun ClusterPreview(
    name: String, showMissed: Boolean, showVoice: Boolean, slot: Slot?,
    caller: String, callHint: String, callPreview: Int, replay: Int,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val mono = Pitwall.type.label.copy(fontSize = 9.sp, lineHeight = 12.sp)
    val now by produceState(Calendar.getInstance()) {
        while (true) { value = Calendar.getInstance(); delay(10_000) }
    }
    val battery = remember { context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 0 }
    val h = now.get(Calendar.HOUR).let { if (it == 0) 12 else it }
    val clock = "%d:%02d".format(h, now.get(Calendar.MINUTE))
    val ampm = if (now.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
    val date = SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(now.time).uppercase()

    // Switch-on: the name types itself out, as the cluster does after WELCOME.
    var typed by remember { mutableIntStateOf(Int.MAX_VALUE) }
    LaunchedEffect(replay) {
        if (replay == 0) return@LaunchedEffect
        for (i in 0..name.length) { typed = i; delay(90) }
        delay(600)
        typed = Int.MAX_VALUE
    }
    val callBar = remember { Animatable(0f) }
    var calling by remember { mutableStateOf(false) }
    LaunchedEffect(callPreview) {
        if (callPreview == 0) return@LaunchedEffect
        calling = true
        callBar.snapTo(1f)
        callBar.animateTo(0f, tween(4_500, easing = LinearEasing))
        calling = false
    }
    val callAlpha by animateFloatAsState(if (calling) 1f else 0f, tween(200), label = "call")
    val shownName = name.take(typed)

    val describe = buildString {
        append("Cluster preview: $clock $ampm, $date, phone battery $battery%")
        if (name.isNotEmpty()) append(", welcome $name")
        if (showMissed && Cluster.missedCalls > 0) append(", ${Cluster.missedCalls} missed calls")
        if (calling) append(", incoming call from $caller")
    }
    Box(
        Modifier.fillMaxWidth().height(176.dp).clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1C1D22), Color(0xFF0C0D10))))
            .padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                .background(Brush.radialGradient(listOf(Color(0xFF101216), Color(0xFF040506))))
                .semantics { contentDescription = describe }
                .testTag("cluster-preview"),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(clock, style = Pitwall.type.numM.copy(fontSize = 22.sp, lineHeight = 24.sp, color = c.text1))
                Spacer(Modifier.width(4.dp))
                BasicText(ampm, style = mono.copy(color = c.text2))
                Spacer(Modifier.weight(1f))
                BasicText("$battery%", style = mono.copy(color = c.text2))
            }
            BasicText(date, Modifier.align(Alignment.TopCenter).padding(top = 18.dp), style = mono.copy(color = c.text3))
            BasicText("WELCOME", Modifier.align(Alignment.TopCenter).padding(top = 54.dp), style = mono.copy(letterSpacing = 2.sp, color = c.text3))
            BasicText(
                shownName.ifEmpty { if (typed == Int.MAX_VALUE) "RIDER" else "" },
                Modifier.align(Alignment.TopCenter).padding(top = 68.dp, start = 16.dp, end = 16.dp),
                style = Pitwall.type.titleL.copy(
                    fontSize = (300f / (name.length.coerceAtLeast(1) * 0.74f)).coerceIn(17f, 34f).sp,
                    lineHeight = 44.sp, letterSpacing = 1.sp,
                    color = if (name.isEmpty()) c.text4 else c.text1,
                ),
                maxLines = 1,
            )
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 120.dp).height(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.alpha(if (showMissed) 1f else 0f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Outlined.PhoneMissed, contentDescription = null, tint = c.danger, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    BasicText("${Cluster.missedCalls}", style = mono.copy(fontSize = 11.sp, color = c.text1))
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    when (slot) {
                        Slot.Nav -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.TurnRight, contentDescription = null, tint = c.accent, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            BasicText("250 M", style = mono.copy(color = c.text1))
                        }
                        Slot.Music -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = c.accent, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(6.dp))
                            BasicText("NOW PLAYING", style = mono.copy(color = c.text1))
                        }
                        is Slot.Message -> BasicText(slot.text, style = mono.copy(letterSpacing = 1.5.sp, color = c.accent))
                        null -> {}
                    }
                }
                Row(Modifier.alpha(if (showVoice) 1f else 0f), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Mic, contentDescription = null, tint = c.coolant, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(5.dp))
                    BasicText("VOICE", style = mono.copy(color = c.text2))
                }
            }
            if (callAlpha > 0f) {
                Box(
                    Modifier.fillMaxSize().padding(top = 44.dp).alpha(callAlpha)
                        .background(Brush.verticalGradient(listOf(Color(0xF7040506), Color(0xFF040506))))
                        .testTag("call-overlay"),
                ) {
                    Box(
                        Modifier.padding(start = 16.dp, top = 18.dp).size(44.dp).clip(CircleShape).background(c.accentFill),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Call, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(20.dp)) }
                    Column(Modifier.padding(start = 76.dp, top = 14.dp, end = 12.dp)) {
                        BasicText("INCOMING CALL", style = mono.copy(letterSpacing = 1.5.sp, color = c.text3))
                        BasicText(caller, style = Pitwall.type.titleM.copy(fontSize = 26.sp, lineHeight = 32.sp, color = c.text1), maxLines = 1)
                        BasicText(callHint, style = mono.copy(color = c.text2))
                    }
                    Box(
                        Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                            .fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.08f)),
                    ) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(callBar.value).background(c.accentFill))
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkCard(link: LinkState, settings: Settings, version: Int, pending: Int, onOpenInspector: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val hm = remember(Clock.twentyFour) { Clock.formatter(Clock.hm) }
    // Re-read every few seconds while open: the count grows with each keep-alive.
    val sent by produceState(ClusterSetup.sentToday(context), version) {
        while (true) { value = ClusterSetup.sentToday(context); delay(2_000) }
    }
    val last = remember(link, version) {
        val start = settings.linkStartMs
        val end = settings.linkEndMs
        when {
            start == 0L -> "Never"
            link == LinkState.STREAMING -> "Now, since ${hm.format(Date(start))}"
            else -> {
                val day = if (android.text.format.DateUtils.isToday(start)) "Today" else SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(start))
                if (end > start) "$day, ${hm.format(Date(start))} – ${hm.format(Date(end))}" else "$day, ${hm.format(Date(start))}"
            }
        }
    }
    GroupCard {
        Spacer(Modifier.height(8.dp))
        Fact("Last connected", last, first = true)
        Fact("Keep-alive", "Every 2 s while linked")
        Fact("Sent today", "%,d %s".format(sent, if (sent == 1) "message" else "messages"))
        Fact(
            "Waiting to send",
            if (pending > 0) "$pending ${if (pending > 1) "changes" else "change"}, on switch-on" else "Nothing",
            color = if (pending > 0) c.accent else c.text1,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp))
                .background(c.bg2).clickable(role = Role.Button, onClick = onOpenInspector)
                .padding(horizontal = 12.dp).testTag("open-inspector"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(c.bg3), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Code, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                BasicText("Frame inspector", style = rowTitle())
                BasicText("Every message, decoded", style = rowSub())
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
        }
    }
}

// --- small pieces, shaped like the board ---

@Composable
private fun Fact(label: String, value: String, first: Boolean = false, color: Color = Pitwall.colors.text1) {
    val c = Pitwall.colors
    if (!first) RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.callout.copy(color = c.text2))
        BasicText(value, style = Pitwall.type.callout.copy(fontWeight = FontWeight.SemiBold, color = color))
    }
}

@Composable
private fun GhostButton(text: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Pitwall.colors
    Row(
        modifier.height(44.dp).clip(Shapes.pill).background(c.bg2).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = c.text1, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        BasicText(text, style = Pitwall.type.callout.copy(fontWeight = FontWeight.SemiBold, color = c.text1))
    }
}

/** Models nobody has ridden with Twistgrip: the display extras are never sent, so there's nothing to set. */
@Composable
private fun HeldBack(shortName: String) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.warn.copy(alpha = 0.10f))
            .border(1.dp, c.warn.copy(alpha = 0.4f), RoundedCornerShape(16.dp)).padding(16.dp).testTag("cluster-held-back"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText("Extras are held back for the $shortName", style = rowTitle().copy(color = c.warn))
        BasicText(
            "Those messages are only known to be right for the bike they were captured on. Twistgrip sends none of them until yours has been checked.",
            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
        )
    }
    SectionHeader("ALWAYS ON")
    GroupCard {
        HeldRow("Live data", "Speed, revs, fuel, faults and trips, read from the bike", on = true, first = true)
        HeldRow("Keep-alive", "The one message that keeps the cluster talking", on = true)
    }
    SectionHeader("HELD BACK")
    GroupCard {
        HeldRow("Rider name", null, on = false, first = true)
        HeldRow("Clock", null, on = false)
        HeldRow("Calls and voice", null, on = false)
        HeldRow("Music", null, on = false)
        HeldRow("Navigation arrows", null, on = false)
    }
    BasicText(
        "Held back means Twistgrip never sends them. It isn’t a setting. Labs stays off for the same reason.",
        Modifier.padding(top = 12.dp),
        style = rowSub(),
    )
}

@Composable
private fun HeldRow(title: String, sub: String?, on: Boolean, first: Boolean = false) {
    val c = Pitwall.colors
    if (!first) RowDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            BasicText(title, style = rowTitle().copy(color = if (on) c.text1 else c.text3))
            if (sub != null) BasicText(sub, style = rowSub())
        }
        BasicText(if (on) "ON" else "OFF", style = Pitwall.type.label.copy(fontSize = 10.sp, color = if (on) c.accent else c.text4))
    }
}
