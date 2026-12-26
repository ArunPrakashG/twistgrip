package com.arunprakashg.pitwall.ui.trips

import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.routes.PlannedRide
import androidx.compose.material.icons.outlined.Route
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.MetricTile
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.designsystem.component.Tone
import com.arunprakashg.pitwall.rides.AutoTrip
import com.arunprakashg.pitwall.rides.AutoTrips
import com.arunprakashg.pitwall.rides.RidePlaces
import com.arunprakashg.pitwall.rides.TripRow
import com.arunprakashg.pitwall.rides.TripStop
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import com.arunprakashg.pitwall.ui.fuel.fillWords
import com.arunprakashg.pitwall.ui.logbook.km
import com.arunprakashg.pitwall.ui.logbook.placeTitle
import com.arunprakashg.pitwall.ui.logbook.rideTitleAt
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Every finished ride grouped into trips, newest first; null while loading. */
@Composable
private fun rememberTrips(): List<AutoTrip>? {
    val context = LocalContext.current
    val every = rememberLast(Reads.RIDES) { PitwallDb.get(context).rides().finished() }
    val everyFill = rememberLast(Reads.FILLS) { PitwallDb.get(context).garage().fillUps() }.orEmpty()
    val bikes = rememberBikeScope()
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter { b.own(it.bikeId) } } }
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill.filter { b.own(it.bikeId) } }.orEmpty() }
    LaunchedEffect(every) {
        every?.let {
            AutoTrips.prune(context, it)
            RidePlaces.fill(context, it)   // single-ride trips take the ride's own name
        }
    }
    AutoTrips.load(context)
    val cuts = AutoTrips.endsByHand
    val names = AutoTrips.names
    // The trips last built from these same rides show at once while they are built again.
    val key = rides?.map { it.id to it.endMs }
    val trips by produceState(lastTrips?.takeIf { it.first == key }?.second, rides, fills, cuts, names) {
        val list = rides ?: return@produceState
        val ends = AutoTrips.ends(context, list)
        value = AutoTrips.build(list, ends, fills, cuts, names).also { lastTrips = key to it }
    }
    return trips
}

/** The trips last built, with the rides they came from. */
@Volatile private var lastTrips: Pair<List<Pair<Long, Long?>>?, List<AutoTrip>>? = null

internal fun forgetLastTrips() { lastTrips = null }

/** "48 min", "2 h 54", "1 h 09": the short form the trip screens use. */
internal fun duration(s: Long): String {
    val m = (s + 30) / 60
    return when {
        m < 60 -> "$m min"
        m % 60 == 0L -> "${m / 60} h"
        else -> "${m / 60} h %02d".format(Locale.US, m % 60)
    }
}

private fun hm(ms: Long) = Clock.time(ms)
private fun day(ms: Long) = SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(ms))
private fun sameDay(a: Long, b: Long): Boolean {
    val x = Calendar.getInstance().apply { timeInMillis = a }; val y = Calendar.getInstance().apply { timeInMillis = b }
    return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
}

/** "Mon 17 Aug · 05:40 to 09:21", or "… 23:10 to Tue 01:05" past midnight. */
private fun span(t: AutoTrip): String =
    "${day(t.startMs)} · ${hm(t.startMs)} to " + (if (sameDay(t.startMs, t.endMs)) "" else SimpleDateFormat("EEE ", Locale.UK).format(Date(t.endMs))) + hm(t.endMs)

/** "Mon 7 to Fri 11 Dec", or "Mon 30 Nov to Fri 4 Dec" across a month. */
private fun foldSpan(f: TripRow.Folded): String {
    val a = Calendar.getInstance().apply { timeInMillis = f.startMs }; val b = Calendar.getInstance().apply { timeInMillis = f.endMs }
    val head = if (a.get(Calendar.MONTH) == b.get(Calendar.MONTH)) "EEE d" else "EEE d MMM"
    return "${SimpleDateFormat(head, Locale.UK).format(a.time)} to ${day(f.endMs)}"
}

internal fun tripTitle(t: AutoTrip): String = AutoTrips.title(t, { placeTitle(it) }, { rideTitleAt(it) })

/**
 * Trips worked out from the rides: from one place the rider stayed 2 hours or more to the next. Runs of short
 * trips fold into one row. The trip meters the rider runs by hand sit at the bottom.
 */
