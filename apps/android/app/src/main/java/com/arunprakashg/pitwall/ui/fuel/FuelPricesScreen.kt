package com.arunprakashg.pitwall.ui.fuel

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Fuels
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.FuelMath
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Tanks of a fuel, brim to brim, before its economy is worth comparing. */
private const val MIN_TANKS = 2

/** Each fuel's price per litre, which one is usual, and, once there are tanks of more than one, km per litre on each. */
@Composable
fun FuelPricesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val fills by remember { PitwallDb.get(context).garage().fillUps() }.collectAsState(initial = emptyList())
    val bikes = rememberBikeScope()
    var fuels by remember { mutableStateOf(Fuels.all(settings)) }
    var usual by remember { mutableStateOf(settings.usualFuel) }
    var edits by remember { mutableIntStateOf(0) }   // a typed price redraws the list
    var changing by remember { mutableStateOf(false) }
    val prices = remember(fills, fuels, edits) { fuels.associateWith { FuelPrice.of(it, settings, fills) } }

    DetailScaffold("Fuel prices", "fuel-prices", onBack, modifier) {
        BasicText(
            "Each fuel keeps the last price you paid. Fill-ups the app spots for you use your usual fuel until you change them.",
            style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text2),
        )
        Spacer(Modifier.height(22.dp))
        DataLabel("YOUR FUELS")
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1)) {
            fuels.forEach { f ->
                // The usual fuel always has a price, as rides are costed at it: Bengaluru's until the rider has one.
                val price = prices[f] ?: if (f == usual) FuelPrice.current(settings, null) else null
                PriceRow(f, f == usual, price, fills.any { it.fuel == f }) { v -> settings.setFuelPrice(f, v); edits++ }
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(c.text1.copy(alpha = 0.06f)))
            }
            AddFuel { name -> Fuels.add(settings, name)?.also { fuels = Fuels.all(settings) } }
        }
        Spacer(Modifier.height(22.dp))
        DataLabel("USUAL FUEL")
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(Fuels.label(usual), Modifier.weight(1f).testTag("usual-fuel"), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1))
                BasicText(
                    if (changing) "Done" else "Change",
                    Modifier.heightIn(min = 48.dp).clickable { changing = !changing }.padding(vertical = 14.dp).testTag("usual-change"),
                    style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2),
                )
            }
            if (changing) {
                FuelChips(fuels, usual, usual, onPick = { settings.usualFuel = it; usual = it; changing = false }, onAdd = { name ->
                    Fuels.add(settings, name)?.also { fuels = Fuels.all(settings) }
                })
                Spacer(Modifier.height(12.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        DataLabel("ECONOMY BY FUEL")
        Spacer(Modifier.height(10.dp))
        // Prices are the pump's, so every bike's fill-up counts; kilometres are one bike's.
        EconomyByFuel(fuels, usual, remember(fills, bikes) { fills.filter { f -> bikes?.own(f.bikeId) == true } })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PriceRow(fuel: String, usual: Boolean, price: FuelPrice?, used: Boolean, onSet: (Double) -> Unit) {
    val c = Pitwall.colors
    var typing by remember(fuel) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }   // closes the field once it loses focus
    LaunchedEffect(typing) { if (typing) focus.requestFocus() }
    // Taken from the price when typing starts, so saving each keystroke doesn't rewrite what is being typed.
    var text by remember(fuel, typing) { mutableStateOf(price?.perLitre?.let { "%.2f".format(Locale.US, it) } ?: "") }
    val day = price?.let { SimpleDateFormat("d MMM", Locale.UK).format(Date(it.atMs)) }
    val sub = listOfNotNull(
        "Usual".takeIf { usual },
        when (price?.source) {
            FuelPrice.Source.FillUp -> "last paid $day"
            FuelPrice.Source.Settings -> "your price, set $day"
            FuelPrice.Source.Default -> "${FuelPrice.DEFAULT_PLACE}'s, set yours"
            null -> if (used) "no price yet" else "not used yet"
        },
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClickLabel = "Set the price of ${Fuels.label(fuel)}") { typing = true }
            .padding(horizontal = 16.dp, vertical = 12.dp).testTag("price-$fuel"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(Fuels.label(fuel), style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
        }
        if (typing) {
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(c.bg2).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText("₹ ", style = Pitwall.type.numM.copy(fontSize = 16.sp, color = c.text2))
                BasicTextField(
                    text,
                    { v ->
                        text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(6)
                        text.replace(',', '.').toDoubleOrNull()?.takeIf { it in FuelPrice.MIN..FuelPrice.MAX }?.let(onSet)
                    },
                    Modifier.width(64.dp).focusRequester(focus)
                        .onFocusChanged { if (it.isFocused) focused = true else if (focused) { focused = false; typing = false } }
                        .testTag("price-$fuel-field").semantics { contentDescription = "${Fuels.label(fuel)} price in rupees a litre" },
                    singleLine = true,
                    textStyle = Pitwall.type.numM.copy(fontSize = 16.sp, color = c.text1, textAlign = TextAlign.End),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    cursorBrush = SolidColor(c.accent),
                )
            }
        } else if (price != null) {
            BasicText("₹ %.2f".format(Locale.US, price.perLitre), style = Pitwall.type.bodyStrong.copy(fontSize = 16.sp, color = c.text1))
        } else {
            BasicText("Set price", style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2))
        }
    }
}

