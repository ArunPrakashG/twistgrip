package com.arunprakashg.pitwall.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.ModelPicker
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch

/**
 * Adding a bike, in three steps: pair it, say which model it is, name it. Nothing changes for the bikes already
 * added until the last step. Pairing one that is already added opens it instead; leaving before the last step
 * undoes the pairing.
 */
@Composable
fun AddBikeScreen(onBack: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by produceState<Bike?>(null) { value = Bikes.active(context) }
    var address by rememberSaveable { mutableStateOf<String?>(null) }
    var pairedAs by rememberSaveable { mutableStateOf<String?>(null) }
    var modelId by rememberSaveable { mutableStateOf(Models.DEFAULT.id) }
    var name by rememberSaveable { mutableStateOf(Bikes.defaultName(Models.DEFAULT.id)) }
    var named by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val added = remember { booleanArrayOf(false) }

    // Paired here and then left: undo it, so a bike that was never added isn't watched for.
    DisposableEffect(Unit) {
        onDispose {
            val mac = address
            if (mac != null && !added[0]) scope.launch {
                val known = PitwallDb.get(context).bikes().byAddress(mac)
                if (known?.paired != true) Pairing.drop(context.applicationContext, mac)
            }
        }
    }

    LaunchedEffect(address) {
        val mac = address ?: return@LaunchedEffect
        val known = PitwallDb.get(context).bikes().byAddress(mac) ?: return@LaunchedEffect
        if (known.paired) {
            // Picked a bike that's already added: open it.
            added[0] = true
            Bikes.choose(context, known)
            onDone()
        } else {
            // A bike forgotten earlier: its name and model to start from, and its rides come back with it.
            modelId = known.modelId
            name = known.name
            named = true
        }
    }

    val others = active?.name
    DetailScaffold(
        title = "Add a bike",
        tag = "add-bike-screen",
        onBack = onBack,
        modifier = modifier,
        subtitle = if (others != null) "Three steps. Your ${others.removePrefix("My ")} and its rides stay as they are." else "Three steps: pair it, say which model it is, name it.",
    ) {
        Step(1, "Pair it") {
            BasicText("Switch the new bike on, then tap Pair. Android shows the bikes nearby; pick the new one.", style = body())
            Spacer(Modifier.height(14.dp))
            val mac = address
            if (mac == null) {
                PillButton("Pair", onClick = {
                    val activity = context as? ComponentActivity ?: return@PillButton
                    error = null
                    Pairing.associate(activity, onAssociated = { a, n -> address = a.uppercase(); pairedAs = n }) { ok, msg -> if (!ok) error = msg }
                }, modifier = Modifier.fillMaxWidth().testTag("add-pair"))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("add-paired")) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(c.ok))
                    Spacer(Modifier.width(8.dp))
                    BasicText("Paired as ${pairedAs ?: "a bike"} · ••:${mac.takeLast(5)}", style = rowTitle().copy(fontSize = 15.sp))
                }
            }
            error?.let { Spacer(Modifier.height(8.dp)); BasicText(it, style = body().copy(color = c.warn)) }
            if (others != null) {
                Spacer(Modifier.height(10.dp))
                BasicText("Picked the ${others.removePrefix("My ")} by mistake? Twistgrip sees it's already added and opens it instead.", style = body().copy(color = c.text3))
            }
        }
        Step(2, "Which bike is it?") {
            BasicText("Twistgrip can't tell from the bike itself, so you pick once. The list is the same as at first run.", style = body())
            Spacer(Modifier.height(12.dp))
            ModelPicker(pickedId = modelId) { m ->
                modelId = m.id
                if (!named) name = Bikes.defaultName(m.id)
            }
        }
        Step(3, "Name it") {
            DataLabel("NAME")
            Spacer(Modifier.height(8.dp))
            BikeNameField(name, { name = it; named = true }, "add-name")
            Spacer(Modifier.height(10.dp))
            BasicText("Its rides, fuel log, trip meters and what Twistgrip learns stay with this bike.", style = body())
            Spacer(Modifier.height(14.dp))
            val label = name.trim().ifEmpty { Bikes.defaultName(modelId) }
            PillButton("Add $label", enabled = address != null, onClick = {
                val mac = address ?: return@PillButton
                scope.launch {
                    Bikes.add(context, mac, pairedAs, label, modelId)
                    added[0] = true
                    if (Settings(context).autoConnect) {
                        BikeService.stop(context)
                        BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
                        BikeService.start(context)   // it is switched on right now
                    }
                    onDone()
                }
            }, modifier = Modifier.fillMaxWidth().testTag("add-confirm"))
            if (address == null) {
                Spacer(Modifier.height(8.dp))
                BasicText("Pair it first.", Modifier.fillMaxWidth(), style = body().copy(color = c.text3))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun body() = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp)

@Composable
private fun Step(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    val c = Pitwall.colors
    Row(Modifier.padding(top = 22.dp, bottom = 10.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
            BasicText("$n", style = rowTitle().copy(fontSize = 13.sp, color = c.bg0))
        }
        Spacer(Modifier.width(10.dp))
        BasicText(title, style = rowTitle().copy(fontSize = 17.sp))
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(16.dp), verticalArrangement = Arrangement.Top, content = content)
}
