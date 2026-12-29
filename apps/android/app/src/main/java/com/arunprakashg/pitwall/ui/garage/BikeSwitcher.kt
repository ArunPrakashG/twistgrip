package com.arunprakashg.pitwall.ui.garage

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Switches to [bike] by hand and drops a half-made link to the one before it. False while another bike is connected. */
internal suspend fun switchTo(context: Context, bike: Bike): Boolean {
    if (!Bikes.choose(context, bike)) return false
    BikeService.stop(context)   // presence links it when it is switched on
    return true
}

/** The rider's bikes to switch between, from the bike's name in the Garage. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BikeSwitcher(bikes: List<Bike>, activeId: Long, link: LinkState, onAddBike: () -> Unit, onSwitched: () -> Unit, onDismiss: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun close(then: () -> Unit = {}) { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss(); then() } }
    val connected = link == LinkState.STREAMING
    val active = bikes.firstOrNull { it.id == activeId }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = c.bg1, contentColor = c.text1) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.m).navigationBarsPadding().padding(bottom = Space.m).testTag("bike-switcher"),
        ) {
            BasicText("Your bikes", Modifier.padding(horizontal = Space.xxs).semantics { heading() }, style = Pitwall.type.titleM.copy(color = c.text1))
            Spacer(Modifier.height(Space.s))
            bikes.forEach { b ->
                val current = b.id == activeId
                SwitchRow(b, current, line = if (current && connected) "Connected" else lastOn(context, b), enabled = current || !connected) {
                    if (current) close() else scope.launch { if (switchTo(context, b)) { onSwitched(); close() } }
                }
                Spacer(Modifier.height(Space.xs))
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(Shapes.card).clickable(role = Role.Button) { close(onAddBike) }.padding(horizontal = Space.m).testTag("switcher-add"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(Space.m))
                BasicText("Add a bike", style = rowTitle().copy(color = c.accent))
            }
            Spacer(Modifier.height(Space.xs))
            BasicText(
                if (connected && active != null) "You can switch once ${active.name} is off, so a ride never lands on the wrong bike."
                else "You don't have to switch by hand. When a bike you've paired turns on, Twistgrip moves to it.",
                Modifier.padding(horizontal = Space.xxs).testTag("switcher-note"), style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp),
            )
        }
    }
}

@Composable
private fun SwitchRow(b: Bike, current: Boolean, line: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    val model = Models.byId(b.modelId)
    val sub = if (current && line == "Connected") line else "${model.shortName} · $line"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).alpha(if (enabled) 1f else 0.4f).clip(Shapes.card)
            .background(if (current) c.accent.copy(alpha = 0.10f) else c.bg2)
            .then(if (current) Modifier.border(1.dp, c.accent, Shapes.card) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "${b.name}, $sub"; selected = current; if (!enabled) disabled() }
            .padding(horizontal = 12.dp, vertical = 10.dp).testTag("switch-bike"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.width(72.dp).height(72.dp * BikeArt.H / BikeArt.W)) {
            with(BikeArt) { if (model.sendsBars) drawScooter(Offset.Zero, size.width, c.accent) else drawBike(Offset.Zero, size.width, c.accent, withFairing = model.id == Models.RR_310.id) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(b.name, style = rowTitle())
            BasicText(sub, style = rowSub())
        }
        if (current) {
            Spacer(Modifier.width(Space.xs))
            Box(Modifier.size(24.dp).clip(CircleShape).background(c.accentFill), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Check, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

/** When Twistgrip last heard from [b]: "last on today 8:12 AM", "last on Sunday", "last on 3 Nov". */
private fun lastOn(context: Context, b: Bike): String {
    val at = LastKnown.savedAt(context, b.id) ?: return if (b.paired) "not connected yet" else "not paired"
    val day = Clock.day(at)
    return "last on " + when {
        day == null -> "today ${Clock.time(at)}"
        day != "yesterday" && System.currentTimeMillis() - at < 6 * 86_400_000L -> Clock.format("EEEE", at)
        else -> day
    }
}

/** Says that the app moved to a bike by itself, for a few seconds. */
@Composable
internal fun SwitchedStrip() {
    val c = Pitwall.colors
    val now = Bikes.switched.value
    var shown by remember { mutableStateOf(now) }
    if (now != null) shown = now
    LaunchedEffect(now) {
        if (now == null) return@LaunchedEffect
        if (System.currentTimeMillis() - now.atMs < STALE_MS) delay(SHOWN_MS)
        Bikes.switched.value = null
    }
    val still = ReduceMotion.on()
    AnimatedVisibility(
        now != null && System.currentTimeMillis() - now.atMs < STALE_MS,
        enter = if (still) EnterTransition.None else androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
        exit = if (still) ExitTransition.None else androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = Space.xs).clip(Shapes.card).background(c.bg2).padding(horizontal = Space.m, vertical = 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("switched-strip"),
        ) {
            BasicText("Switched to ${shown?.name.orEmpty()}", style = rowTitle())
            BasicText("It just turned on", style = rowSub())
        }
    }
}

private const val SHOWN_MS = 6_000L
/** A switch from longer ago than this, with the app closed, is no news when the Garage opens. */
private const val STALE_MS = 120_000L
