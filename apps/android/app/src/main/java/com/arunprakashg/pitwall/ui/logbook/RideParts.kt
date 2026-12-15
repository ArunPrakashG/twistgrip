package com.arunprakashg.pitwall.ui.logbook

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Units
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.Layout
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal fun km(v: Double): String = String.format(Locale.US, "%.1f", Units.dist(v))

/** Metric, for files that leave the app. */
internal fun kmMetric(v: Double): String = String.format(Locale.US, "%.1f", v)

internal fun duration(s: Long): String = when {
    s >= 3600 -> "${s / 3600} h ${(s % 3600) / 60} min"
    else -> "${(s + 30) / 60} min"
}

internal fun clock(ms: Long): String = String.format(Locale.US, "%d:%02d", ms / 60_000, (ms / 1000) % 60)

internal fun dateTime(ms: Long): String = Clock.format("EEE d MMM · ${Clock.hm}", ms)

/** Where the ride went ("Thrissur → Palakkad"), or "Morning ride" and so on when it has no route to go by. */
internal fun rideTitle(r: Ride): String = com.arunprakashg.pitwall.rides.RidePlaces.title(r) ?: rideTitleAt(r.startMs)

internal fun rideTitleAt(startMs: Long): String {
    val h = Calendar.getInstance().apply { timeInMillis = startMs }.get(Calendar.HOUR_OF_DAY)
    val part = when (h) { in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..20 -> "Evening"; else -> "Night" }
    return "$part ride"
}

internal fun originTag(r: Ride): String? = when (r.origin) {
    RideOrigin.DEMO -> "DEMO"
    RideOrigin.IMPORT -> "IMPORTED"
    else -> null
}

@Composable
internal fun OriginChip(text: String) {
    val c = Pitwall.colors
    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(c.bg3).padding(horizontal = 6.dp, vertical = 2.dp)) {
        BasicText(text.uppercase(), style = Pitwall.type.label.copy(color = c.text2), maxLines = 1, softWrap = false)
    }
}

/** The small mark on a demo ride or alert in a list: invented data still looks invented, without a word on every row. */
@Composable
internal fun DemoMark(modifier: Modifier = Modifier) {
    Icon(
        Icons.Outlined.Science, contentDescription = "Demo",
        tint = Pitwall.colors.text3, modifier = modifier.size(16.dp).testTag("demo-mark"),
    )
}

/**
 * One ride in a list: route, title, when and how long, distance, what the fuel cost and top speed. A ride
 * that carried on after stops is a stack: the edges of cards beneath it, and a strip of its legs.
 */
@Composable
fun RideRow(r: Ride, fresh: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, costRs: Double? = null, fills: List<FillUp> = emptyList(), record: Boolean = false) {
    val c = Pitwall.colors
    val facts = rememberRowFacts(r)
    val legs = facts?.legs?.takeIf { it.size >= 2 }
    // Matched as drawn rather than kept with the legs, so a fill-up corrected or removed shows at once.
    val fuel = if (legs == null || fills.isEmpty()) emptySet() else RideMath.fuelStops(RideMath.between(legs), fills).keys
    val layers = if (legs == null) 0 else minOf(legs.size - 1, 2)
    Box(modifier.fillMaxWidth().padding(bottom = (layers * EDGE).dp)) {
        for (i in layers downTo 1) {
            Box(
                Modifier.matchParentSize().padding(horizontal = (i * 8).dp).offset(y = (i * EDGE).dp)
                    .clip(RoundedCornerShape(16.dp)).background(c.bg1.copy(alpha = if (i == 1) 0.7f else 0.4f)),
            )
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).clickable(onClick = onClick).padding(start = 10.dp, end = 14.dp).testTag("ride-row")) {
            Row(Modifier.heightIn(min = 68.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RouteThumb(facts?.route, if (fresh) c.accent else c.text3, Modifier.size(48.dp))
                Spacer(Modifier.width(12.dp))
                // Two lines, each with its own right side: the distance only has to share with the title, and
                // the date and time always show in full while the cost and top speed take what is left.
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // One chip fits beside the title: a record outranks where the ride came from.
                        val tag = originTag(r)
                        TitleLine(
                            rideTitle(r), fresh, Modifier.weight(1f),
                            chip = when {
                                record -> { { com.arunprakashg.pitwall.ui.records.RecordChip() } }
                                r.origin == RideOrigin.DEMO -> { { DemoMark() } }
                                tag != null -> { { OriginChip(tag) } }
                                else -> null
                            },
                            // Where a ride came from matters less than where it went: IMPORTED goes before the name is cut.
                            // The demo mark is small and keeps its place, so invented data never passes as real.
                            chipYields = !record && r.origin != RideOrigin.DEMO,
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            BasicText(km(r.distanceKm), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
                            BasicText(" ${Units.distUnit}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Wraps rather than clips when the text is large: the when of a ride is never cut.
                        BasicText(whenLine(r), Modifier.testTag("ride-when"), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                        Spacer(Modifier.width(8.dp))
                        val cost = costRs?.let { CostText.rs(it) }
                        val top = "TOP ${r.maxSpeedKmh}"
                        // The longest that fits: both, then the cost alone, then the top speed alone, then nothing.
                        FitLabel(listOfNotNull(cost?.let { "$it · $top" } ?: top, cost, top.takeIf { cost != null }), Modifier.weight(1f).testTag("ride-facts"))
                    }
                }
            }
            if (legs != null) {
                Row(Modifier.padding(start = 60.dp, bottom = 12.dp).testTag("ride-legs"), verticalAlignment = Alignment.CenterVertically) {
                    LegStrip(legs, Modifier.weight(1f).height(5.dp), fuel = fuel)
                    Spacer(Modifier.width(10.dp))
                    BasicText(legsLabel(legs), style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text2), maxLines = 1)
                }
            }
        }
    }
}

/** How far each card beneath a stack shows. */
private const val EDGE = 5

/** The ride's route as a small line drawing, start hollow and end filled; a dot when there is no route. */
@Composable
fun RouteThumb(line: List<Offset>?, color: Color, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(c.bg2), contentAlignment = Alignment.Center) {
        if (line == null || line.size < 2) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        } else {
            Canvas(Modifier.fillMaxSize().padding(9.dp)) {
                val pt = { o: Offset -> Offset(o.x * size.width, o.y * size.height) }
                val path = Path().apply { line.forEachIndexed { i, o -> val q = pt(o); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) } }
                drawPath(path, color, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(c.bg2, 2.6.dp.toPx(), pt(line.first()))
                drawCircle(color, 2.6.dp.toPx(), pt(line.first()), style = Stroke(1.2.dp.toPx()))
                drawCircle(color, 2.4.dp.toPx(), pt(line.last()))
            }
        }
    }
}

