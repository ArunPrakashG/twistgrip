package com.arunprakashg.pitwall.ui.alerts

import androidx.compose.material.icons.outlined.TwoWheeler
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.fuel.TANK_LITRES
import com.arunprakashg.pitwall.live.Live
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.ReportProblem
import androidx.compose.material.icons.outlined.Sensors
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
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
fun AlertsScreen(onBack: () -> Unit, onOpenRide: (Long) -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val alerts by remember { PitwallDb.get(context).garage().alerts() }.collectAsState(initial = emptyList())
    // Only link rides that finished and were kept; a short or still-recording ride has nothing to open.
    val rides by remember { PitwallDb.get(context).rides().finished() }.collectAsState(initial = emptyList())
    val byId = remember(rides) { rides.associateBy { it.id } }
    // Read once, so what was new when the screen opened stays marked until "Mark all read".
    var seen by remember { mutableLongStateOf(settings.alertsSeenMs) }
    val fresh = alerts.filter { it.atMs > seen }
    val earlier = alerts.filter { it.atMs <= seen }
    val sub = when (fresh.size) {
        0 -> "Nothing new since your last look"
        1 -> "1 new since your last look"
        else -> "${fresh.size} new since your last look"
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
            BasicText("Mark all read", style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = c.text1))
        }
    }) {
        Spacer(Modifier.height(8.dp))
        Strip(alerts)
        Spacer(Modifier.height(20.dp))
        if (alerts.isEmpty()) {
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
            fresh.forEachIndexed { i, a ->
                AlertCard(a, a.rideId?.let { byId[it] }, isNew = true, startOpen = i == 0, onOpenRide = onOpenRide)
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
        if (earlier.isNotEmpty()) {
            DataLabel("EARLIER")
            Spacer(Modifier.height(10.dp))
            earlier.forEachIndexed { i, a ->
                AlertCard(a, a.rideId?.let { byId[it] }, isNew = false, startOpen = fresh.isEmpty() && i == 0, onOpenRide = onOpenRide)
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
        Rules()
        Spacer(Modifier.height(14.dp))
        BasicText(
            "Cluster alerts reach the phone within a second. Twistgrip's own rules run on the phone, from the bike's live data, so they need the link.",
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 18.sp, color = c.text3),
        )
    }
}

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
        AlertKind.STAND -> Look(Icons.Outlined.TwoWheeler, c.warn)
        AlertKind.ENGINE_HOT -> Look(Icons.Outlined.ReportProblem, c.danger)
        AlertKind.TYRE_LOW, AlertKind.CHAIN_LUBE -> Look(Icons.Outlined.Build, c.coolant)
        else -> Look(Icons.Outlined.NotificationsNone, c.text2)
    }
}

@Composable
private fun KindIcon(kind: String, size: Int = 40) {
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
    val tones = month.map { a -> ((a.atMs - start) / DAY_MS).toInt().coerceIn(0, 29) to look(a.kind).tone }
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
private fun AlertCard(a: AlertEvent, ride: Ride?, isNew: Boolean, startOpen: Boolean, onOpenRide: (Long) -> Unit) {
    val c = Pitwall.colors
    var open by rememberSaveable(a.id) { mutableStateOf(startOpen) }
    val cluster = a.source == AlertSource.CLUSTER
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).animateContentSize().testTag("alert"),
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

@Composable
private fun Rules() {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    listOf(AlertSource.PITWALL to "WHAT TWISTGRIP WATCHES", AlertSource.CLUSTER to "FROM THE CLUSTER").forEach { (src, heading) ->
        DataLabel(heading)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)) {
            Watch.rules.filter { it.source == src }.forEachIndexed { i, r ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 70.dp).height(1.dp).background(c.text1.copy(alpha = 0.06f)))
                val key = r.key
                var on by remember { mutableStateOf(key == null || settings.flag(key)) }
                val toggle = if (key != null) Modifier.toggleable(on, role = Role.Switch) { on = it; settings.setFlag(key, it) } else Modifier.semantics(mergeDescendants = true) {}
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(toggle).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindIcon(r.kind, 36)
                    Spacer(Modifier.width(14.dp))
                    val t = r.threshold
                    var level by remember { mutableIntStateOf(t?.let { settings.int(it.key, it.default) } ?: 0) }
                    Column(Modifier.weight(1f)) {
                        BasicText(r.name, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                        val range = if (r.kind == AlertKind.FUEL_LOW) rangeAt(level) else null
                        BasicText(range?.let { "${r.desc} · ≈ $it km of range" } ?: r.desc, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                    }
                    if (t != null) {
                        Spacer(Modifier.width(8.dp))
                        // Tapping steps to the next setting, round to the first.
                        Box(
                            Modifier.clip(Shapes.pill).background(c.bg3)
                                .clickable(role = Role.Button, onClickLabel = "Change") {
                                    level = t.steps[(t.steps.indexOf(level) + 1) % t.steps.size]
                                    settings.setInt(t.key, level)
                                }
                                .testTag("threshold-${r.kind}")
                                .heightIn(min = 36.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                "$level${t.unit}",
                                style = Pitwall.type.bodyStrong.copy(fontSize = 13.sp, color = c.text1),
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    if (key != null) PitSwitch(on) else DataLabel("ALWAYS ON")
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Roughly how far the bike goes on [pct] of the tank, from the cluster's own range when it has one. */
private fun rangeAt(pct: Int): Int? {
    val fuel = Live.uprightFuelPct.intValue
    val range = Live.uprightRangeKm.intValue
    val kmPerPct = when {
        fuel > 0 && range > 0 -> range.toFloat() / fuel
        Live.avgKmpl.intValue > 0 -> Live.avgKmpl.intValue * TANK_LITRES / 100f
        else -> return null
    }
    return (kmPerPct * pct).toInt()
}

@Composable
private fun PitSwitch(on: Boolean) {
    val c = Pitwall.colors
    Box(
        Modifier.size(52.dp, 32.dp).clip(Shapes.pill).background(if (on) c.accentFill else c.bg3).padding(3.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(26.dp).clip(CircleShape).background(if (on) c.bg0 else c.text3)) }
}
