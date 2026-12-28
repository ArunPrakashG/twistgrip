package com.arunprakashg.pitwall.ui.logbook

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.longtrip.LongTripsList
import com.arunprakashg.pitwall.ui.longtrip.rememberLongTrips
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.rememberLast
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

/** The month's distance, a calendar of riding days, records, then every finished ride grouped by week. */
@Composable
fun LogbookScreen(
    onOpenRide: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenRecord: (Kind) -> Unit = {},
    onOpenLaunch: () -> Unit = {},
    onOpenRoute: (Long) -> Unit = {},
    onOpenTrip: (Long) -> Unit = {},
    onMakeTrip: () -> Unit = {},
    onOpenDay: (Long) -> Unit = {},
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val every = rememberLast(Reads.RIDES) { PitwallDb.get(context).rides().finished() }
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter { b.own(it.bikeId) } } }
    val own = remember(rides, bikes) { bikes?.let { b -> rides?.filter { b.own(it.bikeId) } } }
    // Names new, imported and joined rides by where they went; nothing to do once each has its name.
    LaunchedEffect(rides) { rides?.let { com.arunprakashg.pitwall.rides.RidePlaces.fill(context, it) } }
    val book = rememberBook(own)
    val routes = rememberRegularRoutes(every, bikes?.active)
    val trips = rememberLongTrips(own)
    var shown by rememberSaveable { mutableIntStateOf(PAGE) }
    val everyFill = rememberLast(Reads.FILLS) { PitwallDb.get(context).garage().fillUps() }
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill.orEmpty().filter { b.own(it.bikeId) } }.orEmpty() }
    // The demo's rides are in the list, marked; its kilometres are not the rider's.
    val counted = remember(rides, bikes) { rides?.let { l -> bikes?.let { b -> l.filter(b::counts) } ?: l } }
    val log = remember(rides, counted, fills) { rides?.let { Log.of(it, counted.orEmpty(), fills) } }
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
        if (rides == null || counted == null || log == null) {
            // The month card and the calendar hold their places until the rides are read.
            item(key = "loading") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { LoadingBlock(120.dp); LoadingBlock(180.dp) } }
            return@LazyColumn
        }
        item { MonthSoFar(counted) }
        item(key = "calendar") { HeatMap(counted, fills, onOpenDay) }
        if (rides.isEmpty()) {
            item {
                BasicText(
                    "No rides yet. Rides record themselves once the bike moves; the demo bike records too.",
                    Modifier.padding(top = 12.dp),
                    style = Pitwall.type.callout.copy(fontSize = 15.sp, color = c.text3),
                )
            }
            return@LazyColumn
        }
        val newest = rides.first()
        if (book != null && book.anyRides) item(key = "records") { RecordsGrid(book, onOpenRecord, onOpenLaunch, Modifier.animateItem().padding(top = 20.dp)) }
        if (!routes.isNullOrEmpty()) item(key = "routes") { RegularRoutesList(routes, { onOpenRoute(it.latest.id) }, Modifier.animateItem().padding(top = 20.dp)) }
        if (trips != null) item(key = "long-trips") { LongTripsList(trips, onOpenTrip, onMakeTrip, Modifier.animateItem().padding(top = 20.dp)) }

        // A page at a time: the next comes in as the end of the list scrolls into view.
        val entries = log.entries.take(shown)

        // Weeks run Monday to Sunday; a divider marks each earlier month.
        val thisMonth = monthKey(System.currentTimeMillis())
        val weeks = entries.groupBy { it.week }
        var month = thisMonth
        val thisWeek = weekStart(System.currentTimeMillis())
        weeks.forEach { (start, inWeek) ->
            val m = inWeek.first().month
            if (m != month) {
                month = m
                val name = SimpleDateFormat("MMMM", Locale.UK).format(Date(inWeek.first().atMs))
                val total = log.monthKm[m]?.let { " · ${km(it)} ${Units.distUnit}" }
                item(key = "month-$m") { MonthDivider(Modifier.animateItem(), name + total.orEmpty()) }
            }
            item(key = "week-$start-$m") {
                Row(Modifier.animateItem().fillMaxWidth().padding(top = 14.dp, bottom = 2.dp)) {
                    DataLabel(if (start == thisWeek) "THIS WEEK" else weekLabel(start))
                    Spacer(Modifier.weight(1f))
                    log.weekKm[start]?.let {
                        BasicText("${km(it)} ${Units.distUnit}", Modifier.testTag("week-total"), style = Pitwall.type.label.copy(fontSize = 12.sp, color = c.text2))
                    }
                }
            }
            items(inWeek, key = { it.key }) { e ->
                when (e) {
                    is Entry.OfRide -> Column(Modifier.animateItem()) {
                        val own = log.fillsOf[e.ride.id].orEmpty()
                        RideRow(e.ride, fresh = e.ride.id == newest.id, onClick = { onOpenRide(e.ride.id) }, fills = own, record = book?.holders?.contains(e.ride.id) == true)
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
        if (log.entries.size > shown) item(key = "more") {
            // Composed only once it nears the screen, so reaching it is what asks for the next page.
            LaunchedEffect(shown) { delay(MORE_DELAY_MS); shown += PAGE }
            MoreRides(log.entries.size - shown, Modifier.animateItem())
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    fixing?.let { f ->
        val garage = PitwallDb.get(context).garage()
        FillUpSheet(
            f, "FILL-UP · " + Clock.format("d MMM, ${Clock.hm}", f.atMs).uppercase(Locale.UK),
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
    val week: Long
    val month: Int
    class OfRide(val ride: Ride) : Entry {
        override val atMs get() = ride.startMs
        override val key: Any get() = ride.id
        override val week = weekStart(ride.startMs)
        override val month = monthKey(ride.startMs)
    }
    class Parked(val fill: FillUp) : Entry {
        override val atMs get() = fill.atMs
        override val key: Any get() = "fill-${fill.id}"
        override val week = weekStart(fill.atMs)
        override val month = monthKey(fill.atMs)
    }
}

/** The whole logbook in order, worked out once for a set of rides and fill-ups rather than each time more rows scroll in. */
private class Log(
    val entries: List<Entry>,
    /** The fill-ups drawn on a ride, by its id. */
    val fillsOf: Map<Long, List<FillUp>>,
    /** Totals of all the rides in a week or month, even ones the next page has yet to show. No entry when only the demo rode. */
    val weekKm: Map<Long, Double>,
    val monthKm: Map<Int, Double>,
) {
    companion object {
        fun of(rides: List<Ride>, counted: List<Ride>, fills: List<FillUp>): Log {
            // A fill-up made at one of a ride's stops is drawn on that ride; one made while parked has a row of its own.
            // Each goes with one ride: the one it was made in, else the one it was made just after.
            val owner = fills.associateWith { f ->
                rides.firstOrNull { r -> r.endMs.let { end -> end != null && f.atMs in r.startMs..end } } ?: rides.firstOrNull { RideMath.duringRide(it, f) }
            }
            val byRide = rides.map { Entry.OfRide(it) }
            val parked = fills.filter { owner[it] == null }.map { Entry.Parked(it) }
            val ids = counted.mapTo(HashSet()) { it.id }
            val own = byRide.filter { it.ride.id in ids }
            return Log(
                (byRide + parked).sortedByDescending { it.atMs },
                owner.entries.filter { it.value != null }.groupBy({ it.value!!.id }, { it.key }),
                own.groupBy { it.week }.mapValues { (_, l) -> l.sumOf { it.ride.distanceKm } },
                own.groupBy { it.month }.mapValues { (_, l) -> l.sumOf { it.ride.distanceKm } },
            )
        }
    }
}

/** A fill-up made while parked, between rides: slimmer than a ride, and opens the fill-up to correct it. */
@Composable
internal fun FillRow(f: FillUp, onClick: () -> Unit) {
    val c = Pitwall.colors
    val paid = CostText.of(f)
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
            BasicText("Fill-up · ${Clock.format("EEE d MMM, ${Clock.hm}", f.atMs)}", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1), maxLines = if (largeText()) 3 else 1)
            BasicText(fillWords(f), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = if (largeText()) 3 else 1)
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

private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

private fun weekStart(ms: Long): Long =
    day(ms).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

private fun monthKey(ms: Long) = day(ms).let { it.year * 12 + it.monthValue }

private fun weekLabel(start: Long): String {
    val end = start + 6 * DAY
    val sameMonth = monthKey(start) == monthKey(end)
    val a = SimpleDateFormat(if (sameMonth) "d" else "d MMM", Locale.UK).format(Date(start))
    return "$a – ${SimpleDateFormat("d MMM", Locale.UK).format(Date(end))}"
}

private fun monthStart(ms: Long, back: Int = 0) = Calendar.getInstance().apply {
    timeInMillis = dayStart(ms); set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, -back)
}.timeInMillis

/** "October so far": the month's distance and how it compares with last month. What it cost is on Fuel. */
@Composable
private fun MonthSoFar(rides: List<Ride>) {
    val c = Pitwall.colors
    val now = System.currentTimeMillis()
    val start = monthStart(now)
    val month = rides.filter { it.startMs >= start }
    val last = rides.filter { it.startMs in monthStart(now, 1) until start }
    val dist = month.sumOf { it.distanceKm }
    val lastDist = last.sumOf { it.distanceKm }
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
                    if (dist >= lastDist) "already more than all of $lastName" else "${km(lastDist - dist)}\u00A0${Units.distUnit} behind $lastName",
                    Modifier.testTag("month-change"),
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                )
            }
        }
    }
}

/** The day a moment belongs to, as days since 1970. */
internal fun epochDay(ms: Long): Long = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

/**
 * A month by day: brighter for more kilometres, a drop on days with a fill-up, today outlined. A day opens its rides;
 * the arrows go back as far as the logbook does.
 */
@Composable
private fun HeatMap(rides: List<Ride>, fills: List<FillUp>, onOpenDay: (Long) -> Unit) {
    val c = Pitwall.colors
    val today = LocalDate.now()
    var back by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.from(today).minusMonths(back.toLong())
    val gridStart = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val weeks = (ChronoUnit.DAYS.between(gridStart, month.atEndOfMonth()) / 7 + 1).toInt()
    val perDay = remember(rides) { rides.groupBy { epochDay(it.startMs) }.mapValues { (_, v) -> v.sumOf { it.distanceKm } } }
    val fillDays = remember(fills) { fills.map { epochDay(it.atMs) }.toSet() }
    val oldest = remember(perDay, fillDays) { (perDay.keys + fillDays).minOrNull()?.let { YearMonth.from(LocalDate.ofEpochDay(it)) } }
    val inMonth = perDay.filterKeys { YearMonth.from(LocalDate.ofEpochDay(it)) == month }
    val max = inMonth.values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val shades = listOf(c.accent.copy(alpha = 0.32f), c.accent.copy(alpha = 0.5f), c.accent.copy(alpha = 0.72f), c.accent)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).testTag("heat-map")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText(
                    month.format(DateTimeFormatter.ofPattern(if (month.year == today.year) "MMMM" else "MMMM yyyy", Locale.UK)),
                    Modifier.testTag("calendar-month"), style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1),
                )
                // This month's distance is right above; an earlier one's is only here.
                if (back > 0) BasicText("${km(inMonth.values.sum())} ${Units.distUnit}", Modifier.testTag("calendar-total"), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
            }
            Step(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier month", "calendar-earlier", (back + 1L).takeIf { oldest != null && oldest < month }) { back = it.toInt() }
            Spacer(Modifier.width(8.dp))
            Step(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Later month", "calendar-later", (back - 1L).takeIf { back > 0 }) { back = it.toInt() }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { DataLabel(d) }
            }
        }
        Spacer(Modifier.height(6.dp))
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 0 until 7) {
                    val date = gridStart.plusDays(w * 7L + d)
                    val day = date.toEpochDay()
                    val here = YearMonth.from(date) == month
                    val dist = perDay[day] ?: 0.0
                    val level = if (dist <= 0) -1 else ((dist / max) * 4).toInt().coerceIn(0, 3)
                    val future = date > today
                    val num = date.dayOfMonth
                    val filled = day in fillDays
                    Box(
                        Modifier.weight(1f).aspectRatio(1.1f).clip(RoundedCornerShape(8.dp))
                            .background(if (!here || (future && level < 0)) Color.Transparent else if (level >= 0) shades[level] else c.bg1)
                            .let { if (here && future) it.border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(8.dp)) else it }
                            .let { if (date == today) it.border(2.dp, c.text1, RoundedCornerShape(8.dp)) else it }
                            .let {
                                if (!here || future) it
                                else it.clickable(role = Role.Button, onClickLabel = "Open the day") { onOpenDay(day) }.clearAndSetSemantics {
                                    contentDescription = "$num: " + (if (dist > 0) "${km(dist)} ${Units.distUnit}" else "no rides") + if (filled) ", fill-up" else ""
                                    role = Role.Button
                                    onClick("Open the day") { onOpenDay(day); true }
                                    testTag = "calendar-day-$num"
                                }
                            }
                            .padding(5.dp),
                    ) {
                        BasicText(
                            "$num",
                            style = Pitwall.type.label.copy(
                                fontSize = 11.sp,
                                color = when { !here -> c.text4; level >= 2 -> c.onAccent; level >= 0 -> c.text1; else -> c.text3 },
                            ),
                        )
                        if (here && filled) Drop(Modifier.align(Alignment.BottomEnd).size(7.dp, 9.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DataLabel("LESS")
            shades.forEach { Spacer(Modifier.width(4.dp)); Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(it)) }
            Spacer(Modifier.width(6.dp))
            DataLabel("MORE ${Units.distUnit.uppercase(Locale.US)}")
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
                r.maxSpeedKmh.toString(), RideMath.averageKmh(r).toString(), r.brakeCount.toString(), r.fuelUsedPct?.toString() ?: "", r.origin,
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
