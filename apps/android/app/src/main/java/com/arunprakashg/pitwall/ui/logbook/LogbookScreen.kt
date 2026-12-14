package com.arunprakashg.pitwall.ui.logbook

import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.outlined.LocalGasStation
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.ui.fuel.FillUpSheet
import com.arunprakashg.pitwall.ui.fuel.fillWords
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.records.Kind
import com.arunprakashg.pitwall.ui.records.RecordsGrid
import com.arunprakashg.pitwall.ui.records.rememberBook
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val DAY = 24 * 3600 * 1000L

/** The month so far, a calendar of riding days, records, then every finished ride grouped by week. */
@Composable
fun LogbookScreen(
    onOpenRide: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenRecord: (Kind) -> Unit = {},
    onOpenLaunch: () -> Unit = {},
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val flow = remember { PitwallDb.get(context).rides().finished() }
    val every by flow.collectAsState(initial = null)
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { every?.filter { bikes.shows(it.bikeId) } }
    val own = remember(rides, bikes) { rides?.filter { bikes.own(it.bikeId) } }
    // Names new, imported and joined rides by where they went; nothing to do once each has its name.
    LaunchedEffect(rides) { rides?.let { com.arunprakashg.pitwall.rides.RidePlaces.fill(context, it) } }
    val book = rememberBook(own)
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    val fillsFlow = remember { PitwallDb.get(context).garage().fillUps() }
    val everyFill by fillsFlow.collectAsState(initial = emptyList())
    val fills = remember(everyFill, bikes) { everyFill.filter { bikes.shows(it.bikeId) } }
    val price = rememberFuelPrice()
    val scope = rememberCoroutineScope()
    var fixing by remember { mutableStateOf<FillUp?>(null) }   // the fill-up open in the sheet
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val list = rides ?: return@rememberLauncherForActivityResult
        if (uri != null) scope.launch(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { out -> writeLogbookCsv(list, out) }
        }
    }

    LazyColumn(
        modifier.fillMaxSize().background(c.bg0).testTag("logbook"),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp + LocalBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    DataLabel(SimpleDateFormat("EEE d MMM", Locale.UK).format(Date()), Modifier.weight(1f))
                    Box(
                        Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2)
                            .clickable(onClickLabel = "Export the logbook") { export.launch("twistgrip-logbook.csv") }
                            .semantics { contentDescription = "Export the logbook" },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.FileDownload, contentDescription = null, tint = c.text1, modifier = Modifier.size(20.dp)) }
                }
                BasicText("Logbook", Modifier.semantics { heading() }, style = Pitwall.type.titleL.copy(color = c.text1))
                Spacer(Modifier.height(4.dp))
                BasicText("Rides log themselves when the engine starts.", style = Pitwall.type.callout.copy(fontSize = 15.sp, color = c.text2))
            }
        }
        val list = rides ?: return@LazyColumn
        val kmpl = FuelCost.longRunKmpl(own.orEmpty())
        item { MonthSoFar(list, fills, price) }
        item { HeatMap(list, fills) }
        if (list.isEmpty()) {
            item {
                BasicText(
                    "No rides yet. Rides record themselves once the bike moves; the demo bike records too.",
                    Modifier.padding(top = 12.dp),
                    style = Pitwall.type.callout.copy(fontSize = 15.sp, color = c.text3),
                )
            }
            return@LazyColumn
        }
        val newest = list.first()
        if (newest.startMs >= dayStart(System.currentTimeMillis())) item { TodayCard(newest, FuelCost.rupees(newest, kmpl, price)) { onOpenRide(newest.id) } }
        if (book != null && book.anyRides) item(key = "records") { RecordsGrid(book, onOpenRecord, onOpenLaunch, Modifier.padding(top = 20.dp)) }

        // A fill-up made at one of a ride's stops is drawn on that ride; one made while parked has a row of its own.
        // Each goes with one ride: the one it was made in, else the one it was made just after.
        val owner = fills.associateWith { f ->
            list.firstOrNull { r -> r.endMs.let { end -> end != null && f.atMs in r.startMs..end } } ?: list.firstOrNull { RideMath.duringRide(it, f) }
        }
        val fillsOf = owner.entries.filter { it.value != null }.groupBy({ it.value!!.id }, { it.key })
        val onRides = fillsOf.values.flatten().mapTo(HashSet()) { it.id }
        val all = (list.map { Entry.OfRide(it) } + fills.filter { it.id !in onRides }.map { Entry.Parked(it) }).sortedByDescending { it.atMs }
        // A page at a time: the next comes in as the end of the list scrolls into view.
        val entries = all.take(shown)

        // Weeks run Monday to Sunday; a divider marks each earlier month.
        val thisMonth = monthKey(System.currentTimeMillis())
        val weeks = entries.groupBy { weekStart(it.atMs) }
        var month = thisMonth
        val thisWeek = weekStart(System.currentTimeMillis())
        weeks.forEach { (start, inWeek) ->
            // The week's total counts all its rides, even ones the next page has yet to show.
            val rides = list.filter { weekStart(it.startMs) == start }
            val m = monthKey(inWeek.first().atMs)
            if (m != month) {
                month = m
                val total = list.filter { monthKey(it.startMs) == m }.sumOf { it.distanceKm }
                item(key = "month-$m") { MonthDivider(Modifier.animateItem(), "${SimpleDateFormat("MMMM", Locale.UK).format(Date(inWeek.first().atMs))} · ${km(total)} ${Units.distUnit}") }
            }
            item(key = "week-$start-$m") {
                Row(Modifier.animateItem().fillMaxWidth().padding(top = 14.dp, bottom = 2.dp)) {
                    DataLabel(if (start == thisWeek) "THIS WEEK" else weekLabel(start))
                    Spacer(Modifier.weight(1f))
                    BasicText("${km(rides.sumOf { it.distanceKm })} ${Units.distUnit}", style = Pitwall.type.label.copy(fontSize = 12.sp, color = c.text2))
                }
            }
            items(inWeek, key = { it.key }) { e ->
                when (e) {
                    is Entry.OfRide -> Column(Modifier.animateItem()) {
                        val own = fillsOf[e.ride.id].orEmpty()
                        RideRow(e.ride, fresh = e.ride.id == newest.id, onClick = { onOpenRide(e.ride.id) }, costRs = FuelCost.rupees(e.ride, kmpl, price), fills = own, record = book?.holders?.contains(e.ride.id) == true)
                        // One the ride's stops don't account for still gets a row, under the ride, once its legs are known.
                        val legs = if (own.isEmpty()) null else rememberRowFacts(e.ride)?.legs
                        if (legs != null) {
                            val placed = if (legs.size >= 2) RideMath.fuelStops(RideMath.between(legs), own).values.toSet() else emptySet()
                            own.filter { it !in placed }.sortedByDescending { it.atMs }.forEach { f ->
                                Spacer(Modifier.height(8.dp))
                                FillRow(f) { fixing = f }
                            }
                        }
                    }
                    is Entry.Parked -> Box(Modifier.animateItem()) { FillRow(e.fill) { fixing = e.fill } }
                }
            }
        }
        if (all.size > shown) item(key = "more") {
            // Composed only once it nears the screen, so reaching it is what asks for the next page.
            LaunchedEffect(shown) { delay(MORE_DELAY_MS); shown += PAGE }
            MoreRides(all.size - shown, Modifier.animateItem())
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    fixing?.let { f ->
        val garage = PitwallDb.get(context).garage()
        FillUpSheet(
            f, "FILL-UP · " + SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(f.atMs)).uppercase(Locale.UK),
            onDismiss = { fixing = null },
            onSave = { scope.launch(Dispatchers.IO) { garage.update(it) }; fixing = null },
            onRemove = { scope.launch(Dispatchers.IO) { garage.deleteFillUp(it.id) }; fixing = null },
        )
    }
}

