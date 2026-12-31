package com.arunprakashg.pitwall.ui.logbook

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.rides.RegularRoute
import com.arunprakashg.pitwall.rides.RegularRoutes
import com.arunprakashg.pitwall.rides.Usual
import com.arunprakashg.pitwall.ui.Appearance
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.EconomyUnit
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The routes last found, with the rides they came from, so a page opened again has them at once. */
@Volatile private var lastRoutes: Pair<List<Ride>, List<RegularRoute>>? = null

internal fun forgetLastRoutes() { lastRoutes = null }

/** The regular routes [bike] rides, out of [every] finished ride; null while they are looked for. A ride that names no bike counts for any. */
@Composable
internal fun rememberRegularRoutes(every: List<Ride>?, bike: Long?): List<RegularRoute>? {
    val context = LocalContext.current
    LaunchedEffect(every) { every?.let { RegularRoutes.fill(context, it) } }
    val rides = remember(every, bike) { every?.filter { it.origin != RideOrigin.DEMO && (it.bikeId == null || it.bikeId == bike) } }
    val ends = RegularRoutes.ends
    val saved = RegularRoutes.saved
    val routes by produceState(lastRoutes?.takeIf { it.first == rides }?.second, rides, ends, saved) {
        val list = rides ?: return@produceState
        value = withContext(Dispatchers.Default) { RegularRoutes.build(list, saved) }.also { lastRoutes = list to it }
    }
    return routes
}

private fun minutes(s: Double) = (s / 60).roundToLong()

/** "28" and "41 min", or both in full once an hour is in it. No low end when both round alike. */
private fun ends(u: Usual): Pair<String?, String> =
    if (minutes(u.low) == minutes(u.high)) null to duration(minutes(u.high) * 60)
    else if (minutes(u.high) < 60) "${minutes(u.low)}" to "${minutes(u.high)} min" else duration(minutes(u.low) * 60) to duration(minutes(u.high) * 60)

private fun ordinal(n: Int) = when {
    n == 1 -> "first"
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

/**
 * What most rides on the route return: a band when nearly all of them moved the gauge enough to have a figure of their
 * own, else null. Picking only the thirsty ones out of many short rides would read low.
 */
private fun usualMileage(rides: List<Ride>): Usual? {
    val read = rides.count { it.fuelUsedPct != null }
    val own = rides.mapNotNull(EconomyText::ofRide)
    return if (own.size >= read * 0.8) Usual.of(own) else null
}

/** "31 to 35 km/l", the lower number first whichever way the unit runs. */
private fun mileageBand(u: Usual): String {
    fun word(kmpl: Double) = if (Appearance.economy == EconomyUnit.KmPerLitre) "${kmpl.roundToInt()}" else EconomyText.value(kmpl)
    val (a, b) = listOf(u.low, u.high).sortedBy(EconomyText::convert).map(::word)
    return if (a == b) "about $a ${EconomyText.unit}" else "$a to $b ${EconomyText.unit}"
}

/** On a ride's page: how this ride compares with the others between the same two places. */
@Composable
internal fun RegularRouteCard(r: Ride, route: RegularRoute, onOpen: () -> Unit) {
    val c = Pitwall.colors
    val took = minutes(r.durationS.toDouble())
    val how = when {
        took > minutes(route.time.high) -> "longer than usual"
        took < minutes(route.time.low) -> "shorter than usual"
        else -> "as usual"
    }
    val points = GaugePoint.points
    val mileage = remember(route, points, Appearance.economy) {
        usualMileage(route.rides)?.let { " Mileage is usually ${mileageBand(it)}." }
            ?: EconomyText.ofRides(route.rides)?.let { " Mileage is about ${EconomyText.text(it)} over these rides." }.orEmpty()
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).clickable(role = Role.Button, onClickLabel = "Open this route", onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 14.dp).testTag("ride-route"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Route, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            BasicText("Your ${ordinal(route.timeNumber(r))} time on this route", Modifier.weight(1f), style = rowTitle())
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text4)
        }
        Spacer(Modifier.height(10.dp))
        TimeBand(route.time, r.durationS.toDouble())
        Spacer(Modifier.height(10.dp))
        BasicText("${duration(r.durationS)}, $how.$mileage", Modifier.testTag("ride-route-words"), style = Pitwall.type.callout.copy(color = c.text2))
    }
}

/** Room past the longest time on a bar. */
private const val BAR_ROOM = 1.17

