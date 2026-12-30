package com.arunprakashg.pitwall.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BatteryLog
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.ChainCare
import com.arunprakashg.pitwall.data.ServicePlan
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.ui.documents.color
import com.arunprakashg.pitwall.ui.health.ownOdoKm
import com.arunprakashg.pitwall.ui.health.rememberChainCare
import java.util.Locale

/** One part of the bike's care: a ring of what is left, the figure, and what it is of. [left] is 0 to 1. */
private class Care(
    val name: String, val tag: String, val icon: String, val left: Float, val value: String, val unit: String?, val color: Color, val said: String,
)

/** The chain, the next service, the battery and the papers as they stand, whatever month is on show. */
@Composable
internal fun BikeCare(onOpenHealth: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    // A scooter has a belt: nothing to lube.
    val hasChain = rememberScooter() == null
    val chain = rememberChainCare()
    val plan = remember(ServicePlan.changes.intValue, Bikes.active.longValue) { ServicePlan.of(Settings(context)) }
    val days = remember(BatteryLog.changes.longValue) { BatteryLog.all().takeLast(14).size }
    val drop = remember(BatteryLog.changes.longValue) { BatteryLog.restingDrop() }
    LaunchedEffect(Unit) { Documents.load(context) }
    val all by Documents.all.collectAsState()
    val today = DocumentReminders.today()
    val paper = all.orEmpty().filter { (it.bikeId == null || it.bikeId == Bikes.active.longValue) && it.until != null }.minByOrNull { it.until!! }
    val odo = ownOdoKm()
    // The bike's own reminder, never the demo's.
    val flag = if (Live.source == Source.Bike) Live.serviceOrLast() else LastKnown.serviceDue.intValue
    val flagged = flag != Telemetry.UNKNOWN && flag != 0

    fun distance(km: Double) = num.format(Math.round(Units.dist(km)))
    val none = "--"
    val cares = buildList {
        if (hasChain) {
            val toGo = odo?.let(chain::toGoKm)
            add(
                when {
                    chain.last == null -> Care("Chain", "care-chain", CHAIN, 0f, "Log", null, c.accent, "Chain. No lube logged yet")
                    toGo == null -> Care("Chain", "care-chain", CHAIN, 0f, none, null, c.text4, "Chain. Waiting for the bike's odometer")
                    toGo <= 0 -> Care("Chain", "care-chain", CHAIN, 1f, "Due", null, c.warn, "Chain lube due, ${distance(-toGo)} ${Units.distSpoken} past")
                    else -> Care(
                        "Chain", "care-chain", CHAIN, (toGo / chain.everyKm).toFloat(), distance(toGo), Units.distUnit,
                        if (toGo <= ChainCare.SOON_KM) c.warn else c.text1, "Chain. ${distance(toGo)} ${Units.distSpoken} to the next lube",
                    )
                },
            )
        }
        val toGo = odo?.let { plan?.toGoKm(it) }
        add(
            when {
                flagged || (toGo != null && toGo <= 0) -> Care("Service", "care-service", WRENCH, 1f, "Due", null, c.warn, "Service due")
                plan == null -> Care("Service", "care-service", WRENCH, 0f, "Log", null, c.accent, "Service. None logged yet")
                toGo == null -> Care("Service", "care-service", WRENCH, 0f, none, null, c.text4, "Service. Waiting for the bike's odometer")
                else -> Care(
                    "Service", "care-service", WRENCH, 1 - plan.progress(odo!!), distance(toGo), Units.distUnit,
                    if (toGo <= ServicePlan.SOON_KM) c.warn else c.text1, "Service in ${distance(toGo)} ${Units.distSpoken}",
                )
            },
        )
        add(
            when {
                days < 3 || drop == null -> Care("Battery", "care-battery", BATTERY, 0f, none, null, c.text4, "Battery. Not enough days yet")
                drop.first - drop.second >= 1.0 -> Care("Battery", "care-battery", BATTERY, 1f, "Weak", null, c.warn, "Battery weakening")
                else -> Care("Battery", "care-battery", BATTERY, 1f, "Steady", null, c.text1, "Battery steady")
            },
        )
        val left = paper?.daysLeft(today)
        val name = if (paper == null) "Papers" else if (paper.title.length <= 12) paper.title else "Papers"
        add(
            when {
                left == null -> Care("Papers", "care-papers", PAPER, 0f, "Add", null, c.accent, "Papers. None added yet")
                left < 0 -> Care(name, "care-papers", PAPER, 1f, "Ended", null, paper.standing(today).color(c.text1), "${paper.title} ran out")
                left == 0L -> Care(name, "care-papers", PAPER, 0.02f, "Today", null, paper.standing(today).color(c.text1), "${paper.title}, last day")
                else -> Care(
                    name, "care-papers", PAPER, (left / 365f).coerceIn(0.02f, 1f), num.format(left), if (left == 1L) "day" else "days",
                    paper.standing(today).color(c.text1), "${paper.title}, $left ${if (left == 1L) "day" else "days"} left",
                )
            },
        )
    }
    InsightCard(Modifier.testTag("bike-care")) {
        val rows = if (largeText()) cares.chunked(2) else listOf(cares)
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            for (row in rows) Row(Modifier.fillMaxWidth()) { row.forEach { Ring(it, Modifier.weight(1f), onOpenHealth) } }
        }
    }
}

