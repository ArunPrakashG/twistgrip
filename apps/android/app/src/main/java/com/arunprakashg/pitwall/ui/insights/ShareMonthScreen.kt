package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Touch
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.SegmentedControl
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardStyle
import com.arunprakashg.pitwall.ui.logbook.bikeSays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth

/** Pick the look of a month's card or a year's and what goes on it, then share the picture. The preview is the picture itself. */
@Composable
fun ShareMonthScreen(month: YearMonth, onBack: () -> Unit, modifier: Modifier = Modifier, startWithYear: Boolean = false) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val coroutines = rememberCoroutineScope()
    val scope = rememberBikeScope()
    var year by rememberSaveable { mutableStateOf(startWithYear) }
    var monthRead by remember { mutableStateOf(false) }
    var monthFigures by remember { mutableStateOf<MonthFigures?>(null) }
    var cardYear by remember { mutableStateOf<Int?>(null) }
    var yearRead by remember { mutableStateOf(false) }
    var yearFigures by remember { mutableStateOf<YearFigures?>(null) }
    LaunchedEffect(scope, year) {
        val s = scope ?: return@LaunchedEffect
        if (year) {
            val y = withContext(Dispatchers.IO) { YearCard.current(context, s) }
            cardYear = y
            YearCard.opened(context, y, s)
            yearFigures = withContext(Dispatchers.IO) { YearCard.figures(context, y, s) }
            yearRead = true
        } else {
            MonthCard.opened(context, month, s)
            monthFigures = withContext(Dispatchers.IO) { MonthCard.figures(context, month, s) }
            monthRead = true
        }
    }
    var styleName by rememberSaveable { mutableStateOf(CardStyle.Night.name) }
    var mileage by rememberSaveable { mutableStateOf(true) }
    var best by rememberSaveable { mutableStateOf(true) }
    var top by rememberSaveable { mutableStateOf(false) }
    var fuel by rememberSaveable { mutableStateOf(false) }
    var withBike by rememberSaveable { mutableStateOf(true) }
    val bike by produceState<SharedBike?>(null, scope) { value = withContext(Dispatchers.IO) { SharedBike.of(context, null) } }
    val options = MonthCardOptions(CardStyle.valueOf(styleName), mileage, top, fuel, best, withBike)
    val shown = if (year) yearFigures?.let(::shareable) else monthFigures?.let(::shareable)
    // The picture goes with what it is of, so switching to the year never leaves the month's under the year's words.
    val card by produceState<Pair<Shareable, Bitmap>?>(null, shown, options) {
        value = shown?.let { f -> f to withContext(Dispatchers.Default) { f.render(context, options) } }
    }
    val name = if (year) cardYear?.toString() ?: "the year" else MonthCard.name(month)
    fun share(f: Shareable) = coroutines.launch {
        val file = withContext(Dispatchers.IO) { f.file(context, options) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share $name"))
    }

    DetailScaffold("Share $name", "share-month", onBack, modifier) {
        SegmentedControl(listOf(false, true), year, { year = it }, Modifier.fillMaxWidth().testTag("month-or-year")) { if (it) "Year" else "Month" }
        Spacer(Modifier.height(16.dp))
        val f = shown
        if (f == null) {
            if (if (year) yearRead else monthRead) BasicText("Nothing was ridden in $name, so there is no card to share.", style = Pitwall.type.callout.copy(color = c.text2))
            else LoadingBlock(360.dp)
            return@DetailScaffold
        }
        // What a screen reader hears in place of the picture.
        val spoken = (listOfNotNull(f.covers) + f.tiles(options).map { (value, label) -> "${label.lowercase()} $value" }).joinToString(", ")
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1080f / 1350f).clip(RoundedCornerShape(12.dp)).background(c.bg1)
                    .border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .semantics { contentDescription = "Card preview, ${options.style.label}: ${MonthCard.distance(f.km)} ${Units.distUnit}, $spoken" }
                    .testTag("month-card"),
            ) { card?.takeIf { it.first == f }?.let { Image(it.second.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) } }
        }
        Spacer(Modifier.height(16.dp))
        ChoiceChips(CardStyle.entries, options.style, { it.label }, { "month-style-${it.label}" }) { styleName = it.name }
        SectionHeader("ON THE CARD")
        GroupCard {
            val drawn = bike?.takeIf { it.look != null }
            if (drawn != null) SwitchRow("Your bike", bikeSays(drawn), withBike, "month-bike", first = true) { withBike = it }
            // A figure the card doesn't have can't go on: the switch says so rather than doing nothing.
            SwitchRow("Mileage", if (f.kmpl == null) "The fuel gauge didn't move enough to tell" else null, mileage && f.kmpl != null, "month-mileage", first = drawn == null, enabled = f.kmpl != null) { mileage = it }
            if (year) SwitchRow("Best month", if (f.hasBest) null else "Only one month was ridden", best && f.hasBest, "month-best", enabled = f.hasBest) { best = it }
            SwitchRow("Top speed", if (f.topKmh == null) "No speed was read" else null, top && f.topKmh != null, "month-top", enabled = f.topKmh != null) { top = it }
            SwitchRow("What fuel cost", if (f.fuelRs == null) "Not enough to go on yet" else null, fuel && f.fuelRs != null, "month-fuel", enabled = f.fuelRs != null) { fuel = it }
        }
        Spacer(Modifier.height(20.dp))
        PillButton("Share", onClick = { share(f) }, Modifier.fillMaxWidth().testTag("month-share"), minHeight = Touch.cockpit)
        BasicText(
            "No route, place or time of day is on it, so it doesn't show where you live or when you're out. The ${if (year) "calendars show" else "calendar shows"} which days were ridden.",
            Modifier.padding(top = 14.dp),
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text3),
        )
    }
}

/** A month or a year, as this screen needs it. Equal when the figures are. */
private data class Shareable(
    private val of: Any, val km: Double, val kmpl: Double?, val topKmh: Int?, val fuelRs: Double?, val hasBest: Boolean, val covers: String?,
) {
    fun tiles(o: MonthCardOptions) = if (of is YearFigures) YearCard.tiles(of, o) else MonthCard.tiles(of as MonthFigures, o)
    suspend fun render(context: Context, o: MonthCardOptions): Bitmap = if (of is YearFigures) YearCard.render(context, of, o) else MonthCard.render(context, of as MonthFigures, o)
    suspend fun file(context: Context, o: MonthCardOptions): File = if (of is YearFigures) YearCard.file(context, of, o) else MonthCard.file(context, of as MonthFigures, o)
}

private fun shareable(f: MonthFigures) = Shareable(f, f.km, f.kmpl, f.topKmh, f.fuelRs, hasBest = false, covers = null)
private fun shareable(f: YearFigures) = Shareable(f, f.km, f.kmpl, f.topKmh, f.fuelRs, hasBest = f.best != null, covers = f.covers)
