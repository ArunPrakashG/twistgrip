package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/*
 * Insights' charts. Each is drawn on one Canvas and says nothing to a screen reader itself: the tile or card around it
 * carries the words. Labels are measured, so the room under a chart grows with the text size.
 */

/** A label under a chart, [at] a share of its width; [align] is 0 to start there, 1 to end, 0.5 to sit over it. */
internal class Foot(val at: Float, val text: String, val align: Float = 0.5f, val color: Color? = null)

internal class Ink(val measurer: TextMeasurer, val label: TextStyle, val number: TextStyle)

@Composable
internal fun rememberInk(): Ink {
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val type = Pitwall.type
    val c = Pitwall.colors
    return remember(measurer, type, c) {
        Ink(measurer, type.label.copy(fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 0.3.sp, color = c.text3), type.numM.copy(fontSize = 14.sp, lineHeight = 16.sp, color = c.text1))
    }
}

/** Room for a line of labels, at the rider's text size. */
@Composable
internal fun footHeight(): Dp = with(LocalDensity.current) { 14.sp.toDp() } + 2.dp

/** [text] with its [align] point at [x], its top at [y] or its bottom when [above], and never outside the canvas. */
internal fun DrawScope.write(ink: Ink, text: String, x: Float, y: Float, align: Float = 0.5f, style: TextStyle = ink.label, above: Boolean = false) {
    val r = ink.measurer.measure(text, style, softWrap = false, maxLines = 1)
    val left = (x - r.size.width * align).coerceAtMost(size.width - r.size.width).coerceAtLeast(0f)
    drawText(r, topLeft = Offset(left, if (above) y - r.size.height else y))
}

private fun DrawScope.feet(ink: Ink, feet: List<Foot>, top: Float) =
    feet.forEach { write(ink, it.text, it.at * size.width, top, it.align, it.color?.let { c -> ink.label.copy(color = c) } ?: ink.label) }

/** Bars of [heights] from 0 to 1, each in [color]; a null one is only a stub. */
@Composable
internal fun Bars(
    heights: List<Float?>, color: (Int) -> Color, modifier: Modifier = Modifier, height: Dp = 38.dp, fill: Float = 0.68f, widest: Dp = 44.dp,
    feet: List<Foot> = emptyList(), over: DrawScope.(barsBottom: Float) -> Unit = {},
) {
    val c = Pitwall.colors
    val ink = rememberInk()
    val foot = if (feet.isEmpty()) 0.dp else footHeight()
    Canvas(modifier.fillMaxWidth().height(height + foot)) {
        val bottom = height.toPx()
        val slot = size.width / heights.size.coerceAtLeast(1)
        val w = minOf(slot * fill, widest.toPx())
        val r = CornerRadius(minOf(w / 3, 6.dp.toPx()))
        heights.forEachIndexed { i, v ->
            val h = if (v == null) 3.dp.toPx() else (bottom * v.coerceIn(0f, 1f)).coerceAtLeast(3.dp.toPx())
            drawRoundRect(if (v == null) c.bg3 else color(i), Offset(i * slot + (slot - w) / 2, bottom - h), Size(w, h), r)
        }
        over(bottom)
        feet(ink, feet, bottom + 4.dp.toPx())
    }
}

/** Shares of a whole, side by side. */
@Composable
internal fun Shares(parts: List<Pair<Int, Color>>, modifier: Modifier = Modifier, height: Dp = 14.dp) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val shown = parts.filter { it.first > 0 }
        val gap = 3.dp.toPx()
        val room = size.width - gap * (shown.size - 1)
        val total = shown.sumOf { it.first }.coerceAtLeast(1)
        var x = 0f
        for ((share, tone) in shown) {
            val w = (room * share / total).coerceAtLeast(2.dp.toPx())
            drawRoundRect(tone, Offset(x, 0f), Size(w, size.height), CornerRadius(5.dp.toPx()))
            x += w + gap
        }
    }
}