/** The usual times as a band on a bar from nothing, with a mark where this ride fell, and the band's ends under it. */
@Composable
private fun TimeBand(usual: Usual, at: Double) {
    val c = Pitwall.colors
    val top = maxOf(usual.high, at) * BAR_ROOM
    val (low, high) = ends(usual)
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = "Usually ${low?.let { "$it to " }.orEmpty()}$high" }) {
        Box(
            Modifier.fillMaxWidth().height(20.dp).drawBehind {
                val bar = 10.dp.toPx(); val y = (size.height - bar) / 2; val round = CornerRadius(bar / 2)
                drawRoundRect(c.bg2, Offset(0f, y), Size(size.width, bar), round)
                val x0 = (usual.low / top * size.width).toFloat(); val x1 = (usual.high / top * size.width).toFloat()
                drawRoundRect(c.accent.copy(alpha = 0.32f), Offset(x0, y), Size(x1 - x0, bar), round)
                val mark = 4.dp.toPx()
                drawRoundRect(c.accent, Offset((at / top * size.width).toFloat() - mark / 2, 0f), Size(mark, size.height), CornerRadius(mark / 2))
            },
        )
        Spacer(Modifier.height(2.dp))
        val style = Pitwall.type.label.copy(fontSize = 11.sp, color = c.text3)
        // Each end's label sits under it, pushed apart when a narrow band would put one over the other. One time goes under the middle.
        Layout({ low?.let { BasicText(it.uppercase(), style = style, maxLines = 1) }; BasicText(high.uppercase(), style = style, maxLines = 1) }, Modifier.fillMaxWidth()) { parts, box ->
            val a = parts.first().measure(Constraints())
            if (parts.size == 1) {
                val x = ((usual.low + usual.high) / 2 / top * box.maxWidth - a.width / 2.0).roundToInt().coerceAtMost(box.maxWidth - a.width).coerceAtLeast(0)
                return@Layout layout(box.maxWidth, a.height) { a.placeRelative(x, 0) }
            }
            val b = parts[1].measure(Constraints())
            val gap = 10.dp.roundToPx()
            val w = box.maxWidth
            var xa = (usual.low / top * w - a.width / 2.0).roundToInt()
            var xb = (usual.high / top * w - b.width / 2.0).roundToInt()
            val over = xa + a.width + gap - xb
            if (over > 0) { xa -= over / 2; xb += over - over / 2 }
            xb = xb.coerceAtMost(w - b.width)
            xa = xa.coerceAtMost(xb - gap - a.width).coerceAtLeast(0)
            layout(w, maxOf(a.height, b.height)) { a.placeRelative(xa, 0); b.placeRelative(xb, 0) }
        }
    }
}

/** How many routes the logbook lists before it asks. */
private const val ROUTES_SHOWN = 3

/** In the logbook: the routes ridden again and again, the most ridden first. */
@Composable
internal fun RegularRoutesList(routes: List<RegularRoute>, onOpen: (RegularRoute) -> Unit, modifier: Modifier = Modifier) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().testTag("regular-routes")) {
        DataLabel("REGULAR ROUTES")
        Spacer(Modifier.height(8.dp))
        GroupCard {
            (if (all) routes else routes.take(ROUTES_SHOWN)).forEachIndexed { i, r ->
                // Only a town is known at one end of some routes, so two can read the same: the distance tells them apart.
                val km = if (routes.count { it.title == r.title } > 1) " · ${distance(r.km)}" else ""
                NavRow(r.title, "${r.rides.size} rides$km · usually ${duration(minutes(r.time.middle) * 60)}", Icons.Outlined.Route, "regular-route", { onOpen(r) }, first = i == 0)
            }
            if (!all && routes.size > ROUTES_SHOWN) {
                RowDivider()
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { all = true }.testTag("regular-routes-all"), contentAlignment = Alignment.Center) {
                    BasicText("Show all ${routes.size} routes", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = Pitwall.colors.text2))
                }
            }
        }
    }
}

