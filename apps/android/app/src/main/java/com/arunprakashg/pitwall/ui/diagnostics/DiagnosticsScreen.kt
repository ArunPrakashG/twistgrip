package com.arunprakashg.pitwall.ui.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MonitorHeart
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.cluster.Calls
import com.arunprakashg.pitwall.cluster.Cluster
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.cluster.Labs
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.ClusterFrames
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameFields
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.rememberStaleSeconds
import com.arunprakashg.pitwall.ui.health.engineTempNote
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One of each arrow code directions can send, for the step-through button. */
private val ARROWS = Maneuver.entries.distinctBy { it.code }
private fun Maneuver.named() = "${label.lowercase()} ($code)"
private const val ROWS = 6
private const val BARS = 30
private val Out = Color(0xFFFF8127)

/** Stream filter chips: label and the frame id they keep (null = all, "out" = phone to bike). */
private val CHIPS = listOf("All" to null, "5A 10" to "5A 10", "5A 11" to "5A 11", "5A 12" to "5A 12", "Out" to "out")

private fun FrameTap.Tapped.id() = FrameFields.id(bytes)
private fun FrameTap.Tapped.matches(filter: String?) = when (filter) {
    null -> true
    "out" -> out
    else -> !out && id() == filter
}

/**
 * The frame inspector: every frame to and from the bike (or the demo), decoded byte by byte, the
 * connection log, and buttons that exercise each cluster feature. With the demo running the
 * buttons only log, so nothing reaches a bike.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onOpenLiveData: (() -> Unit)? = null) {
    val context = LocalContext.current
    val c = Pitwall.colors
    val sent by Cluster.sent.collectAsState()
    val log by BikeLog.entries.collectAsState()
    var arrow by rememberSaveable { mutableIntStateOf(0) }
    var sentArrow by rememberSaveable { mutableIntStateOf(-1) }
    val toBike = Live.source == Source.Bike
    val exits = remember { exitReasons(context) }
    val clock = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    val mono = Pitwall.type.callout.copy(fontFamily = Pitwall.type.label.fontFamily, fontSize = 12.sp, color = c.text2)

    var playing by rememberSaveable { mutableStateOf(true) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var wire by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<FrameTap.Tapped?>(null) }
    var fieldIndex by remember { mutableIntStateOf(0) }
    var frames by remember { mutableStateOf(FrameTap.snapshot()) }

    // A few refreshes a second is plenty for eyes; the link writes far faster.
    val tick by remember { FrameTap.ticks() }.collectAsState(FrameTap.version)
    LaunchedEffect(tick, playing) { if (playing) frames = FrameTap.snapshot() }

    val shown = remember(frames, filter) { frames.asReversed().asSequence().filter { it.matches(filter) }.take(ROWS).toList() }
    val current = if (follow) {
        val want = selected?.let { if (it.out) "out" else it.id() } ?: filter ?: "5A 10"
        frames.lastOrNull { it.matches(want) } ?: frames.lastOrNull()
    } else {
        selected
    }

    DetailScaffold("Diagnostics", "diagnostics", onBack, modifier) {
        val quiet = rememberStaleSeconds()
        val (dot, words) = when (Live.source) {
            Source.Bike -> if (quiet == null) c.ok to "Live from the bike" else c.warn to "The bike has gone quiet: last frame $quiet s ago"
            Source.Demo -> c.coolant to "Demo bike: replaying the demo ride"
            Source.None -> c.warn to if (frames.isEmpty()) "No frames yet: link the bike or start the demo" else "Bike asleep: showing the last frames"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            BasicText(words, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        }
        BasicText(
            if (toBike) "Test buttons send to the bike" else "No bike linked: test frames are only logged",
            Modifier.padding(top = 4.dp),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
        )
        // Settings has one row for both: the raw readout opens from here, in debug builds.
        if (com.arunprakashg.pitwall.BuildConfig.DEBUG && onOpenLiveData != null) {
            Spacer(Modifier.height(16.dp))
            GroupCard {
                NavRow("Live data", "Debug builds only", Icons.Outlined.MonitorHeart, "open-live-data", onOpenLiveData, first = true)
            }
        }

        Section("STREAM · ${when (Live.source) { Source.Bike -> if (quiet == null) "LIVE" else "QUIET"; Source.Demo -> "REPLAY"; Source.None -> "IDLE" }}")
        Card {
            StreamHeader(frames, playing) { playing = !playing }
            Spacer(Modifier.height(12.dp))
            Bars(frames)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((label, id) in CHIPS) {
                    val on = filter == id
                    Box(
                        Modifier.heightIn(min = 44.dp).clickable(role = Role.Tab) { filter = id }.testTag("chip-$label"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            Modifier.height(32.dp).clip(Shapes.pill).background(if (on) c.text1 else c.bg2).padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (id != null) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(idColor(id)))
                                Spacer(Modifier.width(6.dp))
                            }
                            BasicText(label, style = Pitwall.type.label.copy(fontSize = 10.sp, color = if (on) c.bg0 else c.text2))
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Column(Modifier.testTag("diag-stream")) {
                if (shown.isEmpty()) {
                    BasicText("(no frames yet)", Modifier.padding(vertical = 12.dp), style = mono)
                }
                for (f in shown) {
                    val sel = f === current
                    Row(
                        Modifier.fillMaxWidth().height(44.dp)
                            .background(if (sel) Color.White.copy(alpha = 0.05f) else Color.Transparent)
                            .clickable { selected = f; follow = false; fieldIndex = 0 },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicText(time(f.atMs), Modifier.width(72.dp), style = mono.copy(fontSize = 10.sp, color = c.text3), maxLines = 1, softWrap = false)
                        DirBadge(f.out)
                        BasicText(f.id(), Modifier.width(52.dp), style = mono.copy(fontSize = 11.sp, color = idColor(if (f.out) "out" else f.id())), maxLines = 1, softWrap = false)
                        BasicText(
                            FrameFields.summary(f.bytes), Modifier.weight(1f),
                            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text1),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Section("DECODED")
        Card {
            if (current == null) {
                BasicText("Nothing to decode yet.", Modifier.padding(vertical = 16.dp), style = Pitwall.type.callout.copy(color = c.text3))
            } else {
                Decoded(
                    current, frames, wire, follow, fieldIndex,
                    onWire = { wire = it },
                    onFollow = { follow = !follow; if (follow) selected = current },
                    onField = { fieldIndex = it },
                    onCopy = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Frame", hex(if (wire) xored(current.bytes) else current.bytes)))
                        Toast.makeText(context, "Frame copied", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        Panel("CLUSTER TESTS") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Test call", onClick = { Calls.testCall(context) }, Modifier.fillMaxWidth().testTag("diag-test-call"), style = PillStyle.Secondary)
                PillButton(
                    "Next arrow: ${ARROWS[arrow].named()}",
                    onClick = {
                        Guidance.test(ARROWS[arrow].code)
                        sentArrow = arrow
                        arrow = (arrow + 1) % ARROWS.size
                    },
                    Modifier.fillMaxWidth().testTag("diag-arrow"),
                    style = PillStyle.Secondary,
                )
                PillButton(
                    "Test track",
                    onClick = {
                        Cluster.send(ClusterFrames.musicTitle("Twistgrip test"))
                        Cluster.send(ClusterFrames.musicArtist(BikeRepository.model.value.shortName))
                        Cluster.send(ClusterFrames.musicState(0, 42, 215, Labs.volume(context)))
                    },
                    Modifier.fillMaxWidth().testTag("diag-track"),
                    style = PillStyle.Secondary,
                )
            }
            // The button has moved on to the next arrow by now, so say which one the cluster was given.
            Note(
                if (sentArrow < 0) "Each arrow stays up for 5 seconds, to check against the cluster."
                else "Sent: ${ARROWS[sentArrow].named()}. It stays up for 5 seconds. Check that the cluster draws the same.",
            )
        }
        Spacer(Modifier.height(16.dp))

        Panel("SENT TO CLUSTER", trailing = {
            BasicText("Clear", Modifier.clickable { Cluster.clearLog() }.padding(8.dp).testTag("diag-clear-sent"), style = Pitwall.type.label.copy(color = c.text3))
        }) {
            if (sent.isEmpty()) {
                BasicText("(nothing yet)", style = mono)
            } else {
                Column(Modifier.testTag("diag-sent")) {
                    for (s in sent.asReversed()) {
                        BasicText("${clock.format(Date(s.atMs))}  ${s.text}${if (s.toBike) "  → bike" else ""}", style = mono)
                    }
                }
            }
        }

        Section("CONNECTION LOG · TODAY")
        Card {
            if (log.isEmpty()) {
                BasicText("(nothing yet)", Modifier.padding(vertical = 16.dp), style = mono)
            } else {
                Spacer(Modifier.height(8.dp))
                for (line in log.takeLast(10).asReversed()) LogRow(line)
                Spacer(Modifier.height(8.dp))
            }
        }

        // How the live fuel burn is scaled to this bike's gauge; the Fuel page refits it.
        Section("FUEL BURN")
        Card {
            val fitted = remember(Bikes.active.longValue) { Settings(context).fuelScaleRides }
            BasicText(
                if (fitted >= FuelFlow.MIN_RIDES) "Live fuel burn is tuned to your gauge from $fitted rides (x${String.format(Locale.US, "%.2f", FuelFlow.scale)})."
                else "Live fuel burn is a model. It tunes itself once ${FuelFlow.MIN_RIDES} rides or more have used ${FuelFlow.MIN_DROP_PCT}% of a tank between them.",
                Modifier.padding(vertical = 16.dp).testTag("fuel-calibration"),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2),
            )
        }

        Section("OPEN QUESTIONS")
        Card {
            QUESTIONS.forEachIndexed { i, q ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.bg2))
                Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(q.title, Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                        // Once a cold-start check settles the offset, the question is answered.
                        val settled = q.title == "Engine temperature" && com.arunprakashg.pitwall.protocol.EngineTemp.confirmed
                        val tagColor = if (settled) c.text2 else when (q.tone) { 1 -> c.warn; 2 -> c.coolant; else -> c.text2 }
                        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(tagColor.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                            BasicText(if (settled) "CONFIRMED" else q.tag, style = Pitwall.type.label.copy(fontSize = 9.sp, color = tagColor))
                        }
                    }
                    BasicText(q.body, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text2))
                    // What this bike's cluster sends now, moved here from Health; the cold-start check stays on Health.
                    if (q.title == "Engine temperature") {
                        BasicText(
                            engineTempNote(context), Modifier.testTag("temp-offset-note"),
                            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text1),
                        )
                    }
                }
            }
        }

        Section("LAST EXITS")
        Card {
            Column(Modifier.padding(vertical = 16.dp)) {
                if (exits.isEmpty()) BasicText("(none recorded)", style = mono)
                for (e in exits) BasicText(e, style = mono)
            }
        }

        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Copy log", onClick = {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("RTR310 log", BikeLog.text()))
                Toast.makeText(context, "Log copied", Toast.LENGTH_SHORT).show()
            }, Modifier.weight(1f).testTag("diag-copy-log"), style = PillStyle.Secondary, minHeight = 56.dp)
            PillButton("Export log", onClick = { exportLog(context) }, Modifier.weight(1f).testTag("diag-export"), minHeight = 56.dp)
        }
        Spacer(Modifier.height(8.dp))
        PillButton("Clear log", onClick = { BikeLog.clear(); FrameTap.clear() }, Modifier.fillMaxWidth(), style = PillStyle.Secondary)
    }
}

@Composable
private fun StreamHeader(frames: List<FrameTap.Tapped>, playing: Boolean, onToggle: () -> Unit) {
    val c = Pitwall.colors
    val now = frames.lastOrNull()?.atMs ?: 0L
    val lastSecond = frames.count { now - it.atMs < 1_000 }
    val recent = frames.filter { now - it.atMs < BARS * 1_000L }
    Row(verticalAlignment = Alignment.CenterVertically) {
        BasicText("$lastSecond", Modifier.width(52.dp).testTag("diag-fps"), style = Pitwall.type.numM.copy(fontSize = 38.sp, lineHeight = 44.sp, color = c.text1))
        Column(Modifier.weight(1f)) {
            BasicText("FRAMES A SECOND", style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.text3))
            BasicText(
                "${recent.count { !it.out }} in · ${recent.count { it.out }} out · ${BARS}s",
                style = Pitwall.type.label.copy(fontSize = 11.sp, color = c.text2),
            )
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(c.bg2)
                .clickable(onClickLabel = if (playing) "Pause the stream" else "Resume the stream", onClick = onToggle)
                .testTag("diag-pause"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                contentDescription = if (playing) "Pause" else "Resume",
                tint = if (playing) c.text1 else c.accent,
            )
        }
    }
}

/** Frames per second over the last [BARS] seconds; seconds with only outbound frames show in orange. */
@Composable
private fun Bars(frames: List<FrameTap.Tapped>) {
    val c = Pitwall.colors
    val now = frames.lastOrNull()?.atMs ?: 0L
    val ins = IntArray(BARS)
    val outs = IntArray(BARS)
    for (f in frames) {
        val ago = ((now - f.atMs) / 1_000).toInt()
        if (ago in 0 until BARS) { if (f.out) outs[BARS - 1 - ago]++ else ins[BARS - 1 - ago]++ }
    }
    val max = (0 until BARS).maxOf { ins[it] + outs[it] }.coerceAtLeast(1)
    Row(
        Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = "Frames per second over the last $BARS seconds" },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        for (i in 0 until BARS) {
            val n = ins[i] + outs[i]
            Box(
                Modifier.weight(1f).fillMaxHeight(n.toFloat() / max * 0.95f + 0.05f).clip(RoundedCornerShape(2.dp))
                    .background(if (n == 0) c.bg2 else if (ins[i] == 0) Out else c.accent),
            )
        }
    }
}

