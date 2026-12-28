package com.arunprakashg.pitwall.ui.learn

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.cluster.FrameTap
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Learn.Outcome
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.firstrun.Cta
import com.arunprakashg.pitwall.ui.firstrun.Mono
import com.arunprakashg.pitwall.ui.firstrun.TextLink
import kotlinx.coroutines.delay

private enum class Page { INTRO, LIST, STEP, RESULT }

/**
 * Teach Pitwall your bike. The app already has the decoders; this asks the rider to press and release
 * each control while it listens, and to compare three readings with the cluster. Read only: it sends
 * nothing but the keep-alive the link already sends.
 */
@Composable
fun LearnScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val model by BikeRepository.model.collectAsState()
    var results by remember(model.id, Bikes.active.longValue) { mutableStateOf(settings.learn(model.id)) }
    var page by rememberSaveable { mutableStateOf(if (settings.learn().done == 0) Page.INTRO else Page.LIST) }
    var stepId by rememberSaveable { mutableStateOf(Learn.steps.first().id) }

    fun answer(id: String, o: Outcome?) {
        results = if (o == null) results else results.with(id, o)
        settings.setLearn(results, model.id)
    }

    fun goNext(from: Int) {
        val after = Learn.steps.drop(from + 1).firstOrNull { results[it.id] == null } ?: results.next
        if (after == null) page = Page.RESULT else { stepId = after.id; page = Page.STEP }
    }

    Box(modifier.fillMaxSize().background(Pitwall.colors.bg0)) {
        when (page) {
            Page.INTRO -> IntroPage(
                modelName = model.shortName,
                onStart = { stepId = (results.next ?: Learn.steps.first()).id; page = Page.STEP },
                onLater = onBack,
            )
            Page.LIST -> ListPage(
                model = model,
                results = results,
                onBack = onBack,
                onOpen = { stepId = it; page = Page.STEP },
                onContinue = { if (results.complete) page = Page.RESULT else { stepId = results.next!!.id; page = Page.STEP } },
            )
            Page.STEP -> {
                val step = Learn.step(stepId) ?: Learn.steps.first()
                val index = Learn.steps.indexOf(step)
                StepPage(
                    step = step.on(model), index = index, results = results,
                    onClose = { page = Page.LIST },
                    onAnswer = { o -> answer(step.id, o); goNext(index) },
                    onSkip = { goNext(index) },
                )
            }
            Page.RESULT -> ResultPage(
                modelName = model.shortName,
                results = results,
                onChecklist = { page = Page.LIST },
                onDone = onBack,
                onExport = { share(context, model.name, results.report(model)) },
            )
        }
    }
}

private fun share(context: android.content.Context, name: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "$name checked with Twistgrip").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Share report"))
}

// ---- intro -------------------------------------------------------------------------------------

@Composable
private fun IntroPage(modelName: String, onStart: () -> Unit, onLater: () -> Unit) {
    val c = Pitwall.colors
    val link by BikeRepository.link.collectAsState()
    val connected = link == LinkState.STREAMING
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("learn-intro")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(72.dp))
            Mono("LEARN YOUR BIKE", color = c.accent)
            Spacer(Modifier.height(10.dp))
            BasicText("Teach Twistgrip your $modelName", Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
            Spacer(Modifier.height(10.dp))
            BasicText(
                "Twistgrip already knows how to listen. Now it checks that your bike says what it should.",
                style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = c.text2),
            )
            Spacer(Modifier.height(24.dp))
            Fact("Press, then release", "You'll be asked to use each control once while Twistgrip watches the bike.")
            Spacer(Modifier.height(14.dp))
            Fact("It only listens", "Nothing is sent to the bike except the keep-alive.")
            Spacer(Modifier.height(14.dp))
            Fact("About four minutes", "${Learn.steps.size} checks. Skip any, and come back later.")
            Spacer(Modifier.height(28.dp))
            Mono("BEFORE YOU START")
            Spacer(Modifier.height(10.dp))
            Precheck("Key ON, engine off", true)
            Precheck("Bike parked and steady, on its stand", true)
            Precheck(if (connected) "Phone connected to the cluster" else "Phone not connected to the cluster yet", connected)
        }
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cta("Start", onStart, tag = "learn-start")
            TextLink("Not now", onLater, tag = "learn-later")
        }
    }
}

