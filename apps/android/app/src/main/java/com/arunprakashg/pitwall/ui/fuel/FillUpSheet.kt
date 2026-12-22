package com.arunprakashg.pitwall.ui.fuel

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.Fuels
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.ui.common.CostText
import java.util.Locale

private fun price2(v: Double) = "%.2f".format(Locale.US, v)

/** "6.72" as the pump printed it, "6.5" and "10.0" when that says it all. */
private fun litresText(l: Double) = "%.2f".format(Locale.US, l).removeSuffix("0")

/**
 * One fill-up to put right: which fuel went in, the pump's litres and price, and whether the tank
 * was brimmed; or to remove, when the gauge was wrong. [heading] says where it was, such as
 * "FUEL STOP · 17:25".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FillUpSheet(fill: FillUp, heading: String, onDismiss: () -> Unit, onSave: (FillUp) -> Unit, onRemove: (FillUp) -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val fills by remember { PitwallDb.get(context).garage().fillUps() }.collectAsState(initial = null)
    val others = fills.orEmpty().filter { it.id != fill.id }
    var fuels by remember { mutableStateOf(Fuels.all(settings)) }
    val usual = settings.usualFuel

    var fuel by rememberSaveable(fill.id) { mutableStateOf(fill.fuel) }
    var litres by rememberSaveable(fill.id) { mutableStateOf(litresText(fill.litres)) }
    var price by rememberSaveable(fill.id) { mutableStateOf(fill.pricePerLitre?.let(::price2) ?: "") }
    var full by rememberSaveable(fill.id) { mutableStateOf(fill.full) }
    // Once the rider types litres they are the pump's, even when they match what the gauge said.
    var typed by rememberSaveable(fill.id) { mutableStateOf(false) }
    // A fill-up without a price takes its fuel's last one once the log has loaded.
    LaunchedEffect(fills == null) {
        if (fills != null && price.isEmpty()) FuelPrice.of(fuel, settings, others)?.let { price = price2(it.perLitre) }
    }
    fun pick(f: String) {
        fuel = f
        val own = fill.pricePerLitre
        // The log as it is now: the sheet's own window can hold on to the lambda from before it loaded.
        val now = fills.orEmpty().filter { it.id != fill.id }
        price = if (f == fill.fuel && own != null) price2(own) else FuelPrice.of(f, settings, now)?.perLitre?.let(::price2) ?: ""
    }

    val l = litres.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it <= 30 }
    val p = price.replace(',', '.').toDoubleOrNull()?.takeIf { it in FuelPrice.MIN..FuelPrice.MAX }
    val priceOk = price.isBlank() || p != null
    val fromGauge = fill.auto && !typed
    val known = FuelPrice.of(fuel, settings, others)
    val priceSub = when {
        price.isBlank() -> "per litre, type it"
        known?.source == FuelPrice.Source.FillUp && known.perLitre == p -> "per litre, your last ${Fuels.label(fuel)}"
        known?.source == FuelPrice.Source.Settings && known.perLitre == p -> "per litre, your price"
        else -> "per litre"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1,
        contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("fill-sheet")) {
            DataLabel(heading)
            Spacer(Modifier.height(6.dp))
            BasicText(
                "${if (fromGauge) "About " else ""}${litresText(l ?: fill.litres)} L went in",
                style = Pitwall.type.titleM.copy(fontSize = 24.sp, color = c.text1),
            )
            if (fill.auto) {
                Spacer(Modifier.height(6.dp))
                BasicText(
                    (if (fill.fromPct != null && fill.toPct != null) "The gauge went from ${fill.fromPct}% to ${fill.toPct}%. " else "Logged from the gauge. ") +
                        "It reads in steps, so type the pump's litres if you have them. Until then it isn't counted as paid.",
                    style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = c.text2),
                )
            }
            Spacer(Modifier.height(18.dp))
            DataLabel("FUEL")
            Spacer(Modifier.height(10.dp))
            FuelChips(fuels, usual, fuel, onPick = ::pick, onAdd = { name -> Fuels.add(settings, name).also { fuels = Fuels.all(settings) } })
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Figure("LITRES", litres, { litres = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(5); typed = true }, " L",
                    if (fromGauge) "from the gauge" else "from the pump", "Litres", "fill-sheet-litres", Modifier.weight(1f))
                Figure("PRICE", price, { price = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6) }, "",
                    priceSub, "Price per litre in rupees", "fill-sheet-price", Modifier.weight(1f), prefix = "₹ ")
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText("Paid", Modifier.weight(1f), style = Pitwall.type.body.copy(fontSize = 15.sp, color = c.text2))
                BasicText(
                    if (l == null || p == null) "--" else if (fromGauge) CostText.about(l * p) else CostText.rs(l * p),
                    Modifier.testTag("fill-sheet-paid"),
                    style = Pitwall.type.numM.copy(fontSize = 24.sp, color = c.text1),
                )
            }
            Spacer(Modifier.height(4.dp))
            BrimRow(full) { full = it }
            Spacer(Modifier.height(14.dp))
            PillButton(
                "Save",
                onClick = { onSave(fill.copy(fuel = fuel, litres = if (typed) l!! else fill.litres, pricePerLitre = p, full = full, auto = fromGauge)) },
                modifier = Modifier.fillMaxWidth().testTag("fill-sheet-save"),
                enabled = l != null && priceOk,
            )
            BasicText(
                "Not a fill-up, remove it",
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onRemove(fill) }.padding(top = 14.dp).testTag("fill-sheet-remove"),
                style = Pitwall.type.callout.copy(fontSize = 14.sp, color = c.text2, textDecoration = TextDecoration.Underline, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
            )
        }
    }
}

@Composable
private fun Figure(
    label: String, value: String, onValue: (String) -> Unit, unit: String, sub: String, words: String, tag: String,
    modifier: Modifier, prefix: String = "",
) {
    val c = Pitwall.colors
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(c.bg2).padding(14.dp)) {
        DataLabel(label)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            if (prefix.isNotEmpty()) BasicText(prefix, style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1))
            BasicTextField(
                value, onValue,
                Modifier.weight(1f, fill = false).width(androidx.compose.foundation.layout.IntrinsicSize.Min).testTag(tag).semantics { contentDescription = words },
                singleLine = true,
                textStyle = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text1),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                cursorBrush = SolidColor(c.accent),
                decorationBox = { inner -> Box { if (value.isEmpty()) BasicText("--", style = Pitwall.type.numM.copy(fontSize = 22.sp, color = c.text3)); inner() } },
            )
            if (unit.isNotEmpty()) BasicText(unit, Modifier.padding(bottom = 2.dp), style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
        }
        Spacer(Modifier.height(2.dp))
        BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 11.sp, color = c.text3), maxLines = 1)
    }
}
