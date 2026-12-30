package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.Note
import java.util.Locale
import kotlin.math.roundToInt

/** Where the rider changes up against the shift light, each gear's line, and where the revs go. */
@Composable
internal fun ShiftingScreen(onBack: () -> Unit, modifier: Modifier) = InsightDetail("Shifting", "shifting-page", onBack, modifier) { m, d ->
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var shift by remember { mutableIntStateOf(settings.shiftRpm) }
    var editing by remember { mutableStateOf(false) }
    val rpm = d.upshiftRpm
    InsightCard(Modifier.testTag("shifting-upshift")) {
        if (rpm == null) { Stat("Typical upshift", "--", null, color = c.text4); Quiet("No gear changes recorded yet") }
        else {
            val under = if (shift > 0 && d.shiftPoints.isNotEmpty()) d.shiftPoints.count { it.second < shift } * 100 / d.shiftPoints.size else null
            Pair2({ Stat("Typical upshift", num.format(rpm), "rpm", it, said = "${num.format(rpm)} rpm") }) { mod, end -> if (under != null) Stat("Before the light", "$under", "%", mod, end = end) }
            Spacer(Modifier.height(14.dp))
            ShiftChart(d, shift)
            BasicText("From ${num.format(d.upshiftCount)} upshifts", Modifier.padding(top = 6.dp), style = small())
        }
        Spacer(Modifier.height(12.dp))
        ShiftLight(shift, { shift = it; settings.shiftRpm = it }, editing) { editing = it }
    }
    m.trend(TrendTile.SHIFT_UP)?.let { t -> TrendCard(t, t.delta(null, "rpm") { num.format((it / 100).roundToInt() * 100) }, "shifting-months") { num.format((it / 100).roundToInt() * 100) } }
    if (d.ratios.isNotEmpty()) InsightCard(Modifier.testTag("shifting-gears")) { Gears(d, shift) }
    if (d.upshiftsTotal >= 10) InsightCard(Modifier.testTag("insight-qs")) {
        val qs = d.clutchlessUpshifts * 100 / d.upshiftsTotal
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { DataLabel("Without the clutch"); BasicText("Estimate", style = small()) }
        Figures("$qs", "% of ${num.format(d.upshiftsTotal)} upshifts", Modifier.semantics(mergeDescendants = true) { contentDescription = "$qs percent of upshifts without the clutch" }, size = 32)
        BasicText("Counted when the throttle stayed open. The bike doesn't send the clutch.", Modifier.padding(top = 4.dp), style = small())
    }
    if (d.revBands.isNotEmpty()) InsightCard { Revs(d) }
}

@Composable
private fun Gears(d: Insights, shift: Int) {
    val c = Pitwall.colors
    var gear by rememberSaveable { mutableIntStateOf(d.ratios.keys.max()) }
    val ratio = d.ratios[gear] ?: d.ratios.values.first()
    val mark = if (Units.miles) 50 else 80
    val atMark = Units.toKm(mark.toDouble()) * 1000 / ratio
    val gears = maxOf(Settings(LocalContext.current).model.gears, d.ratios.keys.max())
    DataLabel("Gears")
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..gears).forEach { g ->
            val known = g in d.ratios
            Box(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(if (g == gear) c.accentFill else c.bg2)
                    .let { if (known) it.clickable(onClickLabel = "${ord(g)} gear") { gear = g } else it },
                contentAlignment = Alignment.Center,
            ) { BasicText("$g", style = Pitwall.type.bodyStrong.copy(color = if (g == gear) c.onAccent else if (known) c.text1 else c.text4)) }
        }
    }
    Facts(
        listOfNotNull(
            Fact("Per 1,000 rpm", String.format(Locale.US, "%.1f", Units.dist(ratio)), Units.speedUnit),
            Fact("At $mark ${Units.speedUnit}", num.format(Math.round(atMark / 10.0) * 10), "rpm"),
            if (shift > 0) Fact("At the light", "${Units.dist(shift * ratio / 1000).toInt()}", Units.speedUnit) else null,
        ),
    )
}

@Composable
private fun ShiftLight(shift: Int, setShift: (Int) -> Unit, editing: Boolean, setEditing: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2)
                .clickable(onClickLabel = "Change the shift light rpm") { setEditing(!editing) }.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (shift > 0) c.warn else c.text4))
            Spacer(Modifier.width(10.dp))
            BasicText(if (shift > 0) "Shift light at ${num.format(shift)} rpm" else "Shift light not set", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 18.sp, color = c.text1))
            BasicText(if (shift > 0) "Change" else "Set", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
        }
        if (editing) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Step("−") { setShift(((if (shift == 0) 6_000 else shift) - 100).coerceAtLeast(4_000)) }
                BasicText(num.format(if (shift == 0) 6_000 else shift) + " rpm", Modifier.weight(1f), style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1, textAlign = TextAlign.Center))
                Step("+") { setShift(((if (shift == 0) 6_000 else shift) + 100).coerceAtMost(9_500)) }
            }
            Note("Match the rpm your cluster's shift light is set to. The bike doesn't send it.")
        }
    }
}