@Composable
private fun Fact(title: String, sub: String) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(c.accent))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3))
        }
    }
}

@Composable
private fun Precheck(text: String, ok: Boolean) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (ok) Icons.Outlined.Check else Icons.Outlined.Warning, contentDescription = null, tint = if (ok) c.accent else c.warn, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        BasicText(text, style = Pitwall.type.body.copy(fontSize = 14.sp, color = if (ok) c.text1 else c.text2))
    }
}

// ---- checklist ---------------------------------------------------------------------------------

@Composable
private fun ListPage(model: ModelProfile, results: Learn.Results, onBack: () -> Unit, onOpen: (String) -> Unit, onContinue: () -> Unit) {
    val c = Pitwall.colors
    val next = results.next
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("learn-list")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Outlined.Close, "Close", onBack, "learn-list-close")
                Spacer(Modifier.width(14.dp))
                Mono("LEARN YOUR BIKE")
            }
            Spacer(Modifier.height(8.dp))
            BasicText("Your ${model.shortName}", Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                BasicText("${results.done} of ${results.total} checked", style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text2), modifier = Modifier.testTag("learn-count"))
                if (!results.complete) Mono("ABOUT ${Learn.minutesLeft(results.done)} MIN LEFT")
            }
            Spacer(Modifier.height(8.dp))
            Segments(results, currentId = next?.id)
            Spacer(Modifier.height(24.dp))
            Learn.Group.entries.forEach { g ->
                val inGroup = Learn.steps.filter { it.group == g }.map { it.on(model) }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Mono(g.label.uppercase())
                    Mono("${inGroup.count { results[it.id] != null }} / ${inGroup.size}")
                }
                Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1)) {
                    inGroup.forEachIndexed { i, s ->
                        if (i > 0) RowDivider()
                        CheckRow(s, results[s.id], isNext = s.id == next?.id, onClick = { onOpen(s.id) })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Box(Modifier.padding(vertical = 12.dp)) {
            Cta(
                if (results.complete) "See what Twistgrip learned" else "Continue with ${next?.let { shortTitle(it) }}",
                onContinue, tag = "learn-continue",
            )
        }
    }
}

internal fun shortTitle(step: Learn.Step): String = step.label

@Composable
private fun CheckRow(step: Learn.Step, outcome: Outcome?, isNext: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp).testTag("learn-row-${step.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StateDot(outcome, isNext)
        Spacer(Modifier.width(14.dp))
        BasicText(shortTitle(step), Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (outcome == null && !isNext) c.text2 else c.text1))
        val tail = when (outcome) {
            Outcome.SEEN -> step.where
            Outcome.SAME -> "MATCHES"
            Outcome.DIFFERENT -> "DIFFERENT"
            Outcome.NONE -> "NOTHING SEEN"
            null -> if (isNext) "UP NEXT" else step.where
        }
        Mono(tail, color = if (outcome == Outcome.DIFFERENT) c.warn else if (isNext) c.accent else c.text3)
    }
}

@Composable
private fun StateDot(outcome: Outcome?, isNext: Boolean) {
    val c = Pitwall.colors
    when {
        outcome == Outcome.SEEN || outcome == Outcome.SAME ->
            Box(Modifier.size(22.dp).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, contentDescription = "Checked", tint = c.onAccent, modifier = Modifier.size(14.dp))
            }
        outcome == Outcome.DIFFERENT ->
            Box(Modifier.size(22.dp).clip(CircleShape).background(c.warn), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Warning, contentDescription = "Different", tint = c.bg0, modifier = Modifier.size(13.dp))
            }
        outcome == Outcome.NONE ->
            Box(Modifier.size(22.dp).clip(CircleShape).background(c.bg3), contentAlignment = Alignment.Center) {
                Box(Modifier.width(8.dp).height(2.dp).background(c.text3))
            }
        else -> Box(Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (isNext) c.accent else c.bg4, CircleShape))
    }
}

@Composable
private fun Segments(results: Learn.Results, currentId: String?) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Learn.steps.forEach { s ->
            val o = results[s.id]
            val col = when {
                o == Outcome.DIFFERENT -> c.warn
                o == Outcome.NONE -> c.text4
                o != null -> c.accentFill
                s.id == currentId -> c.accent.copy(alpha = 0.45f)
                else -> c.bg3
            }
            Box(Modifier.weight(1f).height(4.dp).clip(Shapes.pill).background(col))
        }
    }
}

