package com.arunprakashg.pitwall.ui.trips

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.data.Trip
import com.arunprakashg.pitwall.data.Trips
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.FactRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.TextEntry
import java.util.Locale
import kotlin.math.roundToInt

/** Rider-made trip meters: as many as you like, each started, paused, reset or deleted on its own. */
@Composable
fun TripsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    var name by rememberSaveable { mutableStateOf("") }
    DetailScaffold(
        "Trip meters", "trips", onBack, modifier,
        subtitle = "Count as many trips as you like. Running trips all count together.",
    ) {
        Panel("NEW TRIP") {
            TextEntry(name, { name = it.take(30) }, "Name, for example Weekend ride", "trip-name")
            Spacer(Modifier.height(12.dp))
            Button("Start trip", primary = true, tag = "trip-start") {
                Trips.create(name)
                name = ""
            }
        }
        Spacer(Modifier.height(16.dp))
        if (Trips.list.isEmpty()) Note("No trips yet. Start one and it counts distance from the bike's odometer, and moving time and estimated fuel while the bike is connected.")
        Trips.list.forEach { t ->
            TripCard(t)
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TripCard(t: Trip) {
    val c = Pitwall.colors
    Panel(t.name.uppercase(Locale.UK), trailing = { Chip(if (t.running) "RUNNING" else "PAUSED", if (t.running) c.accent else c.text3) }) {
        FactRow("Distance", String.format(Locale.UK, "%.1f ${Units.distUnit}", Units.dist(t.km)))
        FactRow("Moving time", clock(t.movingMs))
        FactRow("Average speed", if (t.movingMs > 0) "${Units.speed(t.avgKmh.roundToInt())} ${Units.speedUnit}" else "--")
        FactRow("Top speed", if (t.topKmh > 0) "${Units.speed(t.topKmh)} ${Units.speedUnit}" else "--")
        FactRow("Fuel used (estimate)", if (t.litres > 0) String.format(Locale.UK, "%.2f L", t.litres) else "--")
        FactRow("Economy (estimate)", t.kmpl?.let { EconomyText.text(it) } ?: "--")
        if (t.unheardKm >= 0.1) {
            BasicText(
                String.format(Locale.UK, "%.1f ${Units.distUnit} of this was ridden while the phone wasn't connected. The time, speeds and fuel leave it out.", Units.dist(t.unheardKm)),
                Modifier.padding(top = 8.dp).testTag("trip-unheard-${t.id}"), style = Pitwall.type.callout.copy(color = c.text3),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(if (t.running) "Pause" else "Resume", Modifier.weight(1f), primary = !t.running, tag = "trip-toggle-${t.id}") { Trips.setRunning(t.id, !t.running) }
            Button("Reset", Modifier.weight(1f), tag = "trip-reset-${t.id}") { Trips.reset(t.id) }
            Button("Delete", Modifier.weight(1f), tag = "trip-delete-${t.id}") { Trips.delete(t.id) }
        }
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return String.format(Locale.UK, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
}

@Composable
private fun Button(text: String, modifier: Modifier = Modifier, primary: Boolean = false, tag: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    Box(
        modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
            .background(if (primary) c.accent else c.bg2)
            .clickable(onClickLabel = text, onClick = onClick)
            .padding(horizontal = 12.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Pitwall.type.bodyStrong.copy(color = if (primary) c.bg0 else c.text1))
    }
}