/** A row of the logbook: a ride, or a fill-up made while parked. */
private sealed interface Entry {
    val atMs: Long
    val key: Any
    class OfRide(val ride: Ride) : Entry { override val atMs get() = ride.startMs; override val key: Any get() = ride.id }
    class Parked(val fill: FillUp) : Entry { override val atMs get() = fill.atMs; override val key: Any get() = "fill-${fill.id}" }
}

/** A fill-up made while parked, between rides: slimmer than a ride, and opens the fill-up to correct it. */
@Composable
private fun FillRow(f: FillUp, onClick: () -> Unit) {
    val c = Pitwall.colors
    val paid = f.pricePerLitre?.let { CostText.rs(it * f.litres) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.bg1).clickable(onClickLabel = "Correct this fill-up", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}.testTag("fill-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = c.warn, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            BasicText("Fill-up · ${SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK).format(Date(f.atMs))}", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1), maxLines = 1)
            BasicText(fillWords(f), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = 1)
        }
        if (paid != null) {
            Spacer(Modifier.width(8.dp))
            BasicText(paid, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        }
    }
}

private fun dayStart(ms: Long) = Calendar.getInstance().apply {
    timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun weekStart(ms: Long) = Calendar.getInstance().apply {
    timeInMillis = dayStart(ms)
    val back = (get(Calendar.DAY_OF_WEEK) + 5) % 7   // Monday = 0
    add(Calendar.DAY_OF_MONTH, -back)
}.timeInMillis

private fun monthKey(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }

private fun weekLabel(start: Long): String {
    val end = start + 6 * DAY
    val sameMonth = monthKey(start) == monthKey(end)
    val a = SimpleDateFormat(if (sameMonth) "d" else "d MMM", Locale.UK).format(Date(start))
    return "$a – ${SimpleDateFormat("d MMM", Locale.UK).format(Date(end))}"
}

private fun monthStart(ms: Long, back: Int = 0) = Calendar.getInstance().apply {
    timeInMillis = dayStart(ms); set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -back)
}.timeInMillis

