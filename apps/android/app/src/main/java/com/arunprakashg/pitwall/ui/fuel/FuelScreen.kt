package com.arunprakashg.pitwall.ui.fuel

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.gaugeLitres
import com.arunprakashg.pitwall.analytics.FuelFlow
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.priceSource
import com.arunprakashg.pitwall.data.Fuels
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.StepButton
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.EconomyText
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.FuelMath
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.costs.costPerKm
import com.arunprakashg.pitwall.ui.costs.rememberExpenses
import com.arunprakashg.pitwall.ui.costs.rememberRunningCost
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import androidx.compose.ui.draw.alpha
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.ui.common.FuelBars
import com.arunprakashg.pitwall.ui.common.barsText
import com.arunprakashg.pitwall.ui.common.barsTone
import com.arunprakashg.pitwall.ui.common.rememberScooter
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.insights.InsightMath
import com.arunprakashg.pitwall.ui.common.Panel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private const val UNKNOWN = Telemetry.UNKNOWN

@Composable
fun FuelScreen(onBack: () -> Unit, modifier: Modifier = Modifier, onOpenPrices: () -> Unit = {}, onOpenGauge: () -> Unit = {}, onOpenCosts: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val dao = remember { db.garage() }
    val bikes = rememberBikeScope()
    val everyFill = rememberLast(Reads.FILLS) { dao.fillUps() }
    val every = rememberLast(Reads.RIDES) { db.rides().finished() }
    // Spend and the history hold their places until the fill-ups and rides are read, so nothing jumps below them.
    val loaded = everyFill != null && every != null && bikes != null
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill?.filter { b.own(it.bikeId) } }.orEmpty() }
    val rides = remember(every, bikes) { bikes?.let { b -> every?.filter(b::counts) }.orEmpty() }
    val legs = remember(fills) { FuelMath.legs(fills) }
    val pct = Live.uprightFuelPct.intValue
    val range = Live.uprightRangeKm.intValue
    val scooter = rememberScooter()
    val sub = when {
        scooter != null -> "Your scooter sends fuel as bars, not as a percentage."
        pct == UNKNOWN && Live.sideStand.intValue == 1 -> "Lift the bike off its stand to read the fuel"
        pct == UNKNOWN -> "Waiting for the bike"
        range < 0 -> "$pct%"
        else -> "$pct% · about ${Units.distText(range, " ")} left"
    }

    // Refit the burn estimate against the gauge whenever the ride list, or what a point of the gauge holds, changes.
    // Too few of the bike's own rides puts it back to the plain estimate, so a fit made from demo rides doesn't stay.
    val settings = remember { Settings(context) }
    val gauges = GaugePoint.points
    LaunchedEffect(rides, gauges) {
        if (!loaded || scooter != null) return@LaunchedEffect
        val pairs = withContext(Dispatchers.IO) {
            rides.filter { it.fuelUsedPct != null && it.origin != RideOrigin.DEMO }.take(40).map { it.gaugeLitres!! to FuelFlow.rawLitres(db.rides().samples(it.id)) }
                .filter { it.second > 0 }
        }
        if (bikes?.active.let { it != null && it != settings.bikeId }) return@LaunchedEffect   // another bike became the active one meanwhile
        val fit = FuelFlow.fit(pairs, GaugePoint.litres(settings))
        settings.fuelScale = (fit ?: 1.0).toFloat()
        settings.fuelScaleRides = if (fit == null) 0 else pairs.size
        FuelFlow.scale = fit ?: 1.0
    }
    var editing by remember { mutableStateOf<FillUp?>(null) }
    var logging by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val price = rememberFuelPrice()
    val cost = rememberRunningCost(fills, rides, rememberExpenses().orEmpty())
    val monthStart = remember { InsightMath.monthStart() }
    val detected = fills.firstOrNull { it.auto && System.currentTimeMillis() - it.atMs < DETECTED_BANNER_MS }

    DetailScaffold("Fuel & range", "fuel", onBack, modifier, subtitle = sub, leading = {
        if (scooter == null) {
            Spacer(Modifier.width(14.dp))
            DataLabel("TANK ${settings.model.tankLitres} L")
        }
    }) {
        if (scooter != null) BarsCard(scooter) else Gauge()
        Spacer(Modifier.height(12.dp))
        if (!loaded) LoadingBlock(180.dp)
        if (loaded && detected != null && editing == null) {
            DetectedFill(detected, onCorrect = { editing = detected }, onRemove = { scope.launch { dao.deleteFillUp(detected.id) } })
            Spacer(Modifier.height(12.dp))
        }
        if (loaded) {
            if (scooter != null) {
                PumpMileage(FuelMath.average(legs.filter { it.measured }))
                Spacer(Modifier.height(12.dp))
            }
            Spend(fills, rides, price, bars = scooter != null)
            if (scooter == null) {
                Spacer(Modifier.height(12.dp))
                GaugeCard(bikes.active ?: GaugePoint.NO_BIKE, rides.filter { it.startMs >= monthStart }, onOpenGauge)
            }
        }
        Spacer(Modifier.height(12.dp))
        CostLinks(costPerKm(cost), price, onOpenCosts, onOpenPrices)
        Spacer(Modifier.height(12.dp))
        PillButton(
            "Log a fill-up", onClick = { logging = true },
            modifier = Modifier.fillMaxWidth().testTag("fill-log"),
            leading = Icons.Outlined.LocalGasStation,
        )
        Spacer(Modifier.height(12.dp))
        if (loaded) History(fills, legs, settings.usualFuel, onPick = { editing = it }) else LoadingBlock(140.dp)
    }
    if (logging) {
        LogFillUpSheet(
            fills,
            onDismiss = { logging = false },
            onSave = { f ->
                // Saved in the screen's scope: the sheet's own goes away as it closes.
                scope.launch {
                    // A fill-up typed in replaces one Twistgrip logged from the gauge a moment ago, and keeps what the gauge
                    // read: with the pump's litres that says what 1% holds. With two of them, nobody knows which the litres are for.
                    val seen = fills.filter { it.auto && f.atMs - it.atMs in 0..SUPERSEDE_MS }
                    seen.forEach { dao.deleteFillUp(it.id) }
                    dao.insert(seen.singleOrNull()?.let { f.copy(fromPct = it.fromPct, toPct = it.toPct) } ?: f)
                }
                logging = false
            },
        )
    }
    editing?.let { f ->
        FillUpSheet(
            f, "FILL-UP · " + Clock.format("d MMM, ${Clock.hm}", f.atMs).uppercase(Locale.UK),
            onDismiss = { editing = null },
            onSave = { scope.launch { dao.update(it) }; editing = null },
            onRemove = { scope.launch { dao.deleteFillUp(it.id) }; editing = null },
        )
    }
}

