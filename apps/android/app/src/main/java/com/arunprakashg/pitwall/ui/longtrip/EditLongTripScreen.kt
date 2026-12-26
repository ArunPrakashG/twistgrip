package com.arunprakashg.pitwall.ui.longtrip

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.rides.LongTrip
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.rides.LongTrips
import com.arunprakashg.pitwall.rides.day
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.costs.DayField
import com.arunprakashg.pitwall.ui.costs.TypedField
import com.arunprakashg.pitwall.ui.documents.DateDialog
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A trip's name, its first and last day, and which days in between are part of it. [id] 0 makes a new one. */
@Composable
fun EditLongTripScreen(id: Long, onBack: () -> Unit, onSaved: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val scope = rememberCoroutineScope()
    val bikes = rememberBikeScope()
    val every = rememberLast(Reads.RIDES) { db.rides().finished() }
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter(b::counts) } }
    val trips by remember { db.longTrips().all() }.collectAsState(initial = null)
    val today = DocumentReminders.today()

    var name by rememberSaveable { mutableStateOf("") }
    var first by rememberSaveable { mutableStateOf(0L) }   // days since 1970; 0 until known
    var last by rememberSaveable { mutableStateOf(0L) }
    var out by rememberSaveable { mutableStateOf("") }
    var picking by rememberSaveable { mutableStateOf<Boolean?>(null) }   // true picks the first day, false the last
    LaunchedEffect(trips != null, rides != null) {
        if (first != 0L || trips == null || rides == null) return@LaunchedEffect
        val t = trips?.firstOrNull { it.id == id }
        if (t != null) { name = t.name; last = t.lastDay; out = t.leftOut; first = t.firstDay; return@LaunchedEffect }
        // Starts at the last days ridden, which is what a trip just finished looks like.
        last = rides.firstOrNull()?.day ?: today.toEpochDay()
        first = last - 1
    }
    val left = out.split(',').mapNotNull { it.toLongOrNull() }.toSet()

    DetailScaffold(if (id == 0L) "Make a trip" else "Change the trip", "long-trip-edit-page", onBack, modifier) {
        if (first == 0L || rides == null) { LoadingBlock(220.dp); return@DetailScaffold }
        val days = remember(rides, first, last) { LongTrips.days(rides, first, last) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TypedField("NAME", name, { name = it.take(40) }, LongTrips.span(first, last, year = false), "Name of the trip", "long-trip-name", KeyboardType.Text)
            DayField("FIRST DAY", LocalDate.ofEpochDay(first), "long-trip-first", format = ::named) { picking = true }
            DayField("LAST DAY", LocalDate.ofEpochDay(last), "long-trip-last", format = ::named) { picking = false }
        }
        SectionHeader("RIDES ON THOSE DAYS")
        GroupCard {
            if (days.isEmpty()) BasicText("No rides on those days", Modifier.padding(vertical = 18.dp).testTag("long-trip-none"), style = rowSub())
            days.forEachIndexed { i, d ->
                SwitchRow(d.date.format(SHORT), "${rides(d.rides.size)} · ${km(d.km)}", d.day !in left, "long-trip-use-$i", first = i == 0) { use ->
                    out = (if (use) left - d.day else left + d.day).sorted().joinToString(",")
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        PillButton(
            "Save", {
                val t = LongTrip(id, name.trim(), first, last, left.filter { it in first..last }.sorted().joinToString(","), trips?.firstOrNull { it.id == id }?.bikeId ?: Bikes.current(context))
                scope.launch { onSaved(if (id == 0L) db.longTrips().insert(t) else { db.longTrips().update(t); id }) }
            },
            Modifier.fillMaxWidth().testTag("long-trip-save"), enabled = days.any { it.day !in left }, minHeight = 56.dp,
        )
        Spacer(Modifier.height(14.dp))
        BasicText("The rides stay in the logbook as they are. Deleting a trip never deletes a ride.", Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp))
    }
    picking?.let { from ->
        DateDialog(LocalDate.ofEpochDay(if (from) first else last), canClear = false, onClose = { picking = null }, heading = if (from) "First day" else "Last day", latest = today) { d ->
            if (d != null) {
                // The other end moves along rather than leave a trip that ends before it starts, or never ends.
                val day = d.toEpochDay()
                if (from) { first = day; last = last.coerceIn(day, day + LongTrips.MOST_DAYS - 1) }
                else { last = day; first = first.coerceIn(day - LongTrips.MOST_DAYS + 1, day) }
            }
            picking = null
        }
    }
}

private val SHORT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)
private fun named(d: LocalDate): String = d.format(if (d.year == LocalDate.now().year) SHORT else DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.UK))
