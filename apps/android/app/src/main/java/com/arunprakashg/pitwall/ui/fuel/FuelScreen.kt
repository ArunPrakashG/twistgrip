package com.arunprakashg.pitwall.ui.fuel

import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.analytics.FuelFlow
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Fuels
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.StepButton
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.EconomyText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.FuelMath
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.logbook.rideTitle
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

const val TANK_LITRES = 11

private const val UNKNOWN = Telemetry.UNKNOWN

@Composable
fun FuelScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onOpenPrices: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val dao = remember { db.garage() }
    val bikes = rememberBikeScope()
    val everyFill by remember { dao.fillUps() }.collectAsState(initial = emptyList())
    val every by remember { db.rides().finished() }.collectAsState(initial = emptyList())
    val fills = remember(everyFill, bikes) { everyFill.filter { bikes.own(it.bikeId) } }
    val rides = remember(every, bikes) { every.filter { bikes.own(it.bikeId) } }
    val legs = remember(fills) { FuelMath.legs(fills) }
    val pct = Live.uprightFuelPct.intValue
    val range = Live.uprightRangeKm.intValue
    val sub = when {
        pct == UNKNOWN -> "Waiting for the bike"
        range < 0 -> "$pct%"
        else -> "$pct% · about $range km left"
    }

    // Refit the burn estimate against the gauge whenever the ride list changes.
    val settings = remember { Settings(context) }
    LaunchedEffect(rides) {
        val pairs = withContext(Dispatchers.IO) {
            rides.filter { (it.fuelUsedPct ?: 0) >= FuelFlow.MIN_DROP_PCT }.take(40).map {
                (it.fuelUsedPct!! / 100.0 * TANK_LITRES) to FuelFlow.rawLitres(db.rides().samples(it.id))
            }
        }
        FuelFlow.fit(pairs)?.let { settings.fuelScale = it.toFloat(); settings.fuelScaleRides = pairs.size; FuelFlow.scale = it }
    }
    var editing by remember { mutableStateOf<FillUp?>(null) }
    val scope = rememberCoroutineScope()
    val price = rememberFuelPrice()
    val detected = fills.firstOrNull { it.auto && System.currentTimeMillis() - it.atMs < DETECTED_BANNER_MS }

    DetailScaffold("Fuel & range", "fuel", onBack, modifier, subtitle = sub, leading = {
        Spacer(Modifier.width(14.dp))
        DataLabel("TANK $TANK_LITRES L")
    }) {
        Gauge()
        Spacer(Modifier.height(12.dp))
        if (detected != null && editing == null) {
            DetectedFill(detected, onCorrect = { editing = detected }, onRemove = { scope.launch { dao.deleteFillUp(detected.id) } })
            Spacer(Modifier.height(12.dp))
        }
        WhyStand()
        Spacer(Modifier.height(12.dp))
        Economy(rides)
        Spacer(Modifier.height(12.dp))
        Spend(fills, rides, price)
        Spacer(Modifier.height(12.dp))
        PricesLink(price, onOpenPrices)
        Spacer(Modifier.height(8.dp))
        val fitted = settings.fuelScaleRides
        BasicText(
            if (fitted >= FuelFlow.MIN_RIDES) "Live fuel burn is tuned to your gauge from $fitted rides (x${String.format(Locale.US, "%.2f", FuelFlow.scale)})."
            else "Live fuel burn is a model. It tunes itself once ${FuelFlow.MIN_RIDES} rides show a gauge drop of ${FuelFlow.MIN_DROP_PCT}% or more.",
            Modifier.padding(horizontal = 8.dp).testTag("fuel-calibration"),
            style = Pitwall.type.callout.copy(color = Pitwall.colors.text3),
        )
        Spacer(Modifier.height(12.dp))
        LogFillUp(
            fills,
            onSave = { f ->
                // A fill-up typed in replaces one Twistgrip logged from the gauge a moment ago.
                fills.filter { it.auto && f.atMs - it.atMs in 0..SUPERSEDE_MS }.forEach { dao.deleteFillUp(it.id) }
                dao.insert(f)
            },
        )
        Spacer(Modifier.height(12.dp))
        History(fills, legs, settings.usualFuel, onPick = { editing = it })
    }
    editing?.let { f ->
        FillUpSheet(
            f, "FILL-UP · " + SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(f.atMs)).uppercase(Locale.UK),
            onDismiss = { editing = null },
            onSave = { scope.launch { dao.update(it) }; editing = null },
            onRemove = { scope.launch { dao.deleteFillUp(it.id) }; editing = null },
        )
    }
}