@Composable
fun AutoTripsScreen(onBack: () -> Unit, onOpenTrip: (String) -> Unit, onOpenMeters: () -> Unit, onOpenPlanned: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val following by PlannedRide.following.collectAsState()
    val trips = rememberTrips()
    val rows = remember(trips) { trips?.let { AutoTrips.rows(it) } }
    val context = LocalContext.current
    val everyRide = rememberLast(Reads.RIDES) { PitwallDb.get(context).rides().finished() }
    val bikes = rememberBikeScope()
    val demoOnly = remember(everyRide, bikes) {
        everyRide.orEmpty().filter { bikes?.own(it.bikeId) == true }.let { r -> r.isNotEmpty() && r.all { it.origin == RideOrigin.DEMO } }
    }
    var open by rememberSaveable { mutableStateOf(listOf<String>()) }   // folded rows the rider opened, by newest trip key
    var about by rememberSaveable { mutableStateOf(false) }   // what a trip is, behind the ⓘ

    LazyColumn(
        modifier.fillMaxSize().background(c.bg0).testTag("auto-trips"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp + LocalBarClearance.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1) }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("Trips", Modifier.weight(1f).semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).toggleable(about, role = Role.Button, onValueChange = { about = it }).testTag("trips-info"),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Info, contentDescription = "About trips", tint = if (about) c.accent else c.text2, modifier = Modifier.size(20.dp)) }
                }
                if (about) {
                    Spacer(Modifier.height(4.dp))
                    BasicText(
                        "Worked out from where you stop. A trip runs from one place you stayed 2 hours or more to the next, so fuel and tea stops stay inside it.",
                        Modifier.testTag("trips-about"),
                        style = Pitwall.type.callout.copy(color = c.text2),
                    )
                }
            }
        }
        item(key = "planned") {
            GroupCard {
                NavRow(
                    "Planned route", following?.let { "Following ${it.route.name}" } ?: "Follow a GPX file you made elsewhere",
                    Icons.Outlined.Route, "open-planned-route", onOpenPlanned, first = true, trailing = if (following != null) "ON" else null,
                )
            }
        }
        if (rows == null) item(key = "loading") { LoadingBlock(96.dp) }
        if (rows != null && rows.isEmpty()) {
            item {
                BasicText(
                    // Demo rides are saved but never make trips, so don't promise trips "once rides are saved" then.
                    if (demoOnly) "Demo rides don't make trips. Your trips start with your first real ride."
                    else "No trips yet. They show up here once rides are saved.",
                    Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    style = Pitwall.type.callout.copy(fontSize = 15.sp, color = c.text3),
                )
            }
        }
        var month = ""
        rows.orEmpty().forEach { row ->
            val m = SimpleDateFormat("MMMM yyyy", Locale.UK).format(Date(row.startMs))
            if (m != month) {
                month = m
                val thisYear = Calendar.getInstance().get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = row.startMs }.get(Calendar.YEAR)
                item(key = "month-$m") {
                    DataLabel(if (thisYear) m.substringBefore(' ') else m, Modifier.padding(start = 8.dp, top = 14.dp, bottom = 2.dp))
                }
            }
            when (row) {
                is TripRow.One -> item(key = row.trip.key) { TripCard(row.trip) { onOpenTrip(row.trip.key) } }
                is TripRow.Folded -> {
                    val key = row.trips.first().key
                    item(key = "fold-$key") {
                        FoldedCard(row, key in open) { open = if (key in open) open - key else open + key }
                    }
                    if (key in open) items(row.trips, key = { it.key }) { t -> TripCard(t, dim = true) { onOpenTrip(t.key) } }
                }
            }
        }
        if (rows != null) item(key = "meters") {
            Column {
                DataLabel("Trip meters you run", Modifier.padding(start = 8.dp, top = 22.dp, bottom = 10.dp))
                Row(
                    Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).clickable(onClickLabel = "Open trip meters", onClick = onOpenMeters)
                        .padding(horizontal = 14.dp, vertical = 14.dp).testTag("trip-meters"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText("Trip meters", style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1))
                        BasicText("Start, pause and reset by hand, as now", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
                    }
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text2)
                }
                BasicText(
                    "Place names come from a list kept on your phone. Nothing is looked up online.",
                    Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
                )
            }
        }
    }
}