/** One route: how long it takes, by when the rider leaves, what it uses, and what it's called. [rideId] is any ride on it. */
@Composable
fun RegularRouteScreen(rideId: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val every = rememberLast(Reads.RIDES) { db.rides().finished() }
    val fills = rememberLast(Reads.FILLS) { db.garage().fillUps() }.orEmpty()
    val bikes = rememberBikeScope()
    val ride = every?.firstOrNull { it.id == rideId }
    val bike = ride?.bikeId ?: bikes?.active
    val routes = rememberRegularRoutes(every, bike)
    val route = routes?.firstOrNull { r -> r.rides.any { it.id == rideId } }
    if (route == null) {
        DetailScaffold("Regular route", "route", onBack, modifier) {
            // Until every ride has been placed, a missing route may only be on its way.
            if (routes == null || every?.any { it.id !in RegularRoutes.ends && it.origin != RideOrigin.DEMO } == true) LoadingBlock(150.dp)
            else Note("This isn't a regular route now. It takes ${RegularRoutes.MIN_RIDES} rides between the same two places, and routes you left out are in Settings.")
        }
        return
    }
    val rides = route.rides
    DetailScaffold(
        route.title, "route", onBack, modifier.imePadding(),
        subtitle = "${rides.size} rides since ${since(rides.last().startMs)} · ${distance(route.km)}",
    ) {
        RouteLine(route.latest)

        SectionHeader("HOW LONG IT TAKES")
        GroupCard(Modifier.testTag("route-times")) {
            Spacer(Modifier.height(16.dp))
            val t = route.time
            val usually = ends(t).let { (low, high) -> if (low == null) "about the same each time" else "usually $low to ${if (minutes(t.high) < 60) "${minutes(t.high)}" else high}" }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.Bottom) {
                BasicText(duration(minutes(t.middle) * 60), style = Pitwall.type.numM.copy(fontSize = 36.sp, lineHeight = 40.sp, color = c.text1))
                BasicText(usually, Modifier.padding(bottom = 4.dp), style = rowSub().copy(fontSize = 13.sp))
            }
            ByLeaving(rides)
            Spacer(Modifier.height(16.dp))
        }

        WhatItUses(rides, every.orEmpty(), fills)

        SectionHeader("NAME")
        RouteName(route)

        SectionHeader("THIS ROUTE")
        GroupCard {
            NavRow("Leave it out", "Its rides stay in the logbook. You can bring it back in Settings", null, "route-leave-out", {
                RegularRoutes.leaveOut(context, route)
                onBack()
            }, first = true)
        }
        BasicText(
            "Rides on this route take its name. Matching happens on the phone and needs the ride's route, so rides without location aren't counted. Start and end have to be within 300 m.",
            Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp),
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text3),
        )
    }
}

private fun since(ms: Long): String {
    fun year(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.YEAR)
    return Clock.format(if (year(ms) == year(System.currentTimeMillis())) "d MMM" else "d MMM yyyy", ms)
}

/** "14 km", or "3.2 km" for a short one. */
private fun distance(km: Double): String =
    Units.dist(km).let { if (it < 9.95) "%.1f".format(Locale.US, it) else "${it.roundToInt()}" } + " ${Units.distUnit}"

/** The route as the latest ride took it. */
@Composable
private fun RouteLine(latest: Ride) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val shape by produceState<RouteShape?>(null, latest.id, latest.samplesRev) {
        val samples = PitwallDb.get(context).rides().samples(latest.id)
        value = withContext(Dispatchers.Default) { RouteShape.of(samples) }
    }
    val s = shape
    Box(
        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp)).background(c.bg1)
            .semantics { contentDescription = "Outline of the route" }.testTag("route-line")
            .drawWithCache {
                val pad = 28.dp.toPx()
                val k = s?.let { minOf((size.width - 2 * pad) / it.w, (size.height - 2 * pad) / it.h) } ?: 0f
                val pts = s?.let { o ->
                    val ox = (size.width - o.w * k) / 2; val oy = (size.height - o.h * k) / 2
                    List(o.size) { Offset(ox + o.xs[it] * k, oy + o.ys[it] * k) }
                }
                val line = Path().apply { pts?.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                fun stroke(w: Float) = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val halo = stroke(16f); val thin = stroke(4f); val ring = stroke(3f); val dot = 6.dp.toPx()
                onDrawBehind {
                    if (pts == null) return@onDrawBehind
                    drawPath(line, c.accent.copy(alpha = 0.16f), style = halo)
                    drawPath(line, c.accent, style = thin)
                    drawCircle(c.bg0, dot, pts.first()); drawCircle(c.text1, dot, pts.first(), style = ring)
                    drawCircle(c.text1, dot, pts.last())
                }
            },
    )
}

/** The rides that left in one part of the day. */
private class Leaving(val label: String, val rides: List<Ride>) {
    private val times = rides.map { it.durationS.toDouble() }
    /** Fewer than [RegularRoutes.MIN_RIDES] say little: drawn grey, from the shortest to the longest. */
    val few = rides.size < RegularRoutes.MIN_RIDES
    val time = Usual.of(times) ?: Usual(Usual.middle(times), times.min(), times.max())
}