/** The usual fuel's price, and the way to the prices of every fuel. */
@Composable
private fun PricesLink(price: FuelPrice, onOpen: () -> Unit) {
    val c = Pitwall.colors
    val usual = Settings(LocalContext.current).usualFuel
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).heightIn(min = 64.dp)
            .clickable(onClickLabel = "Open fuel prices", onClick = onOpen).padding(horizontal = 16.dp, vertical = 12.dp).testTag("fuel-prices-link"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText("Fuel prices", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
            BasicText("${Fuels.label(usual)} is your usual fuel", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
        BasicText("₹ %.2f".format(Locale.US, price.perLitre), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.width(6.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = c.text3)
    }
}

private const val DETECTED_BANNER_MS = 24 * 3600_000L
private const val SUPERSEDE_MS = 2 * 3600_000L

/** A fill-up Twistgrip logged from the fuel gauge, with the way to put the pump's litres in or take it out. */
@Composable
private fun DetectedFill(f: FillUp, onCorrect: () -> Unit, onRemove: () -> Unit) {
    val c = Pitwall.colors
    val at = SimpleDateFormat("HH:mm", Locale.UK).format(Date(f.atMs))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("fuel-jump")) {
        BasicText("Fill-up logged for you", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "The gauge jumped at $at, so Twistgrip logged about ${"%.1f".format(Locale.US, f.litres)} L" +
                (f.pricePerLitre?.let { " (₹ ${"%,.0f".format(Locale.US, it * f.litres)})" } ?: "") +
                ". The gauge reads in steps, so the pump's figure is better if you have it.",
            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            BasicText(
                "Use the pump's litres",
                Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onCorrect).testTag("fuel-jump-edit").padding(top = 12.dp),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.accent),
            )
            BasicText(
                "Not a fill-up",
                Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onRemove).testTag("fuel-jump-dismiss").padding(top = 12.dp),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.accent),
            )
        }
    }
}

/** What the fuel has cost: paid at the pump, what the rides burned, and the rupees a kilometre. */
@Composable
private fun Spend(fills: List<FillUp>, rides: List<Ride>, price: FuelPrice) {
    val c = Pitwall.colors
    val month = remember { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis }
    val paidMonth = FuelCost.paid(fills, month)
    val paidAll = FuelCost.paid(fills)
    val burnedMonth = FuelCost.rupees(rides.filter { it.startMs >= month }, rides, price)
    val kmpl = FuelCost.longRunKmpl(rides)
    Panel("Fuel cost", bold = true, trailing = { DataLabel(SimpleDateFormat("MMMM", Locale.UK).format(Date()).uppercase()) }) {
        // Spaced, and aligned on the figures, so a label that wraps doesn't run into the next one.
        Row(Modifier.fillMaxWidth().testTag("fuel-spend"), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            SpendFigure("PAID AT THE PUMP", if (paidMonth > 0) CostText.rs(paidMonth) else "--", Modifier.weight(1f))
            SpendFigure("BURNED RIDING", burnedMonth?.let { CostText.rs(it) } ?: "--", Modifier.weight(1f))
            SpendFigure("PER KM", kmpl?.let { CostText.perKm(price.perLitre / it) } ?: "--", Modifier.weight(0.9f))
        }
        Spacer(Modifier.height(8.dp))
        BasicText(
            if (paidAll > 0) "${CostText.rs(paidAll)} paid at the pump in all. Riding cost is the litres the gauge says you burned, at ${"₹ %.2f".format(Locale.US, price.perLitre)} a litre."
            else "Fill-ups you log, or that Twistgrip spots from the gauge, add up here. Riding cost is the litres the gauge says you burned.",
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text3),
        )
    }
}

@Composable
private fun SpendFigure(label: String, value: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(value, style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, color = c.text1), maxLines = 1)
    }
}