/** What a hard stop needs, filled, against what the rider takes, marked. */
@Composable
internal fun StopBar(hardM: Double, youM: Double, mostM: Double, modifier: Modifier = Modifier, height: Dp = 26.dp) {
    val c = Pitwall.colors
    Canvas(modifier.fillMaxWidth().height(height)) {
        val room = size.width - 3.dp.toPx()
        val you = (room * youM / mostM).toFloat()
        val h = 12.dp.toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h / 2)
        drawRoundRect(c.bg3, Offset(0f, y), Size(you, h), r)
        drawRoundRect(c.text2, Offset(0f, y), Size((room * hardM / mostM).toFloat().coerceAtMost(size.width), h), r)
        drawLine(c.accent, Offset(you, 2.dp.toPx()), Offset(you, size.height - 2.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
    }
}

/** Heights along a ride, with its highest point marked. */
@Composable
internal fun Profile(heights: List<Float>, modifier: Modifier = Modifier, height: Dp = 38.dp, foot: String? = null) {
    val c = Pitwall.colors
    val ink = rememberInk()
    Canvas(modifier.fillMaxWidth().height(height + if (foot == null) 0.dp else footHeight())) {
        if (heights.size >= 2) {
            val bottom = height.toPx(); val dot = 4.dp.toPx()
            val low = heights.min(); val range = (heights.max() - low).coerceAtLeast(20f)
            fun x(i: Int) = size.width * i / heights.lastIndex
            fun y(v: Float) = bottom - dot - (v - low) / range * (bottom - dot * 2)
            val line = Path().apply { heights.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
            drawPath(Path().apply { addPath(line); lineTo(size.width, bottom); lineTo(0f, bottom); close() }, c.bg4)
            drawPath(line, c.text2, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
            val top = heights.indices.maxBy { heights[it] }
            drawCircle(c.accent, dot, Offset(x(top).coerceIn(dot, size.width - dot), y(heights[top])))
        }
        foot?.let { write(ink, it, 0f, height.toPx() + 4.dp.toPx(), 0f) }
    }
}

/** A ride's line, north up, with the roads that were new to the rider in the accent. */
@Composable
internal fun RoadLine(sketch: RoadSketch, modifier: Modifier = Modifier, height: Dp = 52.dp) {
    val c = Pitwall.colors
    Canvas(modifier.fillMaxWidth().height(height)) {
        val pad = 4.dp.toPx()
        val scale = minOf((size.width - pad * 2) / sketch.widthM.coerceAtLeast(1f), (size.height - pad * 2) / sketch.heightM.coerceAtLeast(1f))
        val left = (size.width - sketch.widthM * scale) / 2; val top = (size.height - sketch.heightM * scale) / 2
        val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // The new parts go on top, so a known road that crosses one doesn't cut it.
        for (new in listOf(false, true)) for (part in sketch.parts) if (part.new == new) {
            val p = Path()
            for (i in 0 until part.xy.size / 2) {
                val x = left + part.xy[i * 2] * scale; val y = top + part.xy[i * 2 + 1] * scale
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            drawPath(p, if (new) c.accent else c.bg4, style = stroke)
        }
    }
}

/** Riding by hour of the day, with the hours the sun is down shaded. */
@Composable
internal fun DayBars(hourS: LongArray, daylight: Pair<Float, Float>?, modifier: Modifier = Modifier, height: Dp = 38.dp) {
    val c = Pitwall.colors
    val ink = rememberInk()
    val twelve = { h: Int -> hourShort(h) }
    Canvas(modifier.fillMaxWidth().height(height + footHeight())) {
        val bottom = height.toPx(); val slot = size.width / 24; val pad = 3.dp.toPx()
        daylight?.let { (rise, set) ->
            val r = CornerRadius(6.dp.toPx())
            drawRoundRect(c.bg2, Offset.Zero, Size(slot * rise, bottom), r)
            drawRoundRect(c.bg2, Offset(slot * set, 0f), Size(size.width - slot * set, bottom), r)
        }
        val most = hourS.max().coerceAtLeast(1); val best = hourS.indices.maxBy { hourS[it] }
        for (h in 0 until 24) {
            val s = hourS[h]
            val tall = if (s > 0) (6.dp.toPx() + (bottom - pad * 2 - 6.dp.toPx()) * s / most) else 3.dp.toPx()
            val w = slot * 0.76f
            drawRoundRect(if (s == 0L) c.bg3 else if (h == best) c.accent else c.text2, Offset(h * slot + (slot - w) / 2, bottom - pad - tall), Size(w, tall), CornerRadius(minOf(w / 3, 3.dp.toPx())))
        }
        for (h in listOf(0, 6, 12, 18)) write(ink, twelve(h), if (h == 0) 0f else slot * (h + 0.5f), bottom + 4.dp.toPx(), if (h == 0) 0f else 0.5f)
    }
}

/** Months in a line against the usual, dashed. The last one is this month. */
@Composable
internal fun MonthLine(values: List<Double?>, labels: List<String>, usual: Double, usualText: String, nowText: String, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val ink = rememberInk()
    val foot = footHeight()
    Canvas(modifier.fillMaxWidth().height(92.dp + foot)) {
        val shown = values.filterNotNull() + usual
        // Months much alike stay a level line in the middle, not a jagged one.
        val spread = shown.max() - shown.min(); val range = spread.coerceAtLeast(shown.max() / 5 + 0.1)
        val low = shown.min() - (range - spread) / 2
        val bottom = 76.dp.toPx(); val top = 26.dp.toPx(); val edge = 16.dp.toPx()
        fun x(i: Int) = edge + (size.width - edge * 2) * i / values.lastIndex.coerceAtLeast(1)
        fun y(v: Double) = (bottom - (v - low) / range * (bottom - top)).toFloat()
        drawLine(c.text4, Offset(0f, y(usual)), Offset(size.width, y(usual)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        // Away from this month's number, which stands above its dot.
        if ((values.lastOrNull() ?: usual) >= usual) write(ink, usualText, size.width, y(usual) + 8.dp.toPx(), 1f)
        else write(ink, usualText, 0f, y(usual) - 3.dp.toPx(), 0f, above = true)
        var from: Offset? = null
        values.forEachIndexed { i, v ->
            val at = v?.let { Offset(x(i), y(it)) } ?: return@forEachIndexed
            from?.let { drawLine(c.text2, it, at, 2.5.dp.toPx(), StrokeCap.Round) }
            from = at
        }
        values.forEachIndexed { i, v ->
            val last = i == values.lastIndex
            if (v != null) {
                drawCircle(c.bg1, (if (last) 8 else 6).dp.toPx(), Offset(x(i), y(v)))
                drawCircle(if (last) c.accent else c.text2, (if (last) 6 else 4).dp.toPx(), Offset(x(i), y(v)))
                if (last) {
                    // On its own patch, or the usual's line would run through it.
                    val text = ink.measurer.measure(nowText, ink.number, softWrap = false, maxLines = 1).size
                    val foot = y(v) - 9.dp.toPx(); val pad = 3.dp.toPx()
                    val left = (x(i) - text.width / 2f).coerceAtMost(size.width - text.width)
                    drawRect(c.bg1, Offset(left - pad, foot - text.height), Size(text.width + pad * 2, text.height.toFloat()))
                    write(ink, nowText, x(i), foot, 0.5f, ink.number, above = true)
                }
            }
            write(ink, labels[i], x(i), 96.dp.toPx(), 0.5f, if (last) ink.label.copy(color = c.text1) else ink.label)
        }
    }
}

/** An engine warming up, from where it started to where it settles, and a ride that ended before it got there. */
@Composable
internal fun WarmCurve(warmed: List<Pair<Float, Float>>, cold: List<Pair<Float, Float>>, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val ink = rememberInk()
    Canvas(modifier.fillMaxWidth().height(122.dp + footHeight())) {
        val bottom = 122.dp.toPx(); val left = 6.dp.toPx(); val warmY = 22.dp.toPx()
        val most = (((warmed + cold).maxOfOrNull { it.first } ?: 1f) + 1f).coerceAtLeast(4f)
        fun at(p: Pair<Float, Float>) = Offset(left + (size.width - left) * p.first / most, bottom - 4.dp.toPx() - (bottom - 4.dp.toPx() - warmY) * p.second.coerceIn(0f, 1f))
        val done = warmed.firstOrNull { it.second >= 1f }
        if (done != null) drawRoundRect(c.bg2, Offset(left, 0f), Size(at(done).x - left, bottom), CornerRadius(8.dp.toPx()))
        drawLine(c.text4, Offset(left, warmY), Offset(size.width, warmY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        write(ink, "WARM", size.width, warmY - 3.dp.toPx(), 1f, above = true)
        fun line(points: List<Pair<Float, Float>>, tone: Color) {
            if (points.size < 2) return
            val p = Path().apply { points.forEachIndexed { i, v -> at(v).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } } }
            drawPath(p, tone, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        line(warmed, c.text2)
        line(cold, c.warn)
        cold.lastOrNull()?.let {
            val o = at(it)
            drawCircle(c.warn, 5.dp.toPx(), o)
            write(ink, "ENDED COLD", o.x + 10.dp.toPx(), o.y, 0f, ink.label.copy(color = c.warn))
        }
        val every = when { most > 24 -> 5; most > 10 -> 2; else -> 1 }
        for (m in 0..most.toInt() step every) write(ink, "$m", at(m.toFloat() to 0f).x, bottom + 4.dp.toPx(), if (m == 0) 0f else 0.5f)
    }
}

/** The rider score on the rev gauge's own arc. [last] is last month's, as a notch named [lastName]. */
@Composable
internal fun ScoreArc(score: Int?, last: Int?, lastName: String, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val ink = rememberInk()
    Canvas(modifier) {
        // Drawn for 300 by 196 and scaled to what there is, a little smaller when large text needs the room beside it.
        val name = ink.measurer.measure(lastName, ink.label, softWrap = false, maxLines = 1).size
        val u = minOf(size.width / 300f, (size.width / 2 - name.width) / 130)
        val mid = Offset(size.width / 2, 128 * size.width / 300); val r = 112 * u; val w = 16 * u
        fun at(v: Float) = 150f + 240f * v / 100f
        fun on(radius: Float, v: Float) = Math.toRadians(at(v).toDouble()).let { Offset(mid.x + (radius * cos(it)).toFloat(), mid.y + (radius * sin(it)).toFloat()) }
        val box = Size(r * 2, r * 2); val tl = Offset(mid.x - r, mid.y - r)
        drawArc(c.bg3, 150f, 240f, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
        if (score != null && score > 0) drawArc(c.accent, 150f, 240f * score / 100f, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
        for (v in 0..100 step 10) drawLine(if (v % 50 == 0) c.text4 else c.bg4, on(r - 16 * u, v.toFloat()), on(r - (if (v % 50 == 0) 25 else 21) * u, v.toFloat()), 2 * u)
        if (last != null) {
            val a = on(r - 11 * u, last.toFloat()); val b = on(r + 13 * u, last.toFloat())
            drawLine(c.bg1, a, b, 7 * u); drawLine(c.text1, a, b, 3 * u, StrokeCap.Round)
            // Just past the notch, whichever way it points, and clear of the figures underneath.
            val turn = Math.toRadians(at(last.toFloat()).toDouble())
            val beside = on(r + 18 * u + ((name.width * abs(cos(turn)) + name.height * abs(sin(turn))) / 2).toFloat(), last.toFloat())
            write(ink, lastName, beside.x, minOf(beside.y - name.height / 2f, size.height - 14.sp.toPx()))
        }
    }
}

/** Half a dial, filled to [pct]. */
@Composable
internal fun HalfDial(pct: Int, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Canvas(modifier) {
        val w = 12.dp.toPx(); val r = minOf(size.width / 2, size.height) - w / 2
        val tl = Offset(size.width / 2 - r, size.height - r - w / 2); val box = Size(r * 2, r * 2)
        drawArc(c.bg3, 180f, 180f, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
        if (pct > 0) drawArc(c.text2, 180f, 180f * pct.coerceAtMost(100) / 100f, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
    }
}