/** What the bike costs in all, and the usual fuel's price, each with the page behind it. */
@Composable
private fun CostLinks(cost: String, price: FuelPrice, onOpenCosts: () -> Unit, onOpenPrices: () -> Unit) {
    val usual = Settings(LocalContext.current).usualFuel
    GroupCard {
        CostLink("Running costs", "Fuel, services, tyres and the rest", cost, " / ${Units.distUnit}", "running-costs-link", "Open running costs", onOpenCosts)
        RowDivider()
        CostLink("Fuel prices", "${Fuels.label(usual)} is your usual fuel", CostText.perLitre(price.perLitre), "", "fuel-prices-link", "Open fuel prices", onOpenPrices)
    }
}

@Composable
private fun CostLink(title: String, sub: String, value: String, unit: String, tag: String, opens: String, onOpen: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = opens, onClick = onOpen).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(title, style = rowTitle())
            BasicText(sub, style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 19.sp, lineHeight = 24.sp, color = c.text1))
        if (unit.isNotEmpty() && value != "--") BasicText(unit, style = rowSub())
    }
}

private const val DETECTED_BANNER_MS = 24 * 3600_000L
private const val SUPERSEDE_MS = 2 * 3600_000L

/** A fill-up Twistgrip logged from the fuel gauge, with the way to put the pump's litres in or take it out. */
@Composable
private fun DetectedFill(f: FillUp, onCorrect: () -> Unit, onRemove: () -> Unit) {
    val c = Pitwall.colors
    val at = Clock.time(f.atMs)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("fuel-jump")) {
        BasicText("Fill-up logged for you", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.height(6.dp))
        BasicText(
            "The gauge jumped at $at, so Twistgrip logged about ${"%.1f".format(Locale.US, f.litres)} L" +
                (CostText.of(f)?.let { " ($it)" } ?: "") +
                ". The gauge reads in steps, so it isn't counted as paid until you type the pump's litres.",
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

/** A scooter's fuel: the bars it sends, and nothing worked out from them. */
@Composable
private fun BarsCard(scooter: ModelProfile) {
    val c = Pitwall.colors
    val bars = Live.barsOrLast()
    val last = Live.fuelBars.intValue == UNKNOWN && bars != UNKNOWN
    Column(
        Modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp)
            .semantics(mergeDescendants = true) { contentDescription = if (bars == UNKNOWN) "Fuel, no reading yet" else "Fuel, ${barsText(bars, scooter.fuelBars)}${if (last) ", last read at key-off" else ""}" }
            .testTag("fuel-bars"),
    ) {
        DataLabel("FUEL")
        Spacer(Modifier.height(6.dp))
        FlowRow(verticalArrangement = Arrangement.Bottom) {
            BasicText(if (bars == UNKNOWN) "--" else "$bars", style = Pitwall.type.numL.copy(color = if (last) c.text2 else barsTone(bars, c.text1, c.warn)))
            BasicText(" of ${scooter.fuelBars} bars", Modifier.align(Alignment.Bottom).padding(bottom = 6.dp), style = Pitwall.type.bodyStrong.copy(color = c.text3))
        }
        Spacer(Modifier.height(14.dp))
        FuelBars(bars, scooter.fuelBars, Modifier.alpha(if (last) 0.55f else 1f))
        if (bars == UNKNOWN || last) {
            Spacer(Modifier.height(10.dp))
            BasicText(
                if (last) "Last read at key-off" + (LastKnown.ago()?.let { ", $it" } ?: "") else "No reading yet. It fills in once your scooter is on.",
                Modifier.testTag("fuel-bars-note"), style = rowSub(),
            )
        }
    }
}

/** The mileage from the pump's own litres, which a scooter's bars are too coarse to give. */
@Composable
private fun PumpMileage(kmpl: Double?) {
    val c = Pitwall.colors
    Panel("Mileage", bold = true) {
        Row(Modifier.semantics(mergeDescendants = true) {}.testTag("pump-mileage"), verticalAlignment = Alignment.Bottom) {
            BasicText(kmpl?.let { EconomyText.value(it) } ?: "--", style = Pitwall.type.numM.copy(fontSize = 32.sp, lineHeight = 36.sp, color = c.text1))
            BasicText(" ${EconomyText.unit}", Modifier.padding(bottom = 4.dp), style = Pitwall.type.bodyStrong.copy(color = c.text3))
        }
        Spacer(Modifier.height(4.dp))
        BasicText(if (kmpl != null) "From your fill-ups, full tank to full tank" else "Log two full tanks and it shows here", style = rowSub())
    }
    Spacer(Modifier.height(10.dp))
    BasicText(
        "No litres left and no range here: a bar is too coarse to work them out.",
        Modifier.padding(horizontal = 4.dp).testTag("bars-coarse"), style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text3),
    )
}