/** The tank drawn with its level, the big reading, and a switch between the upright and side-stand readings. */
@Composable
private fun Gauge() {
    val c = Pitwall.colors
    var stand by rememberSaveable { mutableStateOf(false) }
    val pct = if (stand) Live.standFuelPct.intValue else Live.uprightFuelPct.intValue
    val range = if (stand) Live.standRangeKm.intValue else Live.uprightRangeKm.intValue
    val low = pct in 0..15
    val measurer = rememberTextMeasurer()
    val labelStyle = Pitwall.type.label.copy(fontSize = 9.sp, color = c.text3)

    Canvas(Modifier.fillMaxWidth().height(210.dp).semantics { contentDescription = "Tank drawing" }) {
        val w = 216.dp.toPx().coerceAtMost(size.width * 0.66f)
        val h = 176.dp.toPx()
        val left = (size.width - w) / 2
        val top = 16.dp.toPx()
        val body = Path().apply {
            addRoundRect(RoundRect(Rect(left, top, left + w, top + h), topLeft = CornerRadius(w * 0.4f), topRight = CornerRadius(w * 0.4f), bottomLeft = CornerRadius(w * 0.2f), bottomRight = CornerRadius(w * 0.2f)))
        }
        val tw = w * 0.3f
        val tunnel = Path().apply {
            addRoundRect(RoundRect(Rect(left + (w - tw) / 2, top + h * 0.6f, left + (w + tw) / 2, top + h + 2f), topLeft = CornerRadius(tw * 0.3f), topRight = CornerRadius(tw * 0.3f)))
        }
        val tank = Path().apply { op(body, tunnel, PathOperation.Difference) }
        // Filler cap.
        drawRoundRect(c.bg2, Offset(left + w / 2 - 12.dp.toPx(), top - 9.dp.toPx()), Size(24.dp.toPx(), 12.dp.toPx()), CornerRadius(3.dp.toPx()))
        drawRoundRect(c.text3, Offset(left + w / 2 - 12.dp.toPx(), top - 9.dp.toPx()), Size(24.dp.toPx(), 12.dp.toPx()), CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx()))
        drawPath(tank, c.bg1)
        val levelY = if (pct == UNKNOWN) top + h else top + h * (1 - pct.coerceIn(0, 100) / 100f)
        if (pct != UNKNOWN) clipPath(tank) {
            // On the stand the fuel leans towards the sender, so the surface tilts.
            val tilt = if (stand) h * 0.06f else 0f
            val surface = Path().apply {
                val amp = 3.dp.toPx()
                moveTo(left, levelY - tilt)
                var x = 0f
                while (x <= w) {
                    val y = levelY - tilt + (tilt * 2 * x / w) + amp * sin(x / w * 4 * PI).toFloat()
                    lineTo(left + x, y); x += 4f
                }
                lineTo(left + w, top + h); lineTo(left, top + h); close()
            }
            val tone = if (low) c.warn else c.accent
            drawPath(surface, Brush.verticalGradient(listOf(tone, tone.copy(alpha = 0.7f)), startY = levelY - h * 0.1f, endY = top + h))
            drawRect(c.text1.copy(alpha = 0.06f), Offset(left, levelY - 6.dp.toPx() - tilt), Size(w, 6.dp.toPx()))
        }
        drawPath(tank, c.text3, style = Stroke(1.5.dp.toPx()))
        // The sender, a float on the left side of the tank.
        val sx = left + w * 0.12f
        drawLine(c.text3, Offset(sx, top + h * 0.12f), Offset(sx, top + h * 0.95f), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
        drawText(measurer, "SENDER", Offset(sx - 8.dp.toPx(), top + h * 0.06f - 6.dp.toPx()), style = labelStyle)
        if (pct != UNKNOWN) {
            val sy = levelY - (if (stand) h * 0.06f else 0f)
            drawCircle(c.bg0, 5.dp.toPx(), Offset(sx, sy))
            drawCircle(c.text1, 3.5.dp.toPx(), Offset(sx, sy))
        }
        // Scale on the right.
        val gx = left + w + 10.dp.toPx()
        listOf("F" to 0f, "¾" to 0.25f, "E" to 1f).forEach { (t, f) ->
            val y = top + h * f
            drawLine(c.text3, Offset(gx, y), Offset(gx + 8.dp.toPx(), y), 1.dp.toPx(), StrokeCap.Round)
            drawText(measurer, t, Offset(gx + 12.dp.toPx(), y - 6.dp.toPx()), style = labelStyle)
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {
        contentDescription = if (pct == UNKNOWN) "Fuel unknown" else "Fuel $pct percent, ${if (range < 0) "unknown" else range} kilometres range"
    }) {
        Column {
            Row(verticalAlignment = Alignment.Bottom) {
                BasicText(if (pct == UNKNOWN) "--" else "$pct", style = Pitwall.type.numL.copy(fontSize = 56.sp, lineHeight = 56.sp, color = if (low) c.warn else c.text1))
                BasicText("%", Modifier.padding(bottom = 4.dp), style = Pitwall.type.numL.copy(fontSize = 40.sp, lineHeight = 40.sp, color = if (low) c.warn else c.text1))
            }
            DataLabel(if (stand) "SIDE-STAND READING" else "UPRIGHT READING")
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.Bottom) {
                BasicText(if (range < 0) "--" else "$range", style = Pitwall.type.numM.copy(fontSize = 28.sp, color = c.text1))
                BasicText(" km", Modifier.padding(bottom = 3.dp), style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
            }
            DataLabel("RANGE")
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth().clip(Shapes.pill).background(c.bg1).padding(4.dp)) {
        listOf(false to "Upright", true to "On side stand").forEach { (s, label) ->
            Box(
                Modifier.weight(1f).height(36.dp).clip(Shapes.pill).background(if (stand == s) c.bg3 else c.bg1)
                    .selectable(stand == s, role = Role.RadioButton) { stand = s },
                contentAlignment = Alignment.Center,
            ) { BasicText(label, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = if (stand == s) c.text1 else c.text3)) }
        }
    }
}

/** Why Pitwall trusts the upright reading, with the last stand reading when there is one. */
@Composable
private fun WhyStand() {
    val c = Pitwall.colors
    val sp = Live.standFuelPct.intValue
    val sr = Live.standRangeKm.intValue
    val up = Live.uprightFuelPct.intValue
    val ur = Live.uprightRangeKm.intValue
    val at = Live.standAtMs.longValue
    val strong = SpanStyle(color = c.text1, fontWeight = FontWeight.SemiBold)
    val text = buildAnnotatedString {
        if (sp != UNKNOWN && up != UNKNOWN && at > 0 && sp > up) {
            append("At your ${SimpleDateFormat("HH:mm", Locale.UK).format(Date(at))} stop the cluster read ")
            withStyle(strong) { append("$sp%" + if (sr >= 0) " and $sr km" else "") }
            append(" on the stand, then ")
            withStyle(strong) { append("$up%" + if (ur >= 0) " and $ur km" else "") }
            append(" upright. ")
        }
        append("Fuel likely pools over the sender as the bike leans, so Twistgrip keeps the upright reading.")
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("why-stand")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = c.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            BasicText("Why the stand reads high", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        }
        Spacer(Modifier.height(8.dp))
        BasicText(text, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2))
    }
}

