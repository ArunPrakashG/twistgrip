package com.arunprakashg.pitwall.ui.routes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.GpsOff
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.TurnLeft
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.TurnSharpLeft
import androidx.compose.material.icons.outlined.TurnSharpRight
import androidx.compose.material.icons.outlined.TurnSlightLeft
import androidx.compose.material.icons.outlined.TurnSlightRight
import androidx.compose.material.icons.outlined.UTurnLeft
import androidx.compose.material.icons.outlined.UTurnRight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.cluster.Guidance
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.protocol.Side
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.routes.PlannedRide
import com.arunprakashg.pitwall.routes.PlannedRoute
import com.arunprakashg.pitwall.routes.RouteFiles
import com.arunprakashg.pitwall.routes.RouteNow
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessRow
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One route file: what is in it before the ride, and the way along it during one. */
@Composable
fun PlannedRouteScreen(id: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val following by PlannedRide.following.collectAsState()
    val f = following
    if (f != null && f.id == id) FollowScreen(f, onBack, modifier) else Preview(id, f, onBack, modifier)
}

@Composable
private fun Preview(id: Long, other: PlannedRide.Following?, onBack: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(false) }
    val read by produceState<PlannedRoute?>(null, id) {
        value = withContext(Dispatchers.IO) { RouteFiles.read(context, id) }
        missing = value == null
    }
    val route = read
    DetailScaffold(route?.name ?: "Planned route", "planned-route", onBack, modifier) {
        if (route == null) {
            if (missing) BasicText("This route isn't on this phone any more.", Modifier.padding(4.dp), style = rowSub()) else LoadingBlock(224.dp)
            return@DetailScaffold
        }
        RouteLine(route, null, 224.dp)
        Spacer(Modifier.height(12.dp))
        val (far, unit) = distance(route.lengthM)
        if (route.turns.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pitwall.colors.bg1).padding(16.dp).testTag("route-no-turns")) {
                BasicText("This file has no turns in it", style = rowTitle())
                Spacer(Modifier.height(4.dp))
                BasicText("It's only a line, $far\u00A0$unit long. You'll get the distance left and a warning when you leave it, but no turn arrows.", style = rowSub().copy(fontSize = 14.sp, lineHeight = 20.sp))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("DISTANCE", far, unit, "route-distance", Modifier.weight(1f))
                Tile("TURNS", "${route.turns.size}", null, "route-turns", Modifier.weight(1f))
            }
        }
        Needs()
        Spacer(Modifier.height(14.dp))
        PillButton("Follow this route", { PlannedRide.follow(context, id, reversed = false) }, Modifier.fillMaxWidth().testTag("route-follow"), minHeight = 56.dp)
        if (route.turns.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            PillButton("Start from the other end", { PlannedRide.follow(context, id, reversed = true) }, Modifier.fillMaxWidth().testTag("route-reverse"), style = PillStyle.Secondary, minHeight = 56.dp)
        }
        Spacer(Modifier.height(14.dp))
        Words(
            if (route.turns.isEmpty()) "Working turns out from the line would call every hairpin a turn, so it doesn't guess."
            else "The turns are the ones written in the file. From the other end lefts and rights swap, and one-way roads aren't checked.",
        )
        if (other != null) { Spacer(Modifier.height(8.dp)); Words("This stops following ${other.route.name}.") }
        Spacer(Modifier.height(28.dp))
        HoldButton("Hold to remove this route", "Keep holding", { RouteFiles.remove(context, id); onBack() }, Modifier.fillMaxWidth().testTag("route-remove"))
    }
}

/** What following needs that isn't there: the location, or the switch that records routes. */
@Composable
private fun Needs() {
    val context = LocalContext.current
    val location = rememberAccess(Access.Location)
    val recorded = remember { Settings(context).run { gpsLogging && rideLogging } }
    if (!location.allowed) {
        Spacer(Modifier.height(12.dp))
        GroupCard { AccessRow(location, "Needed to follow a route. Read only while a ride records", "route-permission", first = true) }
    }
    if (!recorded) {
        Spacer(Modifier.height(12.dp))
        BasicText(
            "Saving rides with their route is off in Settings, so there's no position to follow with.",
            Modifier.padding(horizontal = 4.dp).testTag("route-needs-gps"), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = Pitwall.colors.warn),
        )
    }
}