/** What the fuel has cost: paid at the pump, what the rides burned, and the rupees a kilometre. */
@Composable
private fun Spend(fills: List<FillUp>, rides: List<Ride>, price: FuelPrice, bars: Boolean) {
    val c = Pitwall.colors
    val month = remember { InsightMath.monthStart() }
    val paidMonth = FuelCost.paid(fills, month)
    val paidAll = FuelCost.paid(fills)
    val guessed = fills.count { it.auto && it.atMs >= month }
    val kmpl = FuelCost.longRunKmpl(rides, fills)
    val burnedMonth = FuelCost.rupees(rides.filter { it.startMs >= month }, kmpl, price)
    Panel("Fuel cost", bold = true, trailing = { DataLabel(SimpleDateFormat("MMMM", Locale.UK).format(Date()).uppercase()) }) {
        SpendFigures(
            listOf(
                "PAID AT THE PUMP" to if (paidMonth > 0) CostText.rs(paidMonth) else "--",
                "BURNED RIDING" to (burnedMonth?.let { CostText.about(it) } ?: "--"),
                "PER ${Units.distUnit.uppercase()}" to (kmpl?.let { "≈\u00A0" + CostText.perKm(price.perLitre / it) } ?: "--"),
            ),
        )
        Spacer(Modifier.height(8.dp))
        val note = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text3)
        BasicText(
            (if (paidAll > 0) "${CostText.rs(paidAll)} paid at the pump in all." else "Fill-ups you log add up here.") + when (guessed) {
                0 -> ""
                1 -> " One this month was read off the gauge; open it and type the pump's litres to count it."
                else -> " $guessed this month were read off the gauge; open them and type the pump's litres to count them."
            },
            Modifier.testTag("paid-note"), style = note,
        )
        Spacer(Modifier.height(4.dp))
        BasicText(
            "≈\u00A0is an estimate: litres from ${if (bars) "the distance and your fill-ups" else "the gauge, or from the distance on short rides"}, at ${CostText.perLitre(price.perLitre)} a litre, ${priceSource(price)}.",
            Modifier.testTag("burned-note"), style = note,
        )
    }
}