private data class RideEconomy(val ride: Ride, val kmpl: Double)

/** Economy of the last ten rides, from the fuel each one used. */
@Composable
private fun Economy(rides: List<Ride>) {
    val c = Pitwall.colors
    val pts = remember(rides) {
        rides.mapNotNull { r -> EconomyText.ofRide(r)?.takeIf { r.distanceKm >= 1 }?.let { RideEconomy(r, it) } }
            .take(10).reversed()
    }
    val avg = if (pts.size < 2) null else pts.sumOf { it.ride.distanceKm } / pts.sumOf { it.ride.distanceKm / it.kmpl }
    var picked by remember(pts.size) { mutableIntStateOf(pts.lastIndex) }
    Panel("Economy", bold = true, trailing = {
        if (avg != null) Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Average ${EconomyText.spoken(avg)}"
        }.testTag("fuel-economy")) {
            BasicText(EconomyText.value(avg), style = Pitwall.type.numM.copy(fontSize = 18.sp, color = c.text1))
            BasicText(" ${EconomyText.unit} avg", Modifier.padding(bottom = 1.dp), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
    }) {
        if (pts.size < 2) {
            BasicText("Ride a couple of times to see what the bike returns.", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2))
            return@Panel
        }
        BasicText("Last ${pts.size} rides · tap a point", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        Spacer(Modifier.height(14.dp))
        val lo = pts.minOf { it.kmpl } - 1
        val hi = pts.maxOf { it.kmpl } + 1
        Canvas(
            Modifier.fillMaxWidth().height(110.dp).testTag("economy-chart")
                .semantics { contentDescription = "Economy of the last ${pts.size} rides" }
                .pointerInput(pts) {
                    detectTapGestures { o -> picked = ((o.x / size.width) * (pts.size - 1)).roundToInt().coerceIn(0, pts.lastIndex) }
                },
        ) {
            val pad = 8.dp.toPx()
            fun x(i: Int) = pad + (size.width - pad * 2) * i / (pts.size - 1)
            fun y(v: Double) = (pad + (size.height - pad * 2) * (1 - (v - lo) / (hi - lo))).toFloat()
            val line = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(x(i), y(p.kmpl)) else lineTo(x(i), y(p.kmpl)) } }
            val area = Path().apply { addPath(line); lineTo(x(pts.lastIndex), size.height); lineTo(x(0), size.height); close() }
            drawPath(area, Brush.verticalGradient(listOf(c.accent.copy(alpha = 0.18f), c.accent.copy(alpha = 0f))))
            avg?.let { a ->
                drawLine(c.text3, Offset(0f, y(a)), Offset(size.width, y(a)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
            }
            drawPath(line, c.accent, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            pts.forEachIndexed { i, p ->
                val o = Offset(x(i), y(p.kmpl))
                if (i == picked) drawCircle(c.accent.copy(alpha = 0.25f), 9.dp.toPx(), o)
                drawCircle(c.bg1, 4.dp.toPx(), o)
                drawCircle(c.accent, 4.dp.toPx(), o, style = Stroke(1.5.dp.toPx()))
                if (i == picked) drawCircle(c.accent, 3.dp.toPx(), o)
            }
        }
        Spacer(Modifier.height(6.dp))
        val fmt = remember { SimpleDateFormat("d MMM", Locale.UK) }
        Row(Modifier.fillMaxWidth()) {
            DataLabel(fmt.format(Date(pts.first().ride.startMs)).uppercase())
            Spacer(Modifier.weight(1f))
            if (pts.size > 2) DataLabel(fmt.format(Date(pts[pts.size / 2].ride.startMs)).uppercase())
            Spacer(Modifier.weight(1f))
            DataLabel(fmt.format(Date(pts.last().ride.startMs)).uppercase())
        }
        pts.getOrNull(picked)?.let { p ->
            Spacer(Modifier.height(8.dp))
            BasicText(
                buildAnnotatedString {
                    append("${fmt.format(Date(p.ride.startMs))} · ${rideTitle(p.ride)} · ")
                    withStyle(SpanStyle(color = c.text1, fontWeight = FontWeight.SemiBold)) { append(EconomyText.text(p.kmpl)) }
                },
                Modifier.testTag("economy-picked"),
                style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text2),
            )
        }
    }
}

