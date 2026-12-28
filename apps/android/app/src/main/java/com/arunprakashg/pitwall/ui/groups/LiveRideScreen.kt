package com.arunprakashg.pitwall.ui.groups

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.account.Accounts
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.groups.Frames
import com.arunprakashg.pitwall.groups.GroupRide
import com.arunprakashg.pitwall.groups.RiderView
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.Confirm
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

/**
 * "1.2 km ahead". Another road gets no direction: there's no shared line to be ahead on. With no signal the distance is
 * to where they were last heard from, so it says how long ago that was.
 */
internal fun gapText(r: RiderView): String {
    val text = placeText(r)
    val age = r.ageS?.takeIf { r.status == Frames.STATUS_NO_SIGNAL && r.gapM != null } ?: return text
    return "Last seen ${ageText(age)} ago, ${text.replaceFirstChar(Char::lowercase)}"
}

private fun ageText(s: Int) = if (s >= 60) "${s / 60} min" else "$s s"

private fun placeText(r: RiderView): String {
    val gap = r.gapM ?: return if (r.ageS == null) "Waiting for a position" else "Distance not known yet"
    val a = abs(gap)
    val size = if (a >= 1000) Units.distText(a / 1000.0, " ") else "$a m"
    return when {
        r.otherRoad -> "On another road, about $size away"
        gap > 0 -> "$size ahead"
        gap < 0 -> "$size behind"
        else -> "Right with you"
    }
}

/** No signal says when they were last heard from, so it can't be read as stopped. */
internal fun statusText(r: RiderView): String = when (r.status) {
    Frames.STATUS_MOVING -> Units.speedText(r.speedKmh, " ")
    Frames.STATUS_STOPPED -> "Stopped"
    Frames.STATUS_ENGINE_OFF -> "Engine off"
    else -> when {
        r.ageS == null -> "Not connected yet"
        r.gapM != null -> "No signal"   // the line under the name says since when
        else -> "No signal for ${ageText(r.ageS)}"
    }
}

