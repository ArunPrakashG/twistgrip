package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.largeText
import java.util.Locale
import kotlin.math.roundToInt

/** One of the seven scores the overall is made of: its name under a bar, its full name, what raises it, and the one thing to do about it. */
private enum class Part(val short: String, val label: String, val advice: String, val line: String, val pick: (RiderMetrics) -> Int?) {
    Smooth("Smooth", "Smoothness", "Ease the speed on and off", "Open and close the throttle over a moment, not in a snap.", { it.smooth }),
    Throttle("Throttle", "Throttle", "Hold the grip steadier", "A steady wrist holds the same speed on less fuel.", { it.throttle }),
    Gear("Gear", "Gear choice", "Match the gear to the speed", "Drop a gear to pull, go up one to cruise.", { it.gearFit }),
    Steady("Steady", "Steady cruising", "Hold your cruising speed", "On an open stretch, pick a speed and stay on it.", { it.steady }),
    Eco("Fuel", "Economy", "Ride in the fuel-friendly zone", "Cruise at a moderate speed in a high gear.", { it.eco }),
    Stops("Braking", "Stop smoothness", "Squeeze the brake on", "Build the brake up over a moment, don't grab it.", { it.stopSmooth }),
    Anticipation("Roll-off", "Anticipation", "Roll off earlier", "Shut the throttle a moment before you brake.", { it.anticipation });

    /** Where to get to. Every other brake press after a shut throttle is already good going. */
    fun aim(score: Int) = if (this == Anticipation) { if (score < 50) 50 else 80 } else GOOD
}

private const val GOOD = 75
/** Below this a score is drawn as a warning. */
private const val LOW = 45

/** "1 in 4" for how often the throttle was shut before the brake. */
private fun oneIn(pct: Int): String = when {
    pct <= 0 -> "Never"
    pct <= 50 -> "1 in ${(100f / pct).roundToInt()}"
    else -> "${(pct / 10f).roundToInt()} in 10"
}

/** The month's score on the rev gauge's arc with last month's marked, what was ridden, the seven parts, and the one to work on. */
@Composable
internal fun ScoreHero(d: Insights, previous: RiderMetrics?, lastName: String, lastMonth: String) {
    val c = Pitwall.colors
    val m = d.rider
    val overall = m?.overall
    val before = previous?.overall.takeIf { overall != null }
    var open by rememberSaveable { mutableStateOf(false) }
    val scores = m?.let { r -> Part.entries.mapNotNull { p -> p.pick(r)?.let { p to it } } }.orEmpty()
    val weakest = scores.minByOrNull { it.second }?.takeIf { it.second < GOOD }
    InsightCard(Modifier.testTag("insight-score")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            DataLabel("Rider score", Modifier.alignByBaseline())
            if (overall != null && before != null && overall != before) {
                val delta = overall - before
                BasicText(
                    "${if (delta > 0) "▲" else "▼"} ${kotlin.math.abs(delta)}",
                    Modifier.semantics { contentDescription = "${if (delta > 0) "Up" else "Down"} ${kotlin.math.abs(delta)} since $lastMonth" }.testTag("score-delta").alignByBaseline(),
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 16.sp, color = if (delta > 0) c.accent else c.warn),
                )
            }
        }
        Box(
            Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(300f / 196f).align(Alignment.CenterHorizontally)
                .semantics(mergeDescendants = true) { contentDescription = if (overall == null) "No rider score yet" else "Rider score $overall out of 100" + if (before != null) ", $before in $lastMonth" else "" },
            contentAlignment = Alignment.BottomCenter,
        ) {
            ScoreArc(overall, before, lastName, Modifier.matchParentSize())
            // The number belongs to the drawing around it, so it keeps its size when text grows.
            val size = with(LocalDensity.current) { 92.dp.toSp() }
            BasicText(
                overall?.toString() ?: "--", Modifier.padding(bottom = 26.dp),
                style = Pitwall.type.numL.copy(fontSize = size, lineHeight = size, color = if (overall == null) c.text4 else c.text1), maxLines = 1, softWrap = false,
            )
        }
        Facts(
            listOf(
                Fact(com.arunprakashg.pitwall.data.Units.distUnit, MonthCard.distance(d.km)), Fact(if (d.rides == 1) "ride" else "rides", num.format(d.rides)),
                Fact("hours", if (d.ridingS < 36_000) "%.1f".format(Locale.US, d.ridingS / 3600.0) else num.format(Math.round(d.ridingS / 3600.0))),
            ),
            Modifier.testTag("insight-totals"), numberFirst = true, stack = false,
        )
        Spacer(Modifier.height(18.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .let { if (scores.isEmpty()) it else it.clickable(role = Role.Button, onClickLabel = "All seven") { open = true } }.testTag("score-all"),
        ) { Lights(m) }
        if (weakest != null) {
            val (p, s) = weakest
            val (now, aim) = goal(p, s)
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2)
                    .clickable(role = Role.Button, onClickLabel = "How") { open = true }
                    .semantics { contentDescription = "Work on ${p.label}. ${p.advice}. Now $now, aim for $aim" }
                    .padding(horizontal = 14.dp, vertical = 8.dp).testTag("score-work-on"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(p.advice, Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
                Spacer(Modifier.width(8.dp))
                Figures(now, null, size = 20, color = if (s < LOW) c.warn else c.text1)
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3, modifier = Modifier.size(18.dp))
                Figures(aim, null, size = 20)
            }
        }
    }
    if (open && m != null) ScoreSheet(scores, weakest, previous, lastName, lastMonth) { open = false }
}