@Composable
private fun Step(label: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(Modifier.size(48.dp).clip(CircleShape).background(c.bg3).clickable(onClickLabel = if (label == "+") "Raise" else "Lower", onClick = onClick), contentAlignment = Alignment.Center) {
        BasicText(label, style = Pitwall.type.bodyStrong.copy(fontSize = 20.sp, color = c.text1))
    }
}

@Composable
private fun ShiftChart(d: Insights, shift: Int) {
    val c = Pitwall.colors
    val ink = rememberInk()
    // Marks a third of the way apart, on round speeds in the rider's units.
    val marks = if (Units.miles) listOf(0, 25, 50, 75) else listOf(0, 40, 80, 120)
    val maxSpeed = Units.toKm(marks.last().toDouble())
    // A busy month has thousands of shifts: draw an even spread of them.
    val dots = remember(d) { d.shiftPoints.let { all -> if (all.size <= CHART_DOTS) all else List(CHART_DOTS) { all[(it.toLong() * all.size / CHART_DOTS).toInt()] } } }
    val maxRpm = ((maxOf(10_000, shift + 1_000, (d.shiftPoints.maxOfOrNull { it.second } ?: 0) + 500) + 999) / 1000 * 1000).toDouble()
    Column {
        Canvas(Modifier.fillMaxWidth().aspectRatio(1.6f).semantics { contentDescription = "Upshifts by speed and rpm" }) {
            val left = 26.dp.toPx(); val bottom = size.height - 2.dp.toPx()
            fun x(v: Double) = left + (v / maxSpeed * (size.width - left)).toFloat()
            fun y(r: Double) = (bottom - r / maxRpm * bottom).toFloat()
            val step = if (maxRpm > 10_000) 3_000 else 2_000
            for (r in step until maxRpm.toInt() step step) {
                val rpm = r.toDouble()
                drawLine(c.text1.copy(alpha = 0.05f), Offset(left, y(rpm)), Offset(size.width, y(rpm)), 1.dp.toPx())
                write(ink, "${(rpm / 1000).toInt()}K", 0f, y(rpm) - 6.sp.toPx(), 0f)
            }
            d.ratios.forEach { (g, ratio) ->
                val end = minOf(maxSpeed, maxRpm * ratio / 1000)
                drawLine(c.text1.copy(alpha = 0.18f), Offset(x(0.0), y(0.0)), Offset(x(end), y(end * 1000 / ratio)), 1.dp.toPx())
            }
            if (shift > 0) drawLine(c.warn, Offset(left, y(shift.toDouble())), Offset(size.width, y(shift.toDouble())), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            dots.forEach { (v, r) -> drawCircle(c.accent.copy(alpha = 0.7f), 2.5.dp.toPx(), Offset(x(v.toDouble()), y(r.toDouble()))) }
            drawLine(c.text1.copy(alpha = 0.15f), Offset(left, bottom), Offset(size.width, bottom), 1.dp.toPx())
        }
        Box(Modifier.fillMaxWidth().padding(start = 26.dp, top = 4.dp)) {
            marks.forEachIndexed { i, v ->
                BasicText(
                    if (i == marks.lastIndex) "$v ${Units.speedUnit.uppercase()}" else "$v",
                    Modifier.align(BiasAlignment(-1f + 2f * i / marks.lastIndex, 0f)), style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text3),
                )
            }
        }
    }
}

@Composable
private fun Revs(d: Insights) {
    val c = Pitwall.colors
    if (d.revBands.isEmpty()) return
    val tones = listOf(c.text4, c.coolant, c.accent, c.warn, c.danger)
    Column(Modifier.fillMaxWidth().testTag("shift-revs")) {
        DataLabel("Where the revs go")
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.fillMaxWidth().height(12.dp)) {
            var x = 0f
            val gap = 3.dp.toPx()
            val total = d.revBands.sumOf { it.seconds }.coerceAtLeast(1)
            d.revBands.forEachIndexed { i, b ->
                val w = size.width * b.seconds / total
                if (w > gap) drawRoundRect(tones[i], Offset(x, 0f), Size(w - gap, size.height), CornerRadius(3.dp.toPx()))
                x += w
            }
        }
        Spacer(Modifier.height(10.dp))
        d.revBands.forEachIndexed { i, b ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(vertical = 3.dp).semantics(mergeDescendants = true) {}.testTag("rev-band"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Dot(tones[i])
                BasicText(b.label, Modifier.weight(1f).padding(start = 8.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 17.sp, color = c.text2))
                BasicText(hm(b.seconds), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text1))
                BasicText("${b.pct}%", Modifier.width(44.dp), style = Pitwall.type.label.copy(fontSize = 11.sp, color = c.text3, textAlign = TextAlign.End))
            }
        }
    }
}

@Composable
private fun Dot(color: Color) = Box(Modifier.size(7.dp).clip(CircleShape).background(color))

private const val CHART_DOTS = 300
