package com.arunprakashg.pitwall.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.ble.Pairing
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.FactRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.IconTile
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rememberStaleSeconds
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.documents.DocumentsSection
import com.arunprakashg.pitwall.ui.garage.BikeArt
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The bike Twistgrip is following: its profile, adding a bike, the other bikes once there are two, and forgetting this one. */
@Composable
fun YourBikeScreen(
    link: LinkState,
    onBack: () -> Unit,
    onAddBike: () -> Unit,
    onOpenLearn: () -> Unit,
    onAddDocument: (bikeId: Long) -> Unit,
    onOpenDocument: (id: String) -> Unit,
    onOpenReport: () -> Unit,
    onBikeChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()
    val db = remember { PitwallDb.get(context) }
    val bikes by remember { db.bikes().all() }.collectAsState(initial = null)
    val rides by remember { db.rides().finished() }.collectAsState(initial = emptyList())
    var activeId by remember { mutableLongStateOf(settings.bikeId) }
    val model by BikeRepository.model.collectAsState()
    var learned by remember(model.id, activeId) { mutableStateOf(settings.learn(model.id)) }
    var confirmForget by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var aboutModel by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(model.id) {
        learned = settings.learn(model.id)   // back from teaching
        activeId = settings.bikeId            // back from adding a bike
        onPauseOrDispose { }
    }

    // A forgotten bike stays stored, with its rides, but isn't listed until it is paired again. A row with no
    // address (rides from before any pairing) is listed.
    val all = bikes.orEmpty().filter { it.paired || it.address == null }
    val bike = all.firstOrNull { it.id == activeId } ?: all.lastOrNull()
    val paired = bike?.paired == true && settings.bikeAddress != null
    val mine = if (bike == null) emptyList() else rides.filter { it.bikeId == bike.id || (all.size <= 1 && it.bikeId == null && it.origin != RideOrigin.DEMO) }

    DetailScaffold(
        title = "Your bike",
        tag = "your-bike",
        onBack = onBack,
        modifier = modifier,
        subtitle = "The bike you're connected to. Each bike you add keeps its own rides, fuel log and what Twistgrip learned.",
    ) {
        if (bikes == null) return@DetailScaffold   // a moment, while the bikes load
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(c.bg1).padding(18.dp)) {
            Canvas(Modifier.fillMaxWidth().height(110.dp).semantics { contentDescription = "Your ${model.shortName}" }) {
                val w = size.height * BikeArt.W / BikeArt.H
                with(BikeArt) {
                    val at = Offset((size.width - w) / 2, 0f)
                    if (model.sendsBars) drawScooter(at, w, c.accent) else drawBike(at, w, c.accent, withFairing = model.id == Models.RR_310.id)
                }
            }
            Spacer(Modifier.height(14.dp))
            val (status, tone) = when {
                !paired -> "NOT PAIRED" to c.text4
                link == LinkState.STREAMING -> "CONNECTED" to c.ok
                link == LinkState.CONNECTING -> "CONNECTING" to c.warn
                else -> "NOT CONNECTED" to c.text4
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                Spacer(Modifier.width(8.dp))
                DataLabel(status)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(bike?.name ?: model.name, Modifier.weight(1f).testTag("bike-name"), style = Pitwall.type.titleM.copy(color = c.text1))
                if (bike != null) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Rename", role = Role.Button) { renaming = !renaming }.testTag("bike-rename"),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Outlined.Edit, contentDescription = "Rename", tint = c.text2, modifier = Modifier.size(18.dp)) }
                }
            }
            BasicText("${model.name} · ${supportLine(model)}", style = rowSub().copy(fontSize = 13.sp))
            if (bike != null) {
                AnimatedVisibility(renaming) {
                    NameBox(bike.name, onCancel = { renaming = false }) { name ->
                        renaming = false
                        scope.launch { Bikes.rename(context, bike, name) }
                    }
                }
            }
        }

        SectionHeader("PROFILE")
        GroupCard(Modifier.testTag("bike-profile")) {
            Fact(
                "Model", if (bike != null) "Set when you paired this bike" else "Picked at first run", null, null, trailing = model.shortName.uppercase(),
                end = if (bike == null) null else { { InfoToggle(aboutModel, "About the model", "model-info") { aboutModel = it } } },
            )
            if (bike != null && aboutModel) {
                BasicText(
                    "Wrong model? Forget the bike and pair it again, then pick the right one.",
                    Modifier.padding(bottom = 12.dp).testTag("model-about"),
                    style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp),
                )
            }
            val address = settings.bikeAddress
            if (paired && address != null) {
                RowDivider()
                Fact("Paired as", "${bike?.pairedAs ?: model.shortName} · ••:${address.takeLast(5)}", null, null)
            }
            val odo = Live.odoOrLast()
            if (odo != Telemetry.UNKNOWN) {
                RowDivider()
                val quiet = rememberStaleSeconds()
                val ago = if (Live.showingLast()) LastKnown.ago() else quiet?.let { "$it s ago" }
                Fact("Odometer", if (ago != null) "Last read $ago" else "Read from the bike just now", String.format(Locale.US, "%,d", Units.dist(odo / 10)), Units.distUnit.uppercase())
            }
            if (mine.isNotEmpty()) {
                RowDivider()
                val since = SimpleDateFormat("d MMM", Locale.UK).format(Date(mine.minOf { it.startMs }))
                Fact(
                    "Ridden with Twistgrip", "Since $since · ${historyCount(mine.size)}",
                    String.format(Locale.US, "%,d", Units.dist(mine.sumOf { it.distanceKm }).toLong()), Units.distUnit.uppercase(),
                )
            }
            // The checks are an Apache's controls, and a scooter sends none of them.
            if (!model.sendsBars) NavRow("Teach Twistgrip your bike", "${learned.done} of ${learned.total} controls learned", null, "open-learn", onOpenLearn)
            // With one bike or none, the list would only repeat the card above, so adding one lives here.
            if (all.size < 2) AddBikeRow(empty = all.isEmpty(), onAddBike)
        }
        AboutThisBike()

        if (all.size >= 2) YourBikes(all, bike, rides, link, onAddBike) { b ->
            scope.launch {
                if (Bikes.choose(context, b)) {
                    BikeService.stop(context)   // presence links it when it is switched on
                    activeId = b.id
                    onBikeChanged()
                }
            }
        }

        if (bike != null) DocumentsSection(bike, onAdd = { onAddDocument(bike.id) }, onOpen = onOpenDocument)

        if (bike != null) {
            SectionHeader("HISTORY")
            GroupCard { NavRow("History report", "A PDF for a buyer or a workshop", null, "open-report", onOpenReport, first = true) }
        }

        if (paired) {
            SectionHeader("PAIRING")
            GroupCard {
                NavRow(
                    "Forget this bike", "Stop connecting to it. Its rides, fuel log and documents are kept, out of sight, and come back if you pair it again.", null, "forget-bike",
                    { confirmForget = !confirmForget }, first = true, titleColor = c.danger, chevron = false,
                )
                AnimatedVisibility(confirmForget) {
                    Confirm("Forget ${bike?.name ?: "this bike"}?", "Forget", "forget-confirm", onCancel = { confirmForget = false }) {
                        confirmForget = false
                        Pairing.forget(context) { activeId = settings.bikeId; onBikeChanged() }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** Every bike, to switch between them, and adding another. Shown only once there are two. */
@Composable
private fun YourBikes(all: List<Bike>, bike: Bike?, rides: List<Ride>, link: LinkState, onAddBike: () -> Unit, onChoose: (Bike) -> Unit) {
    SectionHeader("YOUR BIKES")
    GroupCard(Modifier.testTag("your-bikes")) {
        all.forEachIndexed { i, b ->
            val theirs = rides.filter { it.bikeId == b.id }
            val active = b.id == bike?.id
            BikeRow(b, active, bikeLine(b, active && link == LinkState.STREAMING, theirs), first = i == 0) {
                if (active || !b.paired) return@BikeRow
                onChoose(b)
            }
        }
        AddBikeRow(empty = false, onAddBike)
    }
    BasicText(
        "With two or more bikes, Twistgrip connects to whichever one is switched on, and the Garage, Logbook and Insights follow it.",
        Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
        style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp),
    )
}

@Composable
private fun AddBikeRow(empty: Boolean, onAddBike: () -> Unit) = NavRow(
    if (empty) "Pair your bike" else "Add a bike", if (empty) "Connect to it with the key ON" else "Say which model it is, name it, pair it",
    Icons.Outlined.Add, "add-bike", onAddBike, titleColor = if (empty) Pitwall.colors.accent else Pitwall.colors.text1,
)

private fun bikeLine(b: Bike, connected: Boolean, rides: List<Ride>): String {
    val n = if (rides.isEmpty()) "no rides yet" else historyCount(rides.size)
    return when {
        connected -> "Connected · $n"
        !b.paired -> "Not paired · $n"
        rides.isEmpty() -> "Paired · $n"
        else -> "Last ridden ${SimpleDateFormat("EEE d MMM", Locale.UK).format(Date(rides.maxOf { it.startMs }))} · $n"
    }
}

@Composable
private fun BikeRow(b: Bike, active: Boolean, line: String, first: Boolean, onClick: () -> Unit) {
    val c = Pitwall.colors
    if (!first) RowDivider()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).testTag("bike-row")
            .semantics(mergeDescendants = true) { contentDescription = "${b.name}, $line${if (active) ", showing" else ""}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (active) IconTile(Icons.Outlined.Check, tint = c.accent) else Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.bg2))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(b.name, style = rowTitle())
            BasicText(line, style = rowSub())
        }
    }
}

/** A row that states something: title, line under it, and a figure or a label on the right. */
@Composable
private fun Fact(title: String, sub: String, value: String?, unit: String?, trailing: String? = null, end: (@Composable () -> Unit)? = null) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = rowTitle())
            BasicText(sub, style = rowSub())
        }
        if (value != null) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 22.sp, color = c.text1))
            if (unit != null) { Spacer(Modifier.width(4.dp)); DataLabel(unit) }
        }
        if (trailing != null) BasicText(trailing, Modifier.padding(start = 8.dp), style = Pitwall.type.label.copy(fontSize = 10.sp, color = c.text1))
        if (end != null) { Spacer(Modifier.width(4.dp)); end() }
    }
}

