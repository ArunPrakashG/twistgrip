package com.arunprakashg.pitwall.ui.routes

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.routes.GpxProblem
import com.arunprakashg.pitwall.routes.RouteFile
import com.arunprakashg.pitwall.routes.RouteFiles
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.SectionHeader
import com.arunprakashg.pitwall.ui.common.rowSub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Opens a route file, or one opened before. [incoming] is one that another app handed over. */
@Composable
fun PlannedRoutesScreen(incoming: String?, onBack: () -> Unit, onOpen: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    var reading by remember { mutableStateOf(incoming != null) }
    val files by produceState(emptyList<RouteFile>()) { value = withContext(Dispatchers.IO) { RouteFiles.list(context) } }

    suspend fun take(uri: Uri) {
        problem = null; reading = true
        try {
            onOpen(withContext(Dispatchers.IO) { RouteFiles.open(context, uri) }.id)
        } catch (e: GpxProblem) { problem = e.message } finally { reading = false }
    }
    LaunchedEffect(incoming) { incoming?.let { take(Uri.parse(it)) } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.launch { take(uri) } }

    DetailScaffold(
        "Planned route", "planned-routes", onBack, modifier,
        subtitle = "Follow a GPX file on this phone, turn by turn if it has turns in it. Works without internet.",
    ) {
        PillButton(
            if (reading) "Reading the file" else "Open a GPX file",
            // Phones disagree on what type a GPX file is, so the picker shows every file and the reader decides.
            { try { picker.launch(arrayOf("*/*")) } catch (e: ActivityNotFoundException) { problem = "There's no file picker on this phone" } },
            Modifier.fillMaxWidth().testTag("route-open"), enabled = !reading, minHeight = 56.dp,
        )
        problem?.let {
            BasicText(it, Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp).testTag("route-problem"), style = rowSub().copy(fontSize = 13.sp, lineHeight = 18.sp, color = Pitwall.colors.warn))
        }
        if (files.isNotEmpty()) {
            SectionHeader("RECENT")
            GroupCard {
                files.forEachIndexed { i, f -> NavRow(f.name, "${whole(f.km)} · ${turnsText(f.turns)}", null, "route-file-$i", { onOpen(f.id) }, first = i == 0) }
            }
        }
        Spacer(Modifier.height(14.dp))
        BasicText(
            "A file can also be opened from a chat or the file manager. Twistgrip doesn't plan routes. It follows ones made elsewhere.",
            Modifier.padding(horizontal = 4.dp), style = rowSub().copy(lineHeight = 17.sp),
        )
    }
}

internal fun turnsText(n: Int) = when (n) { 0 -> "no turns in the file"; 1 -> "1 turn"; else -> "$n turns" }

/** "86 km", and "8.4 km" for a short one. */
internal fun whole(km: Double) = distance(km * 1000).let { (v, u) -> "$v\u00A0$u" }

/** A distance to ride and its unit: "240" m, "6.2" km, "86" km; or "700" ft, "0.4" mi, "53" mi. */
internal fun distance(m: Double): Pair<String, String> {
    fun long(v: Double, unit: String) = (if (v < 9.95) "%.1f" else "%,.0f").format(Locale.US, v) to unit
    if (Units.distUnit == "mi") {
        val ft = m / 0.3048
        return if (ft < 995) "${(ft / 50).toInt() * 50}" to "ft" else long(m / 1609.344, "mi")
    }
    return if (m < 995) "${(m / 10).toInt() * 10}" to "m" else long(m / 1000, "km")
}
