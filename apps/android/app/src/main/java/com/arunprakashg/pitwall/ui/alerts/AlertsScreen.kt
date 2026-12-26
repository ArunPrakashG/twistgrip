package com.arunprakashg.pitwall.ui.alerts

import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import androidx.compose.material.icons.outlined.TwoWheeler
import androidx.compose.material.icons.outlined.WarningAmber
import com.arunprakashg.pitwall.data.Clock
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Settings as Gear
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.CrashAnswer
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.AccessCard
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.IconTile
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rememberAlerts
import com.arunprakashg.pitwall.ui.logbook.DemoMark
import com.arunprakashg.pitwall.ui.logbook.rideTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val DAY_MS = 86_400_000L

@Composable
fun AlertsScreen(onBack: () -> Unit, onOpenRide: (Long) -> Unit, onOpenSettings: () -> Unit, onOpenCrash: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    // Only link rides that finished and were kept; a short or still-recording ride has nothing to open.
    val every = rememberLast(Reads.RIDES) { PitwallDb.get(context).rides().finished() }
    val rides = every.orEmpty()
    // Another bike's alerts, or a forgotten one's, stay stored but aren't listed.
    val bikes = rememberBikeScope()
    val allAlerts = rememberAlerts(bikes)
    // Until all three are read the list holds its place, rather than saying "no alerts" for a moment.
    val loaded = allAlerts != null && every != null && bikes != null
    val alerts = remember(allAlerts, rides, bikes) {
        val rideBikes = rides.associate { it.id to it.bikeId }
        bikes?.let { b -> allAlerts?.filter { b.keeps(it, rideBikes) } }.orEmpty()
    }
    val byId = remember(rides) { rides.associateBy { it.id } }
    // Read once, so what was new when the screen opened stays marked until "Mark all read".
    var seen by remember { mutableLongStateOf(settings.alertsSeenMs) }
    val fresh = alerts.filter { it.atMs > seen }
    val earlier = alerts.filter { it.atMs <= seen }
    val sub = when {
        !loaded -> " "
        else -> when (fresh.size) {
        0 -> "Nothing new since your last look"
        1 -> "1 new since your last look"
        else -> "${fresh.size} new since your last look"
        }
    }
    DetailScaffold("Alerts", "alerts", onBack, modifier, subtitle = sub, trailing = {
        if (fresh.isNotEmpty()) Row(
            Modifier.height(44.dp).clip(Shapes.pill).background(c.bg2)
                .clickable(role = Role.Button) { val now = System.currentTimeMillis(); settings.alertsSeenMs = now; seen = now }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Check, contentDescription = null, tint = c.text1, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            BasicText("Mark all read", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1), maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        // What raises an alert, the speed alert among them, sits behind the gear.
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(c.bg2)
                .clickable(role = Role.Button, onClick = onOpenSettings).testTag("alerts-settings"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Gear, contentDescription = "Alert settings", tint = c.text1, modifier = Modifier.size(22.dp)) }
    }) {
        val notifications = rememberAccess(Access.Notifications)
        if (!notifications.allowed) {
            Spacer(Modifier.height(8.dp))
            AccessCard(notifications, ALERTS_LOST, "alerts-permission")
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(8.dp))
        Strip(alerts)
        Spacer(Modifier.height(20.dp))
        if (!loaded) {
            LoadingBlock(160.dp)
        } else if (alerts.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp)) {
                BasicText("No alerts yet. When something needs you, it lands here as well as on your phone.", style = Pitwall.type.body.copy(fontSize = 14.sp, color = c.text2))
            }
        }
        if (fresh.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DataLabel("NEW")
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(18.dp).clip(CircleShape).background(c.warn), contentAlignment = Alignment.Center) {
                    BasicText("${fresh.size}", style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.bg0))
                }
            }
            Spacer(Modifier.height(10.dp))
            Alerts(fresh, byId, isNew = true, openFirst = true, onOpenRide = onOpenRide, onOpenCrash = onOpenCrash)
            Spacer(Modifier.height(10.dp))
        }
        if (earlier.isNotEmpty()) {
            DataLabel("EARLIER")
            Spacer(Modifier.height(10.dp))
            Alerts(earlier, byId, isNew = false, openFirst = fresh.isEmpty(), onOpenRide = onOpenRide, onOpenCrash = onOpenCrash)
        }
    }
}

