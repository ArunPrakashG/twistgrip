package com.arunprakashg.pitwall.ui.insights

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** One of the seven scores the overall is made of, with what it measures and which way it moved. */
private enum class Part(
    val label: String,
    val hint: String,
    val up: String,
    val down: String,
    val pick: (RiderMetrics) -> Int?,
) {
    Smooth("Smoothness", "Speed eased up and down, not jerked", "Speed eased up and down more gently", "Speed changed more abruptly", { it.smooth }),
    Throttle("Throttle", "A calm twist-grip from second to second", "A calmer twist from second to second", "A busier twist from second to second", { it.throttle }),
    Gear("Gear choice", "No lugging, no screaming", "Less lugging and fewer high revs", "More lugging or high revs", { it.gearFit }),
    Steady("Steady cruising", "Speed held on open stretches", "Speed held better on open stretches", "Speed wandered more on open stretches", { it.steady }),
    Eco("Economy", "Time spent in the fuel-friendly zone", "More time in the fuel-friendly zone", "Less time in the fuel-friendly zone", { it.eco }),
    Stops("Stop smoothness", "Brake squeezed on evenly, not grabbed", "Brake squeezed on more evenly", "Brake grabbed more often", { it.stopSmooth }),
    Anticipation("Anticipation", "Throttle shut before the brake goes on", "More brake presses came after rolling off", "Fewer brake presses came after rolling off", { it.anticipation }),
}

/** A score past this needs no work; the lowest one under it is the one to work on. */
private const val GOOD = 75

