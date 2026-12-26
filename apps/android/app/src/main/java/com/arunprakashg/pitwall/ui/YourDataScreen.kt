package com.arunprakashg.pitwall.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Panel
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rowSub
import com.arunprakashg.pitwall.ui.common.rowTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Where the rides live, how to take them away, and how to delete them (with a few seconds to undo). */
@Composable
fun YourDataScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rides by remember { PitwallDb.get(context).rides().finished() }.collectAsState(initial = emptyList())
    val wiping by HistoryWipe.pending.collectAsState()
    val shown = if (wiping) emptyList() else rides
    val inGroups = remember { com.arunprakashg.pitwall.account.Account(context).exists }
    var exporting by remember { mutableStateOf<String?>(null) }
    val fills by remember { PitwallDb.get(context).garage().fillUps() }.collectAsState(initial = emptyList())
    val expenses by remember { PitwallDb.get(context).expenses().all() }.collectAsState(initial = emptyList())
    val spent = fills.size + expenses.size
    var confirmWipe by remember { mutableStateOf(false) }

    fun send(what: String, type: String, title: String, any: Boolean = shown.isNotEmpty(), make: () -> File) {
        if (exporting != null || !any) return
        exporting = what
        scope.launch {
            val file = runCatching { withContext(Dispatchers.IO) { make() } }.getOrNull()
            exporting = null
            if (file == null) { Toast.makeText(context, if (what == "spending") "Couldn't export them" else "Couldn't export rides", Toast.LENGTH_LONG).show(); return@launch }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(intent, title))
        }
    }

    Box(modifier.fillMaxSize()) {
        DetailScaffold(
            title = "Your data",
            tag = "your-data",
            onBack = onBack,
        ) {
            Panel(null) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = c.accent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    BasicText(
                        if (inGroups) "Your rides stay on this phone and in your phone's own backup. Only rides from group rides go to that group. No ads."
                        else "Everything stays on this phone and in your phone's own backup. No account, no ads.",
                        style = Pitwall.type.callout.copy(lineHeight = 20.sp, color = c.text2),
                    )
                }
                Spacer(Modifier.height(14.dp))
                val bytes = if (wiping) 0 else RideExport.size(context, shown.size)
                Row(Modifier.fillMaxWidth().testTag("ride-history"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Reading("RIDES", "${shown.size}", Modifier.weight(1f))
                    Reading("DISTANCE", String.format(Locale.US, "%,d", Units.dist(shown.sumOf { it.distanceKm }).toLong()), Modifier.weight(1f), unit = Units.distUnit.uppercase())
                    val (size, unit) = sizeParts(bytes)
                    Reading("ON PHONE", size, Modifier.weight(1f), unit = unit)
                }
            }

            SectionHeader("EXPORT")
            GroupCard {
                Column(Modifier.padding(vertical = 16.dp)) {
                    BasicText("Every ride, in one zip", style = rowTitle())
                    BasicText(
                        "A GPX route and a CSV of the bike's data for each ride. Opens in Strava, Google Earth or a spreadsheet.",
                        style = rowSub(),
                    )
                    Spacer(Modifier.height(14.dp))
                    PillButton(
                        when {
                            exporting == "zip" -> "Packing…"
                            shown.isEmpty() -> "No rides to export"
                            else -> "Export ${historyCount(shown.size)}"
                        },
                        { send("zip", "application/zip", "Export rides") { RideExport.zip(context) } },
                        Modifier.fillMaxWidth().testTag("export-rides"),
                        leading = Icons.Outlined.FileDownload.takeIf { exporting == null && shown.isNotEmpty() },
                    )
                }
                NavRow(
                    "Logbook summary", if (exporting == "csv") "Writing…" else "One line per ride, for a spreadsheet", null, "export-summary",
                    { send("csv", "text/csv", "Logbook summary") { RideExport.summary(context) } }, trailing = "CSV", chevron = false,
                )
                NavRow(
                    "Fill-ups and expenses", if (exporting == "spending") "Writing…" else if (spent == 0) "None logged yet" else "What each cost, for a spreadsheet", null, "export-spending",
                    { send("spending", "text/csv", "Fill-ups and expenses", any = spent > 0) { RideExport.spending(context) } }, trailing = "CSV", chevron = false,
                )
            }

            SectionHeader("BACKUP")
            GroupCard {
                Column(Modifier.padding(vertical = 16.dp)) {
                    BasicText("Phone backup", style = rowTitle())
                    BasicText(
                        "Rides and settings go in your phone's own backup. A new phone gets them back when you restore it.",
                        style = rowSub(),
                    )
                }
            }

            SectionHeader("DELETE")
            GroupCard {
                NavRow(
                    "Delete ride history",
                    "Removes every ride and long trip from this phone, and the rides from any group they were shared with." +
                        " You get $UNDO_S seconds to undo.",
                    null, "delete-history",
                    { if (shown.isNotEmpty()) confirmWipe = !confirmWipe }, first = true, titleColor = c.danger, chevron = false,
                )
                AnimatedVisibility(confirmWipe) {
                    Confirm("Delete ${historyCount(shown.size)}? You get $UNDO_S seconds to undo.", "Delete", "delete-confirm", onCancel = { confirmWipe = false }) {
                        confirmWipe = false
                        HistoryWipe.start(context)
                    }
                }
            }
        }
        WipeUndo(Modifier.align(Alignment.BottomCenter))
    }
}

/** "28" and "MB" for the ON PHONE reading. */
private fun sizeParts(bytes: Long): Pair<String, String> = when {
    bytes <= 0 -> "0" to "MB"
    bytes < 1_000_000 -> "${(bytes / 1_000).coerceAtLeast(1)}" to "KB"
    bytes < 1_000_000_000 -> "${bytes / 1_000_000}" to "MB"
    else -> String.format(Locale.US, "%.1f", bytes / 1e9) to "GB"
}
