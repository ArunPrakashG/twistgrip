package com.arunprakashg.pitwall.ui.documents

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.HoldButton
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.documents.BikeDocument
import com.arunprakashg.pitwall.documents.DocumentReminders
import com.arunprakashg.pitwall.documents.Documents
import com.arunprakashg.pitwall.documents.Standing
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.NavRow
import com.arunprakashg.pitwall.ui.common.rowSub
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/** One paper: its copy, the day it runs out, and the reminder before it. */
@Composable
internal fun DocumentScreen(id: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Documents.load(context) }
    val all by Documents.all.collectAsState()
    val found = all?.firstOrNull { it.id == id }
    // Kept while the page slides away after a delete.
    var last by remember { mutableStateOf<BikeDocument?>(null) }
    if (found != null) last = found
    // Deleted here, or since the notification that opened this.
    if (all != null && found == null) LaunchedEffect(Unit) { onBack() }
    last?.let { DocumentPage(it, onBack, modifier) }
}

@Composable
private fun DocumentPage(doc: BikeDocument, onBack: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = DocumentReminders.today()
    val standing = doc.standing(today)
    var replacing by rememberSaveable { mutableStateOf(false) }
    var cannotOpen by remember { mutableStateOf(false) }
    val copy = Documents.copy(context, doc)

    fun edit(change: (BikeDocument) -> BikeDocument) = scope.launch {
        // A new day or reminder starts afresh: what was already past when it was set stays quiet.
        Documents.edit(context, doc.id) { change(it).copy(toldMs = DocumentReminders.now(), againOn = null) }
        DocumentReminders.changed(context, doc.id)
    }

    DetailScaffold(
        doc.title, "document", onBack, modifier,
        subtitle = when {
            doc.until == null -> "No end date set"
            standing == Standing.Fine -> "Valid until ${DocumentReminders.date(doc.until)}"
            else -> DocumentReminders.runsOut(doc, today)
        },
        subtitleColor = standing.color(c.text2),
    ) {
        if (copy != null) {
            fun open() { cannotOpen = !openCopy(context, copy) }
            Picture(copy, doc.copiedMs, "Your copy of ${doc.title}", onClick = ::open)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Open", ::open, Modifier.weight(1f).testTag("document-open"), style = PillStyle.Secondary)
                PillButton("Share", { shareCopy(context, copy, doc.title) }, Modifier.weight(1f).testTag("document-share"), style = PillStyle.Secondary)
            }
            if (cannotOpen) BasicText("No app on this phone can open it.", Modifier.padding(top = 8.dp), style = rowSub().copy(fontSize = 13.sp, color = c.warn))
            Spacer(Modifier.height(12.dp))
        }
        GroupCard {
            RunsOutRows(doc.until, doc.remindDays, doc.kind.needsDate, nextLine(doc, today), onUntil = { day -> edit { it.copy(until = day) } }, onRemind = { days -> edit { it.copy(remindDays = days) } })
            NavRow(
                if (copy != null) "Replace the copy" else "Add a copy", if (copy != null) "When you renew it" else "A photo or a PDF", null, "document-replace",
                { replacing = !replacing },
            )
            AnimatedVisibility(replacing) {
                Column {
                    CopyRows(first = false) { draft ->
                        scope.launch { Documents.save(context, Documents.load(context).firstOrNull { it.id == doc.id } ?: return@launch, draft); replacing = false }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        HoldButton("Hold to delete", "Keep holding", {
            scope.launch { Documents.delete(context, doc); DocumentReminders.changed(context, doc.id) }
        }, Modifier.fillMaxWidth().testTag("document-delete"))
        BasicText(
            "Kept only on this phone. A new phone or a reinstall starts without it.", Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
            style = rowSub().copy(fontSize = 13.sp, lineHeight = 19.sp),
        )
    }
}

/** What the "Remind me" row says under its name: when the next one shows. */
private fun nextLine(doc: BikeDocument, today: LocalDate): String? {
    if (doc.until == null) return null
    if (doc.remindDays == 0) return "No reminder is set"
    val next = DocumentReminders.nextDay(doc) ?: return "No more reminders for this date"
    return (if (next == doc.until) "Next on the last day, " else "Next on ") + DocumentReminders.shortDate(next, today)
}

/** The top of the copy, as wide as the page. A tap opens the whole of it. */
@Composable
private fun Picture(file: File, copiedMs: Long, description: String, onClick: () -> Unit) {
    val c = Pitwall.colors
    val width = LocalWindowInfo.current.containerSize.width.coerceIn(320, 1440)
    val drawn by produceState<Result<Bitmap?>?>(null, file, copiedMs, width) { value = Result.success(picture(file, width)) }
    Box(
        Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(14.dp)).background(c.bg1)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick)
            .semantics { contentDescription = description }.testTag("document-picture"),
        contentAlignment = Alignment.Center,
    ) {
        val shown = drawn?.getOrNull()
        if (shown != null) Image(shown.asImageBitmap(), contentDescription = null, Modifier.fillMaxSize(), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
        // A PDF with a password can't be drawn here, but its own app can still ask for it.
        else if (drawn != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Outlined.Description, contentDescription = null, tint = c.text3)
            Spacer(Modifier.height(8.dp))
            BasicText("No preview. Open it to see it.", style = rowSub().copy(fontSize = 13.sp))
        }
    }
}