@Composable
private fun TripCard(t: AutoTrip, dim: Boolean = false, onClick: () -> Unit) {
    val c = Pitwall.colors
    val title = tripTitle(t)
    val sub = AutoTrips.summary(t, ::duration)
    Row(
        Modifier.fillMaxWidth().clip(Shapes.card).background(if (dim) c.bg1.copy(alpha = 0.6f) else c.bg1)
            .clickable(onClickLabel = "Open this trip", onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)
            .semantics(mergeDescendants = true) {}.testTag("trip-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            DataLabel(span(t))
            Spacer(Modifier.height(4.dp))
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, lineHeight = 21.sp, color = c.text1))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 17.sp, color = c.text3))
        }
        Spacer(Modifier.width(12.dp))
        Km(t.km, c.text1)
    }
}

@Composable
private fun FoldedCard(f: TripRow.Folded, open: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val towns = f.towns.take(2)
    val title = if (towns.isEmpty()) "Short rides" else "Around ${AutoTrips.and(towns)}"
    Row(
        Modifier.fillMaxWidth().clip(Shapes.card)
            .dashedBorder(c.bg4, 16.dp)
            .clickable(onClickLabel = if (open) "Fold these trips" else "Show these trips", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {}.testTag("trip-fold"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            DataLabel(foldSpan(f))
            Spacer(Modifier.height(4.dp))
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, lineHeight = 21.sp, color = c.text2))
            BasicText("${f.rides} short rides, folded together", style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 17.sp, color = c.text3))
        }
        Spacer(Modifier.width(12.dp))
        Km(f.km, c.text2)
    }
}

@Composable
private fun Km(v: Double, color: Color) {
    Row(verticalAlignment = Alignment.Bottom) {
        BasicText(km(v), style = Pitwall.type.bodyStrong.copy(fontSize = 19.sp, color = color))
        BasicText(" ${Units.distUnit.uppercase(Locale.UK)}", Modifier.padding(bottom = 2.dp), style = Pitwall.type.label.copy(fontSize = 11.sp, color = Pitwall.colors.text3))
    }
}

private fun Modifier.dashedBorder(color: Color, radius: androidx.compose.ui.unit.Dp) = drawBehind {
    val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    val r = radius.toPx()
    drawRoundRect(color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r), style = stroke)
}

/**
 * One trip: what it added up to, then its rides in order with the stops between them. A stop can end the trip
 * there; the trip after one ended by hand can join back. Rides open in the Logbook.
 */