@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, tag: String) {
    val c = Pitwall.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = c.text1, modifier = Modifier.size(20.dp)) }
}

// ---- a step ------------------------------------------------------------------------------------

@Composable
private fun StepPage(step: Learn.Step, index: Int, results: Learn.Results, onClose: () -> Unit, onAnswer: (Outcome) -> Unit, onSkip: () -> Unit) {
    val c = Pitwall.colors
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("learn-step-${step.id}")) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.Outlined.Close, "Back to the checklist", onClose, "learn-close")
            Spacer(Modifier.width(14.dp))
            Box(Modifier.weight(1f)) { Segments(results, currentId = step.id) }
            Spacer(Modifier.width(14.dp))
            Mono("%02d / %02d".format(index + 1, Learn.steps.size), color = c.text2)
        }
        Spacer(Modifier.height(20.dp))
        Mono(step.group.label.uppercase(), color = c.accent)
        Spacer(Modifier.height(8.dp))
        BasicText(step.title, Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
        Spacer(Modifier.height(8.dp))
        BasicText(step.sub, style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = c.text2))
        when {
            step.compare != null -> CompareBody(step, onAnswer, onSkip)
            step.group == Learn.Group.SILENT -> SilentBody(onAnswer, onSkip)
            else -> ControlBody(step, onAnswer, onSkip)
        }
    }
}

@Composable
private fun ColumnScope.ControlBody(step: Learn.Step, onAnswer: (Outcome) -> Unit, onSkip: () -> Unit) {
    val c = Pitwall.colors
    val detector = remember(step.id) {
        Learn.Detector(step).also { d ->
            // What the bike last said, so a control that's already active has to be let go first.
            FrameTap.snapshot().lastOrNull { !it.out && it.bytes.size == Frame.SIZE && (it.bytes[1].toInt() and 0xFF) == step.frameId && (it.bytes[0].toInt() and 0xFF) == Frame.START_BIKE }
                ?.let { d.seed(it.bytes) }
        }
    }
    var tick by remember(step.id) { mutableIntStateOf(0) }
    var attempt by remember(step.id) { mutableIntStateOf(0) }
    var noSignal by remember(step.id) { mutableStateOf(false) }
    DisposableEffect(step.id) {
        val stop = FrameTap.listen { f -> detector.feed(f); tick++ }
        onDispose(stop)
    }
    @Suppress("UNUSED_EXPRESSION") tick
    val phase = detector.phase

    LaunchedEffect(step.id, attempt) {
        noSignal = false
        delay(Learn.NO_SIGNAL_MS)
        if (detector.phase == Learn.Detector.Phase.LISTENING) noSignal = true
    }
    LaunchedEffect(phase) {
        if (phase == Learn.Detector.Phase.DONE) { delay(700); onAnswer(Outcome.SEEN) }
    }
    val showNoSignal = noSignal && phase == Learn.Detector.Phase.LISTENING

    Spacer(Modifier.height(28.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val done = phase == Learn.Detector.Phase.DONE
        val ringColor = when { showNoSignal -> c.text4; phase == Learn.Detector.Phase.LISTENING -> c.bg4; else -> c.accent }
        Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 6.dp.toPx()
                drawCircle(
                    ringColor, radius = (size.minDimension - w) / 2, center = Offset(size.width / 2, size.height / 2),
                    style = Stroke(w, pathEffect = if (showNoSignal) PathEffect.dashPathEffect(floatArrayOf(14f, 14f)) else null),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Mono(step.ringLabel)
                Spacer(Modifier.height(6.dp))
                if (done) {
                    Icon(Icons.Outlined.Check, contentDescription = "Released", tint = c.accent, modifier = Modifier.size(56.dp))
                } else {
                    val shown = when {
                        showNoSignal -> "—"
                        phase == Learn.Detector.Phase.SEEN -> hex(detector.seenValue)
                        detector.value >= 0 -> hex(detector.value)
                        else -> "—"
                    }
                    BasicText(shown, Modifier.testTag("learn-value"), style = Pitwall.type.heading.copy(fontSize = 52.sp, color = if (phase == Learn.Detector.Phase.SEEN) c.accent else c.text1))
                }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    val status = when {
        showNoSignal -> "NOTHING SEEN IN ${Learn.NO_SIGNAL_MS / 1000} S"
        phase == Learn.Detector.Phase.LISTENING -> "LISTENING…"
        phase == Learn.Detector.Phase.SEEN -> "SEEN · ${hex(detector.seenValue)}"
        step.cycles -> "SEEN · ${hex(detector.seenValue)}"
        else -> "SEEN BOTH WAYS · BACK TO ${hex(detector.backValue)}"
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Mono(status, color = if (phase == Learn.Detector.Phase.LISTENING) c.text3 else c.accent, size = 12)
    }
    Spacer(Modifier.height(16.dp))
    if (!showNoSignal) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            ActionPill("1", step.action, phase != Learn.Detector.Phase.LISTENING)
            if (!step.cycles) ActionPill("2", step.back, phase == Learn.Detector.Phase.DONE)
        }
    }
    Spacer(Modifier.height(20.dp))
    FrameStrip(step, detector.frame, changed = phase != Learn.Detector.Phase.LISTENING, noSignal = showNoSignal)
    Spacer(Modifier.weight(1f))
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (showNoSignal) {
            Cta("Nothing happens on my bike", { onAnswer(Outcome.NONE) }, tag = "learn-nosignal", arrow = false)
            TextLink("Try again", { attempt++ }, tag = "learn-retry")
        } else {
            TextLink("Skip this one", onSkip, tag = "learn-skip")
        }
    }
}

