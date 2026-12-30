package com.arunprakashg.pitwall.ui.health

import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.ChainCare
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Lube
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.Chip
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.insights.LubeBars
import com.arunprakashg.pitwall.ui.common.RowDivider
import com.arunprakashg.pitwall.ui.common.ValueRow
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import com.arunprakashg.pitwall.ui.costs.DayField
import com.arunprakashg.pitwall.ui.costs.TypedField
import com.arunprakashg.pitwall.ui.documents.DateDialog
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The active bike's chain, read again when a lube is logged or another bike takes over. */
@Composable
internal fun rememberChainCare(): ChainCare {
    val context = LocalContext.current
    return remember(ChainCare.changes.intValue, Bikes.active.longValue) { ChainCare.of(Settings(context)) }
}

/** The rider's own bike's odometer in km, live or as last read. */
internal fun ownOdoKm(): Double? = Live.ownOdoDeciKm().takeIf { it != Telemetry.UNKNOWN }?.let { it / 10.0 }

/** "since 14 Dec", "since today"; a lube from before dates were kept has none. */
private fun since(l: Lube) = if (l.atMs > 0) "since ${Clock.day(l.atMs) ?: "today"}" else "since the last one"

/** Which sheet is open over the card. */
private enum class ChainSheet { Log, Every }

/** How far to the next lube, a button for having done it, and the distance between them. */
@Composable
internal fun ChainCard(onOpenPast: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val care = rememberChainCare()
    val odo = ownOdoKm()
    val last = care.last
    val toGo = odo?.let(care::toGoKm)
    val due = toGo != null && toGo <= 0
    var sheet by rememberSaveable { mutableStateOf<ChainSheet?>(null) }
    val alerts = remember { Settings(context).alertService }
    Panel("Chain", Modifier.testTag("chain-card"), bold = true, trailing = {
        when {
            last == null -> Chip("NOT SET", c.text3)
            toGo == null -> Chip("WAITING", c.text3)   // no odometer yet, so nothing to count from
            due -> Chip("DUE", c.warn)
            toGo <= ChainCare.SOON_KM -> Chip("SOON", c.warn)
            else -> Chip("ON TRACK", c.ok)
        }
    }) {
        if (last == null) {
            BasicText(
                "Log the next time you lube the chain, and Twistgrip counts the distance and tells you when it's time again.",
                style = Pitwall.type.body.copy(color = c.text2),
            )
        } else if (toGo == null) {
            BasicText("Next at ${shown(last.km + care.everyKm)} ${Units.distUnit}", Modifier.testTag("chain-to-go"), style = Pitwall.type.numL.copy(fontSize = 32.sp, lineHeight = 36.sp, color = c.text1))
        } else {
            val number = shown(abs(toGo))
            val words = "${Units.distUnit} ${if (due) "past the lube" else "to the next lube"}"
            Row(
                Modifier.testTag("chain-to-go").semantics(mergeDescendants = true) { contentDescription = "$number ${Units.distSpoken} ${words.substringAfter(' ')}" },
                verticalAlignment = Alignment.Bottom,
            ) {
                BasicText(number, style = Pitwall.type.numL.copy(fontSize = 52.sp, lineHeight = 52.sp, color = if (due) c.warn else c.text1))
                // Wraps beside the number rather than pushing past the card at a large font size.
                BasicText(" $words", Modifier.weight(1f, fill = false).padding(bottom = 6.dp), style = Pitwall.type.body.copy(fontSize = 16.sp, color = c.text2))
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(14.dp).clip(Shapes.pill).background(c.bg3)) {
                Box(Modifier.fillMaxWidth((1 - toGo / care.everyKm).toFloat().coerceIn(0f, 1f)).height(14.dp).clip(Shapes.pill).background(if (due) c.warn else c.accentFill))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                BasicText("${shown(care.sinceKm(odo)!!)}\u00A0${Units.distUnit} ${since(last)}", Modifier.weight(1f), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp))
                Spacer(Modifier.width(12.dp))
                BasicText(Units.distText(care.everyKm), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp))
            }
        }
        Spacer(Modifier.height(16.dp))
        PillButton("Lubed it", { sheet = ChainSheet.Log }, Modifier.fillMaxWidth().testTag("chain-log"), minHeight = 56.dp)
        Spacer(Modifier.height(14.dp))
        ValueRow("Lube every", if (alerts) "You get an alert when this is up" else "Service alerts are off, so nothing will tell you", Units.distText(care.everyKm), "chain-every") { sheet = ChainSheet.Every }
        if (last != null) NavRow("Past lubes", care.onTime() ?: "1 logged", icon = null, tag = "chain-past", onClick = onOpenPast)
    }
    if (last != null && odo != null && Live.source != Source.Bike && LastKnown.atMs.longValue > 0) {
        val at = LastKnown.atMs.longValue
        Note("With the bike switched off, the distance is from the last time it was connected: ${Clock.day(at) ?: "today"}, ${Clock.time(at)}.", Modifier.padding(horizontal = 6.dp))
    }
    when (sheet) {
        ChainSheet.Log -> LubeSheet(null, care.everyKm) { sheet = null }
        ChainSheet.Every -> EverySheet(care.everyKm) { sheet = null }
        null -> {}
    }
}