@Composable
fun TripDetailScreen(key: String, onBack: () -> Unit, onOpenRide: (Long) -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val trips = rememberTrips()
    val t = trips?.firstOrNull { it.key == key }
    val before = trips?.let { list -> list.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.let { list.getOrNull(it + 1) } }
    val after = trips?.let { list -> list.indexOfFirst { it.key == key }.takeIf { it > 0 }?.let { list[it - 1] } }
    var renaming by remember { mutableStateOf(false) }

    Column(
        modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).testTag("trip-detail"),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1) }
        }
        if (trips != null && t == null) {
            // The trip's first ride was deleted or joined into another, so the trip is no more.
            BasicText("This trip is no longer there. Its rides may have been deleted or joined.", Modifier.padding(8.dp), style = Pitwall.type.callout.copy(color = c.text2))
            return@Column
        }
        if (t == null) return@Column
        val title = tripTitle(t)
        Column(Modifier.padding(horizontal = 4.dp)) {
            Spacer(Modifier.height(8.dp))
            DataLabel(span(t))
            Spacer(Modifier.height(6.dp))
            BasicText(title, Modifier.semantics { heading() }.testTag("trip-title"), style = Pitwall.type.heading.copy(color = c.text1))
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Distance", km(t.km), Modifier.weight(1f), unit = Units.distUnit.uppercase(Locale.UK))
            MetricTile("Riding", duration(t.ridingS), Modifier.weight(1f))
            MetricTile("Stopped", duration(t.stoppedS), Modifier.weight(1f), tone = if (t.stoppedS > 0) Tone.Warn else Tone.Normal)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("Top speed", "${Units.speed(t.topKmh)}", Modifier.weight(1f), unit = Units.speedUnit.uppercase(Locale.UK))
            MetricTile("Fuel used", t.fuelPct?.toString() ?: "–", Modifier.weight(1f), unit = if (t.fuelPct != null) "% TANK" else null)
            MetricTile("Spent", t.spent?.let { CostText.rs(it) } ?: "–", Modifier.weight(1f))
        }
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            DataLabel("The trip")
            Spacer(Modifier.weight(1f))
            DataLabel(
                listOfNotNull(
                    if (t.rides.size == 1) "1 ride" else "${t.rides.size} rides",
                    t.stops.size.takeIf { it > 0 }?.let { if (it == 1) "1 stop" else "$it stops" },
                    t.fills.size.takeIf { it > 0 }?.let { "$it fuel" },
                ).joinToString(" · "),
                Modifier.testTag("trip-counts"),
                color = c.text2,
            )
        }
        Spacer(Modifier.height(12.dp))
        Timeline(t, after?.startMs, onOpenRide) { next -> AutoTrips.endBefore(context, next) }
        Spacer(Modifier.height(20.dp))
        BasicText(
            "Tap a ride to open it in the Logbook. Trips only group rides; editing or deleting a ride happens there.",
            Modifier.padding(horizontal = 4.dp),
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
        )
        if (t.endedByHand && before != null) {
            Spacer(Modifier.height(12.dp))
            BasicText(
                "Join to the trip before",
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Join this trip to the one before") { AutoTrips.joinBack(context, t.rides.first()); onBack() }
                    .padding(horizontal = 4.dp, vertical = 12.dp).testTag("trip-join-back"),
                style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text1, textDecoration = TextDecoration.Underline),
            )
        }
        Spacer(Modifier.height(16.dp))
        if (renaming) {
            RenameBox(t.givenName ?: title, onCancel = { renaming = false }) { name ->
                AutoTrips.rename(context, t.key, name)
                renaming = false
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Rename", onClick = { renaming = true }, Modifier.weight(1f).testTag("trip-rename"), style = PillStyle.Secondary)
                PillButton("Share", onClick = {
                    val text = "$title\n${span(t)}\n${km(t.km)} ${Units.distUnit} · ${duration(t.ridingS)} riding · ${AutoTrips.summary(t, ::duration)}"
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    context.startActivity(Intent.createChooser(send, "Share the trip"))
                }, Modifier.weight(1f).testTag("trip-share"), style = PillStyle.Secondary)
            }
        }
        Spacer(Modifier.height(32.dp + LocalBarClearance.current))
    }
}

@Composable
private fun RenameBox(start: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    val c = Pitwall.colors
    var text by remember { mutableStateOf(start) }
    Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(14.dp)) {
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(60) },
            singleLine = true,
            textStyle = Pitwall.type.body.copy(fontSize = 17.sp, color = c.text1),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2).testTag("trip-name"),
            decorationBox = { inner -> Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { inner() } },
        )
        Spacer(Modifier.height(6.dp))
        BasicText("Leave it empty to go back to the name from its places.", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Cancel", onClick = onCancel, Modifier.weight(1f), style = PillStyle.Secondary)
            PillButton("Save", onClick = { onSave(text) }, Modifier.weight(1f).testTag("trip-name-save"))
        }
    }
}

private val RAIL = 28.dp

/** Start, then each ride and the stop after it, then where the trip ended. */
@Composable
private fun Timeline(t: AutoTrip, nextStartMs: Long?, onOpenRide: (Long) -> Unit, onEndBefore: (Ride) -> Unit) {
    val c = Pitwall.colors
    Column(Modifier.testTag("trip-timeline")) {
        Pin(t.from?.name ?: "Set off", "Left at ${hm(t.startMs)}", start = true)
        t.rides.forEachIndexed { i, r ->
            RideCard(r, t.rideFills[r.id].orEmpty(), onOpenRide)
            t.stops.getOrNull(i)?.let { StopRow(it, onEndBefore) }
        }
        val stayed = when {
            nextStartMs == null -> ""
            sameDay(t.endMs, nextStartMs) -> ", stayed ${duration((nextStartMs - t.endMs) / 1000)}"
            else -> ", stayed the day"
        }
        Pin(t.to?.name ?: "Arrived", "Arrived ${hm(t.endMs)}$stayed", start = false)
    }
}