/** The figures side by side in equal columns; with large text or a narrow phone they run on to the next line instead of being cut. */
@Composable
private fun SpendFigures(figures: List<Pair<String, String>>) {
    val style = Pitwall.type.bodyStrong.copy(fontSize = 18.sp, color = Pitwall.colors.text1)
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("fuel-spend")) {
        val gap = 8.dp
        val column = with(LocalDensity.current) { ((maxWidth - gap * (figures.size - 1)) / figures.size).toPx() }
        val fits = figures.all { (_, value) -> measurer.measure(value, style, maxLines = 1).size.width <= column }
        if (fits) {
            // Aligned on the figures, so a label that wraps doesn't push its own down.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
                figures.forEach { (label, value) -> SpendFigure(label, value, style, Modifier.weight(1f)) }
            }
        } else {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                figures.forEach { (label, value) -> SpendFigure(label, value, style) }
            }
        }
    }
}

@Composable
private fun SpendFigure(label: String, value: String, style: TextStyle, modifier: Modifier = Modifier) {
    Column(modifier) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(value, style = style, maxLines = 1)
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
        contentDescription = if (pct == UNKNOWN) "Fuel unknown" else "Fuel $pct percent, ${if (range < 0) "unknown range" else "${Units.dist(range)} ${Units.distSpoken} range"}"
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
                BasicText(if (range < 0) "--" else "${Units.dist(range)}", style = Pitwall.type.numM.copy(fontSize = 28.sp, color = c.text1))
                BasicText(" ${Units.distUnit}", Modifier.padding(bottom = 3.dp), style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
            }
            DataLabel("RANGE")
        }
    }
    Spacer(Modifier.height(14.dp))
    var why by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(Shapes.pill).background(c.bg1).padding(4.dp)) {
            listOf(false to "Upright", true to "On side stand").forEach { (s, label) ->
                Box(
                    Modifier.weight(1f).heightIn(min = 36.dp).clip(Shapes.pill).background(if (stand == s) c.bg3 else c.bg1)
                        .selectable(stand == s, role = Role.RadioButton) { stand = s }.padding(horizontal = 6.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // Wraps rather than clips at a large font size.
                    BasicText(label, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = if (stand == s) c.text1 else c.text3, textAlign = TextAlign.Center))
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier.size(48.dp).clip(CircleShape).toggleable(why, role = Role.Button, onValueChange = { why = it }).testTag("why-stand-info"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Info, contentDescription = "About the side-stand reading", tint = if (why) c.accent else c.text2, modifier = Modifier.size(20.dp)) }
    }
    if (why) {
        Spacer(Modifier.height(12.dp))
        WhyStand()
    }
}