/** The day cut around the two hours in a row the rider leaves in most: before, each of the two, and after. */
private fun byLeaving(rides: List<Ride>): List<Leaving> {
    val byHour = rides.groupBy { Calendar.getInstance().apply { timeInMillis = it.startMs }.get(Calendar.HOUR_OF_DAY) }
    fun n(h: Int) = byHour[h]?.size ?: 0
    val h = (0..22).maxWith(compareBy<Int> { n(it) + n(it + 1) }.thenBy { n(it) })
    fun word(hour: Int) = if (Clock.twentyFour) "$hour" else "${if (hour % 12 == 0) 12 else hour % 12} ${if (hour % 24 < 12) "AM" else "PM"}"
    fun span(a: Int): String {
        val from = word(a); val to = word(a + 1)
        // "8 to 9 AM", but "11 AM to 12 PM".
        return if (from.takeLast(2) == to.takeLast(2) || Clock.twentyFour) "${from.substringBefore(' ')} to $to" else "$from to $to"
    }
    return listOf(
        "Before ${word(h)}" to byHour.filterKeys { it < h }.values.flatten(),
        span(h) to byHour[h].orEmpty(),
        span(h + 1) to byHour[h + 1].orEmpty(),
        "After ${word(h + 2)}" to byHour.filterKeys { it > h + 1 }.values.flatten(),
    ).filter { it.second.isNotEmpty() }.map { (label, list) -> Leaving(label, list) }
}

@Composable
private fun ByLeaving(rides: List<Ride>) {
    val c = Pitwall.colors
    val rows = remember(rides, Clock.twentyFour) { byLeaving(rides) }
    if (rows.size < 2) return
    Spacer(Modifier.height(18.dp))
    DataLabel("BY WHEN YOU LEAVE")
    Spacer(Modifier.height(6.dp))
    val top = rows.maxOf { it.time.high } * BAR_ROOM
    // The columns grow with the text, so the bars line up at any size. Measured from the text's own size: a large sp
    // grows less than a small one does.
    val (labelW, valueW) = with(LocalDensity.current) { 13.sp.toDp() * 7.4f to 16.sp.toDp() * (if (rows.any { minutes(it.time.middle) >= 60 }) 5.3f else 3.6f) }
    rows.forEach { row ->
        Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).semantics(mergeDescendants = true) {}.testTag("route-leaving"), verticalAlignment = Alignment.CenterVertically) {
            BasicText(row.label, Modifier.width(labelW), style = rowSub().copy(fontSize = 13.sp))
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.weight(1f).height(10.dp).drawBehind {
                    val round = CornerRadius(size.height / 2)
                    drawRoundRect(c.bg2, cornerRadius = round)
                    val x0 = (row.time.low / top * size.width).toFloat(); val x1 = (row.time.high / top * size.width).toFloat()
                    // One ride has no width of its own: it is a mark.
                    val w = maxOf(x1 - x0, 6.dp.toPx())
                    drawRoundRect(if (row.few) c.text4 else c.accent, Offset((x0 + x1 - w) / 2, 0f), Size(w, size.height), round)
                },
            )
            Spacer(Modifier.width(10.dp))
            BasicText(duration(minutes(row.time.middle) * 60), Modifier.width(valueW), style = Pitwall.type.numM.copy(fontSize = 16.sp, lineHeight = 20.sp, color = c.text1, textAlign = TextAlign.End), maxLines = 1)
        }
    }
    if (rows.any { it.few }) {
        Spacer(Modifier.height(10.dp))
        BasicText("Grey: only one or two rides so far.", style = rowSub().copy(fontSize = 13.sp))
    }
}

/** How many of the latest rides are read for the time standing still: each is a whole ride's samples. */
private const val STANDING_RIDES = 20

