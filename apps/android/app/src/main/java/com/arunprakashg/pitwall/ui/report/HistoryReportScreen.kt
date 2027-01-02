package com.arunprakashg.pitwall.ui.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.report.BikeHistory
import com.arunprakashg.pitwall.report.ReportChoice
import com.arunprakashg.pitwall.report.ReportPdf
import com.arunprakashg.pitwall.share.SharedBike
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.LoadingBlock
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.SwitchRow
import com.arunprakashg.pitwall.ui.common.rememberBikeScope
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What goes in the report, then the finished PDF to share or save. */
@Composable
fun HistoryReportScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bikes = rememberBikeScope()
    var bike by remember { mutableStateOf<SharedBike?>(null) }
    var still by remember { mutableStateOf<SharedBike.Still?>(null) }
    val history by produceState<BikeHistory?>(null, bikes) {
        val scope = bikes ?: return@produceState
        // The bike is drawn first, so that it is in the report however soon it is made.
        bike = withContext(Dispatchers.IO) { SharedBike.of(context, scope.active) }.also { still = it.still(context, SharedBike.Pose.Show) }
        value = withContext(Dispatchers.IO) { BikeHistory.read(context, scope) }
    }
    var odometer by rememberSaveable { mutableStateOf(true) }
    var services by rememberSaveable { mutableStateOf(true) }
    var economy by rememberSaveable { mutableStateOf(true) }
    var spending by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf(false) }
    var made by rememberSaveable { mutableStateOf(false) }
    val h = history
    if (made && h != null) {
        BackHandler { made = false }
        val pdf = remember(h) { ReportPdf(context, h, ReportChoice(odometer, services, economy, spending, name), DocumentReminders.today(), still, bike?.painted == true) }
        Ready(pdf, onBack = { made = false }, modifier)
        return
    }

    DetailScaffold("History report", "history-report", onBack, modifier, subtitle = "Made on this phone. Nothing is sent anywhere until you share it.") {
        if (h == null) { LoadingBlock(320.dp); return@DetailScaffold }
        val has = listOf(h.readings.isNotEmpty(), h.services.isNotEmpty(), h.kmpl != null, h.spending.isNotEmpty(), h.owner.isNotEmpty())
        GroupCard {
            SwitchRow("Odometer over time", if (has[0]) "From the bike" else "No readings yet", odometer && has[0], "report-odometer", first = true, enabled = has[0]) { odometer = it }
            SwitchRow("Services", if (has[1]) "${h.services.size} logged" else "None logged yet", services && has[1], "report-services", enabled = has[1]) { services = it }
            SwitchRow("Fuel economy", if (has[2]) "From ${h.fillUps} fill-up${if (h.fillUps == 1) "" else "s"}" else "Needs two full tanks, logged one after the other", economy && has[2], "report-economy", enabled = has[2]) { economy = it }
            SwitchRow(
                "Tyres, repairs and parts", if (has[3]) "${h.spending.size} expense${if (h.spending.size == 1) "" else "s"}, with amounts" else "None added yet",
                spending && has[3], "report-spending", enabled = has[3],
            ) { spending = it }
            SwitchRow("Your name", h.owner.ifEmpty { "Not set" }, name && has[4], "report-name", enabled = has[4]) { name = it }
        }
        SectionHeader("ALWAYS LEFT OUT")
        GroupCard { BasicText("Routes, places, speeds and crash checks", Modifier.padding(vertical = 20.dp), style = rowTitle()) }
        Spacer(Modifier.height(14.dp))
        val any = (odometer && has[0]) || (services && has[1]) || (economy && has[2]) || (spending && has[3])
        PillButton("Make the PDF", { made = true }, Modifier.fillMaxWidth().testTag("report-make"), enabled = any, minHeight = 56.dp)
        Spacer(Modifier.height(14.dp))
        BasicText(
            "Amounts and the name start off. Insurance is never in it. If there are gaps, the report says so.",
            Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp),
        )
    }
}

internal fun reportFile(context: Context, pdf: ReportPdf): File =
    File(File(context.cacheDir, "exports").apply { mkdirs() }, "twistgrip-history-${pdf.made}.pdf").also { f -> f.outputStream().use(pdf::write) }

/** False when it couldn't be written whole; half a file is taken away again. */
private fun saveTo(context: Context, uri: Uri, pdf: ReportPdf): Boolean = runCatching {
    context.contentResolver.openOutputStream(uri)!!.use(pdf::write)
}.onFailure { runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) } }.isSuccess

@Composable
private fun Ready(pdf: ReportPdf, onBack: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var said by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            said = "Saving…"
            said = if (withContext(Dispatchers.IO + NonCancellable) { saveTo(context, uri, pdf) }) "Saved." else "Couldn't save it. Is there room on this phone?"
        }
    }
    val pages by produceState(emptyList<Bitmap>(), pdf) { value = withContext(Dispatchers.Default) { (0 until pdf.pageCount).map { pdf.picture(it, PICTURE_PX) } } }
    DetailScaffold(
        "History report", "history-ready", onBack, modifier,
        subtitle = "${pdf.pageCount} page${if (pdf.pageCount == 1) "" else "s"} · ${DocumentReminders.date(pdf.made)}",
    ) {
        val sheet = Modifier.fillMaxWidth(0.86f).aspectRatio(ReportPdf.WIDTH / ReportPdf.HEIGHT).clip(RoundedCornerShape(12.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (pages.isEmpty()) Box(sheet.background(Color.White))
            pages.forEachIndexed { i, p ->
                if (i > 0) Spacer(Modifier.height(12.dp))
                Image(p.asImageBitmap(), null, sheet.testTag("report-page").semantics { contentDescription = "Page ${i + 1} of the report" })
            }
        }
        Spacer(Modifier.height(18.dp))
        PillButton("Share", {
            scope.launch {
                val file = withContext(Dispatchers.IO) { runCatching { reportFile(context, pdf) }.getOrNull() }
                if (file == null) { said = "Couldn't make the file. Is there room on this phone?"; return@launch }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val send = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, "Share the report"))
            }
        }, Modifier.fillMaxWidth().testTag("report-share"), minHeight = 56.dp)
        Spacer(Modifier.height(10.dp))
        PillButton("Save to this phone", { save.launch("twistgrip-history-${pdf.made}.pdf") }, Modifier.fillMaxWidth().testTag("report-save"), style = PillStyle.Secondary, minHeight = 56.dp)
        said?.let {
            Spacer(Modifier.height(14.dp))
            BasicText(it, Modifier.padding(horizontal = 4.dp).testTag("report-said").semantics { liveRegion = LiveRegionMode.Polite }, style = rowTitle())
        }
        Spacer(Modifier.height(14.dp))
        BasicText("A shared file is a copy. Changing the logbook later doesn't change it.", Modifier.padding(horizontal = 4.dp), style = rowSub())
    }
}

private const val PICTURE_PX = 1080