/** The amount with a stepper, the fuel, its price per litre from last time or Settings, and the bike's own odometer. */
@Composable
private fun LogFillUp(fills: List<FillUp>, onSave: suspend (FillUp) -> Unit) {
    val c = Pitwall.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    var fuels by remember { mutableStateOf(Fuels.all(settings)) }
    var fuel by rememberSaveable { mutableStateOf(settings.usualFuel) }
    // What this fuel cost last time, or the price set for it if that is newer; the usual fuel falls back to Bengaluru's.
    val known = FuelPrice.of(fuel, settings, fills)
    val lastPrice = known?.perLitre ?: if (fuel == settings.usualFuel) FuelPrice.current(settings, null).perLitre else null
    // The rider pays in rupees, so the amount is what gets typed; litres follow from the price.
    var amount by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable(lastPrice, fuel) { mutableStateOf(lastPrice?.let { "%.2f".format(Locale.US, it) } ?: "") }
    var full by rememberSaveable { mutableStateOf(true) }
    val amt = amount.replace(',', '.').toDoubleOrNull()
    val p = price.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    // Litres are the amount over the price, to 0.01 L.
    val l = if (amt != null && p != null) Math.round(amt / p * 100) / 100.0 else null
    // What filling from the upright reading would cost: the hint.
    val pct = Live.uprightFuelPct.intValue
    val guessRs = if (pct == UNKNOWN || p == null) null else Math.round((100 - pct) / 100.0 * TANK_LITRES * p / 10) * 10
    fun step(by: Int) { amount = ((amt ?: guessRs?.toDouble() ?: 0.0) + by).coerceIn(0.0, 5000.0).let { "%.0f".format(Locale.US, it) } }

    Panel("Log a fill-up", bold = true) {
        BasicText(
            "Enter what you paid; the litres are worked out from the price, and the odometer comes from the bike.",
            style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3),
        )
        Spacer(Modifier.height(14.dp))
        FuelChips(fuels, settings.usualFuel, fuel, onPick = { fuel = it }, onAdd = { name -> Fuels.add(settings, name).also { fuels = Fuels.all(settings) } })
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton(Icons.Outlined.Remove, "Less money") { step(-50) }
            Row(Modifier.widthIn(min = 92.dp).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Bottom) {
                BasicText("₹ ", style = Pitwall.type.numM.copy(fontSize = 24.sp, color = c.text1))
                BasicTextField(
                    amount, { amount = it.take(6) },
                    Modifier.width(IntrinsicSize.Min).widthIn(min = 24.dp).testTag("fill-amount").semantics { contentDescription = "Amount paid in rupees" },
                    singleLine = true,
                    textStyle = Pitwall.type.numM.copy(fontSize = 24.sp, color = c.text1, textAlign = TextAlign.End),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    cursorBrush = SolidColor(c.accent),
                    decorationBox = { inner -> Box(contentAlignment = Alignment.CenterEnd) { if (amount.isEmpty()) BasicText(guessRs?.toString() ?: "0", style = Pitwall.type.numM.copy(fontSize = 24.sp, color = c.text3)); inner() } },
                )
            }
            StepButton(Icons.Outlined.Add, "More money") { step(50) }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                BasicText(if (l != null) "%.2f L".format(Locale.US, l) else "-- L", Modifier.testTag("fill-litres"), style = Pitwall.type.numM.copy(fontSize = 20.sp, color = c.text1))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("at ₹ ", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3))
                    BasicTextField(
                        price, { price = it.take(6) },
                        Modifier.width(44.dp).testTag("fill-price").semantics { contentDescription = "Price per litre" },
                        singleLine = true,
                        textStyle = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text1, textAlign = TextAlign.End),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        cursorBrush = SolidColor(c.accent),
                        decorationBox = { inner -> Box(contentAlignment = Alignment.CenterEnd) { if (price.isEmpty()) BasicText("--", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3)); inner() } },
                    )
                    BasicText(" per litre", style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        BrimRow(full) { full = it }
        Spacer(Modifier.height(10.dp))
        PillButton("Save fill-up", enabled = l != null && l > 0 && l <= 30 && p != null, onClick = {
            val odo = Live.odoDeciKm.intValue.takeIf { it != UNKNOWN }?.let { it / 10.0 }
            val f = FillUp(atMs = System.currentTimeMillis(), odoKm = odo, litres = l!!, pricePerLitre = p, full = full, fuel = fuel, bikeId = com.arunprakashg.pitwall.data.Bikes.current(context))
            scope.launch { onSave(f) }
            amount = ""
        }, modifier = Modifier.fillMaxWidth().testTag("fill-save"))
    }
}

