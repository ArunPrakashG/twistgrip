package com.arunprakashg.pitwall.ui.logbook

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.DayPart
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Sky
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import java.util.Calendar

/**
 * The shape of a ride, for the page header and the moment thumbnails: its route seen from above, or, with no route,
 * its speed over time. Points are x/y with y pointing down, [idx] the sample each point stands for.
 */
internal class RideOutline(val xs: FloatArray, val ys: FloatArray, val idx: IntArray, val w: Float, val h: Float, val isRoute: Boolean) {
    val size get() = xs.size

    /** The last point at or before sample [i]. */
    fun pointAt(i: Int): Int {
        var lo = 0; var hi = idx.lastIndex
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (idx[mid] <= i) lo = mid else hi = mid - 1 }
        return lo
    }

    companion object {
        private const val SPEED_POINTS = 240

        fun route(r: RouteShape) = RideOutline(r.xs, r.ys, r.idx, r.w, r.h, isRoute = true)

        /** The average speed in each of about [SPEED_POINTS] slices of the ride, scaled between the slowest and fastest; null when the bike never moved. */
        fun speed(samples: List<Sample>): RideOutline? {
            if (samples.size < 2 || samples.none { (it.speedKmh ?: 0) > 0 }) return null
            val n = minOf(SPEED_POINTS, samples.size)
            val xs = FloatArray(n); val v = FloatArray(n); val idx = IntArray(n)
            for (k in 0 until n) {
                val from = k * samples.size / n; val to = maxOf(from + 1, (k + 1) * samples.size / n)
                xs[k] = k.toFloat(); v[k] = (from until to).sumOf { samples[it].speedKmh ?: 0 }.toFloat() / (to - from); idx[k] = from
            }
            val lo = v.min(); val hi = v.max()
            return RideOutline(xs, FloatArray(n) { hi - v[it] }, idx, (n - 1).toFloat().coerceAtLeast(1f), (hi - lo).coerceAtLeast(1f), isRoute = false)
        }
    }
}

/** When the ride happened, as the tint and the word on the chip: the later part when it crossed from one into the next. */
private fun dayParts(r: Ride): Pair<DayPart, String> {
    fun part(ms: Long) = DayPart.of(Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY))
    val from = part(r.startMs); val to = part(r.endMs ?: (r.startMs + r.durationS * 1000))
    return to to if (from == to) to.word else "Into ${to.word.lowercase()}"
}

/** Widens a child past its parent's side padding, so it runs edge to edge. */
private fun Modifier.bleed(by: Dp) = layout { m, c ->
    val extra = by.roundToPx() * 2
    val p = m.measure(c.copy(minWidth = c.maxWidth + extra, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
}

@Composable
internal fun HeroButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(c.bg0.copy(alpha = 0.55f)).border(1.dp, c.text1.copy(alpha = 0.08f), CircleShape)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = c.text1, modifier = Modifier.size(20.dp)) }
}

/**
 * The top of the ride page: the ride's own route drawn large over a tint from when it was ridden, or its speed when there
 * is no route, with the date and name at the foot. It is drawn once; the replay cursor lives further down the page.
 */