@Composable
private fun Pin(place: String, words: String, start: Boolean) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) {
            Line(Modifier.align(Alignment.Center), top = !start, bottom = start)
            Box(
                Modifier.align(Alignment.Center).size(14.dp).clip(CircleShape)
                    .then(if (start) Modifier.background(c.bg0).border(3.dp, c.accent, CircleShape) else Modifier.background(c.accent)),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.padding(vertical = 6.dp).semantics(mergeDescendants = true) {}) {
            BasicText(place, style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1))
            BasicText(words, style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        }
    }
}

/** The rail: solid alongside rides, dotted alongside stops. [top]/[bottom] draw only that half. */
@Composable
private fun Line(modifier: Modifier, top: Boolean = true, bottom: Boolean = true, dotted: Boolean = false) {
    val color = Pitwall.colors.bg4
    Canvas(modifier.width(2.dp).fillMaxHeight()) {
        val from = if (top) 0f else size.height / 2
        val to = if (bottom) size.height else size.height / 2
        drawLine(
            color, Offset(size.width / 2, from), Offset(size.width / 2, to), strokeWidth = 2.dp.toPx(),
            pathEffect = if (dotted) PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())) else null,
        )
    }
}

@Composable
private fun RideCard(r: Ride, fills: List<FillUp>, onOpenRide: (Long) -> Unit) {
    val c = Pitwall.colors
    val end = r.endMs ?: r.startMs
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) { Line(Modifier.align(Alignment.Center)) }
        Spacer(Modifier.width(12.dp))
        Column(
            Modifier.weight(1f).padding(vertical = 4.dp).clip(Shapes.card).background(c.bg1)
                .clickable(onClickLabel = "Open the ride") { onOpenRide(r.id) }
                .padding(horizontal = 14.dp, vertical = 12.dp).testTag("trip-ride"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = "Ride, ${hm(r.startMs)} to ${hm(end)}, ${km(r.distanceKm)} ${Units.distUnit}"
                },
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText("${hm(r.startMs)} to ${hm(end)}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    BasicText(
                        "${duration(r.durationS.toLong())} riding · top ${Units.speed(r.maxSpeedKmh)} ${Units.speedUnit}",
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                    )
                }
                Km(r.distanceKm, c.text1)
            }
            fills.forEach { f ->
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.bg2))
                Spacer(Modifier.height(10.dp))
                FuelLine(f)
            }
        }
    }
}

@Composable
private fun FuelLine(f: FillUp) {
    val c = Pitwall.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Icon(Icons.Outlined.LocalGasStation, contentDescription = null, tint = c.accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        BasicText("Fuel at ${hm(f.atMs)} · ${fillWords(f)}", Modifier.weight(1f), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
        CostText.of(f)?.let {
            Spacer(Modifier.width(8.dp))
            BasicText(it, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
        }
    }
}

/** A stop between rides; the trip can end here, asking first. */
@Composable
private fun StopRow(s: TripStop, onEndBefore: (Ride) -> Unit) {
    val c = Pitwall.colors
    var asking by remember(s.toMs) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(Modifier.width(RAIL).fillMaxHeight()) { Line(Modifier.align(Alignment.Center), dotted = true) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp).testTag("trip-stop")) {
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    BasicText(s.place ?: "Stop", style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1))
                    BasicText("Stopped ${duration(s.seconds)}", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
                }
                if (!asking) {
                    BasicText(
                        "End the trip here",
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "End the trip at this stop") { asking = true }
                            .padding(horizontal = 4.dp, vertical = 12.dp).testTag("trip-end-here"),
                        style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text1, textDecoration = TextDecoration.Underline),
                    )
                }
            }
            s.fill?.let { f ->
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth().clip(Shapes.card).border(1.dp, c.bg3, Shapes.card).padding(horizontal = 14.dp, vertical = 10.dp)) { FuelLine(f) }
            }
            if (asking) {
                Spacer(Modifier.height(6.dp))
                Column(Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(14.dp).testTag("trip-end-ask")) {
                    BasicText(
                        "Start a new trip from the next ride? The rides stay as they are.",
                        style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Keep as one", onClick = { asking = false }, Modifier.weight(1f), style = PillStyle.Secondary)
                        PillButton("End here", onClick = { asking = false; onEndBefore(s.after) }, Modifier.weight(1f).testTag("trip-end-confirm"))
                    }
                }
            }
        }
    }
}
