package com.arunprakashg.pitwall.ui.routes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.routes.PlannedRoute
import com.arunprakashg.pitwall.routes.RouteNow
import kotlin.math.PI
import kotlin.math.cos

/** The route's line laid out flat: every point in metres east and south of its corner, thinned to what a phone can show. */
private class Flat(route: PlannedRoute) {
    private val west = route.lons.min()
    private val north = route.lats.max()
    private val kx = 111_320.0 * cos((route.lats.min() + north) / 2 * PI / 180)
    private val step = (route.lats.size / 700).coerceAtLeast(1)
    private val pick = (route.lats.indices step step).toList().let { if (it.last() == route.lats.lastIndex) it else it + route.lats.lastIndex }
    val points = pick.map { at(route.lats[it], route.lons[it]) }
    val along = pick.map { route.along[it] }
    val w = ((route.lons.max() - west) * kx).toFloat().coerceAtLeast(1f)
    val h = ((north - route.lats.min()) * 111_320.0).toFloat().coerceAtLeast(1f)
    fun at(lat: Double, lon: Double) = Offset(((lon - west) * kx).toFloat(), ((north - lat) * 111_320.0).toFloat())
}

/** The route as a line, with no map tiles so that it works offline. [now] adds where the ride is and what is behind it. */
@Composable
internal fun RouteLine(route: PlannedRoute, now: RouteNow?, height: Dp, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val flat = remember(route) { Flat(route) }
    val at = when (now) { is RouteNow.On -> now.at; is RouteNow.Off -> now.at; is RouteNow.NoFix -> now.last; is RouteNow.Arrived -> now.at; else -> null }
    val off = now as? RouteNow.Off
    val stale = now is RouteNow.NoFix
    Canvas(
        modifier.fillMaxWidth().height(height).clip(Shapes.card).background(c.bg1).testTag("route-line")
            .semantics { contentDescription = if (off != null) "The route, with you off it" else if (at != null) "The route, with where you are on it" else "The route" },
    ) {
        val pad = 28.dp.toPx()
        val scale = minOf((size.width - pad * 2) / flat.w, (size.height - pad * 2) / flat.h)
        val shift = Offset((size.width - flat.w * scale) / 2, (size.height - flat.h * scale) / 2)
        fun on(p: Offset) = Offset(shift.x + p.x * scale, shift.y + p.y * scale)
        fun path(points: List<Offset>) = Path().apply { points.forEachIndexed { i, p -> val o = on(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val done = at?.alongM
        val placed = if (now is RouteNow.On || stale || now is RouteNow.Arrived) at?.let { flat.at(it.lat, it.lon) } else null
        if (now == null) {
            drawPath(path(flat.points), c.accent, style = stroke)
        } else {
            drawPath(path(flat.points), c.text1, style = stroke)
            if (done != null) {
                val behind = flat.points.filterIndexed { i, _ -> flat.along[i] <= done } + listOfNotNull(placed)
                if (behind.size > 1) drawPath(path(behind), c.accent, style = stroke)
            }
        }
        listOf(flat.points.first(), flat.points.last()).forEach { drawCircle(c.text1, 5.5.dp.toPx(), on(it)) }
        if (at != null) {
            // Far off the route, the dot waits at the edge of the card on its own side.
            val dot = on(flat.at(at.lat, at.lon)).let { Offset(it.x.coerceIn(14.dp.toPx(), size.width - 14.dp.toPx()), it.y.coerceIn(14.dp.toPx(), size.height - 14.dp.toPx())) }
            if (off != null) drawLine(c.warn, on(flat.at(off.backLat, off.backLon)), dot, 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            drawCircle(c.bg1, 9.dp.toPx(), dot)
            if (stale) drawCircle(c.text3, 6.dp.toPx(), dot, style = Stroke(2.dp.toPx())) else drawCircle(if (off != null) c.warn else c.accent, 7.dp.toPx(), dot)
        }
    }
}