private val COUNT = listOf("", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN")

/** The month's rider score: the overall, what moved it since last month, one thing to work on, then every part. */
@Composable
internal fun RiderScore(d: Insights, previous: RiderMetrics?, previousMonth: String) {
    val m = d.rider ?: return
    val overall = m.overall ?: return
    val c = Pitwall.colors
    val scores = Part.entries.mapNotNull { p -> p.pick(m)?.let { p to it } }
    val before = previous?.overall
    Section("RIDER SCORE", "insight-score") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring(overall)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (before != null) {
                    val delta = overall - before
                    Box(Modifier.clip(CircleShape).background(c.bg2).padding(horizontal = 10.dp, vertical = 4.dp).testTag("score-delta")) {
                        BasicText(
                            when {
                                delta > 0 -> "↑ $delta since $previousMonth"
                                delta < 0 -> "↓ ${-delta} since $previousMonth"
                                else -> "Same as $previousMonth"
                            },
                            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = if (delta >= 0) c.accent else c.warn),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                BasicText(
                    when {
                        overall >= 80 -> "Smooth and easy on the bike. Little to fix."
                        overall >= 60 -> "Mostly smooth, with a few habits worth tidying."
                        else -> "Plenty of room to ride smoother and spend less."
                    },
                    style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, lineHeight = 22.sp, color = c.text1),
                )
            }
        }

        // What moved it: the parts that changed most since last month, either way.
        val moved = if (previous == null) emptyList() else scores.mapNotNull { (p, now) -> p.pick(previous)?.let { Triple(p, now, now - it) } }
            .filter { abs(it.third) >= 2 }.sortedByDescending { abs(it.third) }.take(3)
        if (moved.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            DataLabel("WHAT MOVED IT")
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                moved.forEach { (p, _, delta) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.bg2).padding(horizontal = 14.dp, vertical = 12.dp)
                            .semantics(mergeDescendants = true) {}.testTag("score-moved"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(
                            if (delta > 0) "+$delta" else "−${-delta}", Modifier.width(56.dp),
                            style = Pitwall.type.numM.copy(fontSize = 22.sp, color = if (delta > 0) c.accent else c.warn),
                        )
                        Column(Modifier.weight(1f)) {
                            BasicText(p.label, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                            BasicText(if (delta > 0) p.up else p.down, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
                        }
                    }
                }
            }
        }

        val weakest = scores.minByOrNull { it.second }?.takeIf { it.second < GOOD }
        if (weakest != null) {
            Spacer(Modifier.height(20.dp))
            DataLabel("WORK ON THIS")
            Spacer(Modifier.height(8.dp))
            WorkOn(weakest.first, weakest.second)
        }

        if (scores.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            DataLabel("ALL ${COUNT.getOrElse(scores.size) { "${scores.size}" }}")
            Spacer(Modifier.height(6.dp))
            scores.sortedByDescending { it.second }.forEach { (p, s) -> PartRow(p, s) }
        }

        var how by rememberSaveable { mutableStateOf(false) }
        Row(
            Modifier.padding(top = 8.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = if (how) "Hide how each score works" else "Show how each score works") { how = !how }.testTag("score-how"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("How each score works", style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
            Spacer(Modifier.width(4.dp))
            Icon(if (how) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown, contentDescription = null, tint = c.text3, modifier = Modifier.size(18.dp))
        }
        AnimatedVisibility(how) {
            Column(Modifier.padding(top = 4.dp)) {
                scores.forEach { (p, _) ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        BasicText(p.label, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text1))
                        BasicText(p.hint, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                    }
                }
                BasicText(
                    "The overall weighs these together and takes a little off for hard stops. Worked out from speed, throttle, gear, rpm and the brake. Each score is a guide, not a measurement of the bike.",
                    Modifier.padding(top = 8.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                )
            }
        }
    }
}

@Composable
private fun Ring(score: Int) {
    val c = Pitwall.colors
    Box(Modifier.size(104.dp).semantics(mergeDescendants = true) { contentDescription = "Rider score $score out of 100" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(104.dp)) {
            val w = 11.dp.toPx()
            val inset = w / 2
            val arc = androidx.compose.ui.geometry.Size(size.width - w, size.height - w)
            val tl = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(c.bg3, 0f, 360f, false, tl, arc, style = Stroke(w))
            drawArc(c.accent, -90f, 360f * score / 100f, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        BasicText("$score", style = Pitwall.type.numL.copy(fontSize = 40.sp, lineHeight = 40.sp, color = c.text1))
    }
}

/** The one part to work on: what to change, and where it stands against where it could be. */
@Composable
private fun WorkOn(p: Part, score: Int) {
    val c = Pitwall.colors
    val (title, body) = advice(p, score)
    val aim = if (p == Part.Anticipation) (if (score < 50) 50 else 80) else GOOD
    val nowText = if (p == Part.Anticipation) share(score) else "$score"
    val aimText = if (p == Part.Anticipation) share(aim) else "$aim"
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).border(1.dp, c.text1.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
            .padding(16.dp).testTag("score-work-on"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(title, Modifier.weight(1f), style = Pitwall.type.titleM.copy(fontSize = 20.sp, color = c.text1))
            Spacer(Modifier.width(8.dp))
            DataLabel("${p.label.uppercase(Locale.UK)} $score")
        }
        Spacer(Modifier.height(8.dp))
        BasicText(body, style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text2))
        Spacer(Modifier.height(14.dp))
        Gauge("NOW", score, nowText, c.warn)
        Spacer(Modifier.height(8.dp))
        Gauge("AIM", aim, aimText, c.text2)
    }
}

@Composable
private fun Gauge(label: String, value: Int, text: String, color: Color) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${label.lowercase()} $text" }, verticalAlignment = Alignment.CenterVertically) {
        DataLabel(label, Modifier.width(56.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(c.bg3)) {
            Box(Modifier.fillMaxWidth((value / 100f).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
        }
        BasicText(text, Modifier.width(64.dp), style = Pitwall.type.numM.copy(fontSize = 16.sp, color = c.text1, textAlign = TextAlign.End))
    }
}

@Composable
private fun PartRow(p: Part, score: Int) {
    val c = Pitwall.colors
    val tone = when {
        score >= 70 -> c.accent
        score >= 45 -> c.text2
        else -> c.warn
    }
    Row(
        Modifier.fillMaxWidth().height(30.dp).semantics(mergeDescendants = true) { contentDescription = "${p.label} $score out of 100" }
            .testTag("score-" + p.label.lowercase(Locale.UK).replace(' ', '-')),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(p.label, Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text1))
        Box(Modifier.width(110.dp).height(5.dp).clip(CircleShape).background(c.bg3)) {
            Box(Modifier.fillMaxWidth((score / 100f).coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(tone))
        }
        BasicText(
            "$score", Modifier.width(40.dp),
            style = Pitwall.type.numM.copy(fontSize = 15.sp, color = if (score < 45) c.warn else c.text1, textAlign = TextAlign.End),
        )
    }
}

/** A share of brake presses as "1 in 5", the way the board says it; a large share as "8 in 10". */
private fun share(pct: Int): String = when {
    pct <= 0 -> "None"
    pct <= 50 -> "1 in ${(100.0 / pct).roundToInt()}"
    else -> "${(pct / 10.0).roundToInt()} in 10"
}

/** What to change for each part, in words that only restate what the score measures. */
private fun advice(p: Part, score: Int): Pair<String, String> = when (p) {
    Part.Anticipation -> "Roll off earlier" to when {
        score <= 0 -> "None of your brake presses came after the throttle was already shut. Roll off a moment sooner and the engine does more of the slowing."
        else -> {
            val s = share(score)
            "Only $s of your brake presses ${if (s.startsWith("1 in")) "comes" else "come"} after the throttle is already shut. Roll off a moment sooner and the engine does more of the slowing."
        }
    }
    Part.Smooth -> "Ease the speed on and off" to "Your speed changes in jolts more than it needs to. Open and close the throttle over a moment, not in a snap."
    Part.Throttle -> "Hold the grip steadier" to "The throttle moves a lot from second to second. A steadier wrist holds the same speed with less fuel."
    Part.Steady -> "Hold your cruising speed" to "On open stretches your speed drifts up and down. Pick a speed and hold it, and the engine works less."
    Part.Gear -> "Match the gear to the speed" to "Some of your riding is at low revs with the throttle open, or high in the rev range. Drop a gear to pull, go up one to cruise."
    Part.Eco -> "Ride in the fuel-friendly zone" to "Cruise at a steady, moderate speed in a high gear and the economy meter stays green for longer. Economy speed, below, shows where the bike returns the most."
    Part.Stops -> "Squeeze the brake on" to "Your ordinary stops start with a grab. Squeeze the lever on over a moment and the stop is smoother for you and the bike."
}