private fun hex(v: Int) = if (v < 0) "—" else "%02X".format(v)

@Composable
private fun ActionPill(n: String, text: String, on: Boolean) {
    val c = Pitwall.colors
    Row(
        Modifier.clip(Shapes.pill).background(if (on) c.accentFill else c.bg2).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(n, style = Pitwall.type.label.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (on) c.onAccent else c.text3))
        Spacer(Modifier.width(8.dp))
        BasicText(text, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = if (on) c.onAccent else c.text2))
    }
}

/** Five bytes of the frame around the one being watched, so the rider sees it move. */
@Composable
private fun FrameStrip(step: Learn.Step, frame: ByteArray?, changed: Boolean, noSignal: Boolean) {
    val c = Pitwall.colors
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Mono("LIVE · 5A %02X".format(step.frameId))
            if (noSignal) Mono("UNCHANGED")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (i in step.byte - 2..step.byte + 2) {
                val target = i == step.byte
                val v = frame?.takeIf { i in 2..17 }?.let { it[i].toInt() and 0xFF }
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if (target && changed) c.accentFill.copy(alpha = 0.18f) else c.bg2).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Mono("B$i", color = if (target) c.accent else c.text4, size = 9)
                    Spacer(Modifier.height(2.dp))
                    BasicText(hex(v ?: -1), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (target && changed) c.accent else c.text1, textAlign = TextAlign.Center))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CompareBody(step: Learn.Step, onAnswer: (Outcome) -> Unit, onSkip: () -> Unit) {
    val c = Pitwall.colors
    val bike by BikeRepository.state.collectAsState()
    val (big, unit) = when (step.compare!!) {
        // Checked against the cluster's own odometer, so in km first whatever the setting.
        Learn.Compare.ODOMETER -> (bike.odoKm?.let { "%,.1f".format(it) } ?: "—") to "KM" + (bike.odoKm?.takeIf { Units.miles }?.let { " · ${Units.distText(it.toDouble(), " ")}" } ?: "").uppercase()
        Learn.Compare.FUEL -> (bike.fuelPct?.toString() ?: "—") to "% FUEL"
        Learn.Compare.TEMPERATURE -> (bike.engineTempC?.toString() ?: "—") to "°C"
    }
    Spacer(Modifier.height(28.dp))
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Mono("TWISTGRIP SHOWS")
        Spacer(Modifier.height(8.dp))
        BasicText(big, Modifier.testTag("learn-compare-value"), style = Pitwall.type.heading.copy(fontSize = 48.sp, color = c.text1))
        Mono(unit, color = c.text3, size = 11)
    }
    Spacer(Modifier.weight(1f))
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cta("Yes, the same", { onAnswer(Outcome.SAME) }, tag = "learn-same", arrow = false, enabled = big != "—")
        Cta("No, it's different", { onAnswer(Outcome.DIFFERENT) }, tag = "learn-different", arrow = false, enabled = big != "—", fill = c.bg3)
        TextLink("Skip this one", onSkip, tag = "learn-skip")
    }
}