private fun goal(p: Part, s: Int) = if (p == Part.Anticipation) oneIn(s) to oneIn(p.aim(s)) else "$s" to "${p.aim(s)}"

/** Seven bars of ten lights. At a large text size, seven rows. */
@Composable
private fun Lights(m: RiderMetrics?) {
    val c = Pitwall.colors
    fun Modifier.said(p: Part, v: Int?) = semantics(mergeDescendants = true) { contentDescription = if (v == null) "${p.label}, no score yet" else "${p.label} $v out of 100" }
    if (largeText()) {
        Part.entries.forEach { p ->
            val v = m?.let(p.pick)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).said(p, v), verticalAlignment = Alignment.CenterVertically) {
                BasicText(p.short, Modifier.weight(1f), style = small(c.text2))
                Meter((v ?: 0) / 100f, Modifier.width(80.dp), if (v != null && v < LOW) c.warn else c.text2)
                BasicText(v?.toString() ?: "--", Modifier.width(56.dp), style = Pitwall.type.numM.copy(fontSize = 17.sp, lineHeight = 20.sp, textAlign = TextAlign.End, color = if (v == null) c.text4 else if (v < LOW) c.warn else c.text1), maxLines = 1)
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth()) {
        Part.entries.forEach { p ->
            val v = m?.let(p.pick)
            val on = (v ?: 0) / 10f
            val tone = if (v != null && v < LOW) c.warn else c.text2
            Column(Modifier.weight(1f).said(p, v), horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(Modifier.size(width = 26.dp, height = 77.dp)) {
                    val h = 5.dp.toPx(); val step = 8.dp.toPx()
                    for (i in 0 until 10) drawRoundRect(if (i < on.roundToInt()) tone else c.bg3, Offset(0f, size.height - h - i * step), Size(size.width, h), CornerRadius(1.5.dp.toPx()))
                }
                Spacer(Modifier.height(6.dp))
                BasicText(v?.toString() ?: "--", style = Pitwall.type.numM.copy(fontSize = 17.sp, lineHeight = 20.sp, color = if (v == null) c.text4 else if (v < LOW) c.warn else c.text1), maxLines = 1)
                BasicText(p.short, style = small().copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The one thing to do, where it stands and where to get to, then every part against last month. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScoreSheet(scores: List<Pair<Part, Int>>, weakest: Pair<Part, Int>?, previous: RiderMetrics?, lastName: String, lastMonth: String, onClose: () -> Unit) {
    val c = Pitwall.colors
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.bg1, contentColor = c.text1) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("score-sheet")) {
            BasicText(weakest?.first?.advice ?: "Little to fix", Modifier.semantics { heading() }, style = Pitwall.type.titleM.copy(fontSize = 26.sp, lineHeight = 32.sp, color = c.text1))
            BasicText(weakest?.first?.line ?: "Every part of your score is good.", Modifier.padding(top = 4.dp), style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 21.sp, color = c.text2))
            if (weakest != null) {
                val (p, s) = weakest
                val (now, aim) = goal(p, s)
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Stat("Now", now, null, size = 36, color = if (s < LOW) c.warn else c.text1)
                        Meter(s / 100f, Modifier.fillMaxWidth(), if (s < LOW) c.warn else c.text2)
                    }
                    Column(Modifier.weight(1f)) {
                        Stat("Aim", aim, null, size = 36)
                        Meter(p.aim(s) / 100f, Modifier.fillMaxWidth())
                    }
                }
            }
            CardLine(18)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                DataLabel(if (scores.size == Part.entries.size) "All seven" else "Every part")
                if (previous != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(2.dp).height(12.dp).background(c.text1)); Spacer(Modifier.width(6.dp)); DataLabel(lastName)
                }
            }
            Spacer(Modifier.height(6.dp))
            val large = largeText()
            scores.sortedByDescending { it.second }.forEach { (p, s) ->
                val was = previous?.let(p.pick)
                val delta = was?.let { s - it }
                val tone = if (s < LOW) c.warn else c.text2
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 36.dp).semantics(mergeDescendants = true) {
                        contentDescription = "${p.label} $s out of 100" + if (delta != null && delta != 0) ", ${if (delta > 0) "up" else "down"} ${kotlin.math.abs(delta)} since $lastMonth" else ""
                    }.testTag("score-" + p.label.lowercase(Locale.UK).replace(' ', '-')),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(p.short, if (large) Modifier.weight(1f) else Modifier.width(72.dp), style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text1), maxLines = 1)
                    Meter(s / 100f, if (large) Modifier.width(64.dp) else Modifier.weight(1f), tone, was?.let { it / 100f })
                    BasicText("$s", Modifier.width(if (large) 52.dp else 40.dp), style = Pitwall.type.numM.copy(fontSize = 18.sp, lineHeight = 22.sp, textAlign = TextAlign.End, color = if (s < LOW) c.warn else c.text1), maxLines = 1)
                    if (previous != null) BasicText(
                        when { delta == null || delta == 0 -> ""; delta > 0 -> "+$delta"; else -> "−${-delta}" },
                        Modifier.width(if (large) 60.dp else 40.dp), style = small().copy(textAlign = TextAlign.End), maxLines = 1,
                    )
                }
            }
            BasicText("A guide, not a measurement of the bike. Hard stops, 0.5\u00A0g and over, take up to 15 points off.", Modifier.padding(top = 14.dp), style = small())
        }
    }
}
