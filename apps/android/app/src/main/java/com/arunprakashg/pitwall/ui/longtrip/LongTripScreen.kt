package com.arunprakashg.pitwall.ui.longtrip

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.Fix
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.TripCost
import com.arunprakashg.pitwall.data.rides.TripCostKind
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.rides.DayTrack
import com.arunprakashg.pitwall.rides.LongTrips
import com.arunprakashg.pitwall.rides.TripDay
import com.arunprakashg.pitwall.rides.TripFuel
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.costs.TypedField
import com.arunprakashg.pitwall.ui.logbook.rideTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos

/** Several days' rides as one story: totals, one map, the days in order, and what it all cost. */
@Composable
fun LongTripScreen(id: Long, onBack: () -> Unit, onOpenRide: (Long) -> Unit, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val scope = rememberCoroutineScope()
    val trips by remember { db.longTrips().all() }.collectAsState(initial = null)
    val costs by remember(id) { db.longTrips().costs(id) }.collectAsState(initial = null)
    val everyRide = rememberLast(Reads.RIDES) { db.rides().finished() }
    val everyFill = rememberLast(Reads.FILLS) { db.garage().fillUps() }
    val bikes = rememberBikeScope()
    val price = rememberFuelPrice()
    val t = trips?.firstOrNull { it.id == id }
    val rides = remember(everyRide, bikes) { bikes?.let { b -> everyRide?.filter(b::counts) } }
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill?.filter { b.own(it.bikeId) } } }
    val days = remember(t, rides) { if (t == null || rides == null) null else LongTrips.days(t, rides) }
    val fuel = remember(days, rides, fills, price) {
        if (days == null || fills == null) null else LongTrips.fuel(days.flatMap { it.rides }, fills, FuelCost.longRunKmpl(rides.orEmpty(), fills), price)
    }
    val tracks by produceState<Map<Long, DayTrack>?>(null, days) {
        value = days?.let { list -> withContext(Dispatchers.IO) { list.associate { it.day to LongTrips.track(db.rides(), it) } } }
    }
    var editing by remember { mutableStateOf<TripCost?>(null) }

    DetailScaffold(t?.let(LongTrips::title) ?: "Long trip", "long-trip", onBack, modifier, subtitle = t?.let { LongTrips.span(it.firstDay, it.lastDay) }) {
        if (trips != null && t == null) { BasicText("This trip isn't here any more.", Modifier.padding(4.dp), style = rowSub()); return@DetailScaffold }
        if (t == null || days == null) { LoadingBlock(220.dp); return@DetailScaffold }
        if (days.isEmpty()) {
            BasicText("There are no rides on these days now.", Modifier.padding(horizontal = 4.dp).testTag("long-trip-empty"), style = rowSub().copy(fontSize = 14.sp, lineHeight = 20.sp))
        } else {
            Story(days, tracks, fuel, onOpenRide)
        }
        Costs(costs.orEmpty(), fuel) { editing = it ?: TripCost(tripId = id, kind = TripCostKind.Stay.key, amountRs = 0.0) }
        Spacer(Modifier.height(28.dp))
        PillButton("Change its name or days", onEdit, Modifier.fillMaxWidth().testTag("long-trip-edit"), style = PillStyle.Secondary, minHeight = 56.dp)
        Spacer(Modifier.height(10.dp))
        HoldButton("Hold to delete the trip", "Keep holding", { scope.launch { db.longTrips().delete(id) }; onBack() }, Modifier.fillMaxWidth().testTag("long-trip-delete"))
        Spacer(Modifier.height(12.dp))
        BasicText("Deleting a trip never deletes a ride. Its costs go with it.", Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp))
    }
    editing?.let { e ->
        CostSheet(
            e, onDismiss = { editing = null },
            onSave = { scope.launch { if (it.id == 0L) db.longTrips().insert(it) else db.longTrips().update(it) }; editing = null },
            onDelete = { scope.launch { db.longTrips().deleteCost(it.id) }; editing = null },
        )
    }
}

/** A day's colour, on the map and in the list. Three that none of the warnings use, and the same again after that. */
@Composable
private fun dayColors(): List<Color> = Pitwall.colors.run { listOf(accent, text1, coolant) }