/** "October so far": distance, the change against last month, then rides, saddle time and economy. */
@Composable
private fun MonthSoFar(rides: List<Ride>, fills: List<FillUp>, price: FuelPrice) {
    val c = Pitwall.colors
    val now = System.currentTimeMillis()
    val start = monthStart(now)
    val month = rides.filter { it.startMs >= start }
    val last = rides.filter { it.startMs in monthStart(now, 1) until start }
    val dist = month.sumOf { it.distanceKm }
    val lastDist = last.sumOf { it.distanceKm }
    val saddleMin = month.sumOf { it.durationS } / 60
    val kmpl = EconomyText.ofRides(month)
    val cost = FuelCost.rupees(month, rides, price)
    val paid = FuelCost.paid(fills, start)
    val lastName = SimpleDateFormat("MMMM", Locale.UK).format(Date(monthStart(now, 1)))
    Column(Modifier.fillMaxWidth().testTag("month-so-far")) {
        DataLabel("${SimpleDateFormat("MMMM", Locale.UK).format(Date(now))} so far")
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(km(dist), style = Pitwall.type.numL.copy(fontSize = 64.sp, lineHeight = 64.sp, color = c.text1))
            BasicText(" ${Units.distUnit}", Modifier.padding(bottom = 8.dp), style = Pitwall.type.body.copy(fontSize = 17.sp, color = c.text2))
        }
        if (lastDist > 0) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val pct = ((dist - lastDist) / lastDist * 100).toInt()
                val up = pct >= 0
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).background(if (up) c.accent.copy(alpha = 0.16f) else c.bg2).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.ArrowUpward, contentDescription = null, tint = if (up) c.accent else c.text2, modifier = Modifier.size(12.dp).rotate(if (up) 0f else 180f))
                    BasicText(" ${kotlin.math.abs(pct)}%", style = Pitwall.type.bodyStrong.copy(fontSize = 12.sp, color = if (up) c.accent else c.text2))
                }
                Spacer(Modifier.width(8.dp))
                BasicText(
                    if (dist >= lastDist) "already more than all of $lastName" else "${km(lastDist - dist)} ${Units.distUnit} behind $lastName",
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Stat("RIDES", month.size.toString(), null, Modifier.weight(1f))
            Rule()
            Stat("SADDLE TIME", if (saddleMin >= 60) "${saddleMin / 60} h ${saddleMin % 60}" else "$saddleMin", "min", Modifier.weight(1.2f).padding(start = 12.dp))
            Rule()
            Stat("ECONOMY", kmpl?.let { EconomyText.value(it) } ?: "--", EconomyText.unit, Modifier.weight(1.1f).padding(start = 12.dp))
            Rule()
            Stat("FUEL COST", cost?.let { CostText.rs(it) } ?: "--", null, Modifier.weight(1.1f).padding(start = 12.dp).testTag("month-cost"))
        }
        if (paid > 0) {
            Spacer(Modifier.height(8.dp))
            BasicText(
                "${CostText.rs(paid)} paid at the pump this month",
                Modifier.testTag("month-paid"),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
            )
        }
    }
}