@Composable
private fun Decoded(
    f: FrameTap.Tapped, frames: List<FrameTap.Tapped>, wire: Boolean, follow: Boolean, fieldIndex: Int,
    onWire: (Boolean) -> Unit, onFollow: () -> Unit, onField: (Int) -> Unit, onCopy: () -> Unit,
) {
    val c = Pitwall.colors
    val fields = remember(f) { FrameFields.decode(f.bytes) }
    val prev = remember(f, frames) {
        frames.lastOrNull { it !== f && it.atMs <= f.atMs && it.out == f.out && it.id() == f.id() }
    }
    val changed = remember(f, prev) { prev?.let { FrameFields.changed(it.bytes, f.bytes) }.orEmpty() }
    val bytes = if (wire) xored(f.bytes) else f.bytes
    val fi = fieldIndex.coerceIn(0, (fields.size - 1).coerceAtLeast(0))
    val range = fields.getOrNull(fi)?.let { it.from..it.to } ?: IntRange.EMPTY

    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(f.id(), style = Pitwall.type.label.copy(fontSize = 15.sp, color = idColor(if (f.out) "out" else f.id())))
                Spacer(Modifier.width(10.dp))
                BasicText(FrameFields.kind(f.bytes), Modifier.testTag("diag-kind"), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                BasicText(time(f.atMs), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                Spacer(Modifier.width(8.dp))
                val (badge, badgeColor) = when {
                    f.out -> "SENT BY TWISTGRIP" to Out
                    Frame.checksumOk(f.bytes) -> "CHECKSUM OK" to c.accent
                    else -> "NO CHECKSUM" to c.text3
                }
                Box(Modifier.clip(RoundedCornerShape(4.dp)).background(badgeColor.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                    BasicText(badge, style = Pitwall.type.label.copy(fontSize = 9.sp, color = badgeColor))
                }
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Copy frame as hex", onClick = onCopy),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy frame", tint = c.text1, modifier = Modifier.size(18.dp)) }
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(Shapes.pill).background(c.bg2).padding(4.dp)) {
            for ((label, isWire) in listOf("Decoded" to false, "As sent" to true)) {
                val on = wire == isWire
                Box(
                    Modifier.clip(Shapes.pill).background(if (on) c.bg4 else Color.Transparent)
                        .clickable(role = Role.Tab) { onWire(isWire) }.padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag(if (isWire) "diag-as-sent" else "diag-decoded"),
                ) { BasicText(label, style = Pitwall.type.callout.copy(fontWeight = FontWeight.SemiBold, color = if (on) c.text1 else c.text3)) }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.heightIn(min = 44.dp).clickable(role = Role.Switch, onClick = onFollow).testTag("diag-follow"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.height(32.dp).clip(Shapes.pill).background(if (follow) c.accent.copy(alpha = 0.12f) else c.bg2).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (follow) c.accent else c.text4))
                Spacer(Modifier.width(7.dp))
                BasicText("FOLLOW", style = Pitwall.type.label.copy(fontSize = 10.sp, color = if (follow) c.accent else c.text3))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    val changedBytes = remember(f, prev) {
        val p = prev?.bytes ?: return@remember emptySet<Int>()
        (0 until Frame.SIZE).filter { p[it] != f.bytes[it] }.toSet()
    }
    FlowRow(
        Modifier.fillMaxWidth().semantics {
            contentDescription = "${f.id()} frame ${if (wire) "as sent" else "decoded"}: ${hex(bytes)}"
        }.testTag("diag-bytes"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = 10,
    ) {
        for (i in 0 until Frame.SIZE) {
            val inField = i in range
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                BasicText("$i", style = Pitwall.type.label.copy(fontSize = 8.sp, color = if (i in changedBytes) c.accent else c.text4))
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(7.dp)).background(if (inField) c.accentFill else c.bg2),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "%02X".format(bytes[i].toInt() and 0xFF),
                        style = Pitwall.type.label.copy(
                            fontSize = 12.sp,
                            color = when {
                                inField -> c.onAccent
                                i < 2 -> c.text3
                                i == 18 -> c.coolant
                                i == 19 -> c.text4
                                else -> c.text1
                            },
                        ),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    Row {
        BasicText(
            if (wire) "2–18 XORED WITH EA · REST AS IS" else "0–1 HEAD · 2–17 DATA · 18 ${if (f.out) "BLANK" else "SUM"} · 19 END",
            Modifier.weight(1f),
            style = Pitwall.type.label.copy(fontSize = 8.sp, letterSpacing = 0.sp, color = c.text4),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (changedBytes.isNotEmpty()) BasicText("CHANGED", style = Pitwall.type.label.copy(fontSize = 9.sp, color = c.accent))
    }
    Spacer(Modifier.height(8.dp))
    Column(Modifier.testTag("diag-fields")) {
        fields.forEachIndexed { i, field ->
            val on = i == fi
            val unsure = Regex("unknown| or ", RegexOption.IGNORE_CASE).containsMatchIn(field.value)
            Row(
                Modifier.fillMaxWidth().height(44.dp)
                    .background(if (on) c.accent.copy(alpha = 0.07f) else Color.Transparent)
                    .clickable { onField(i) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(field.label, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (field.label in changed) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(5.dp).clip(CircleShape).background(c.accent))
                    }
                }
                BasicText(
                    if (field.from == field.to) "[${field.from}]" else "[${field.from}–${field.to}]",
                    Modifier.width(48.dp),
                    style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3),
                )
                BasicText(
                    field.value, Modifier.width(128.dp),
                    style = Pitwall.type.callout.copy(color = if (unsure) c.warn else c.text1, textAlign = androidx.compose.ui.text.style.TextAlign.End),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (fields.isEmpty()) {
            BasicText(ClusterFrames.describe(f.bytes), Modifier.padding(vertical = 12.dp), style = Pitwall.type.callout.copy(color = c.text2))
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun DirBadge(out: Boolean) {
    val c = Pitwall.colors
    Box(
        Modifier.width(30.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(if (out) Out.copy(alpha = 0.14f) else c.bg2),
        contentAlignment = Alignment.Center,
    ) { BasicText(if (out) "OUT" else "IN", style = Pitwall.type.label.copy(fontSize = 8.sp, color = if (out) Out else c.text3)) }
}

/** One BikeLog line, "HH:mm:ss.SSS L Tag: message", as a timeline entry. */
@Composable
private fun LogRow(line: String) {
    val c = Pitwall.colors
    val time = line.take(8)
    val level = line.getOrNull(13)
    val rest = line.drop(15)
    val tag = rest.substringBefore(": ")
    val msg = rest.substringAfter(": ")
    val warn = level == 'W'
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (warn) c.warn else c.text4))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    msg.replaceFirstChar { it.uppercase() }, Modifier.weight(1f),
                    style = Pitwall.type.callout.copy(fontWeight = FontWeight.SemiBold, color = if (warn) c.warn else c.text1),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(10.dp))
                BasicText(time, style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3))
            }
            BasicText(tag, style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text3))
        }
    }
}

private class Question(val title: String, val tag: String, val body: String, val tone: Int)

private val QUESTIONS = listOf(
    Question(
        "Engine temperature", "OFFSET UNSURE",
        "Byte 13 of 5A 11 is the temperature plus an offset of 25 or 40. Twistgrip uses 25 until a known reading settles it.", 1,
    ),
    Question("Byte 14 of 5A 11", "UNKNOWN", "Jumps between values with no link to any control so far.", 0),
    Question("Fuel counter", "UNIT UNKNOWN", "Bytes 13–14 of 5A 12 count up even at idle. What one step means isn’t known yet.", 0),
    Question("Slower keep-alive", "UNTESTED", "Twistgrip writes every 2 s. Every 4 to 5 s would save battery but hasn’t been tried.", 2),
)

@Composable
private fun idColor(id: String): Color {
    val c = Pitwall.colors
    return when (id) {
        "5A 10" -> c.accent
        "5A 11" -> c.text1
        "5A 12" -> c.coolant
        "out" -> Out
        else -> c.text2
    }
}

@Composable
private fun Section(text: String) {
    Spacer(Modifier.height(32.dp))
    BasicText(text, Modifier.padding(start = 8.dp, bottom = 8.dp), style = Pitwall.type.label.copy(fontSize = 10.sp, letterSpacing = 1.4.sp, color = Pitwall.colors.text3))
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pitwall.colors.bg1).padding(horizontal = 16.dp), content = content)
}

