package com.arunprakashg.pitwall.ui.costs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.RunningCost
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseKind
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.CostText
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.Reads
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rememberFuelPrice
import com.arunprakashg.pitwall.ui.common.rememberLast
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch
import java.util.Locale

/** The active bike's expenses, or null while they load. */
@Composable
internal fun rememberExpenses(): List<Expense>? {
    val context = LocalContext.current
    val bikes = rememberBikeScope()
    val every by remember { PitwallDb.get(context).expenses().all() }.collectAsState(initial = null)
    return remember(every, bikes) { bikes?.let { b -> every?.filter { b.own(it.bikeId) } } }
}

/** What the active bike costs, from its own [fills], [rides] and [expenses]; null until a fill-up has an odometer reading. */
@Composable
internal fun rememberRunningCost(fills: List<FillUp>, rides: List<Ride>, expenses: List<Expense>): RunningCost? {
    val price = rememberFuelPrice()
    val odo = LastKnown.odoDeciKm.intValue
    val today = DocumentReminders.today()
    return remember(fills, rides, expenses, price, odo, today) {
        RunningCost.of(fills, expenses, odo.takeIf { it != Telemetry.UNKNOWN }?.let { it / 10.0 }, FuelCost.longRunKmpl(rides, fills), price.perLitre, today)
    }
}

/** "₹ 4.48", marked when much of it is worked out; "--" until there is enough to go by. */
internal fun costPerKm(cost: RunningCost?): String =
    if (cost == null || !cost.ready) "--" else (if (cost.estimated) "≈\u00A0" else "") + CostText.each(cost.perKm(cost.spentRs!!))

/** What the bike costs a kilometre, fuel and everything else apart, and the expenses behind it. */
@Composable
fun RunningCostsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val db = remember { PitwallDb.get(context) }
    val scope = rememberCoroutineScope()
    val bikes = rememberBikeScope()
    val everyFill = rememberLast(Reads.FILLS) { db.garage().fillUps() }
    val everyRide = rememberLast(Reads.RIDES) { db.rides().finished() }
    val fills = remember(everyFill, bikes) { bikes?.let { b -> everyFill?.filter { b.own(it.bikeId) } } }
    val rides = remember(everyRide, bikes) { bikes?.let { b -> everyRide?.filter(b::counts) } }
    val expenses = rememberExpenses()
    val cost = rememberRunningCost(fills.orEmpty(), rides.orEmpty(), expenses.orEmpty())
    val today = DocumentReminders.today()
    var bike by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(bikes?.active) { bike = Bikes.active(context)?.name }
    var editing by remember { mutableStateOf<Expense?>(null) }

    DetailScaffold(
        "Running costs", "running-costs", onBack, modifier,
        subtitle = listOfNotNull(bike, cost?.let { "since ${DocumentReminders.shortDate(it.since, today)}" }).joinToString(" · ").replaceFirstChar(Char::uppercase).ifEmpty { null },
    ) {
        if (fills == null || rides == null || expenses == null) { LoadingBlock(220.dp); return@DetailScaffold }
        Figure(cost)
        if (cost != null && cost.ready) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("SPENT", (if (cost.estimated) "≈\u00A0" else "") + CostText.rs(cost.spentRs!!), null, "cost-spent", Modifier.weight(1f))
                Tile("RIDDEN", "%,.0f".format(Locale.US, Units.dist(cost.riddenKm)), Units.distUnit, "cost-ridden", Modifier.weight(1f))
            }
        }
        SectionHeader("EXPENSES")
        GroupCard {
            if (expenses.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                BasicText("Nothing yet", style = rowTitle())
                BasicText("Services, tyres, insurance and repairs go here", style = rowSub())
            }
            expenses.forEachIndexed { i, e -> ExpenseRow(e, cost, first = i == 0) { editing = e } }
        }
        Spacer(Modifier.height(14.dp))
        PillButton(
            "Add an expense", { editing = Expense(kind = ExpenseKind.Service.key, amountRs = 0.0, paidDay = today.toEpochDay(), bikeId = Bikes.current(context)) },
            Modifier.fillMaxWidth().testTag("expense-add"), minHeight = 56.dp,
        )
        Spacer(Modifier.height(14.dp))
        BasicText(
            if (cost != null && !cost.ready && cost.riddenKm < RunningCost.MIN_KM) "One tank over a few ${Units.distSpoken} gives a wild figure, so it waits."
            else "Fuel comes from the fill-ups, up to the last full tank. Since then it's worked out from the bike's usual economy. " +
                "The distance comes from the bike's odometer, so rides without the phone count too. What the bike cost to buy is left out.",
            Modifier.padding(horizontal = 4.dp).testTag("cost-note"), style = rowSub().copy(lineHeight = 17.sp),
        )
    }
    editing?.let { e ->
        ExpenseSheet(
            e, cost?.since, onDismiss = { editing = null },
            onSave = { scope.launch { if (it.id == 0L) db.expenses().insert(it) else db.expenses().update(it) }; editing = null },
            onDelete = { scope.launch { db.expenses().delete(it.id) }; editing = null },
        )
    }
}