/**
 * Alerts newest first, those of one kind sharing a row with a count ("Indicator left on ×7") placed at
 * the newest of them; a tap opens each one. A lone alert keeps its own card, and the first opens when [openFirst].
 * A hard knock always has a row of its own, because each has its own answer.
 */
@Composable
private fun Alerts(alerts: List<AlertEvent>, byId: Map<Long, Ride>, isNew: Boolean, openFirst: Boolean, onOpenRide: (Long) -> Unit, onOpenCrash: (String) -> Unit) {
    // Demo and real alerts never share a row, so the demo mark on a group is true of all of it.
    val groups = remember(alerts) { alerts.groupBy { Triple(it.kind, it.origin, it.uuid.takeIf { _ -> it.kind == AlertKind.CRASH }) }.values.toList() }
    groups.forEachIndexed { i, group ->
        if (group[0].kind == AlertKind.CRASH) CrashRow(group[0], group[0].rideId?.let { byId[it] }, isNew, onOpenRide, onOpenCrash)
        else if (group.size == 1) AlertCard(group[0], group[0].rideId?.let { byId[it] }, isNew, startOpen = openFirst && i == 0, onOpenRide = onOpenRide)
        else AlertGroup(group, byId, isNew, onOpenRide)
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun AlertGroup(group: List<AlertEvent>, byId: Map<Long, Ride>, isNew: Boolean, onOpenRide: (Long) -> Unit) {
    val c = Pitwall.colors
    val newest = group.first()
    val name = Watch.groupName(newest.kind, newest.title)
    var open by rememberSaveable(newest.kind, newest.origin, isNew) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)
            .then(if (ReduceMotion.on()) Modifier else Modifier.animateContentSize()).testTag("alert-group"),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp)
                .clickable(onClickLabel = if (open) "Hide the ${group.size} alerts" else "Show the ${group.size} alerts") { open = !open }
                .semantics { stateDescription = if (open) "Open" else "Closed" }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KindIcon(newest.kind)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText("$name\u00A0×${group.size}", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        spanText(group.last().atMs, newest.atMs),
                        Modifier.weight(1f, fill = false),
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (newest.origin == RideOrigin.DEMO) {
                        Spacer(Modifier.width(6.dp))
                        DemoMark()
                    }
                }
            }
            if (isNew) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.warn))
                Spacer(Modifier.width(12.dp))
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
        }
        if (open) Column(Modifier.padding(start = 12.dp)) {
            group.forEach { a ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
                AlertCard(a, a.rideId?.let { byId[it] }, isNew, startOpen = false, onOpenRide = onOpenRide, nested = true)
            }
        }
    }
}

/** A hard knock and what the rider said about it. Unanswered it asks; answered it opens its ride. */
@Composable
private fun CrashRow(a: AlertEvent, ride: Ride?, isNew: Boolean, onOpenRide: (Long) -> Unit, onOpenCrash: (String) -> Unit) {
    val c = Pitwall.colors
    val asked = a.title == CrashAnswer.Asked.title
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClickLabel = if (asked) "Answer" else if (ride != null) "Open the ride" else "Open") {
                if (ride != null && !asked) onOpenRide(ride.id) else onOpenCrash(a.uuid)
            }
            .padding(horizontal = 16.dp, vertical = 12.dp).testTag("alert-crash"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Outlined.WarningAmber, tint = crashTone(a))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            BasicText(a.title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            BasicText(
                "${whenText(a.atMs)} · ${a.detail.replaceFirstChar(Char::lowercase)}",
                style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
            )
        }
        if (isNew) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(7.dp).clip(CircleShape).background(c.warn))
        }
        Spacer(Modifier.width(12.dp))
        DataLabel(if (asked) "ANSWER" else if (ride != null) "RIDE ›" else "OPEN ›", color = if (asked) c.warn else c.text3)
    }
}

/** Amber only once the rider has said they came off: until then a knock is not a crash. */
@Composable
private fun crashTone(a: AlertEvent) = if (a.title == CrashAnswer.CameOff.title) Pitwall.colors.warn else Pitwall.colors.text2

private class Look(val icon: ImageVector, val tone: Color)