/** An ⓘ that opens or closes an explanation under its row, as on Fuel. */
@Composable
private fun InfoToggle(open: Boolean, description: String, tag: String, onToggle: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Box(
        Modifier.size(48.dp).clip(CircleShape).toggleable(open, role = Role.Button, onValueChange = onToggle).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Info, contentDescription = description, tint = if (open) c.accent else c.text2, modifier = Modifier.size(20.dp)) }
}

/** What the cluster says about itself, moved here from Health. Shown once the bike or the demo has sent any of it. */
@Composable
private fun AboutThisBike() {
    val vin = Live.vin
    val mac = Live.clusterMac
    val sw = Live.clusterSw.intValue
    if (vin == null && mac == null && sw == Telemetry.UNKNOWN) return
    // Masked by default so a screenshot doesn't share them; shown in full on request, and masked again on leaving.
    var full by remember { mutableStateOf(false) }
    SectionHeader("ABOUT THIS BIKE")
    GroupCard(Modifier.testTag("about-bike")) {
        Spacer(Modifier.height(6.dp))
        FactRow("VIN", vin?.let { if (full) it else "•••••••••••• " + it.takeLast(3) } ?: "--", Modifier.testTag("about-vin"))
        RowDivider()
        FactRow("Cluster software", if (sw == Telemetry.UNKNOWN) "--" else "Version $sw")
        RowDivider()
        FactRow("Bluetooth", mac?.let { if (full) it else "••:••:••:••:" + it.takeLast(5) } ?: "--", Modifier.testTag("about-mac"))
        if (vin != null || mac != null) {
            RowDivider()
            RevealRow(full) { full = it }
        }
        if (Live.source == Source.Demo) Note("Demo bike: every value here is invented.", Modifier.padding(bottom = 4.dp))
        Spacer(Modifier.height(10.dp))
    }
}