@Composable
private fun Rule() = Box(Modifier.width(1.dp).fillMaxHeight().background(Pitwall.colors.text1.copy(alpha = 0.08f)))

@Composable
private fun Stat(label: String, value: String, unit: String?, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.bodyStrong.copy(fontSize = 19.sp, color = c.text1))
            unit?.let { BasicText(" $it", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3)) }
        }
    }
}

/** This month by day: brighter for more kilometres, a drop on days with a fill-up, today outlined. */
@Composable
private fun HeatMap(rides: List<Ride>, fills: List<FillUp>) {
    val c = Pitwall.colors
    val now = System.currentTimeMillis()
    val today = dayStart(now)
    val first = monthStart(now)
    val gridStart = weekStart(first)
    val cal = Calendar.getInstance().apply { timeInMillis = first }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val lastDay = first + (daysInMonth - 1) * DAY
    val weeks = ((lastDay - gridStart) / DAY / 7 + 1).toInt()
    val perDay = remember(rides) { rides.groupBy { dayStart(it.startMs) }.mapValues { (_, v) -> v.sumOf { it.distanceKm } } }
    val fillDays = remember(fills) { fills.map { dayStart(it.atMs) }.toSet() }
    val max = perDay.filterKeys { it >= first }.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val shades = listOf(c.accent.copy(alpha = 0.32f), c.accent.copy(alpha = 0.5f), c.accent.copy(alpha = 0.72f), c.accent)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).testTag("heat-map")) {
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DataLabel(d) }
            }
        }
        Spacer(Modifier.height(6.dp))
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0 until 7) {
                    val day = Calendar.getInstance().apply { timeInMillis = gridStart; add(Calendar.DAY_OF_MONTH, w * 7 + d) }.timeInMillis
                    val inMonth = day in first..lastDay
                    val dist = perDay[day] ?: 0.0
                    val level = if (dist <= 0) -1 else ((dist / max) * 4).toInt().coerceIn(0, 3)
                    val future = day > today
                    val num = Calendar.getInstance().apply { timeInMillis = day }.get(Calendar.DAY_OF_MONTH)
                    Box(
                        Modifier.weight(1f).aspectRatio(1.1f).clip(RoundedCornerShape(8.dp))
                            .background(if (!inMonth || (future && level < 0)) Color.Transparent else if (level >= 0) shades[level] else c.bg1)
                            .let { if (inMonth && future) it.border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(8.dp)) else it }
                            .let { if (day == today) it.border(2.dp, c.text1, RoundedCornerShape(8.dp)) else it }
                            .semantics { if (inMonth && dist > 0) contentDescription = "$num: ${km(dist)} ${Units.distUnit}" }
                            .padding(5.dp),
                    ) {
                        BasicText(
                            "$num",
                            style = Pitwall.type.label.copy(
                                fontSize = 11.sp,
                                color = when { !inMonth -> c.text4; level >= 2 -> c.onAccent; level >= 0 -> c.text1; else -> c.text3 },
                            ),
                        )
                        if (inMonth && day in fillDays) Drop(Modifier.align(Alignment.BottomEnd).size(7.dp, 9.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DataLabel("LESS")
            shades.forEach { Spacer(Modifier.width(4.dp)); Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(it)) }
            Spacer(Modifier.width(6.dp))
            DataLabel("MORE KM")
            Spacer(Modifier.weight(1f))
            Drop(Modifier.size(7.dp, 9.dp))
            Spacer(Modifier.width(4.dp))
            DataLabel("FILL-UP")
        }
    }
}

