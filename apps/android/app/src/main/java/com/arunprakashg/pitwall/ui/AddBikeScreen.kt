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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.ModelPicker
import com.arunprakashg.pitwall.ui.common.NEEDS_NEARBY
import com.arunprakashg.pitwall.ui.common.rememberAccess
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.launch

/**
 * Adding a bike, in three steps: say which model it is, name it, then pair it. Pairing is last because it is
 * also the connecting: the bike is added the moment Android's picker returns it, the link starts, and the step
 * follows the real link, so the cluster's pairing code turns up while the screen says it is connecting, and the
 * screen says Connected only once the bike streams. Pairing one that is already added opens it instead.
 */
@Composable
fun AddBikeScreen(onBack: () -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by produceState<Bike?>(null) { value = Bikes.active(context) }
    val link by BikeRepository.link.collectAsState()
    var modelId by rememberSaveable { mutableStateOf(Models.DEFAULT.id) }
    var name by rememberSaveable { mutableStateOf(Bikes.defaultName(Models.DEFAULT.id)) }
    var named by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var addedMac by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val label = name.trim().ifEmpty { Bikes.defaultName(modelId) }

    fun added(mac: String, pairedAs: String?) = scope.launch {
        val known = PitwallDb.get(context).bikes().byAddress(mac)
        if (known?.paired == true) {
            // Picked a bike that's already added: open it.
            Bikes.choose(context, known)
            onDone()
            return@launch
        }
        // A bike forgotten earlier keeps its name and model unless the rider changed them here; its rides come back.
        val useName = if (known != null && !named) known.name else label
        val useModel = if (known != null && !named && modelId == Models.DEFAULT.id) known.modelId else modelId
        Bikes.add(context, mac, pairedAs, useName, useModel)
        Pairing.refreshObserving(context)   // watch for it, with the fast scan armed, from now on
        addedMac = mac
        BikeService.stop(context)
        BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
        BikeService.start(context)   // it is switched on right now: connect, and let the cluster ask for its code
    }

    fun associate() {
        val activity = context as? ComponentActivity ?: return
        error = null
        picking = true
        Pairing.associate(activity, onAssociated = { a, n -> added(a.uppercase(), n) }) { ok, msg ->
            picking = false
            if (!ok) error = msg
        }
    }
    val nearby = rememberAccess(Access.Nearby, onRefused = { error = NEEDS_NEARBY }) { asked -> if (asked) associate() }

    val others = active?.name?.takeIf { addedMac == null }
    DetailScaffold(
        title = "Add a bike",
        tag = "add-bike-screen",
        onBack = onBack,
        modifier = modifier,
        subtitle = if (others != null) "Three steps. Your ${others.removePrefix("My ")} and its rides stay as they are." else "Three steps: say which model it is, name it, pair it.",
    ) {
        val done = addedMac != null
        Step(1, "Which bike is it?") {
            BasicText("Twistgrip can't tell from the bike itself, so you pick once. The list is the same as at first run.", style = body())
            Spacer(Modifier.height(12.dp))
            ModelPicker(pickedId = modelId) { m ->
                if (done) return@ModelPicker
                modelId = m.id
                if (!named) name = Bikes.defaultName(m.id)
            }
        }
        Step(2, "Name it") {
            DataLabel("NAME")
            Spacer(Modifier.height(8.dp))
            BikeNameField(name, { if (!done) { name = it; named = true } }, "add-name")
            Spacer(Modifier.height(10.dp))
            BasicText("Its rides, fuel log, trip meters and what Twistgrip learns stay with this bike.", style = body())
        }
        Step(3, "Pair and connect") {
            val mac = addedMac
            if (mac == null) {
                BasicText("Turn the key to ON, then tap Pair. Android lists the bikes nearby; pick the new one. The cluster may then show a code for Android to confirm.", style = body())
                Spacer(Modifier.height(14.dp))
                PillButton(if (picking) "Looking for bikes" else "Pair $label", enabled = !picking, onClick = { if (nearby.allowed) associate() else nearby.ask() }, modifier = Modifier.fillMaxWidth().testTag("add-pair"))
                error?.let { Spacer(Modifier.height(8.dp)); BasicText(it, Modifier.testTag("add-error"), style = body().copy(color = c.warn)) }
                if (others != null) {
                    Spacer(Modifier.height(10.dp))
                    BasicText("Picked the ${others.removePrefix("My ")} by mistake? Twistgrip sees it's already added and opens it instead.", style = body().copy(color = c.text3))
                }
            } else {
                val (title, sub, tone) = when (link) {
                    LinkState.STREAMING -> Triple("Connected", "The cluster is streaming. ••:${mac.takeLast(5)}", c.ok)
                    LinkState.CONNECTING -> Triple("Connecting", "If Android shows a pairing code, check it matches the cluster and confirm.", c.accent)
                    else -> Triple("Waiting for the bike", "Turn the key to ON. The cluster only connects with the ignition on.", c.text3)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("add-status")) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        BasicText(title, style = rowTitle().copy(fontSize = 15.sp))
                        BasicText(sub, style = body())
                    }
                }
                Spacer(Modifier.height(14.dp))
                PillButton(if (link == LinkState.STREAMING) "Done" else "Finish later", onClick = onDone, modifier = Modifier.fillMaxWidth().testTag("add-done"))
                if (link != LinkState.STREAMING) {
                    Spacer(Modifier.height(8.dp))
                    BasicText("$label is added. It connects on its own whenever it's switched on.", Modifier.fillMaxWidth(), style = body().copy(color = c.text3))
                }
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