@Composable
private fun FollowScreen(f: PlannedRide.Following, onBack: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val now by PlannedRide.now.collectAsState()
    val awake = remember { Settings(context).keepScreenOn }
    val recording by Recorder.recording.collectAsState()
    DetailScaffold(f.route.name, "route-following", onBack, if (awake && recording != null) modifier.keepScreenOn() else modifier) {
        RouteLine(f.route, now, 200.dp)
        Spacer(Modifier.height(12.dp))
        Instruction(f.route, now, riding = recording != null)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val left = (now as? RouteNow.On)?.let { distance(it.leftM) }
            Tile("LEFT TO GO", left?.first ?: "--", left?.second, "route-left", Modifier.weight(1f))
            val speed = Live.speed.intValue.takeIf { Live.source != Source.None && it != Telemetry.UNKNOWN }
            Tile("SPEED", speed?.let { "${Units.speed(it)}" } ?: "--", if (speed != null) Units.speedUnit else null, "route-speed", Modifier.weight(1f))
        }
        if (now is RouteNow.Waiting || now is RouteNow.NoFix) Needs()
        OnTheBike(f.route)
        Spacer(Modifier.height(14.dp))
        PillButton(if (now is RouteNow.Arrived) "Done" else "Stop following", { PlannedRide.stop() }, Modifier.fillMaxWidth().testTag("route-stop"), style = PillStyle.Secondary, minHeight = 56.dp)
        Spacer(Modifier.height(14.dp))
        Words(
            when {
                f.route.turns.isEmpty() -> "This file has no turns in it, so there are no arrows. It doesn't work out a new way if you leave the line."
                else -> "Arrows stop on the phone and the bike when you leave the line, until you're back on it. It doesn't work out a new way. With no GPS fix for 10 seconds it says so and also stops the arrows."
            },
        )
    }
}

/** The one thing to know now: the next turn, the way back, or why there is neither. */
@Composable
private fun Instruction(route: PlannedRoute, now: RouteNow, riding: Boolean) {
    val c = Pitwall.colors
    val icon: ImageVector
    val tint: Color
    var big: String? = null
    val words: String
    when (now) {
        is RouteNow.On -> {
            val turn = now.turn
            tint = c.accent
            if (turn != null) {
                icon = arrow(turn.maneuver)
                big = distance(now.toTurnM).let { (v, u) -> "$v\u00A0$u" }
                val then = distance(now.thenM).let { (v, u) -> "$v\u00A0$u" }
                words = "${turn.label.removePrefix("Turn ").replaceFirstChar(Char::uppercase)}, then $then ${if (now.thenEnds) "to the end" else "straight"}"
            } else {
                icon = if (route.turns.isEmpty()) Icons.Outlined.Route else Icons.Outlined.Flag
                big = distance(now.leftM).let { (v, u) -> "$v\u00A0$u" }
                words = if (route.turns.isEmpty()) "On the route" else "To the end, with no more turns in the file"
            }
        }
        is RouteNow.Off -> {
            icon = Icons.Outlined.WarningAmber; tint = c.warn
            big = distance(now.offM).let { (v, u) -> "$v\u00A0$u" }
            words = "Off the route" + (now.toward?.let { ". It's ${it.words}" } ?: "")
        }
        is RouteNow.Arrived -> { icon = Icons.Outlined.Flag; tint = c.accent; words = "You're at the end of the route" }
        else -> {
            icon = Icons.Outlined.GpsOff; tint = if (riding && now is RouteNow.NoFix) c.warn else c.text2
            words = when {
                !riding -> "Starts with your ride. Your location is read only while a ride records."
                now is RouteNow.NoFix -> "No GPS fix for 10 seconds. The arrows are back when it is."
                else -> "Waiting for GPS"
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg2).heightIn(min = 92.dp).padding(horizontal = 18.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {}.testTag("route-instruction"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (big != null) 52.dp else 32.dp))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            if (big != null) BasicText(big, style = Pitwall.type.numL.copy(fontSize = 44.sp, lineHeight = 46.sp, color = c.text1), maxLines = 1)
            BasicText(words, style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 20.sp, color = if (big != null) c.text2 else c.text1))
        }
    }
}

