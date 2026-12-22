package com.arunprakashg.pitwall.ui.fuel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.GaugePoint.LeftOut
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "0.11 L", as the tank's size has it. */
private fun rough(litres: Double) = "%.2f L".format(Locale.US, litres)
private fun fine(litres: Double) = "%.3f".format(Locale.US, litres)

/** On Fuel: what 1% of this bike's gauge holds, or how far off knowing that is. [month] is this month's rides. */
@Composable
internal fun GaugeCard(bikeId: Long, month: List<Ride>, onOpen: () -> Unit) {
    val c = Pitwall.colors
    val learned = GaugePoint.learned[bikeId] ?: return
    val tank = GaugePoint.fromTank(Settings(LocalContext.current).modelId)
    val point = learned.point
    val used = learned.used.size
    val off = GaugePoint.isOff(bikeId)
    Panel(
        "Your gauge", Modifier.testTag("gauge-card"), bold = true,
        trailing = {
            when {
                point == null && learned.enough -> DataLabel("NOT USED YET")
                point == null -> DataLabel("$used OF ${GaugePoint.MIN_FILLS} FILL-UPS")
                off -> DataLabel("OFF")
                else -> DataLabel("MEASURED", color = c.accent)
            }
        },
    ) {
        if (point == null) {
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(GaugePoint.MIN_FILLS) { Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (it < used) c.accent else c.bg3)) }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Figure("1% HOLDS", "${fine(point.litres)} L", Modifier.weight(1f))
                Figure("FROM", "${point.fillUps} fill-ups", Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(12.dp))
        val words = when {
            point == null && learned.enough ->
                "Your last $used fill-ups give ${"%.2f".format(Locale.US, learned.lowest)} to ${rough(learned.highest)} for 1%, too far apart to trust. Check the litres on them, or keep logging."
            point == null -> {
                val more = GaugePoint.MIN_FILLS - used
                "Until it knows your gauge, Twistgrip takes 1% as ${rough(tank)}, from the tank's size. Log what the pump says for " +
                    (if (used == 0) "three fill-ups" else if (more == 2) "two more fill-ups" else "one more fill-up") + " and it can measure it."
            }
            off -> "Switched off, so 1% is ${rough(tank)}, from the tank's size."
            else -> {
                // What it changes, on riding the rider knows: the same rides by the tank's size.
                val mine = EconomyText.ofRides(month.filter { it.origin != RideOrigin.DEMO })
                val before = mine?.let { it * point.litres / tank }
                "The tank's size says ${rough(tank)}." +
                    if (mine == null || EconomyText.value(mine) == EconomyText.value(before!!)) ""
                    else " With your gauge, ${SimpleDateFormat("MMMM", Locale.UK).format(Date())} reads ${EconomyText.text(mine)}, not ${EconomyText.value(before)}."
            }
        }
        BasicText(words, Modifier.testTag("gauge-words"), style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 21.sp, color = c.text2))
    }
    if (learned.enough) {
        Spacer(Modifier.height(12.dp))
        GroupCard {
            if (point == null) NavRow("Check the fill-ups", null, null, "gauge-open", onOpen, first = true)
            else NavRow("How it was worked out", "${point.fillUps} fill-ups, ${fine(learned.lowest)} to ${fine(learned.highest)} L", null, "gauge-open", onOpen, first = true)
        }
    }
    val note = when {
        !learned.enough -> "A fill-up counts when the litres come from the rider and the gauge rose by ${GaugePoint.MIN_RISE} points or more. Brim-full ones don't count: a gauge at 100% can't show the last litres."
        point != null && !off -> "Used for every ride on this bike, past and new: economy, litres burned and what they cost. Each bike has its own."
        else -> null
    }
    note?.let { Footnote(it) }
}

@Composable
private fun Footnote(text: String) = BasicText(
    text, Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp),
    style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = Pitwall.colors.text3),
)

