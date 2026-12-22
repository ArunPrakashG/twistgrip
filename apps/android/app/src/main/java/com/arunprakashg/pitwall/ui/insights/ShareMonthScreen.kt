package com.arunprakashg.pitwall.ui.insights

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
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.logbook.RideFiles.CardStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

/** Pick the look of a month's card and what goes on it, then share the picture. The preview is the picture itself. */
@Composable
fun ShareMonthScreen(month: YearMonth, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val coroutines = rememberCoroutineScope()
    val scope = rememberBikeScope()
    var read by remember { mutableStateOf(false) }
    var figures by remember { mutableStateOf<MonthFigures?>(null) }
    LaunchedEffect(scope) {
        val s = scope ?: return@LaunchedEffect
        MonthCard.opened(context, month, s)
        figures = withContext(Dispatchers.IO) { MonthCard.figures(context, month, s) }
        read = true
    }
    var styleName by rememberSaveable { mutableStateOf(CardStyle.Night.name) }
    var mileage by rememberSaveable { mutableStateOf(true) }
    var top by rememberSaveable { mutableStateOf(false) }
    var fuel by rememberSaveable { mutableStateOf(false) }
    val options = MonthCardOptions(CardStyle.valueOf(styleName), mileage, top, fuel)
    val card by produceState<Bitmap?>(null, figures, options) {
        value = figures?.let { f -> withContext(Dispatchers.Default) { MonthCard.render(context, f, options) } }
    }
    fun share(f: MonthFigures) = coroutines.launch {
        val file = withContext(Dispatchers.IO) { MonthCard.file(context, f, options) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share ${MonthCard.name(month)}"))
    }

    DetailScaffold("Share ${MonthCard.name(month)}", "share-month", onBack, modifier) {
        val f = figures
        if (f == null) {
            if (read) BasicText("Nothing was ridden in ${MonthCard.name(month)}, so there is no card to share.", style = Pitwall.type.callout.copy(color = c.text2))
            else LoadingBlock(360.dp)
            return@DetailScaffold
        }
        // What a screen reader hears in place of the picture.
        val spoken = MonthCard.tiles(f, options).joinToString(", ") { (value, label) -> "${label.lowercase()} $value" }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1080f / 1350f).clip(RoundedCornerShape(12.dp)).background(c.bg1)
                    .border(1.dp, c.text1.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .semantics { contentDescription = "Card preview, ${options.style.label}: ${MonthCard.distance(f.km)} ${Units.distUnit}, $spoken" }
                    .testTag("month-card"),
            ) { card?.let { Image(it.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize()) } }
        }
        Spacer(Modifier.height(16.dp))
        ChoiceChips(CardStyle.entries, options.style, { it.label }, { "month-style-${it.label}" }) { styleName = it.name }
        SectionHeader("ON THE CARD")
        GroupCard {
            // A figure the month doesn't have can't go on: the switch says so rather than doing nothing.
            SwitchRow("Mileage", if (f.kmpl == null) "The fuel gauge didn't move enough to tell" else null, mileage && f.kmpl != null, "month-mileage", first = true, enabled = f.kmpl != null) { mileage = it }
            SwitchRow("Top speed", if (f.topKmh == null) "No speed was read" else null, top && f.topKmh != null, "month-top", enabled = f.topKmh != null) { top = it }
            SwitchRow("What fuel cost", if (f.fuelRs == null) "Not enough to go on yet" else null, fuel && f.fuelRs != null, "month-fuel", enabled = f.fuelRs != null) { fuel = it }
        }
        Spacer(Modifier.height(20.dp))
        PillButton("Share", onClick = { share(f) }, Modifier.fillMaxWidth().testTag("month-share"), minHeight = Touch.cockpit)
        BasicText(
            "No route, place or time of day is on it, so it doesn't show where you live or when you're out. The calendar shows which days were ridden.",
            Modifier.padding(top = 14.dp),
            style = Pitwall.type.callout.copy(fontSize = 12.sp, lineHeight = 17.sp, color = c.text3),
        )
    }
}