/** What the bike is being shown, while that is switched on. */
@Composable
private fun OnTheBike(route: PlannedRoute) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val model by BikeRepository.model.collectAsState()
    if (route.turns.isEmpty() || !model.clusterFeatures) return
    val on = remember { Settings(context).labsRoute }
    if (!on) {
        Spacer(Modifier.height(12.dp))
        Words("The turns can show on the bike's display too. It's under Experimental, because nobody has seen it work on a bike yet.")
        return
    }
    val link by BikeRepository.link.collectAsState()
    val step by Guidance.step.collectAsState()
    Spacer(Modifier.height(16.dp))
    DataLabel("ON THE BIKE'S DISPLAY", Modifier.padding(start = 4.dp, bottom = 8.dp))
    val s = step.takeIf { link == LinkState.STREAMING }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Black).border(5.dp, c.bg3, RoundedCornerShape(18.dp)).padding(horizontal = 24.dp, vertical = 22.dp)
            .semantics(mergeDescendants = true) {}.testTag("route-cluster"),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s == null) {
            BasicText(if (link == LinkState.STREAMING) "Nothing to show" else "The bike isn't connected", style = rowSub().copy(fontSize = 14.sp, color = Color(0xFFA5A8B0)))
        } else {
            Icon(if (s.arriving) Icons.Outlined.Flag else arrow(s.maneuver), contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
            Spacer(Modifier.width(20.dp))
            Column {
                // In metres and kilometres, as the frame carries it.
                BasicText(if (s.distanceM < 1000) "${s.distanceM}\u00A0m" else "%.1f\u00A0km".format(java.util.Locale.US, s.distanceM / 1000f), style = Pitwall.type.numM.copy(fontSize = 30.sp, color = Color.White))
                BasicText("%.0f\u00A0km left".format(java.util.Locale.US, s.remainingM / 1000f), style = rowSub().copy(color = Color(0xFFA5A8B0)))
            }
        }
    }
}

private fun arrow(m: Maneuver): ImageVector = when (m) {
    Maneuver.SHARP_LEFT -> Icons.Outlined.TurnSharpLeft
    Maneuver.SHARP_RIGHT -> Icons.Outlined.TurnSharpRight
    Maneuver.SLIGHT_LEFT, Maneuver.KEEP_LEFT -> Icons.Outlined.TurnSlightLeft
    Maneuver.SLIGHT_RIGHT, Maneuver.KEEP_RIGHT -> Icons.Outlined.TurnSlightRight
    Maneuver.UTURN_LEFT -> Icons.Outlined.UTurnLeft
    Maneuver.UTURN_RIGHT -> Icons.Outlined.UTurnRight
    Maneuver.DESTINATION -> Icons.Outlined.Flag
    else -> when (m.side) { Side.LEFT -> Icons.Outlined.TurnLeft; Side.RIGHT -> Icons.Outlined.TurnRight; else -> Icons.Outlined.Navigation }
}

@Composable
private fun Words(text: String) = BasicText(text, Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp))

@Composable
private fun Tile(label: String, value: String, unit: String?, tag: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg0).border(1.dp, c.bg3, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {}.testTag(tag)) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 28.sp, lineHeight = 32.sp, color = c.text1), maxLines = 1)
            if (unit != null) BasicText(" $unit", Modifier.padding(bottom = 4.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        }
    }
}