/** A distance as typed: digits only, in the rider's units. */
private fun typed(km: Double) = "%.0f".format(Locale.US, Units.dist(km))

/** One lube to log, or [old] to change or remove. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LubeSheet(old: Lube?, everyKm: Int, onClose: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val zone = remember { ZoneId.systemDefault() }
    // 0 for one logged before dates were kept, until the rider picks its day.
    var at by rememberSaveable { mutableLongStateOf(old?.atMs ?: System.currentTimeMillis()) }
    val known = remember { ownOdoKm() }
    var odo by rememberSaveable { mutableStateOf((old?.km ?: known)?.let(::typed) ?: "") }
    var every by rememberSaveable { mutableStateOf<Int?>(everyKm) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val start = remember { odo }
    // Untouched, it keeps the exact reading rather than the rounded one on show.
    val km = if (odo == start) old?.km ?: known else odo.toIntOrNull()?.let { Units.toKm(it.toDouble()) }
    fun close() { every?.let { ChainCare.setEvery(context, it) }; onClose() }
    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    val today = LocalDate.now(zone)

    ModalBottomSheet(
        onDismissRequest = ::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1, contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp).testTag("lube-sheet")) {
            BasicText(if (old == null) "Log a chain lube" else "Change a lube", style = Pitwall.type.titleM.copy(fontSize = 24.sp, lineHeight = 30.sp, color = c.text1))
            Spacer(Modifier.height(14.dp))
            DayField("WHEN", if (at > 0) day(at) else today, "lube-when", format = { d ->
                when { at == 0L -> "Not noted"; d == today -> "Today, ${Clock.time(at)}"; else -> DocumentReminders.date(d) }
            }) { picking = true }
            Spacer(Modifier.height(10.dp))
            TypedField("ODOMETER", odo, { t -> odo = t.filter(Char::isDigit).take(6) }, "--", "Odometer in ${Units.distSpoken}", "lube-odo", KeyboardType.Number, after = " ${Units.distUnit}")
            val readAt = LastKnown.atMs.longValue
            BasicText(
                when {
                    known == null -> "The bike hasn't sent its odometer yet. Type what its display shows."
                    km != null && km > known + 1 -> "That's more than the ${Units.distText(known.roundToInt())} the bike last showed."
                    old != null -> "The bike last showed ${Units.distText(known.roundToInt())}."
                    Live.source == Source.Bike -> "Read from the bike now. Change it if it isn't right."
                    readAt > 0 -> "Last read ${Clock.day(readAt) ?: "today"} at ${Clock.time(readAt)}. Change it if it isn't right."
                    else -> "Change it if it isn't right."
                },
                Modifier.padding(horizontal = 4.dp, vertical = 8.dp).testTag("lube-odo-note"), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp),
            )
            Spacer(Modifier.height(8.dp))
            PillButton("Save", {
                ChainCare.save(context, Lube(at, km!!), old)
                close()
            }, Modifier.fillMaxWidth().testTag("lube-save"), enabled = km != null && km > 0, minHeight = 56.dp)
            if (old == null) {
                Spacer(Modifier.height(24.dp))
                DataLabel("LUBE EVERY")
                Spacer(Modifier.height(10.dp))
                EveryChoice(everyKm) { every = it }
            } else {
                Spacer(Modifier.height(12.dp))
                HoldButton("Hold to remove", "Keep holding", { ChainCare.remove(context, old); onClose() }, Modifier.fillMaxWidth().testTag("lube-remove"))
            }
        }
    }
    if (picking) DateDialog(day(at.takeIf { it > 0 } ?: System.currentTimeMillis()), canClear = false, onClose = { picking = false }, heading = "When you lubed it", latest = today) { d ->
        // Today means now; another day keeps the time out of it, which midday stands for.
        if (d != null) at = if (d == today) System.currentTimeMillis() else d.atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
        picking = false
    }
}

/** Only the distance between lubes. It is kept as the sheet closes, so half a typed number is never counted with. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EverySheet(everyKm: Int, onClose: () -> Unit) {
    val c = Pitwall.colors
    val context = LocalContext.current
    var every by rememberSaveable { mutableStateOf<Int?>(everyKm) }
    fun close() { every?.let { ChainCare.setEvery(context, it) }; onClose() }
    ModalBottomSheet(
        onDismissRequest = ::close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1, contentColor = c.text1,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().imePadding().padding(bottom = 16.dp).testTag("every-sheet")) {
            BasicText("Lube every", style = Pitwall.type.titleM.copy(fontSize = 24.sp, lineHeight = 30.sp, color = c.text1))
            Spacer(Modifier.height(14.dp))
            EveryChoice(everyKm) { every = it }
            Spacer(Modifier.height(18.dp))
            PillButton("Done", ::close, Modifier.fillMaxWidth().testTag("every-done"), enabled = every != null, minHeight = 56.dp)
        }
    }
}

/** The usual distances and one of the rider's own. [onPick] gets null while what is typed isn't one to use. */
@Composable
private fun EveryChoice(everyKm: Int, onPick: (Int?) -> Unit) {
    // Round figures in the rider's own units.
    val steps = if (Units.miles) ChainCare.STEPS_MI.map { Units.toKm(it) } else ChainCare.STEPS
    var pick by rememberSaveable { mutableStateOf(everyKm.takeIf { it in steps } ?: 0) }
    var own by rememberSaveable { mutableStateOf(if (everyKm in steps) "" else Units.dist(everyKm).toString()) }
    fun ownKm() = own.toIntOrNull()?.let { Units.toKm(it) }?.takeIf { it in ChainCare.RANGE }
    ChoiceChips(steps + 0, pick, { if (it == 0) "Other" else Units.distText(it) }, { if (it == 0) "every-other" else "every-${Units.dist(it)}" }) {
        pick = it
        onPick(if (it == 0) ownKm() else it)
    }
    if (pick == 0) {
        Spacer(Modifier.height(10.dp))
        TypedField(
            "YOUR OWN DISTANCE", own, { t -> own = t.filter(Char::isDigit).take(4); onPick(ownKm()) }, "--", "Distance between lubes in ${Units.distSpoken}", "every-own",
            KeyboardType.Number, after = " ${Units.distUnit}",
        )
        if (own.isNotEmpty() && ownKm() == null) {
            Note("Between ${Units.distText(ChainCare.RANGE.first)} and ${Units.distText(ChainCare.RANGE.last)}.", Modifier.testTag("every-range"))
        }
    }
    Note("Your bike's handbook has the distance for your chain. Rain, dust and washing call for one sooner.")
}