@Composable
private fun Ring(care: Care, modifier: Modifier, onClick: () -> Unit) {
    val c = Pitwall.colors
    val icon = remember(care.icon) { PathParser().parsePathString(care.icon).toPath() }
    val line = if (care.color == c.warn) c.warn else c.text2
    Column(
        modifier.clickable(role = Role.Button, onClickLabel = "Open Bike health", onClick = onClick).semantics(mergeDescendants = true) { contentDescription = care.said }.testTag(care.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(56.dp)) {
            val w = 4.dp.toPx(); val box = Size(size.width - w, size.height - w); val at = Offset(w / 2, w / 2)
            drawArc(c.bg3, 0f, 360f, false, at, box, style = Stroke(w))
            if (care.left > 0) drawArc(line, -90f, 360f * care.left.coerceAtMost(1f), false, at, box, style = Stroke(w, cap = StrokeCap.Round))
            translate(size.width / 2, size.height / 2) {
                scale(density, Offset.Zero) { drawPath(icon, c.text1, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            }
        }
        Figures(care.value, care.unit, Modifier.padding(top = 8.dp), size = 19, color = care.color, unitSize = 11)
        BasicText(care.name, style = small().copy(textAlign = TextAlign.Center), maxLines = 1)
    }
}

// Drawn around 0,0, about 20 across.
private const val CHAIN = "M-5.5 -4.5H-2.5A4.5 4.5 0 0 1 -2.5 4.5H-5.5A4.5 4.5 0 0 1 -5.5 -4.5ZM2.5 -4.5H5.5A4.5 4.5 0 0 1 5.5 4.5H2.5A4.5 4.5 0 0 1 2.5 -4.5Z"
private const val WRENCH = "M8.6 -5.6L5 -2L2 -5L5.6 -8.6A6 6 0 0 0 -1.6 -1.2L-8.4 5.6A2 2 0 0 0 -5.6 8.4L1.2 1.6A6 6 0 0 0 8.6 -5.6Z"
private const val BATTERY = "M-7 -5H7A2 2 0 0 1 9 -3V4.5A2 2 0 0 1 7 6.5H-7A2 2 0 0 1 -9 4.5V-3A2 2 0 0 1 -7 -5ZM-5.5 -5V-7.5M5.5 -5V-7.5M-6 1H-2.5M3 1H6.5M4.75 -0.75V2.75"
private const val PAPER = "M-6 -9H2L7 -4V9H-6ZM2 -9V-4H7M-2.5 1H3M-2.5 4.5H3"

/** Kilometres between the last lubes, the late ones in amber, and the distance since the last one. */
@Composable
internal fun LubeBars(chain: ChainCare, sinceKm: Double?) {
    val c = Pitwall.colors
    val gaps = chain.gaps.takeLast(if (largeText()) 3 else ChainCare.SHOWN)
    val bars = gaps + listOfNotNull(sinceKm)
    val most = maxOf(bars.max(), chain.everyKm.toDouble())
    fun figure(km: Double) = String.format(Locale.US, "%.0f", Units.dist(km))
    val said = "${Units.distSpoken.replaceFirstChar { it.uppercase() }} between the last lubes: ${gaps.joinToString { figure(it) }}." + (sinceKm?.let { " ${figure(it)} since the last one." } ?: "")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said }.testTag("lube-bars")) {
        Box(Modifier.fillMaxWidth().height(104.dp)) {
            Row(Modifier.fillMaxWidth().height(104.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                bars.forEachIndexed { i, km ->
                    val color = when { i == gaps.size -> c.bg3; chain.late(km) -> c.warn; else -> c.accentFill }
                    Box(Modifier.weight(1f).height((104 * km / most).coerceAtLeast(4.0).dp).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp)).background(color))
                }
            }
            Canvas(Modifier.fillMaxWidth().height(104.dp)) {
                val y = size.height * (1 - chain.everyKm / most).toFloat() + 1.dp.toPx()
                drawLine(c.text2, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            bars.forEach { BasicText(figure(it), Modifier.weight(1f), style = Pitwall.type.numM.copy(fontSize = 12.sp, lineHeight = 16.sp, color = c.text2, textAlign = TextAlign.Center), maxLines = 1, softWrap = false) }
        }
        Spacer(Modifier.height(6.dp))
        BasicText(
            "${if (Units.miles) "Miles" else "Kilometres"} between lubes. The line is your ${Units.distText(chain.everyKm)}" + (if (sinceKm != null) "; the grey one is still going." else "."),
            style = small(),
        )
    }
}