/** Shows or masks the full VIN and Bluetooth address. */
@Composable
private fun RevealRow(full: Boolean, onChange: (Boolean) -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(full, role = Role.Switch, onValueChange = onChange).testTag("about-reveal"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (full) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = null, tint = c.text2, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        BasicText(if (full) "Hide full VIN and Bluetooth" else "Show full VIN and Bluetooth", Modifier.weight(1f), style = Pitwall.type.body.copy(color = c.text1))
    }
}

/** Typing a bike's name: used to rename it here, and to name it when adding one. */
@Composable
internal fun BikeNameField(value: String, onChange: (String) -> Unit, tag: String, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    BasicTextField(
        value = value,
        onValueChange = { onChange(it.take(40)) },
        singleLine = true,
        textStyle = Pitwall.type.body.copy(fontSize = 17.sp, color = c.text1),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2).testTag(tag),
        decorationBox = { inner -> Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) { inner() } },
    )
}

@Composable
private fun NameBox(start: String, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(start) }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        BikeNameField(text, { text = it }, "bike-name-field")
        Spacer(Modifier.height(10.dp))
        Row {
            PillButton("Cancel", onClick = onCancel, Modifier.weight(1f), style = PillStyle.Secondary)
            Spacer(Modifier.width(10.dp))
            PillButton("Save", onClick = { onSave(text) }, Modifier.weight(1f).testTag("bike-name-save"))
        }
    }
}

/** The hero's second line after the model name, as the board has it. */
private fun supportLine(model: com.arunprakashg.pitwall.protocol.ModelProfile): String = when {
    model.support == com.arunprakashg.pitwall.protocol.ModelProfile.Support.VERIFIED && model.clusterFeatures -> "full support: cockpit, rides, alerts, cluster"
    model.support == com.arunprakashg.pitwall.protocol.ModelProfile.Support.VERIFIED -> "tested: cockpit, rides, alerts"
    else -> model.support.label.replaceFirstChar { it.lowercase() }
}