@Composable
private fun Figure(cost: RunningCost?) {
    val c = Pitwall.colors
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(18.dp)) {
        DataLabel(if (Units.miles) "COST PER MILE" else "COST PER KM")
        Spacer(Modifier.height(8.dp))
        BasicText(costPerKm(cost), Modifier.testTag("cost-per-km"), style = Pitwall.type.numL.copy(color = if (cost?.ready == true) c.text1 else c.text3))
        if (cost == null || !cost.ready) {
            Spacer(Modifier.height(10.dp))
            BasicText(
                when {
                    cost == null -> "Log a full tank with the bike connected, and the count starts there."
                    cost.riddenKm < RunningCost.MIN_KM ->
                        "Shows after ${Units.distText(RunningCost.MIN_KM)}. You've ridden ${Units.distText(cost.riddenKm.toInt())} since the first ${if (cost.fromFirstFill) "fill-up" else "full tank"} you logged."
                    else -> "Fill the tank once more and log it, and Twistgrip knows what the fuel cost."
                },
                Modifier.testTag("cost-waits"), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp),
            )
            return@Column
        }
        val fuel = cost.fuelRs!!
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (fuel > 0) Box(Modifier.weight(fuel.toFloat()).height(12.dp).clip(CircleShape).background(c.accentFill))
            if (cost.otherRs > 0) Box(Modifier.weight(cost.otherRs.toFloat()).height(12.dp).clip(CircleShape).background(c.text1))
        }
        Spacer(Modifier.height(4.dp))
        Part("Fuel", c.accentFill, (if (cost.estimated) "≈\u00A0" else "") + CostText.each(cost.perKm(fuel)), "cost-fuel")
        Part("Everything else", c.text1, CostText.each(cost.perKm(cost.otherRs)), "cost-other")
    }
}

@Composable
private fun Part(name: String, dot: Color, value: String, tag: String) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().padding(top = 8.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        BasicText(name, Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1))
        BasicText(value, Modifier.testTag(tag), style = Pitwall.type.numM.copy(fontSize = 18.sp, lineHeight = 22.sp, color = c.text1))
    }
}

@Composable
private fun Tile(label: String, value: String, unit: String?, tag: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg0).border(1.dp, c.bg3, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, Modifier.testTag(tag), style = Pitwall.type.numM.copy(fontSize = 24.sp, color = c.text1), maxLines = 1)
            if (unit != null) BasicText(" $unit", Modifier.padding(bottom = 3.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        }
    }
}

@Composable
private fun ExpenseRow(e: Expense, cost: RunningCost?, first: Boolean, onOpen: () -> Unit) {
    val c = Pitwall.colors
    val today = DocumentReminders.today()
    val counted = RunningCost.counted(e, cost?.since, today)
    val insurance = e.what == ExpenseKind.Insurance
    // One paid before the count starts is kept and shown in full, and says that it isn't in the figure.
    val early = cost != null && !insurance && e.paidOn < cost.since
    val sub = listOfNotNull(
        DocumentReminders.shortDate(e.paidOn, today),
        if (insurance) "${CostText.rs(e.amountRs)} for ${e.months ?: 12} ${if (e.months == 1) "month" else "months"}" else null,
        e.note,
        if (early) "not counted, before ${DocumentReminders.shortDate(cost.since, today)}" else null,
    ).joinToString(" · ")
    if (!first) RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = "Change", onClick = onOpen).testTag("expense-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(e.what.label, style = rowTitle())
            BasicText(sub, style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        BasicText(CostText.rs(if (insurance) counted.rs else e.amountRs), style = Pitwall.type.numM.copy(fontSize = 19.sp, lineHeight = 24.sp, color = if (early) c.text3 else c.text1))
    }
}