@Composable
fun LiveRideScreen(session: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val api = remember { Accounts.api(context) }
    val scope = rememberCoroutineScope()
    val view by GroupRide.state.collectAsState()
    var confirm by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { GroupRide.resume(context) }

    val v = view?.takeIf { it.session == session }
    DetailScaffold(v?.title ?: "Group ride", "live-screen", onBack, modifier) {
        error?.let { Note(it, tag = "live-error") }
        if (v == null) {
            Note("Getting back into the ride…", tag = "live-waiting")
            return@DetailScaffold
        }
        if (v.ended) {
            Note("This ride has ended. Rides sync to the group once you stop recording.", tag = "live-ended")
            PillButton("Done", { scope.launch { GroupRide.finish(); onBack() } }, Modifier.fillMaxWidth().testTag("live-done"))
            return@DetailScaffold
        }
        if (!v.connected) Note("No connection. Your ride is still recording and everything catches up when you're back.", tag = "live-offline")

        val c = Pitwall.colors
        val moving = Live.source != Source.None && Live.speed.intValue >= 3
        val others = v.riders.filter { !it.me }
        val now = rememberElapsed()
        // An old position is dimmed, so it can't pass for a live one.
        val glance = { r: RiderView -> if (r.status == Frames.STATUS_NO_SIGNAL) c.text3 else c.text1 }
        if (moving) {
            // A glance at most while riding: nothing that invites keeping up with someone else's speed.
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("live-compact")) {
                BasicText("${v.riders.size} ${if (v.riders.size == 1) "rider" else "riders"}", style = Pitwall.type.bodyStrong.copy(fontSize = 22.sp, color = Pitwall.colors.text1))
                others.firstOrNull { it.lead }?.let { BasicText("Front: ${gapText(it)}", Modifier.padding(top = 8.dp), style = rowTitle().copy(color = glance(it))) }
                others.firstOrNull { it.sweep }?.let { BasicText("Sweep: ${gapText(it)}", Modifier.padding(top = 4.dp), style = rowTitle().copy(color = glance(it))) }
                val quiet = others.count { it.status == Frames.STATUS_NO_SIGNAL }
                if (quiet > 0) BasicText("$quiet with no signal", Modifier.padding(top = 4.dp), style = rowSub())
                v.signals.filterValues { it.stands(now) }.forEach { (short, s) ->
                    SignalLine(s, now, Modifier.padding(top = 8.dp), name = others.firstOrNull { it.short == short }?.name ?: "A rider")
                }
            }
            return@DetailScaffold
        }

        // The others see this rider through the ride's GPS, so without it they get a name and no position.
        val location = rememberAccess(Access.Location)
        val gpsOn = remember { Settings(context).gpsLogging }
        if (!location.allowed) AccessCard(location, "Your group can't see where you are", "live-permission")
        else if (!gpsOn) Note("Add GPS to rides is off in Settings, so your group can't see where you are.", tag = "live-gps-off")

        SectionHeader("RIDERS")
        GroupCard {
            if (v.riders.isEmpty()) Note("Waiting for the room…", tag = "live-empty")
            v.riders.forEach { r ->
                Column(Modifier.fillMaxWidth().testTag("rider-${r.name}")) {
                    Row(Modifier.fillMaxWidth().clickable { selected = if (selected == r.short) null else r.short }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val role = listOfNotNull("front".takeIf { r.lead }, "sweep".takeIf { r.sweep }, "fuel low".takeIf { r.fuelLow }).joinToString()
                            BasicText(r.name + (if (r.me) " (you)" else "") + if (role.isNotEmpty()) ", $role" else "", style = rowTitle())
                            if (!r.me) BasicText(gapText(r), Modifier.testTag("gap-${r.name}"), style = rowSub())
                            v.signals[r.short]?.takeIf { it.stands(now) }?.let { SignalLine(it, now, Modifier.padding(top = 6.dp).testTag("signal-${r.name}")) }
                        }
                        BasicText(statusText(r), Modifier.testTag("status-${r.name}"), style = rowSub())
                    }
                    if (selected == r.short) Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fun give(field: String, user: String?) {
                            selected = null
                            scope.launch { runCatching { api.setSessionRole(session, field, user); error = null }.onFailure { error = it.say() } }
                        }
                        PillButton(if (r.lead) "Not front" else "Make front", { give("lead", r.user.takeUnless { r.lead }) }, Modifier.weight(1f).testTag("rider-lead"), style = PillStyle.Secondary)
                        PillButton(if (r.sweep) "Not sweep" else "Make sweep", { give("sweep", r.user.takeUnless { r.sweep }) }, Modifier.weight(1f).testTag("rider-sweep"), style = PillStyle.Secondary)
                    }
                }
            }
        }
        if (v.takesSignals) {
            SectionHeader("TELL THE GROUP")
            v.mine?.let { SentCard(it, GroupRide::takeBack, Modifier.padding(bottom = 10.dp)) }
            SignalTiles(GroupRide::tell)
            BasicText(
                "Fuel, Break and Wait clear after five minutes, or when you take them back. \"Need help\" stays until you take it back or the ride ends. It tells this group only. It doesn't call anyone.",
                Modifier.padding(horizontal = 8.dp, vertical = 12.dp), style = rowSub(),
            )
        }
        Spacer(Modifier.height(14.dp))
        if (confirm == "leave") Confirm("You can come back while the ride is going. Your ride keeps recording until you stop it.", "Leave", "live-leave-yes", onCancel = { confirm = null }) {
            scope.launch { runCatching { api.leaveSession(session) }; GroupRide.finish(); onBack() }
        } else PillButton("Leave the ride", { confirm = "leave" }, Modifier.fillMaxWidth().testTag("live-leave"), style = PillStyle.Secondary)
        Spacer(Modifier.height(8.dp))
        if (confirm == "end") Confirm("This ends the ride for everyone.", "End ride", "live-end-yes", onCancel = { confirm = null }) {
            scope.launch {
                runCatching { api.endSession(session); GroupRide.finish(); onBack() }.onFailure { error = it.say() }
            }
        } else PillButton("End the ride for everyone", { confirm = "end" }, Modifier.fillMaxWidth().testTag("live-end"), style = PillStyle.Danger)
        Spacer(Modifier.height(24.dp))
    }
}