@Composable
private fun look(kind: String): Look {
    val c = Pitwall.colors
    return when (kind) {
        AlertKind.INDICATOR -> Look(Icons.AutoMirrored.Outlined.ArrowBack, c.warn)
        AlertKind.FUEL_LOW -> Look(Icons.Outlined.LocalGasStation, c.warn)
        AlertKind.BATTERY_LOW, AlertKind.NOT_CHARGING -> Look(Icons.Outlined.BatteryAlert, c.accent)
        AlertKind.SERVICE -> Look(Icons.Outlined.Build, c.coolant)
        AlertKind.OVERSPEED -> Look(Icons.Outlined.Speed, c.danger)
        AlertKind.MIL -> Look(Icons.Outlined.ReportProblem, c.warn)
        AlertKind.SENSOR -> Look(Icons.Outlined.Sensors, c.coolant)
        AlertKind.WALKED_AWAY -> Look(Icons.AutoMirrored.Outlined.DirectionsWalk, c.text2)
        AlertKind.KEY_REMINDER -> Look(Icons.Outlined.Key, c.text2)
        AlertKind.BREAK_REMINDER -> Look(Icons.Outlined.LocalCafe, c.text2)
        AlertKind.STAND -> Look(Icons.Outlined.TwoWheeler, c.warn)
        AlertKind.ENGINE_HOT -> Look(Icons.Outlined.ReportProblem, c.danger)
        AlertKind.TYRE_LOW, AlertKind.CHAIN_LUBE -> Look(Icons.Outlined.Build, c.coolant)
        else -> Look(Icons.Outlined.NotificationsNone, c.text2)
    }
}

@Composable
internal fun KindIcon(kind: String, size: Int = 40) {
    val l = look(kind)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(l.tone.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(l.icon, contentDescription = null, tint = l.tone, modifier = Modifier.size((size * 0.45f).dp))
    }
}

/** Thirty days as ticks, with a dot for each day that had an alert. */
@Composable
private fun Strip(alerts: List<AlertEvent>) {
    val c = Pitwall.colors
    val today = remember { Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    val start = today - 29 * DAY_MS
    val month = alerts.filter { it.atMs >= start }
    val faults = month.count { it.kind == AlertKind.SENSOR || it.kind == AlertKind.MIL }
    val tones = month.map { a -> ((a.atMs - start) / DAY_MS).toInt().coerceIn(0, 29) to if (a.kind == AlertKind.CRASH) crashTone(a) else look(a.kind).tone }
    val fmt = remember { SimpleDateFormat("d MMM", Locale.UK) }
    Column(Modifier.semantics(mergeDescendants = true) { contentDescription = "${month.size} alerts in the last 30 days" }.testTag("alert-strip")) {
        Row {
            DataLabel("LAST 30 DAYS", Modifier.weight(1f))
            DataLabel("${month.size} ALERT${if (month.size == 1) "" else "S"} · ${if (faults == 0) "NO FAULTS" else "$faults FAULT${if (faults == 1) "" else "S"}"}")
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(40.dp)) {
            val step = size.width / 29
            for (d in 0..29) {
                val x = d * step
                val tall = d % 7 == 0 || d == 29
                drawLine(c.text1.copy(alpha = if (tall) 0.3f else 0.15f), Offset(x, size.height - if (tall) 14.dp.toPx() else 9.dp.toPx()), Offset(x, size.height), 1.dp.toPx())
            }
            tones.groupBy { it.first }.forEach { (d, list) ->
                // A day with several alerts stacks its dots upwards from the tick.
                list.take(3).forEachIndexed { k, (_, tone) ->
                    drawCircle(tone, 3.5.dp.toPx(), Offset((d * step).coerceIn(4.dp.toPx(), size.width - 4.dp.toPx()), size.height - 20.dp.toPx() - k * 9.dp.toPx()))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row {
            DataLabel(fmt.format(Date(start)).uppercase())
            Spacer(Modifier.weight(1f))
            DataLabel(fmt.format(Date(start + 15 * DAY_MS)).uppercase())
            Spacer(Modifier.weight(1f))
            DataLabel("TODAY")
        }
    }
}

@Composable
private fun AlertCard(a: AlertEvent, ride: Ride?, isNew: Boolean, startOpen: Boolean, onOpenRide: (Long) -> Unit, nested: Boolean = false) {
    val c = Pitwall.colors
    var open by rememberSaveable(a.id) { mutableStateOf(startOpen) }
    val cluster = a.source == AlertSource.CLUSTER
    // Inside a group the card is a plain row of the group's own card.
    val card = if (nested) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)
    Column(
        card.animateContentSize().testTag("alert"),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open }.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KindIcon(a.kind)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                BasicText(a.title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        listOfNotNull(whenText(a.atMs), ride?.let { rideTitle(it) }).joinToString(" · "),
                        Modifier.weight(1f, fill = false),
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                    )
                    if (a.origin == RideOrigin.DEMO) {
                        Spacer(Modifier.width(6.dp))
                        DemoMark()
                    }
                }
            }
            if (isNew) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.warn))
                Spacer(Modifier.width(12.dp))
            }
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = c.text3, modifier = Modifier.size(20.dp))
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (ride != null) {
                AroundChart(ride.id, a.atMs)
                Spacer(Modifier.height(10.dp))
            }
            BasicText(a.detail, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ride != null) {
                    Row(
                        Modifier.height(44.dp).clip(Shapes.pill).background(c.bg3).clickable(role = Role.Button) { onOpenRide(ride.id) }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = c.text1, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        BasicText("See it on the replay", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
                    }
                }
                Spacer(Modifier.weight(1f))
                DataLabel(if (cluster) "CLUSTER ALERT" else "PHONE ALERT")
            }
        }
    }
}

