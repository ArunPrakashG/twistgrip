package com.arunprakashg.pitwall.ui.logbook

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.CrashAnswer
import com.arunprakashg.pitwall.alerts.CrashChecks
import com.arunprakashg.pitwall.alerts.CrashRecord
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.rowTitle
import java.util.Locale

/** The minute drawn on the card, most of it before the knock. */
private const val BEFORE_MS = 42_000L
private const val AFTER_MS = 18_000L

/**
 * A hard knock on its ride's page. It gets the full card only once the rider has said they came off; until then,
 * or as a false alarm, it is one quiet row that opens the question. [onMap] is null without a route to show it on.
 */
@Composable
internal fun CrashCard(r: CrashRecord, samples: List<Sample>, onOpen: () -> Unit, onMap: (() -> Unit)?) {
    val c = Pitwall.colors
    if (r.answer != CrashAnswer.CameOff) {
        val open = r.answer == CrashAnswer.Asked
        GroupCard {
            NavRow(
                r.answer.title, "${r.time}, from ${r.speed}", Icons.Outlined.WarningAmber, "ride-knock", onOpen,
                first = true, trailing = if (open) "ANSWER" else null, trailingColor = c.warn, chevron = !open,
            )
        }
        return
    }
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("ride-crash")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = c.warn, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            BasicText("You came off here", Modifier.weight(1f), style = rowTitle().copy(fontSize = 16.sp))
            Spacer(Modifier.width(8.dp))
            DataLabel(r.time)
        }
        SpeedTrace(r, samples)
        if (r.note.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            BasicText("“${r.note}”", Modifier.testTag("ride-crash-note"), style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = c.text2))
        }
        Spacer(Modifier.height(14.dp))
        // A label that wraps at a large text size makes all three taller, not just its own.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Speed", r.speed.substringBefore(' '), Modifier.weight(1f))
            Tile("Gear", when (r.gear) { null -> "–"; 0 -> "N"; else -> "${r.gear}" }, Modifier.weight(1f))
            Tile("Stopped in", String.format(Locale.US, "%.1f s", r.stopMs / 1000.0), Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard {
        if (onMap != null) NavRow("See it on the map", null, null, "ride-crash-map", onMap, first = true)
        NavRow(if (r.note.isEmpty()) "Add a note" else "Edit the note", null, null, "ride-crash-edit", onOpen, first = onMap == null)
        NavRow("It was a false alarm", "Changes the answer", null, "ride-crash-false", { CrashChecks.answer(context, r.uuid, CrashAnswer.FalseAlarm) })
    }
    Spacer(Modifier.height(12.dp))
    HoldButton("Hold to remove from this ride", "Keep holding", onConfirm = { CrashChecks.remove(context, r.uuid) }, Modifier.fillMaxWidth().testTag("ride-crash-remove"))
    Note("Speed and gear are the bike’s own, from just before the knock.")
}

/** The bike's speed through that minute, with a line at the knock. Nothing at all when the ride has no readings there. */
@Composable
private fun SpeedTrace(r: CrashRecord, samples: List<Sample>) {
    val c = Pitwall.colors
    val from = r.atMs - BEFORE_MS
    val pts = remember(samples, r.atMs) { samples.filter { it.speedKmh != null && it.tMs in from..(r.atMs + AFTER_MS) } }
    if (pts.size < 2) return
    val top = (pts.maxOf { it.speedKmh!! } + 10).coerceAtLeast(30)
    Spacer(Modifier.height(12.dp))
    Canvas(Modifier.fillMaxWidth().height(92.dp).semantics { contentDescription = "Speed in the minute around the knock" }.testTag("ride-crash-trace")) {
        val pad = 4.dp.toPx()
        fun x(t: Long) = size.width * (t - from) / (BEFORE_MS + AFTER_MS)
        fun y(v: Int) = pad + (size.height - 2 * pad) * (1 - v / top.toFloat())
        val line = Path().apply { pts.forEachIndexed { i, s -> if (i == 0) moveTo(x(s.tMs), y(s.speedKmh!!)) else lineTo(x(s.tMs), y(s.speedKmh!!)) } }
        val at = x(r.atMs)
        drawLine(c.warn, Offset(at, 0f), Offset(at, size.height), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
        drawPath(line, c.accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
    Spacer(Modifier.height(4.dp))
    Row {
        DataLabel("Speed, last 60 s", Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        DataLabel("${r.speed}, then 0")
    }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    val c = Pitwall.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.fillMaxHeight().clip(shape).background(c.bg0).border(1.dp, c.bg3, shape).semantics(mergeDescendants = true) {}.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        DataLabel(label)
        BasicText(
            value, Modifier.padding(top = 4.dp), maxLines = 1, softWrap = false,
            style = Pitwall.type.numM.copy(color = c.text1), autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 26.sp),
        )
    }
}
