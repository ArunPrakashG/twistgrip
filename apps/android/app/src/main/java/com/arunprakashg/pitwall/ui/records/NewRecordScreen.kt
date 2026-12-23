package com.arunprakashg.pitwall.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.LocalBarClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** How many of a record's past bests the dots under the number show. */
private const val DOTS = 5

/** A ride that set a record, the moment it's saved: the record, what it beat, and the ride's own numbers. */
@Composable
fun NewRecordScreen(rideId: Long, onClose: () -> Unit, onShare: () -> Unit, onOpenRide: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var ride by remember { mutableStateOf<Ride?>(null) }
    var rec by remember { mutableStateOf<NewRecord?>(null) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(rideId) {
        withContext(Dispatchers.IO) {
            val all = PitwallDb.get(context).rides().allFinished()
            ride = all.firstOrNull { it.id == rideId }
            rec = RecordBook.setBy(all, rideId, RideScores.all(context, all))
        }
        loaded = true
    }
    val r = ride
    Column(modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).testTag("new-record")) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            DataLabel(r?.let { "RIDE SAVED · ${RecordText.weekdayDay(it.startMs)}" } ?: "RIDE SAVED", Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Close", role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Close, contentDescription = "Close", tint = c.text1, modifier = Modifier.size(20.dp)) }
        }
        if (r == null) {
            if (loaded) BasicText("This ride is no longer in the logbook.", style = Pitwall.type.body.copy(color = c.text2))
            return@Column
        }
        BasicText(
            RecordText.rideName(r).replaceFirstChar { it.uppercase() }, Modifier.semantics { heading() },
            style = Pitwall.type.titleL.copy(fontSize = 28.sp, lineHeight = 32.sp, color = c.text1),
        )
        Spacer(Modifier.height(20.dp))
        val n = rec
        if (n != null) RecordCard(n) else if (loaded) {
            BasicText("No record on this ride.", Modifier.testTag("new-record-none"), style = Pitwall.type.body.copy(color = c.text2))
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val s = r.durationS
            Stat("TIME", if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60}" else "${(s + 30) / 60} min", null, Modifier.weight(1f))
            Stat("AVG", "${Units.speed(RideMath.averageKmh(r))}", Units.speedUnit, Modifier.weight(1f))
            Stat("TOP", "${Units.speed(r.maxSpeedKmh)}", null, Modifier.weight(1f))
        }
        Spacer(Modifier.height(20.dp))
        PillButton("Share this ride", onShare, Modifier.fillMaxWidth().testTag("new-record-share"))
        Spacer(Modifier.height(10.dp))
        PillButton("See the whole ride", onOpenRide, Modifier.fillMaxWidth().testTag("new-record-open"), style = PillStyle.Secondary)
        Spacer(Modifier.height(32.dp + LocalBarClearance.current))
    }
}

@Composable
private fun RecordCard(n: NewRecord) {
    val c = Pitwall.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
            .background(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.14f), c.bg1), radius = 700f), RoundedCornerShape(28.dp))
            .padding(horizontal = 20.dp, vertical = 24.dp).semantics(mergeDescendants = true) {}.testTag("new-record-card"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.clip(RoundedCornerShape(12.dp)).background(c.accentFill).padding(horizontal = 10.dp, vertical = 4.dp)) {
            BasicText("NEW RECORD", style = Pitwall.type.label.copy(fontSize = 11.sp, letterSpacing = 1.sp, color = c.onAccent))
        }
        Spacer(Modifier.height(18.dp))
        DataLabel(n.kind.label)
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(RecordText.value(n.kind, n.value), style = Pitwall.type.numL.copy(fontSize = 112.sp, lineHeight = 112.sp, color = c.accent))
            Spacer(Modifier.width(8.dp))
            DataLabel(RecordText.unit(n.kind, n.value), Modifier.padding(bottom = 16.dp))
        }
        Spacer(Modifier.height(12.dp))
        BasicText(
            "${RecordText.gain(n.kind, n.value, n.old.value)} past your old best", Modifier.testTag("new-record-gain"),
            style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1, textAlign = TextAlign.Center),
        )
        BasicText(
            "${RecordText.value(n.kind, n.old.value)} ${RecordText.unit(n.kind, n.old.value)}, ${oldWhen(n)}",
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3, textAlign = TextAlign.Center),
        )
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val shown = minOf(n.nth, DOTS)
            for (i in 0 until shown) {
                val color = when (i) { shown - 1 -> c.accent; shown - 2 -> c.text3; else -> c.bg4 }
                Box(Modifier.width(28.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(color))
            }
        }
        Spacer(Modifier.height(10.dp))
        BasicText("Your ${ordinal(n.nth)} ${n.kind.label.lowercase(Locale.UK)} record", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
    }
}

private fun oldWhen(n: NewRecord): String = when (n.kind) {
    Kind.Month -> RecordText.monthName(n.old.fromMs)
    Kind.Streak -> RecordText.span(n.old)
    else -> RecordText.weekdayDay(n.old.fromMs)
}

private fun ordinal(i: Int): String = "$i" + if (i % 100 in 11..13) "th" else when (i % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

@Composable
private fun Stat(label: String, value: String, unit: String?, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 12.dp, vertical = 12.dp)) {
        DataLabel(label)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 26.sp, color = c.text1), maxLines = 1)
            if (unit != null) { Spacer(Modifier.width(4.dp)); DataLabel(unit, Modifier.padding(bottom = 2.dp)) }
        }
    }
}