@Composable
private fun Figure(label: String, value: String, modifier: Modifier) {
    val c = Pitwall.colors
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(c.bg0).border(1.dp, c.bg3, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
    ) {
        DataLabel(label)
        Spacer(Modifier.height(4.dp))
        BasicText(value, style = Pitwall.type.numM.copy(fontSize = 26.sp, lineHeight = 30.sp, color = c.text1))
    }
}

/** How [GaugePoint] got its figure: the fill-ups it counts, the ones it leaves out and why, and the switch. */
@Composable
fun GaugeScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val dao = remember { PitwallDb.get(context).garage() }
    val scope = rememberCoroutineScope()
    val bikes = rememberBikeScope()
    val bikeId = bikes?.active ?: GaugePoint.NO_BIKE
    val learned = GaugePoint.learned[bikeId]
    var editing by remember { mutableStateOf<FillUp?>(null) }

    DetailScaffold("Your gauge", "gauge", onBack, modifier, subtitle = "Litres from the pump, divided by how far the gauge rose.") {
        if (bikes == null || learned == null) return@DetailScaffold
        if (learned.used.isNotEmpty()) GroupCard {
            learned.used.forEachIndexed { i, r ->
                val f = r.fill
                FillRow(f, "${litres(f)} · ${f.fromPct}% to ${f.toPct}%", first = i == 0, tag = "gauge-used", onClick = { editing = f }) {
                    BasicText(
                        fine(r.litres), Modifier.semantics { contentDescription = "${fine(r.litres)} litres for 1 percent" },
                        style = Pitwall.type.numM.copy(fontSize = 18.sp, color = c.text1),
                    )
                }
            }
        }
        val out = learned.leftOut.take(LEFT_OUT_SHOWN)
        if (out.isNotEmpty()) {
            SectionHeader("LEFT OUT")
            GroupCard {
                out.forEachIndexed { i, (f, why) ->
                    FillRow(f, why.words(), first = i == 0, tag = "gauge-left-out", onClick = { editing = f }) {
                        BasicText((if (f.auto) "≈ " else "") + litres(f), style = rowSub().copy(fontSize = 13.sp))
                    }
                }
            }
            if (learned.leftOut.size > out.size) Footnote("The latest ${out.size} of ${learned.leftOut.size}.")
        }
        val point = learned.point
        if (point != null) {
            SectionHeader("USE IT")
            GroupCard {
                SwitchRow(
                    "Use my gauge", "Off goes back to the tank's size: 1% is ${rough(GaugePoint.fromTank(Settings(context).modelId))}",
                    checked = !GaugePoint.isOff(bikeId), tag = "gauge-use", first = true,
                ) { GaugePoint.use(context, bikeId, it) }
            }
        }
        Footnote(
            (if (point == null) "Not used until at least two in three of them are close to the middle one. " else "") +
                "Uses the middle value, so one wrong receipt doesn't move it much. Follows the last ${GaugePoint.FOLLOWS} fill-ups.",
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

private const val LEFT_OUT_SHOWN = 6

private fun litres(f: FillUp) = (if (f.auto) "%.1f L" else "%.2f L").format(Locale.US, f.litres)

private fun LeftOut.words() = when (this) {
    LeftOut.NOT_READ -> "The gauge wasn't read before and after it"
    LeftOut.GUESS -> "Its litres are a guess from the gauge. Type the pump's to count it"
    LeftOut.BRIM -> "Filled to the brim, so the gauge can't show it all"
    LeftOut.SMALL_RISE -> "The gauge rose by less than ${GaugePoint.MIN_RISE} points"
    LeftOut.OLDER -> "Older than the last ${GaugePoint.FOLLOWS} that count"
}

/** A fill-up; tapping it opens it, so wrong litres can be put right here. */
@Composable
private fun FillRow(f: FillUp, sub: String, first: Boolean, tag: String, onClick: () -> Unit, end: @Composable () -> Unit) {
    if (!first) RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = "Edit this fill-up", onClick = onClick).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(Clock.format("d MMM", f.atMs), style = rowTitle())
            BasicText(sub, style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        end()
    }
}
