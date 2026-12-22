package com.arunprakashg.pitwall.ui.documents

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocKind
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.ui.BikeNameField
import com.arunprakashg.pitwall.ui.common.Access
import com.arunprakashg.pitwall.ui.common.ChoiceChips
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.Note
import com.arunprakashg.pitwall.ui.common.SectionHeader
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** Adding a paper under a bike's profile: what it is, a copy of it, and the day it runs out. */
@Composable
internal fun AddDocumentScreen(bikeId: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var kindName by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var copy by rememberSaveable { mutableStateOf<String?>(null) }
    var untilDay by rememberSaveable { mutableStateOf<String?>(null) }
    var remind by rememberSaveable { mutableIntStateOf(BikeDocument.REMIND_DAYS.first()) }
    var saving by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (kindName != null) return@LaunchedEffect
        // Start on one they haven't added yet.
        val have = Documents.load(context).filter { it.bikeId == null || it.bikeId == bikeId }.map { it.kind }
        kindName = (DocKind.entries.firstOrNull { it !in have } ?: DocKind.Other).name
    }
    // Leaving without saving leaves no copy behind.
    DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) Documents.dropDraft(context) } }
    val asked = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onBack() }

    val kind = kindName?.let(DocKind::valueOf)
    val until = untilDay?.let(LocalDate::parse)
    val file = copy?.let(::File)?.takeIf { it.exists() }

    fun save(kind: DocKind) = scope.launch {
        saving = true
        val doc = BikeDocument(
            kind = kind, name = name.trim().ifEmpty { null }?.takeIf { kind == DocKind.Other }, bikeId = bikeId.takeIf { kind != DocKind.Licence },
            until = until, remindDays = remind, toldMs = DocumentReminders.now(),
        )
        val kept = runCatching { Documents.save(context, doc, file) }.isSuccess
        if (!kept) { saving = false; return@launch }
        DocumentReminders.changed(context, doc.id)
        // A refusal still saves it; the list then says that its reminder can't show.
        if (DocumentReminders.nextDay(doc) != null && !Access.Notifications.allowed(context) && Build.VERSION.SDK_INT >= 33) asked.launch(Access.Notifications.permission)
        else onBack()
    }

    DetailScaffold("Add a document", "document-new", onBack, modifier) {
        if (kind == null) return@DetailScaffold   // a moment, while the documents load
        SectionHeader("WHAT IS IT")
        ChoiceChips(DocKind.entries, kind, { it.label }, { "document-kind-${it.name}" }) { kindName = it.name }
        if (kind == DocKind.Other) {
            SectionHeader("WHAT YOU CALL IT")
            BikeNameField(name, { name = it }, "document-name")
        }
        SectionHeader("THE COPY")
        GroupCard {
            if (file != null) NavRow(
                if (Documents.isPdf(file)) "PDF added" else "Photo added", "Saved with the document", Icons.Outlined.Check, "document-copy",
                { copy = null; Documents.dropDraft(context) }, first = true, trailing = "REMOVE", chevron = false, iconTint = Pitwall.colors.accent,
            )
            CopyRows(first = file == null) { copy = it.path }
        }
        SectionHeader("WHEN IT RUNS OUT")
        GroupCard {
            RunsOutRows(until, remind, kind.needsDate, next = null, onUntil = { untilDay = it?.toString() }, onRemind = { remind = it })
        }
        Spacer(Modifier.height(20.dp))
        val ready = if (kind.needsDate) until != null else until != null || file != null
        PillButton("Save", { save(kind) }, Modifier.fillMaxWidth().testTag("document-save"), enabled = ready && !saving, minHeight = 56.dp)
        if (!ready) Note(if (kind.needsDate) "Set the date it runs out to save it. A copy is optional." else "Add a copy or a date to save it.")
    }
}