@Composable
private fun History(fills: List<FillUp>, legs: List<FuelMath.Leg>, usual: String, onPick: (FillUp) -> Unit) {
    val c = Pitwall.colors
    if (fills.isEmpty()) return
    val byId = legs.associateBy { it.fill.id }
    val fmt = remember { SimpleDateFormat("d MMM", Locale.UK) }
    val month = remember { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis }
    val spent = fills.filter { it.atMs >= month }.sumOf { (it.pricePerLitre ?: 0.0) * it.litres }
    Panel("Fill-ups", bold = true, trailing = {
        DataLabel(SimpleDateFormat("MMMM", Locale.UK).format(Date()).uppercase() + if (spent > 0) " · ₹ ${"%,.0f".format(Locale.US, spent)}" else "")
    }) {
        fills.forEach { f ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            val leg = byId[f.id]
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(onClickLabel = "Edit this fill-up") { onPick(f) }.semantics(mergeDescendants = true) {}.testTag("fill-up"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    BasicText(fmt.format(Date(f.atMs)), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    BasicText(
                        (if (f.fuel != usual) "${Fuels.label(f.fuel)} · " else "") + when {
                            f.auto && leg == null -> "Logged from the gauge"
                            leg != null -> "%,.0f km since the last fill".format(Locale.US, leg.km) + if (f.auto) " · from the gauge" else ""
                            !f.full -> "Top-up"
                            f.odoKm != null -> "At %,.0f km".format(Locale.US, f.odoKm)
                            else -> "Full tank"
                        },
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    BasicText("%.1f L".format(Locale.US, f.litres), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    val tail = listOfNotNull(f.pricePerLitre?.let { "₹ %,.0f".format(Locale.US, it * f.litres) }, leg?.let { EconomyText.text(it.kmpl) })
                    if (tail.isNotEmpty()) BasicText(tail.joinToString(" · "), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                }
            }
        }
    }
}