private val timeFmt = SimpleDateFormat("HH:mm:ss.SS", Locale.US)
private fun time(ms: Long): String = synchronized(timeFmt) { timeFmt.format(Date(ms)).dropLast(1) }

private fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
private fun xored(b: ByteArray, key: Int = Frame.DEFAULT_KEY) = b.copyOf().also { Frame.xorInPlace(it, key) }

/** The connection log and the frames still in memory, through the share sheet. */
private fun exportLog(context: Context) {
    val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    val text = buildString {
        appendLine("Twistgrip diagnostics")
        appendLine()
        appendLine("Connection log")
        appendLine(BikeLog.text())
        appendLine()
        appendLine("Frames (plain)")
        for (f in FrameTap.snapshot()) {
            // Who called is the caller's business, and this file is for sending to other people.
            val bytes = if (f.out && f.bytes[1] == ClusterFrames.ID_CALLER.toByte()) "5B 43 (caller left out)" else hex(f.bytes)
            appendLine("${fmt.format(Date(f.atMs))} ${if (f.out) "OUT" else "IN "} $bytes")
        }
    }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Twistgrip diagnostics").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Export log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The last few times the process ended, newest first, e.g. "10-20 14:02  crash". */
private fun exitReasons(context: Context): List<String> {
    val am = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)
    return runCatching {
        am.getHistoricalProcessExitReasons(context.packageName, 0, 5).map { e ->
            val why = when (e.reason) {
                ApplicationExitInfo.REASON_CRASH -> "crash"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
                ApplicationExitInfo.REASON_ANR -> "not responding"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
                ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by user"
                ApplicationExitInfo.REASON_USER_STOPPED -> "force stopped"
                ApplicationExitInfo.REASON_EXIT_SELF -> "exited"
                ApplicationExitInfo.REASON_SIGNALED -> "killed"
                ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission changed"
                ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too much CPU"
                else -> "other (${e.reason})"
            }
            "${fmt.format(Date(e.timestamp))}  $why${e.description?.let { " · $it" }.orEmpty()}"
        }
    }.getOrDefault(emptyList())
}