/** Up to 60 points, north up, fitted into a unit square with the aspect kept. */
internal fun routePoints(samples: List<Sample>): List<Offset>? {
    val geo = samples.filter { it.lat != null && it.lon != null }
    if (geo.size < 2) return null
    val step = (geo.size / 60).coerceAtLeast(1)
    val picked = geo.filterIndexed { i, _ -> i % step == 0 || i == geo.lastIndex }
    val lat0 = picked.sumOf { it.lat!! } / picked.size
    val k = kotlin.math.cos(Math.toRadians(lat0))
    val xs = picked.map { it.lon!! * k }
    val ys = picked.map { -it.lat!! }
    val w = (xs.max() - xs.min()).coerceAtLeast(1e-9)
    val h = (ys.max() - ys.min()).coerceAtLeast(1e-9)
    val span = maxOf(w, h)
    val ox = (span - w) / 2
    val oy = (span - h) / 2
    return picked.indices.map { i -> Offset(((xs[i] - xs.min() + ox) / span).toFloat(), ((ys[i] - ys.min() + oy) / span).toFloat()) }
}

/** The first of [options] that fits on one line, right-aligned; none at all when even the shortest is too wide. */
@Composable
private fun FitLabel(options: List<String>, modifier: Modifier = Modifier) {
    val style = Pitwall.type.label.copy(color = Pitwall.colors.text3)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val room = constraints.maxWidth
        val fits = options.map { it.uppercase() }.firstOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width <= room }
        if (fits != null) BasicText(fits, style = style, maxLines = 1, softWrap = false)
    }
}

/**
 * The ride's title, the new-ride dot and a chip. The chip steps aside when it would leave the title less
 * room than a word, so large text shows the name rather than "M…" beside IMPORTED. A chip that [chipYields]
 * steps aside as soon as the title would be cut at all.
 */
@Composable
private fun TitleLine(title: String, fresh: Boolean, modifier: Modifier = Modifier, chipYields: Boolean = false, chip: (@Composable () -> Unit)?) {
    val c = Pitwall.colors
    val style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1)
    val measurer = rememberTextMeasurer()
    val fontScale = LocalDensity.current.fontScale
    val word = remember(style, fontScale) { measurer.measure("Afternoon", style, maxLines = 1).size.width }
    val whole = remember(title, style, fontScale) { measurer.measure(title, style, maxLines = 1, softWrap = false).size.width }
    val need = if (chipYields) maxOf(word, whole) else word
    Layout(
        modifier = modifier,
        content = {
            BasicText(title, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (fresh) Box(Modifier.padding(start = 6.dp).size(6.dp).clip(CircleShape).background(c.accent)) else Box(Modifier)
            if (chip != null) Box(Modifier.padding(start = 8.dp)) { chip() }
        },
    ) { parts, constraints ->
        val loose = constraints.copy(minWidth = 0)
        val dot = parts[1].measure(loose)
        val tag = parts.getOrNull(2)?.measure(loose)?.takeIf { constraints.maxWidth - dot.width - it.width >= need }
        val room = (constraints.maxWidth - dot.width - (tag?.width ?: 0)).coerceAtLeast(0)
        val text = parts[0].measure(loose.copy(maxWidth = room))
        val h = maxOf(text.height, dot.height, tag?.height ?: 0)
        layout(constraints.maxWidth, h) {
            text.placeRelative(0, (h - text.height) / 2)
            dot.placeRelative(text.width, (h - dot.height) / 2)
            tag?.placeRelative(text.width + dot.width, (h - tag.height) / 2)
        }
    }
}

/** Day, time and duration. Each part holds together, so a wrap only ever falls between them. */
private fun whenLine(r: Ride): String =
    (dateTime(r.startMs).split(" · ") + duration(r.durationS)).joinToString(" · ") { it.replace(' ', '\u00A0') }