@Composable
private fun AddFuel(onAdd: (String) -> String?) {
    val c = Pitwall.colors
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(naming) { if (naming) focus.requestFocus() }
    if (!naming) {
        BasicText(
            "+ Add a fuel",
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { naming = true }.padding(horizontal = 16.dp, vertical = 18.dp).testTag("add-fuel"),
            style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1),
        )
    } else {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                name, { name = it.take(Fuels.MAX_NAME) },
                Modifier.weight(1f).focusRequester(focus).testTag("add-fuel-name").semantics { contentDescription = "Fuel name" },
                singleLine = true,
                textStyle = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text1),
                cursorBrush = SolidColor(c.accent),
                decorationBox = { inner -> Box { if (name.isEmpty()) BasicText("Name it, such as Power 100", style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text3)); inner() } },
            )
            BasicText(
                "Add",
                Modifier.heightIn(min = 48.dp).clickable { if (onAdd(name) != null) { naming = false; name = "" } }.padding(horizontal = 12.dp, vertical = 14.dp).testTag("add-fuel-save"),
                style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.accent),
            )
        }
    }
}

/** Km per litre on each fuel with [MIN_TANKS] brim-to-brim tanks; until two fuels have them, what to do to get there. */
@Composable
private fun EconomyByFuel(fuels: List<String>, usual: String, fills: List<FillUp>) {
    val c = Pitwall.colors
    val byFuel = HashMap<String, MutableList<FuelMath.Leg>>().also { m -> FuelMath.legs(fills).forEach { leg -> leg.fuel?.let { m.getOrPut(it) { ArrayList() } += leg } } }
        .filterValues { it.size >= MIN_TANKS }
    if (byFuel.size >= 2) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.bg1).padding(horizontal = 16.dp, vertical = 6.dp).testTag("economy-by-fuel")) {
            fuels.filter { it in byFuel }.forEach { f ->
                val legs = byFuel.getValue(f)
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText(Fuels.label(f), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                        BasicText("${legs.size} tanks · ${Units.distText(legs.sumOf { it.km }.roundToInt(), " ")}", style = Pitwall.type.callout.copy(fontSize = 12.sp, color = c.text3))
                    }
                    BasicText(EconomyText.text(FuelMath.average(legs)!!), style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                }
            }
        }
        return
    }
    val next = fuels.firstOrNull { it != usual && it !in byFuel } ?: fuels.first { it != usual }
    val dash = c.text3.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxWidth().drawBehind {
            drawRoundRect(dash, cornerRadius = CornerRadius(20.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        }.padding(16.dp).testTag("economy-by-fuel"),
    ) {
        BasicText("Fill up with ${Fuels.label(next)} a few times to compare", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
        Spacer(Modifier.height(4.dp))
        BasicText(
            "Twistgrip will show km per litre on each fuel, so you can see if the premium is worth it. Fill to the brim each time.",
            style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2),
        )
    }
}
