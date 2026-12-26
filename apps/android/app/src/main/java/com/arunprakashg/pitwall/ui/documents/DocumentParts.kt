package com.arunprakashg.pitwall.ui.documents

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.ValueRow
import com.arunprakashg.pitwall.ui.common.rowSub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt

internal fun remindText(days: Int) = if (days == 0) "Off" else "$days days before"

internal fun nextRemindDays(days: Int): Int = BikeDocument.REMIND_DAYS.let { it[(it.indexOf(days) + 1) % it.size] }

private fun shareable(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

/** The camera app is told in so many words that it may write the photo, which later Android versions ask for. */
private object TakePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input)
        .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri("", input) }
}

/** The two ways to bring in a copy. [onCopy] gets it as a draft; what went wrong shows under them. */
@Composable
internal fun CopyRows(first: Boolean, onCopy: (File) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val photo = remember { File(File(context.cacheDir, "exports"), "document-photo.jpg") }
    fun take(from: Uri, after: () -> Unit = {}) = scope.launch {
        problem = null
        try { onCopy(Documents.draft(context, from)) } catch (e: Documents.Refused) { problem = e.message } finally { after() }
    }
    val camera = rememberLauncherForActivityResult(TakePhoto) { taken -> if (taken) take(Uri.fromFile(photo)) { photo.delete() } else photo.delete() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(::take) }

    NavRow("Take a photo", "Opens your camera app", Icons.Outlined.PhotoCamera, "document-photo", {
        photo.parentFile?.mkdirs()
        problem = null
        try { camera.launch(shareable(context, photo)) } catch (e: ActivityNotFoundException) { problem = "There's no camera app on this phone" }
    }, first = first)
    NavRow("Choose a photo or PDF", "From your phone", Icons.Outlined.Image, "document-pick", {
        problem = null
        try { picker.launch(arrayOf("image/*", "application/pdf")) } catch (e: ActivityNotFoundException) { problem = "There's no file picker on this phone" }
    })
    problem?.let { BasicText(it, Modifier.padding(bottom = 12.dp).testTag("document-problem"), style = rowSub().copy(fontSize = 13.sp, color = Pitwall.colors.warn)) }
}

/** The day it runs out, and how long before it to be reminded. */
@Composable
internal fun RunsOutRows(until: LocalDate?, remindDays: Int, needsDate: Boolean, next: String?, onUntil: (LocalDate?) -> Unit, onRemind: (Int) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    ValueRow("Valid until", null, until?.let(DocumentReminders::date) ?: "Set a date", "document-until", off = until == null, first = true) { picking = true }
    if (needsDate || until != null) ValueRow("Remind me", next, remindText(remindDays), "document-remind", off = remindDays == 0) { onRemind(nextRemindDays(remindDays)) }
    if (picking) DateDialog(until, canClear = !needsDate && until != null, onClose = { picking = false }) { picking = false; onUntil(it) }
}

/** The phone's date picker. [latest] is the last day that can be picked, and [heading] stands there until one is. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateDialog(start: LocalDate?, canClear: Boolean, onClose: () -> Unit, heading: String = "Valid until", latest: LocalDate? = null, onSet: (LocalDate?) -> Unit) {
    val today = DocumentReminders.today()
    // The picker works in days at midnight UTC, whatever the phone's own zone.
    fun LocalDate.utc() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = start?.utc(), initialDisplayedMonthMillis = (start ?: today).utc(),
        yearRange = minOf(today.year - 5, start?.year ?: today.year)..maxOf(today.year + 40, start?.year ?: today.year),
        selectableDates = if (latest == null) DatePickerDefaults.AllDates else object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= latest.utc()
            override fun isSelectableYear(year: Int) = year <= latest.year
        },
    )
    val picked = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
    // The stock picker, in the app's own type.
    val own = Pitwall.type.body.fontFamily
    val stock = MaterialTheme.typography
    val type = stock.copy(
        bodyLarge = stock.bodyLarge.copy(fontFamily = own), bodySmall = stock.bodySmall.copy(fontFamily = own),
        labelLarge = stock.labelLarge.copy(fontFamily = own), titleSmall = stock.titleSmall.copy(fontFamily = own),
    )
    MaterialTheme(typography = type) {
        DatePickerDialog(
            onDismissRequest = onClose,
            confirmButton = { TextButton({ picked?.let(onSet) }, Modifier.testTag("document-date-set"), enabled = picked != null) { Text("Set") } },
            dismissButton = {
                Row {
                    if (canClear) TextButton({ onSet(null) }, Modifier.testTag("document-date-none")) { Text("No end date") }
                    TextButton(onClose) { Text("Cancel") }
                }
            },
        ) {
            DatePicker(
                state, title = null,
                headline = {
                    BasicText(
                        picked?.let(DocumentReminders::date) ?: heading, Modifier.padding(start = 24.dp, end = 12.dp, top = 20.dp, bottom = 12.dp),
                        style = Pitwall.type.titleM.copy(color = Pitwall.colors.text1),
                    )
                },
            )
        }
    }
}

/** Hands the copy to an app that can show it. False when the phone has none. */
internal fun openCopy(context: Context, file: File): Boolean = try {
    context.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(shareable(context, file), mime(file)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
    true
} catch (e: ActivityNotFoundException) { false }

internal fun shareCopy(context: Context, file: File, title: String) {
    val uri = shareable(context, file)
    val send = Intent(Intent.ACTION_SEND).setType(mime(file)).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(title, uri)
    context.startActivity(Intent.createChooser(send, "Share $title"))
}

private fun mime(file: File) = if (Documents.isPdf(file)) "application/pdf" else "image/jpeg"

/** The photo, or the PDF's first page, about [widthPx] wide. Null when it can't be drawn, as with a locked PDF. */
internal suspend fun picture(file: File, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (Documents.isPdf(file)) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    pdf.openPage(0).use { page ->
                        createBitmap(widthPx, (widthPx.toFloat() * page.height / page.width).roundToInt().coerceIn(1, widthPx * 3)).also {
                            it.eraseColor(android.graphics.Color.WHITE)   // a PDF page has no paper of its own
                            page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        } else {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(file.readBytes()))) { d, info, _ ->
                if (info.size.width > widthPx) d.setTargetSize(widthPx, (widthPx.toFloat() * info.size.height / info.size.width).roundToInt().coerceAtLeast(1))
            }
        }
    }.getOrNull()
}