@Composable
private fun Drop(modifier: Modifier) {
    val tone = Pitwall.colors.coolant
    Canvas(modifier) {
        val w = size.width; val h = size.height
        drawPath(Path().apply {
            moveTo(w / 2, 0f)
            cubicTo(w * 0.9f, h * 0.45f, w, h * 0.6f, w, h * 0.68f)
            cubicTo(w, h * 0.9f, w * 0.75f, h, w / 2, h)
            cubicTo(w * 0.25f, h, 0f, h * 0.9f, 0f, h * 0.68f)
            cubicTo(0f, h * 0.6f, w * 0.1f, h * 0.45f, w / 2, 0f)
            close()
        }, tone)
    }
}

@Composable
private fun TodayCard(r: Ride, costRs: Double?, onClick: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(c.bg1)
            .clickable(onClickLabel = "Open today's ride", onClick = onClick).padding(16.dp).testTag("today-ride"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            DataLabel("${SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(r.startMs))} · TODAY")
            Spacer(Modifier.height(4.dp))
            BasicText(rideTitle(r), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
            BasicText(
                listOfNotNull("${SimpleDateFormat("HH:mm", Locale.UK).format(Date(r.startMs))}", duration(r.durationS), costRs?.let { CostText.rs(it) }, "top ${r.maxSpeedKmh}").joinToString(" · "),
                style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
        }
        BasicText(km(r.distanceKm), style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1))
        BasicText(" ${Units.distUnit}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
    }
}

@Composable
private fun MonthDivider(modifier: Modifier, text: String) {
    val c = Pitwall.colors
    Row(modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(c.text1.copy(alpha = 0.08f)))
        DataLabel(text, Modifier.padding(horizontal = 12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(c.text1.copy(alpha = 0.08f)))
    }
}

/** One line per ride, for a spreadsheet. */
private fun writeLogbookCsv(rides: List<Ride>, out: java.io.OutputStream) {
    val f = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    out.bufferedWriter().use { w ->
        w.write("start,title,distance_km,duration_min,top_kmh,avg_kmh,brakes,fuel_used_pct,origin\n")
        rides.forEach { r ->
            w.write(listOf(
                f.format(Date(r.startMs)), "\"${rideTitle(r)}\"", kmMetric(r.distanceKm), (r.durationS / 60).toString(),
                r.maxSpeedKmh.toString(), r.avgSpeedKmh.toString(), r.brakeCount.toString(), r.fuelUsedPct?.toString() ?: "", r.origin,
            ).joinToString(",") + "\n")
        }
    }
}

/** Rows put in the list at a time. */
private const val PAGE = 30
/** A beat before the next page comes in, so it reads as arriving rather than having always been there. */
private const val MORE_DELAY_MS = 250L

/** The end of a page: three dots pulsing in turn while the next rides come in. */
@Composable
private fun MoreRides(left: Int, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val pulse = rememberInfiniteTransition(label = "more")
    val phase by pulse.animateFloat(0f, 3f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")
    Row(
        modifier.fillMaxWidth().padding(vertical = 18.dp).testTag("logbook-more").semantics { contentDescription = "Loading $left more" },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            val on = ((phase - i + 3) % 3) < 1f
            Box(Modifier.padding(horizontal = 4.dp).size(6.dp).clip(CircleShape).background(if (on) c.accent else c.bg3))
        }
    }
}