@Composable
private fun Story(days: List<TripDay>, tracks: Map<Long, DayTrack>?, fuel: TripFuel?, onOpenRide: (Long) -> Unit) {
    val c = Pitwall.colors
    val colors = dayColors()
    if (tracks == null) LoadingBlock(210.dp) else TripMap(days.mapIndexed { i, d -> tracks[d.day]?.lines.orEmpty() to colors[i % colors.size] })
    val lost = tracks?.values?.sumOf { it.noRoute } ?: 0
    if (lost > 0) BasicText(
        if (lost == 1) "1 ride has no route, so it's missing from the map." else "$lost rides have no route, so they're missing from the map.",
        Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp).testTag("long-trip-no-route"), style = rowSub(),
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile("DISTANCE", "%,.0f".format(Locale.US, Units.dist(days.sumOf { it.km })), Units.distUnit, "long-trip-distance", Modifier.weight(1f))
        Tile("RIDING TIME", hoursMinutes(days.sumOf { it.ridingS }), null, "long-trip-time", Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Tile("FUEL", fuel?.let { "%.1f".format(Locale.US, it.litres) } ?: "--", if (fuel != null) "L" else null, "long-trip-fuel", Modifier.weight(1f))
        Tile("FUEL COST", fuel?.let { CostText.rs(it.rs) } ?: "--", null, "long-trip-fuel-cost", Modifier.weight(1f))
    }
    SectionHeader("DAY BY DAY")
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val named = days.map { it.date.dayOfWeek }.let { it.toSet().size == it.size }
    GroupCard {
        days.forEachIndexed { i, d ->
            if (i > 0) RowDivider()
            val name = d.date.dayOfWeek.getDisplayName(if (named) TextStyle.FULL else TextStyle.SHORT, Locale.UK) + if (named) "" else " ${LongTrips.span(d.day, d.day, year = false)}"
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = if (open == d.day) "Hide its rides" else "Show its rides") { open = if (open == d.day) null else d.day }
                    .testTag("long-trip-day-$i"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(colors[i % colors.size]))
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    BasicText(name, style = rowTitle())
                    BasicText("${rides(d.rides.size)} · ${hoursMinutes(d.ridingS)} riding", style = rowSub().copy(fontSize = 13.sp, lineHeight = 20.sp))
                    tracks?.get(d.day)?.longestS?.let { BasicText("Longest without a break ${hoursMinutes(it)}", style = rowSub().copy(fontSize = 13.sp, lineHeight = 20.sp)) }
                }
                Spacer(Modifier.width(12.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText("%,.0f".format(Locale.US, Units.dist(d.km)), style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 24.sp, color = c.text1))
                    BasicText("\u00A0${Units.distUnit}", Modifier.padding(bottom = 1.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
                }
            }
            if (open == d.day) d.rides.forEach { r ->
                NavRow(rideTitle(r), "${Units.distText(r.distanceKm)} · ${hoursMinutes(r.durationS)} riding", null, "long-trip-ride", { onOpenRide(r.id) })
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    BasicText(
        "One colour a day, on the map and in the list${if (days.size > colors.size) ", and the same again after ${colors.size} days" else ""}. Tap a day for its rides.",
        Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp),
    )
}

/** Every day's rides on one drawing, with no map tiles, so nothing about the trip leaves the phone. */
@Composable
internal fun TripMap(days: List<Pair<List<List<Fix>>, Color>>, says: String = "Where the trip went, one colour a day", tag: String = "long-trip-map") {
    val c = Pitwall.colors
    val all = remember(days) { days.flatMap { it.first.flatten() } }
    Box(Modifier.fillMaxWidth().height(210.dp).clip(Shapes.card).background(c.bg1), contentAlignment = Alignment.Center) {
        if (all.isEmpty()) { BasicText("None of these rides has a route", Modifier.testTag("long-trip-no-map"), style = rowSub()); return@Box }
        val west = all.minOf { it.lon }; val north = all.maxOf { it.lat }; val south = all.minOf { it.lat }
        val kx = 111_320.0 * cos((north + south) / 2 * PI / 180)
        val w = ((all.maxOf { it.lon } - west) * kx).toFloat().coerceAtLeast(1f)
        val h = ((north - south) * 111_320.0).toFloat().coerceAtLeast(1f)
        Canvas(Modifier.fillMaxWidth().height(210.dp).testTag(tag).semantics { contentDescription = says }) {
            val pad = 24.dp.toPx()
            val scale = minOf((size.width - pad * 2) / w, (size.height - pad * 2) / h)
            val left = (size.width - w * scale) / 2; val top = (size.height - h * scale) / 2
            fun on(f: Fix) = Offset(left + ((f.lon - west) * kx).toFloat() * scale, top + ((north - f.lat) * 111_320.0).toFloat() * scale)
            val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            days.forEach { (lines, color) ->
                lines.forEach { line -> drawPath(Path().apply { line.forEachIndexed { i, f -> val o = on(f); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }, color, style = stroke) }
            }
            listOf(all.first(), all.last()).forEach { drawCircle(c.bg1, 8.dp.toPx(), on(it)); drawCircle(c.text1, 6.dp.toPx(), on(it)) }
        }
    }
}

@Composable
private fun Costs(costs: List<TripCost>, fuel: TripFuel?, onOpen: (TripCost?) -> Unit) {
    SectionHeader("COST")
    GroupCard {
        CostRow("Fuel", fuel?.basis ?: "Nothing to work it out from", fuel?.let { CostText.rs(it.rs) } ?: "--", "trip-cost-fuel", null)
        costs.forEach { e -> RowDivider(); CostRow(e.what.label, e.note, CostText.rs(e.amountRs), "trip-cost") { onOpen(e) } }
        RowDivider()
        // Without the fuel it would be less than the trip cost, so it says what it adds up.
        CostRow("Total", if (fuel == null) "Without the fuel" else null, CostText.rs((fuel?.rs ?: 0.0) + costs.sumOf { it.amountRs }), "trip-cost-total", null)
    }
    Spacer(Modifier.height(14.dp))
    PillButton("Add a cost", { onOpen(null) }, Modifier.fillMaxWidth().testTag("trip-cost-add"), minHeight = 56.dp)
    Spacer(Modifier.height(14.dp))
    BasicText(
        "Kept with the trip. Stay and food are not running costs, so they never change the bike's cost per ${if (Units.miles) "mile" else "km"}.",
        Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp),
    )
}

@Composable
private fun CostRow(title: String, sub: String?, value: String, tag: String, onOpen: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Change", onClick = onOpen) else Modifier.semantics(mergeDescendants = true) {}).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle())
            if (sub != null) BasicText(sub, style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 19.sp, lineHeight = 24.sp, color = Pitwall.colors.text1), maxLines = 1)
    }
}