@Composable
private fun WhatItUses(rides: List<Ride>, every: List<Ride>, fills: List<com.arunprakashg.pitwall.data.garage.FillUp>) {
    val context = LocalContext.current
    val points = GaugePoint.points
    val price = rememberFuelPrice()
    val bike = rides.first().bikeId
    val mileage = remember(rides, points) { EconomyText.ofRides(rides) }
    val band = remember(rides, points, Appearance.economy) { usualMileage(rides)?.let(::mileageBand) }
    val gauge = rides.sumOf { it.fuelUsedPct ?: 0 } >= FuelCost.MIN_GAUGE_PCT
    val each = remember(rides, every, fills, points, price) {
        val mine = every.filter { it.origin != RideOrigin.DEMO && (it.bikeId == null || it.bikeId == bike) }
        val kmpl = FuelCost.longRunKmpl(mine, fills.filter { it.bikeId == null || it.bikeId == bike })
        // With no mileage to go by, only the rides the gauge was read on have litres.
        val counted = if (kmpl == null) rides.filter { it.fuelUsedPct != null } else rides
        FuelCost.rupees(counted, kmpl, price)?.let { it / counted.size }
    }
    val standing by produceState<Double?>(null, rides) {
        val dao = PitwallDb.get(context).rides()
        value = withContext(Dispatchers.IO) { rides.take(STANDING_RIDES).mapNotNull { RegularRoutes.standingS(dao.samples(it.id)) } }
            .takeIf { it.isNotEmpty() }?.let { list -> Usual.middle(list.map { it.toDouble() }) }
    }
    val rows = listOfNotNull(
        mileage?.let { Triple("Mileage", if (band != null) "Usually $band" else "${EconomyText.unit}, over all of these rides", EconomyText.value(it)) },
        each?.let { Triple("Fuel each time", if (gauge) "From the gauge" else "From the distance", CostText.about(it)) },
        standing?.let { Triple("Time standing still", "Lights and traffic, engine on", if (it < 30) "< 1 min" else duration(minutes(it) * 60)) },
    )
    if (rows.isEmpty()) return
    SectionHeader("WHAT IT USES")
    GroupCard(Modifier.testTag("route-uses")) {
        rows.forEachIndexed { i, (title, sub, value) ->
            if (i > 0) RowDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    BasicText(title, style = rowTitle())
                    BasicText(sub, style = rowSub())
                }
                Spacer(Modifier.width(12.dp))
                BasicText(value, style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 24.sp, color = Pitwall.colors.text1), maxLines = 1)
            }
        }
    }
}

/** The route's name, with Cancel and Save once it's changed. */
@Composable
private fun RouteName(route: RegularRoute) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val given = route.saved?.name.orEmpty()
    var text by rememberSaveable(given) { mutableStateOf(given) }
    val changed = text.trim() != given
    fun save() { keyboard?.hide(); focus.clearFocus(); if (changed) RegularRoutes.rename(context, route, text) }
    BasicTextField(
        value = text,
        onValueChange = { text = it.take(RegularRoutes.NAME_MAX) },
        singleLine = true,
        textStyle = Pitwall.type.body.copy(color = c.text1),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier.fillMaxWidth().testTag("route-name"),
        decorationBox = { inner ->
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.fillMaxWidth().clip(shape).background(c.bg1).border(1.dp, if (changed) c.accent else Color.Transparent, shape).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                DataLabel("Route name")
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) BasicText(route.title.takeIf { given.isEmpty() } ?: "Name it by its places", style = Pitwall.type.body.copy(color = c.text4), maxLines = 1)
                    inner()
                }
            }
        },
    )
    if (changed) {
        // They come in under the field, where the keyboard would hide them.
        val shown = remember { BringIntoViewRequester() }
        LaunchedEffect(Unit) { shown.bringIntoView() }
        Row(Modifier.bringIntoViewRequester(shown).padding(vertical = 10.dp)) {
            PillButton("Cancel", { text = given; focus.clearFocus() }, Modifier.weight(1f).testTag("route-name-cancel"), style = PillStyle.Secondary)
            Spacer(Modifier.width(8.dp))
            PillButton("Save", { save() }, Modifier.weight(1f).testTag("route-name-save"))
        }
    }
}

/** In Settings: the routes left out, each a tap from coming back. */
@Composable
fun LeftOutRoutesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val out = RegularRoutes.saved.filter { it.out }.sortedByDescending { it.atMs }
    DetailScaffold("Routes left out", "routes-left-out", onBack, modifier, subtitle = "Not listed in the logbook or compared on their rides.") {
        if (out.isEmpty()) { Note("None. They're all back in the logbook."); return@DetailScaffold }
        GroupCard {
            out.forEachIndexed { i, r ->
                if (i > 0) RowDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        BasicText(r.label, style = rowTitle())
                        BasicText("Left out on ${since(r.atMs)}", style = rowSub())
                    }
                    Spacer(Modifier.width(12.dp))
                    PillButton("Bring back", { RegularRoutes.bringBack(context, r) }, Modifier.testTag("route-bring-back"), style = PillStyle.Secondary)
                }
            }
        }
    }
}