/** Every lube logged, with how far each came after the one before it. */
@Composable
fun PastLubesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val care = rememberChainCare()
    val lubes = care.lubes
    var changing by remember { mutableStateOf<Lube?>(null) }
    val gaps = care.gaps
    val first = lubes.lastOrNull()
    val sub = when {
        first == null -> "None logged yet."
        gaps.isEmpty() -> "One so far. The next one gives a distance between them."
        else -> "Every ${Units.distText(gaps.average().roundToInt())} on average" + (if (first.atMs > 0) " ${since(first)}." else ".")
    }
    DetailScaffold("Past lubes", "past-lubes", onBack, modifier, subtitle = sub) {
        if (lubes.isEmpty()) return@DetailScaffold
        if (gaps.isNotEmpty()) Panel(null) { LubeBars(care, ownOdoKm()?.let(care::sinceKm)) }
        GroupCard {
            lubes.forEachIndexed { i, l ->
                val gap = lubes.getOrNull(i + 1)?.let { l.km - it.km }
                val late = gap != null && care.late(gap)
                if (i > 0) RowDivider()
                LubeRow(l, gap, if (late) c.warn else c.text1, i) { changing = l }
            }
        }
        Note("Tap one to change or remove it.", Modifier.padding(start = 6.dp))
    }
    changing?.let { l -> LubeSheet(l, care.everyKm) { changing = null } }
}

@Composable
private fun LubeRow(l: Lube, gapKm: Double?, color: Color, index: Int, onClick: () -> Unit) {
    val c = Pitwall.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClickLabel = "Change or remove", onClick = onClick).testTag("lube-$index"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            BasicText(if (l.atMs > 0) (Clock.day(l.atMs) ?: "today").replaceFirstChar { it.uppercase() } else "Date not noted", style = rowTitle())
            BasicText(Units.distText(l.km.roundToInt()), style = rowSub())
        }
        Spacer(Modifier.width(12.dp))
        if (gapKm == null) BasicText("First one", style = rowSub())
        else Row(verticalAlignment = Alignment.Bottom) {
            BasicText(shown(gapKm), style = Pitwall.type.numM.copy(fontSize = 20.sp, lineHeight = 24.sp, color = color))
            BasicText(" ${Units.distUnit}", Modifier.padding(bottom = 2.dp), style = rowSub().copy(color = if (color == c.text1) c.text3 else color))
        }
    }
}