@Composable
internal fun Tile(label: String, value: String, unit: String?, tag: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg0).border(1.dp, c.bg3, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}.testTag(tag)) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 26.sp, lineHeight = 30.sp, color = c.text1), maxLines = 1)
            if (unit != null) BasicText(" $unit", Modifier.padding(bottom = 3.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CostSheet(cost: TripCost, onDismiss: () -> Unit, onSave: (TripCost) -> Unit, onDelete: (TripCost) -> Unit) {
    val c = Pitwall.colors
    val saved = cost.id != 0L
    var kind by rememberSaveable(cost.id) { mutableStateOf(cost.kind) }
    var amount by rememberSaveable(cost.id) { mutableStateOf(if (cost.amountRs > 0) "%.2f".format(Locale.US, cost.amountRs).removeSuffix(".00") else "") }
    var note by rememberSaveable(cost.id) { mutableStateOf(cost.note.orEmpty()) }
    val rs = amount.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 10_000_000 }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1, contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp).testTag("trip-cost-sheet")) {
            BasicText(if (saved) "Change a cost" else "Add a cost", style = Pitwall.type.titleM.copy(fontSize = 24.sp, lineHeight = 30.sp, color = c.text1))
            Spacer(Modifier.height(14.dp))
            ChoiceChips(TripCostKind.entries, TripCostKind.entries.first { it.key == kind }, { it.label }, { "trip-cost-kind-${it.key}" }) { kind = it.key }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TypedField("AMOUNT", amount, { t -> amount = t.filter { it.isDigit() || it == '.' || it == ',' }.take(10) }, "--", "Amount in rupees", "trip-cost-amount", KeyboardType.Decimal, before = "₹\u00A0")
                TypedField("NOTE, IF YOU WANT ONE", note, { note = it.take(60) }, "2 nights", "Note", "trip-cost-note", KeyboardType.Text)
            }
            Spacer(Modifier.height(18.dp))
            PillButton(
                "Save", { onSave(cost.copy(kind = kind, amountRs = rs ?: 0.0, note = note.trim().ifEmpty { null })) },
                Modifier.fillMaxWidth().testTag("trip-cost-save"), enabled = rs != null, minHeight = 56.dp,
            )
            if (saved) {
                Spacer(Modifier.height(12.dp))
                HoldButton("Hold to delete", "Keep holding", { onDelete(cost) }, Modifier.fillMaxWidth().testTag("trip-cost-delete"))
            }
        }
    }
}