/** Why Pitwall trusts the upright reading, with the last stand reading when there is one. Opened by the ⓘ beside the stand switch. */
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
            append("At your ${Clock.time(at)} stop the cluster read ")
            withStyle(strong) { append("$sp%" + if (sr >= 0) " and ${Units.distText(sr)}" else "") }
            append(" on the stand, then ")
            withStyle(strong) { append("$up%" + if (ur >= 0) " and ${Units.distText(ur)}" else "") }
            append(" upright. ")
        }
        append("Fuel likely pools over the sender as the bike leans, so Twistgrip keeps the upright reading.")
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(16.dp).testTag("why-stand")) {
        BasicText("Why the stand reads high", Modifier.semantics { heading() }, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.height(8.dp))
        BasicText(text, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2))
    }
}

/**
 * A sheet to log a fill-up: the amount with a stepper, the fuel, its price per litre from last time
 * or Settings, and the bike's own odometer. [onSave] gets the fill-up and closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogFillUpSheet(fills: List<FillUp>, onDismiss: () -> Unit, onSave: (FillUp) -> Unit) {
    val c = Pitwall.colors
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
    val guessRs = if (pct == UNKNOWN || p == null) null else Math.round((100 - pct) / 100.0 * settings.model.tankLitres * p / 10) * 10
    // The bike's odometer now, else where it stood when the bike was last connected.
    val live = Live.odoDeciKm.intValue.takeIf { it != UNKNOWN && Live.source == Source.Bike }
    val odo = Live.ownOdoDeciKm().takeIf { it != UNKNOWN }
    fun step(by: Int) { amount = ((amt ?: guessRs?.toDouble() ?: 0.0) + by).coerceIn(0.0, 5000.0).let { "%.0f".format(Locale.US, it) } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1,
        contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("log-fill-sheet")) {
            BasicText("Log a fill-up", Modifier.semantics { heading() }, style = Pitwall.type.titleM.copy(fontSize = 24.sp, color = c.text1))
            Spacer(Modifier.height(6.dp))
            BasicText(
                "Enter what you paid; the litres are worked out from the price. " + when {
                    live != null -> "The odometer comes from the bike."
                    odo != null -> "The bike isn't connected, so this goes in at ${Units.distText((odo / 10.0).roundToInt(), " ")}, read ${LastKnown.ago() ?: "last time"}."
                    else -> "Twistgrip hasn't read this bike's odometer yet, so this one won't get a km per litre of its own."
                },
                Modifier.testTag("fill-odo"),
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
                val f = FillUp(atMs = System.currentTimeMillis(), odoKm = odo?.let { it / 10.0 }, litres = l!!, pricePerLitre = p, full = full, fuel = fuel, bikeId = com.arunprakashg.pitwall.data.Bikes.current(context))
                onSave(f)
                amount = ""
            }, modifier = Modifier.fillMaxWidth().testTag("fill-save"))
        }
    }
}

@Composable
private fun History(fills: List<FillUp>, legs: List<FuelMath.Leg>, usual: String, onPick: (FillUp) -> Unit) {
    val c = Pitwall.colors
    if (fills.isEmpty()) return
    val byId = legs.associateBy { it.fill.id }
    val fmt = remember { SimpleDateFormat("d MMM", Locale.UK) }
    val month = remember { Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis }
    val spent = FuelCost.paid(fills, month)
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
                            leg != null -> Units.distText(leg.km.roundToInt(), " ") + (if (leg.fills > 1) " on ${leg.fills} fill-ups" else " since the last fill") + if (f.auto) " · from the gauge" else ""
                            !f.full -> "Top-up"
                            else -> f.odoKm?.let { "At ${Units.distText(it.roundToInt(), " ")}" } ?: "Full tank"
                        },
                        style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3),
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    BasicText((if (f.auto) "≈ " else "") + "%.1f L".format(Locale.US, f.litres), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                    val tail = listOfNotNull(CostText.of(f), leg?.let { EconomyText.text(it.kmpl) })
                    if (tail.isNotEmpty()) BasicText(tail.joinToString(" · "), style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                }
            }
        }
    }
}
