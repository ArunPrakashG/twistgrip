package com.arunprakashg.pitwall.ui.insights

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.documents.Standing
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.largeText
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.documents.color
import com.arunprakashg.pitwall.ui.health.ownOdoKm
import com.arunprakashg.pitwall.ui.health.rememberChainCare
import com.arunprakashg.pitwall.ui.health.shown
import java.util.Locale
import kotlin.math.roundToInt

/** Where one part of the bike's upkeep stands. */
private enum class Care { Good, Soon, Due, Unknown }

@Composable
private fun Care.color() = when (this) {
    Care.Good -> Pitwall.colors.ok
    Care.Soon, Care.Due -> Pitwall.colors.warn
    Care.Unknown -> Pitwall.colors.text3
}

/** How well the bike is looked after: the chain's record, then the chain, service, battery and papers as they stand. */
@Composable
internal fun Upkeep(onOpenHealth: () -> Unit) {
    val context = LocalContext.current
    // A scooter has a belt: nothing to lube.
    val hasChain = rememberScooter() == null
    val chain = rememberChainCare().let { if (hasChain) it else it.copy(lubes = emptyList()) }
    val plan = remember(ServicePlan.changes.intValue, Bikes.active.longValue) { ServicePlan.of(Settings(context)) }
    val days = remember(BatteryLog.changes.longValue) { BatteryLog.all().takeLast(14).size }
    val drop = remember(BatteryLog.changes.longValue) { BatteryLog.restingDrop() }
    LaunchedEffect(Unit) { Documents.load(context) }
    val all by Documents.all.collectAsState()
    val today = DocumentReminders.today()
    val paper = all.orEmpty().filter { (it.bikeId == null || it.bikeId == Bikes.active.longValue) && it.until != null }.minByOrNull { it.until!! }

    val odo = ownOdoKm()
    val chainToGo = odo?.let(chain::toGoKm)
    val chainCare = when {
        chainToGo == null -> Care.Unknown
        chainToGo <= 0 -> Care.Due
        chainToGo <= ChainCare.SOON_KM -> Care.Soon
        else -> Care.Good
    }
    // The bike's own reminder, never the demo's.
    val flag = if (Live.source == Source.Bike) Live.serviceOrLast() else LastKnown.serviceDue.intValue
    val flagged = flag != Telemetry.UNKNOWN && flag != 0
    val serviceToGo = odo?.let { plan?.toGoKm(it) }
    val serviceCare = when {
        flagged || (serviceToGo != null && serviceToGo <= 0) -> Care.Due
        serviceToGo == null -> Care.Unknown
        serviceToGo <= ServicePlan.SOON_KM -> Care.Soon
        else -> Care.Good
    }
    val batteryCare = when {
        days < 3 || drop == null -> Care.Unknown
        drop.first - drop.second >= 1.0 -> Care.Due
        else -> Care.Good
    }

    if (chain.last == null && plan == null) {
        Section("UPKEEP", "insight-upkeep") {
            BasicText(
                "Log ${if (hasChain) "a chain lube or a service" else "a service"} on Bike health, and this shows how well the bike is looked after.",
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open Bike health", onClick = onOpenHealth).testTag("upkeep-start"),
                style = Pitwall.type.callout.copy(color = Pitwall.colors.text2),
            )
        }
    } else {
        Section("UPKEEP", "insight-upkeep") {
            BasicText(
                headline(chain, chainCare, serviceCare, batteryCare, paper?.standing(today)), Modifier.testTag("upkeep-headline"),
                style = Pitwall.type.titleM.copy(fontSize = 26.sp, lineHeight = 32.sp, color = Pitwall.colors.text1),
            )
            Line(sentence(chain, chainToGo, serviceToGo, serviceCare), Modifier.testTag("upkeep-line"))
            if (chain.gaps.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                LubeBars(chain, odo?.let(chain::sinceKm))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    GroupCard(Modifier.testTag("upkeep-rows")) {
        if (hasChain) CareRow(
            "Chain", if (chain.last == null) "No lube logged" else "Every ${Units.distText(chain.everyKm)}",
            when { chain.last == null -> "Not set"; chainCare == Care.Unknown -> "Waiting"; chainCare == Care.Due -> "Due"; chainCare == Care.Soon -> "Soon"; else -> "On track" },
            chainCare.color(), "upkeep-chain", onOpenHealth, first = true,
        )
        CareRow(
            "Service", if (plan == null) "None logged" else "Last at ${Units.distText(plan.lastKm.roundToInt())}",
            when {
                serviceCare == Care.Due -> "Due"
                plan == null -> "Not set"
                serviceToGo == null -> "Waiting"
                else -> "${Units.distText(serviceToGo.roundToInt())} to go"
            },
            serviceCare.color(), "upkeep-service", onOpenHealth, first = !hasChain,
        )
        CareRow(
            "Battery", "Resting voltage, last 14 days",
            when (batteryCare) { Care.Unknown -> "Not enough days yet"; Care.Good -> "Steady"; else -> "Weakening" },
            batteryCare.color(), "upkeep-battery", onOpenHealth,
        )
        CareRow("Papers", paperLine(paper, today), paperLeft(paper, today), paper?.standing(today)?.color(Pitwall.colors.ok) ?: Pitwall.colors.text3, "upkeep-papers", onOpenHealth)
    }
}

/** The one thing to say about it all. What is due now outranks a good record. */
private fun headline(chain: ChainCare, chainNow: Care, service: Care, battery: Care, paper: Standing?): String {
    val gaps = chain.gaps.takeLast(ChainCare.SHOWN)
    val good = gaps.count { !chain.late(it) }
    return when {
        listOf(chainNow, service, battery).any { it == Care.Due } || paper == Standing.RanOut -> "Needs a look"
        gaps.isEmpty() -> if (chainNow == Care.Unknown && service == Care.Unknown) "Waiting for the bike" else "On track"
        good >= gaps.size * 0.8 -> "Well looked after"
        good * 2 >= gaps.size -> "Mostly on time"
        else -> "Chain often late"
    }
}

private fun sentence(chain: ChainCare, chainToGo: Double?, serviceToGo: Double?, service: Care): String {
    val gaps = chain.gaps.takeLast(ChainCare.SHOWN)
    val good = gaps.count { !chain.late(it) }
    val record = when {
        gaps.isEmpty() -> null
        gaps.size == 1 -> if (good == 1) "Chain lubed on time the last time." else "Chain lubed late the last time."
        else -> "Chain lubed on time $good of the last ${gaps.size} times."
    }
    val due = listOfNotNull(
        chainToGo?.takeIf { it <= 0 }?.let { "The chain lube is ${Units.distText((-it).roundToInt())} past." },
        if (service == Care.Due) "The service is due." else null,
    )
    // Only what the bike's odometer can count to.
    val next = listOfNotNull(chainToGo?.let { "chain" to it }, serviceToGo?.let { "service" to it }).filter { it.second > 0 }.minByOrNull { it.second }
        ?.let { (what, km) -> "Next up: $what in ${Units.distText(km.roundToInt())}." }
    return (listOfNotNull(record) + due.ifEmpty { listOfNotNull(next) }).ifEmpty { listOf("The bike hasn't sent its odometer yet, so there is nothing to count from.") }.joinToString(" ")
}

private fun paperLine(d: BikeDocument?, today: java.time.LocalDate) = when {
    d == null -> "Insurance, PUC and licence"
    d.standing(today) == Standing.RanOut -> "${d.title} ended ${DocumentReminders.shortDate(d.until!!, today)}"
    else -> "${d.title} ends ${DocumentReminders.shortDate(d.until!!, today)}"
}

private fun paperLeft(d: BikeDocument?, today: java.time.LocalDate): String {
    val left = d?.daysLeft(today) ?: return "None added"
    return when { left < 0 -> "Ran out"; left == 0L -> "Last day"; left == 1L -> "1 day left"; else -> "$left days left" }
}

@Composable
private fun CareRow(title: String, sub: String, value: String, color: Color, tag: String, onClick: () -> Unit, first: Boolean = false) {
    val large = largeText()
    val style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = color)
    if (!first) RowDivider()
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle())
            BasicText(sub, style = rowSub())
            if (large) BasicText(value, Modifier.padding(top = 2.dp), style = style)
        }
        if (!large) BasicText(value, Modifier.padding(start = 12.dp), style = style)
    }
}

/** How far apart the last lubes were, against the rider's own distance; the last bar is still growing. */
@Composable
private fun LubeBars(chain: ChainCare, sinceKm: Double?) {
    val c = Pitwall.colors
    val gaps = chain.gaps.takeLast(if (largeText()) 3 else ChainCare.SHOWN)
    val bars = gaps + listOfNotNull(sinceKm)
    val most = maxOf(bars.max(), chain.everyKm.toDouble())
    fun figure(km: Double) = String.format(Locale.US, "%.0f", Units.dist(km))
    val said = "${Units.distSpoken.replaceFirstChar { it.uppercase() }} between the last lubes: ${gaps.joinToString { figure(it) }}." + (sinceKm?.let { " ${figure(it)} since the last one." } ?: "")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = said }.testTag("upkeep-bars")) {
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
            style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp),
        )
    }
}