@Composable
private fun ColumnScope.SilentBody(onAnswer: (Outcome) -> Unit, onSkip: () -> Unit) {
    val c = Pitwall.colors
    Spacer(Modifier.height(24.dp))
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1)) {
        listOf("Pull the clutch lever", "Flick the high beam", "Flash the pass switch", "Press the horn").forEachIndexed { i, t ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(t, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    BasicText("Watch the cluster as you do each one. Twistgrip has nothing to listen for here, so you tell it.", style = Pitwall.type.callout.copy(color = c.text3))
    Spacer(Modifier.weight(1f))
    Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Cta("Nothing happens on my bike", { onAnswer(Outcome.NONE) }, tag = "learn-nosignal", arrow = false)
        TextLink("Something happens", { onAnswer(Outcome.DIFFERENT) }, tag = "learn-different")
        TextLink("Skip this one", onSkip, tag = "learn-skip")
    }
}

// ---- result ------------------------------------------------------------------------------------

@Composable
private fun ResultPage(modelName: String, results: Learn.Results, onChecklist: () -> Unit, onDone: () -> Unit, onExport: () -> Unit) {
    val c = Pitwall.colors
    val unchecked = results.total - results.done
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("learn-result")) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(72.dp))
            Chip("Checked by you · read only", c.accent)
            Spacer(Modifier.height(14.dp))
            BasicText("Your $modelName is checked", Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("SEEN", results.seen, Modifier.weight(1f), c.accent)
                Stat("NO SIGNAL", results.none, Modifier.weight(1f), c.text1)
                Stat("DIFFERENT", results.different, Modifier.weight(1f), if (results.different > 0) c.warn else c.text1)
            }
            Spacer(Modifier.height(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Learn.steps.forEach { s ->
                    when (results[s.id]) {
                        Outcome.DIFFERENT -> Finding(
                            s.id, true, if (s.compare != null) s.title else "${s.title} did something new",
                            when (s.compare) {
                                Learn.Compare.TEMPERATURE -> "You said the cluster shows a different number. Twistgrip will show a band instead of a number."
                                Learn.Compare.ODOMETER -> "You said the cluster shows a different distance. Twistgrip will hide the odometer until it's mapped."
                                Learn.Compare.FUEL -> "You said the cluster shows a different level. Twistgrip will show it as a band instead of a number."
                                null -> "Something happened that the RTR 310 doesn't do. Export the report so it can be mapped."
                            },
                        )
                        Outcome.NONE -> Finding(
                            s.id, false, s.title,
                            if (s.group == Learn.Group.SILENT) "Nothing seen, the same as on the RTR 310. Twistgrip won't use them."
                            else "Nothing seen on your bike. Twistgrip won't show this one.",
                        )
                        else -> Unit
                    }
                }
                if (unchecked > 0) Finding("unchecked", false, "$unchecked not checked", "Come back to them from the checklist whenever you like.")
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText("Cluster extras stay off", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                BasicText("Music, calls and navigation need their own checks. This one only listened.", style = Pitwall.type.callout.copy(color = c.text3))
            }
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().clip(Shapes.card).clickable(role = Role.Button, onClick = onExport).background(c.bg1).padding(16.dp).testTag("learn-export"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Share, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    BasicText("Export report", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    BasicText("Frames and your answers only. No name, VIN or location.", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                }
            }
        }
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cta("Done", onDone, tag = "learn-done", arrow = false)
            TextLink("Back to the checklist", onChecklist, tag = "learn-checklist")
        }
    }
}

@Composable
private fun Stat(label: String, n: Int, modifier: Modifier, color: Color) {
    val c = Pitwall.colors
    Column(modifier.clip(Shapes.card).background(c.bg1).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        BasicText(n.toString(), style = Pitwall.type.heading.copy(fontSize = 30.sp, color = color))
        Mono(label, size = 9)
    }
}

@Composable
private fun Finding(id: String, warn: Boolean, title: String, body: String) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).border(1.dp, if (warn) c.warn.copy(alpha = 0.5f) else c.bg2, Shapes.card).padding(16.dp).testTag("learn-finding-$id"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = if (warn) c.warn else c.text1))
        BasicText(body, style = Pitwall.type.callout.copy(color = c.text3))
    }
}
