package com.arunprakashg.pitwall.ui.longtrip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.LongTrip
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.rides.LongTrips
import com.arunprakashg.pitwall.rides.TripDay
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import java.time.LocalDate

private const val SHOWN = 3

internal class TripRow(val trip: LongTrip, val days: List<TripDay>)

/** The active bike's long trips with their days, newest first; null until read, and with no real ride there is nothing to make one of. */
@Composable
internal fun rememberLongTrips(own: List<Ride>?): List<TripRow>? {
    val context = LocalContext.current
    val bikes = rememberBikeScope()
    val every by remember { PitwallDb.get(context).longTrips().all() }.collectAsState(initial = null)
    return remember(every, bikes, own) {
        val rides = own?.filter { it.origin != RideOrigin.DEMO }?.takeIf { it.isNotEmpty() } ?: return@remember null
        bikes?.let { b -> every?.filter { b.own(it.bikeId) }?.map { TripRow(it, LongTrips.days(it, rides)) } }
    }
}

@Composable
internal fun LongTripsList(trips: List<TripRow>, onOpen: (Long) -> Unit, onMake: () -> Unit, modifier: Modifier = Modifier) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().testTag("long-trips")) {
        DataLabel("LONG TRIPS")
        Spacer(Modifier.height(8.dp))
        GroupCard {
            (if (all) trips else trips.take(SHOWN)).forEachIndexed { i, r ->
                val t = r.trip
                val sub = listOfNotNull(
                    LongTrips.span(t.firstDay, t.lastDay, year = LocalDate.ofEpochDay(t.lastDay).year != LocalDate.now().year).takeIf { t.name.isNotBlank() },
                    km(r.days.sumOf { it.km }), rides(r.days.sumOf { it.rides.size }),
                ).joinToString(" · ")
                NavRow(LongTrips.title(t), sub, null, "long-trip-$i", { onOpen(t.id) }, first = i == 0)
            }
            if (!all && trips.size > SHOWN) {
                RowDivider()
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { all = true }.testTag("long-trips-all"), contentAlignment = Alignment.Center) {
                    BasicText("Show all ${trips.size} trips", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = Pitwall.colors.text2))
                }
            }
            NavRow("Make a trip", "Put several days' rides together", null, "long-trip-make", onMake, first = trips.isEmpty())
        }
    }
}

internal fun km(v: Double) = Units.distText(kotlin.math.round(v).toInt())
internal fun rides(n: Int) = if (n == 1) "1 ride" else "$n rides"
/** "5:04", hours and minutes. */
internal fun hoursMinutes(s: Long) = (s / 60).let { m -> "%d:%02d".format(java.util.Locale.US, m / 60, m % 60) }