/** Speed for 40 s either side of the alert, from the ride it happened on. */
@Composable
private fun AroundChart(rideId: Long, atMs: Long) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val pts by produceState<List<Sample>>(emptyList(), rideId, atMs) {
        value = withContext(Dispatchers.IO) { PitwallDb.get(context).rides().samples(rideId) }
            .filter { it.speedKmh != null && it.tMs in (atMs - 40_000)..(atMs + 40_000) }
    }
    if (pts.size < 2) return
    val t0 = pts.first().tMs
    val t1 = pts.last().tMs
    val top = (pts.maxOf { it.speedKmh!! } + 10).coerceAtLeast(30)
    val fmt = remember(Clock.twentyFour) { Clock.formatter(Clock.hms) }
    Column(Modifier.semantics { contentDescription = "Speed around the alert" }) {
        DataLabel("SPEED")
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(64.dp)) {
            fun x(t: Long) = size.width * (t - t0) / (t1 - t0).coerceAtLeast(1)
            fun y(v: Int) = size.height * (1 - v / top.toFloat())
            val line = Path().apply { pts.forEachIndexed { i, s -> if (i == 0) moveTo(x(s.tMs), y(s.speedKmh!!)) else lineTo(x(s.tMs), y(s.speedKmh!!)) } }
            val ax = x(atMs).coerceIn(0f, size.width)
            drawRect(c.warn.copy(alpha = 0.08f), Offset(ax, 0f), androidx.compose.ui.geometry.Size(size.width - ax, size.height))
            drawLine(c.warn, Offset(ax, 0f), Offset(ax, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
            drawPath(line, c.text2, style = Stroke(1.5.dp.toPx()))
        }
        Spacer(Modifier.height(4.dp))
        Row {
            DataLabel(fmt.format(Date(t0)))
            Spacer(Modifier.weight(1f))
            DataLabel(fmt.format(Date(atMs)), color = c.warn)
            Spacer(Modifier.weight(1f))
            DataLabel(fmt.format(Date(t1)))
        }
    }
}

private fun whenText(ms: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = ms }
    val today = Calendar.getInstance()
    val time = Clock.time(ms)
    val sameDay = then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    today.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
    return when {
        sameDay -> "Today $time"
        yesterday -> "Yesterday $time"
        else -> Clock.format("d MMM · ${Clock.hm}", ms)
    }
}

/** From the oldest alert of a group to the newest; one day is named once ("Today 9:10 AM to 10:02 AM"). */
private fun spanText(from: Long, to: Long): String {
    val a = Calendar.getInstance().apply { timeInMillis = from }
    val b = Calendar.getInstance().apply { timeInMillis = to }
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return "${whenText(from)} to ${if (sameDay) Clock.time(to) else whenText(to)}"
}