@Composable
internal fun RideHero(r: Ride, title: String, outline: RideOutline?, stops: List<Int>, sidePadding: Dp, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val c = Pitwall.colors
    val (part, word) = remember(r.startMs, r.endMs) { dayParts(r) }
    val sky = Sky.of(part)
    var textH by remember { mutableIntStateOf(0) }
    Box(Modifier.bleed(sidePadding).fillMaxWidth().height(420.dp).testTag("ride-hero")) {
        Box(
            Modifier.matchParentSize()
                .semantics { contentDescription = if (outline?.isRoute == true) "Outline of the route" else "Speed over the ride" }
                .drawWithCache {
                    val brush = Brush.verticalGradient(0f to sky[0], 0.55f to sky[1], 1f to sky[2])
                    // The outline keeps clear of the buttons above and the title below.
                    val top = 72.dp.toPx(); val bottom = size.height - textH - 32.dp.toPx()
                    val pts = outline?.let { o ->
                        val side = (if (o.isRoute) 40 else 16).dp.toPx()
                        val bw = size.width - 2 * side; val bh = (bottom - top).coerceAtLeast(1f)
                        if (o.isRoute) {
                            val s = minOf(bw / o.w, bh / o.h)
                            val ox = side + (bw - o.w * s) / 2; val oy = top + (bh - o.h * s) / 2
                            Array(o.size) { Offset(ox + o.xs[it] * s, oy + o.ys[it] * s) }
                        } else {
                            Array(o.size) { Offset(side + o.xs[it] / o.w * bw, top + o.ys[it] / o.h * bh) }
                        }
                    }
                    val line = Path().apply { pts?.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                    val area = if (outline != null && !outline.isRoute && pts != null) Path().apply {
                        addPath(line); lineTo(pts.last().x, bottom); lineTo(pts.first().x, bottom); close()
                    } else null
                    val areaBrush = Brush.verticalGradient(listOf(c.accent.copy(alpha = 0.28f), Color.Transparent))
                    val join = StrokeJoin.Round; val cap = StrokeCap.Round
                    onDrawBehind {
                        drawRect(brush)
                        if (pts == null) return@onDrawBehind
                        area?.let { drawPath(it, areaBrush) }
                        drawPath(line, c.accent.copy(alpha = 0.10f), style = Stroke(10.dp.toPx(), cap = cap, join = join))
                        drawPath(line, c.accent.copy(alpha = 0.22f), style = Stroke(5.dp.toPx(), cap = cap, join = join))
                        drawPath(line, c.accent, style = Stroke((if (outline.isRoute) 3f else 2.5f).dp.toPx(), cap = cap, join = join))
                        if (outline.isRoute) {
                            stops.forEach { k -> drawCircle(c.bg0, 5.dp.toPx(), pts[k]); drawCircle(c.text1, 5.dp.toPx(), pts[k], style = Stroke(2.dp.toPx())) }
                            drawCircle(c.bg0, 7.dp.toPx(), pts.first()); drawCircle(c.accent, 7.dp.toPx(), pts.first(), style = Stroke(3.dp.toPx()))
                            drawCircle(c.accent, 7.dp.toPx(), pts.last())
                        }
                    }
                },
        )
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HeroButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = sidePadding, end = sidePadding, bottom = 18.dp).onSizeChanged { textH = it.height }) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip(if (outline == null || outline.isRoute) word else "Speed, no route")
                originTag(r)?.let { OriginChip(it) }
            }
            Spacer(Modifier.height(10.dp))
            BasicText(
                "${dayWords(r.startMs)} · ${Clock.time(r.startMs)} to ${Clock.time(r.endMs ?: (r.startMs + r.durationS * 1000))}",
                style = Pitwall.type.label.copy(fontSize = 12.sp, color = c.text2), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            // The full width: a place name like "Thiruvananthapuram" mustn't break beside anything.
            BasicText(
                title, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = Pitwall.type.titleL.copy(fontSize = 30.sp, color = c.text1),
            )
        }
    }
}

@Composable
private fun Chip(text: String) {
    val c = Pitwall.colors
    Box(Modifier.clip(RoundedCornerShape(50)).background(c.bg0.copy(alpha = 0.55f)).border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        BasicText(text.uppercase(), style = Pitwall.type.label.copy(color = c.text2), maxLines = 1, softWrap = false)
    }
}

/** One figure under the header: a label, the number, its unit. */
@Composable
internal fun HeroStat(label: String, value: String, unit: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 12.dp, vertical = 10.dp)) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(
                value, Modifier.weight(1f, fill = false), maxLines = 1, softWrap = false,
                style = Pitwall.type.numM.copy(color = c.text1), autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 22.sp),
            )
            if (unit.isNotEmpty()) BasicText(" $unit", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3), maxLines = 1, softWrap = false)
        }
    }
}

/** A small map of the ride with a dot where something happened. */
@Composable
internal fun MomentThumb(outline: RideOutline, point: Int) {
    val c = Pitwall.colors
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(c.bg2).drawWithCache {
            val pad = 7.dp.toPx(); val bw = size.width - 2 * pad; val bh = size.height - 2 * pad
            val s = if (outline.isRoute) minOf(bw / outline.w, bh / outline.h) else 0f
            fun at(i: Int) = if (outline.isRoute) Offset(pad + (bw - outline.w * s) / 2 + outline.xs[i] * s, pad + (bh - outline.h * s) / 2 + outline.ys[i] * s)
            else Offset(pad + outline.xs[i] / outline.w * bw, pad + outline.ys[i] / outline.h * bh)
            // A thumbnail needs only every few points.
            val step = maxOf(1, outline.size / 80)
            val path = Path().apply { moveTo(at(0).x, at(0).y); for (i in step until outline.size step step) lineTo(at(i).x, at(i).y); lineTo(at(outline.size - 1).x, at(outline.size - 1).y) }
            val dot = at(point)
            onDrawBehind {
                drawPath(path, c.text4, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
                drawCircle(c.bg2, 6.5.dp.toPx(), dot)
                drawCircle(c.accent, 4.5.dp.toPx(), dot)
            }
        },
    )
}
