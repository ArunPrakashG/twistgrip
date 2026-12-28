package com.arunprakashg.pitwall.ui.logbook

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.rides.DayTrack
import com.arunprakashg.pitwall.rides.LongTrips
import com.arunprakashg.pitwall.rides.TripDay
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.fuel.FillUpSheet
import com.arunprakashg.pitwall.ui.longtrip.Tile
import com.arunprakashg.pitwall.ui.longtrip.TripMap
import com.arunprakashg.pitwall.ui.longtrip.hoursMinutes
import com.arunprakashg.pitwall.ui.longtrip.rides
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One day from the logbook's calendar: what its rides add up to, where they went, and the rides and fill-ups in the
 * order they happened. The arrows step to the days before and after that have something on them.
 */
@Composable
fun LogDayScreen(openedOn: Long, onBack: () -> Unit, onOpenRide: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val scope = rememberCoroutineScope()
    val everyRide = rememberLast(Reads.RIDES) { db.rides().finished() }
    val everyFill = rememberLast(Reads.FILLS) { db.garage().fillUps() }
    val bikes = rememberBikeScope()
    val price = rememberFuelPrice()
    var day by rememberSaveable { mutableLongStateOf(openedOn) }
    var fixing by remember { mutableStateOf<FillUp?>(null) }

    val own = remember(everyRide, bikes) { bikes?.let { b -> everyRide?.filter { b.own(it.bikeId) } } }
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill?.filter { b.own(it.bikeId) } } }
    val busy = remember(own, fills) { (own.orEmpty().map { epochDay(it.startMs) } + fills.orEmpty().map { epochDay(it.atMs) }).toSortedSet() }
    val date = LocalDate.ofEpochDay(day)
    val here = remember(own, day) { own?.filter { epochDay(it.startMs) == day }?.sortedBy { it.startMs } }
    val filled = remember(fills, day) { fills.orEmpty().filter { epochDay(it.atMs) == day } }

    DetailScaffold(
        date.format(DateTimeFormatter.ofPattern("EEE d MMMM", Locale.UK)), "log-day", onBack, modifier,
        subtitle = listOfNotNull(
            date.year.toString().takeIf { date.year != LocalDate.now().year },
            here?.let { if (it.isEmpty()) "No rides" else rides(it.size) },
        ).joinToString(" · ").ifEmpty { null },
        trailing = {
            Step(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Earlier day with rides", "log-day-earlier", busy.headSet(day).lastOrNull()) { day = it }
            Spacer(Modifier.width(8.dp))
            Step(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Later day with rides", "log-day-later", busy.tailSet(day + 1).firstOrNull()) { day = it }
        },
    ) {
        if (here == null || bikes == null) { LoadingBlock(210.dp); return@DetailScaffold }
        // The demo's rides are listed, marked; its kilometres are not the rider's.
        val counted = remember(here, bikes) { here.filter(bikes::counts) }
        if (counted.isNotEmpty()) {
            val track by produceState<DayTrack?>(null, counted) {
                value = null
                value = withContext(Dispatchers.IO) { LongTrips.track(db.rides(), TripDay(day, counted)) }
            }
            val fuel = remember(counted, own, fills, price) {
                LongTrips.fuel(counted, fills.orEmpty(), FuelCost.longRunKmpl(own.orEmpty().filter(bikes::counts), fills.orEmpty()), price)
            }
            val lines = track?.lines
            when {
                lines == null -> LoadingBlock(210.dp)
                lines.isNotEmpty() -> TripMap(listOf(lines to Pitwall.colors.accent), "Where you rode that day", "log-day-map")
            }
            if (lines == null || lines.isNotEmpty()) Spacer(Modifier.height(10.dp))
            Totals(counted, fuel?.litres, fuel?.rs)
            val notes = listOfNotNull(
                fuel?.let { "Fuel: ${it.basis.replaceFirstChar(Char::lowercase)}." },
                track?.longestS?.let { "Longest without a break ${hoursMinutes(it)}." },
            )
            if (notes.isNotEmpty()) BasicText(notes.joinToString(" "), Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp).testTag("log-day-notes"), style = rowSub().copy(lineHeight = 17.sp))
        }
        if (here.isEmpty() && filled.isEmpty()) {
            BasicText("Nothing was recorded on this day.", Modifier.padding(horizontal = 4.dp).testTag("log-day-empty"), style = rowSub().copy(fontSize = 14.sp, lineHeight = 20.sp))
        } else {
            SectionHeader(if (here.isEmpty()) "FILL-UPS" else "RIDES")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (here.map { it.startMs to it } + filled.map { it.atMs to it }).sortedBy { it.first }.forEach { (_, e) ->
                    if (e is Ride) RideRow(e, fresh = false, onClick = { onOpenRide(e.id) }, fills = filled.filter { RideMath.duringRide(e, it) })
                    if (e is FillUp) FillRow(e) { fixing = e }
                }
            }
        }
    }
    fixing?.let { f ->
        FillUpSheet(
            f, "FILL-UP · " + Clock.format("d MMM, ${Clock.hm}", f.atMs).uppercase(Locale.UK),
            onDismiss = { fixing = null },
            onSave = { scope.launch(Dispatchers.IO) { db.garage().update(it) }; fixing = null },
            onRemove = { scope.launch(Dispatchers.IO) { db.garage().deleteFillUp(it.id) }; fixing = null },
        )
    }
}

/** What the day's rides add up to. */
@Composable
private fun Totals(rides: List<Ride>, litres: Double?, rs: Double?) {
    val km = rides.sumOf { it.distanceKm }
    val seconds = rides.sumOf { it.durationS }
    val kmpl = EconomyText.ofRides(rides)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("DISTANCE", km(km), Units.distUnit, "log-day-distance", Modifier.weight(1f))
            Tile("RIDING TIME", hoursMinutes(seconds), null, "log-day-time", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("AVERAGE", if (seconds > 0) "${Units.speed(Math.round(km * 3600 / seconds).toInt())}" else "--", if (seconds > 0) Units.speedUnit else null, "log-day-average", Modifier.weight(1f))
            Tile("MILEAGE", kmpl?.let { EconomyText.value(it) } ?: "--", if (kmpl != null) EconomyText.unit else null, "log-day-mileage", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("FUEL", litres?.let { "%.1f".format(Locale.US, it) } ?: "--", if (litres != null) "L" else null, "log-day-fuel", Modifier.weight(1f))
            Tile("FUEL COST", rs?.let(CostText::rs) ?: "--", null, "log-day-cost", Modifier.weight(1f))
        }
    }
}

/** A round arrow to another day or month; dim and dead when there is none that way. */
@Composable
internal fun Step(icon: ImageVector, label: String, tag: String, to: Long?, onStep: (Long) -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(Touch.standard).clip(CircleShape).background(c.bg2)
            .clickable(enabled = to != null, onClickLabel = label) { to?.let(onStep) }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = if (to != null) c.text1 else c.text4, modifier = Modifier.size(24.dp)) }
}
