package com.arunprakashg.pitwall.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.alerts.CrashAnswer
import com.arunprakashg.pitwall.alerts.CrashChecks
import com.arunprakashg.pitwall.alerts.CrashRecord
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.PillButton
import com.arunprakashg.pitwall.designsystem.component.PillStyle
import com.arunprakashg.pitwall.ui.common.DetailScaffold
import com.arunprakashg.pitwall.ui.common.FactRow
import com.arunprakashg.pitwall.ui.common.GroupCard
import com.arunprakashg.pitwall.ui.common.RowDivider

/** One hard knock: the question, until the rider says they came off, and then what happened, in their words. */
@Composable
fun CrashScreen(uuid: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val r = CrashChecks.of(uuid)
    if (r == null) {
        DetailScaffold("Not in the log any more", "crash-gone", onBack, modifier, subtitle = "This knock was removed from its ride.") {}
        return
    }
    // Riding on for a minute, or the notification's button, can answer it while it is open here.
    val asked = rememberSaveable(uuid) { r.answer == CrashAnswer.Asked }
    if (asked && r.answer == CrashAnswer.FalseAlarm) LaunchedEffect(Unit) { onBack() }
    if (r.answer == CrashAnswer.CameOff) {
        AddNote(r, onBack, modifier)
    } else {
        Question(
            r, modifier,
            onFine = { if (r.answer == CrashAnswer.FalseAlarm) onBack() else CrashChecks.answer(context, uuid, CrashAnswer.FalseAlarm) },
            onCameOff = { CrashChecks.answer(context, uuid, CrashAnswer.CameOff) },
        )
    }
}

@Composable
private fun Question(r: CrashRecord, modifier: Modifier, onFine: () -> Unit, onCameOff: () -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize().background(Pitwall.colors.bg0).testTag("crash-question")) {
        // A phone on its side in a mount has no room for the two above each other.
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Asked(r, Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Answers(onFine, onCameOff) }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Asked(r, Modifier.weight(1f))
                Spacer(Modifier.height(16.dp))
                Answers(onFine, onCameOff)
            }
        }
    }
}

@Composable
private fun Asked(r: CrashRecord, modifier: Modifier) {
    val c = Pitwall.colors
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalArrangement = Arrangement.Center) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = c.warn, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(18.dp))
        BasicText("Did you come off?", Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(fontSize = 40.sp, lineHeight = 43.sp, color = c.text1))
        Spacer(Modifier.height(12.dp))
        BasicText("The phone felt a hard knock and the bike stopped.", style = Pitwall.type.body.copy(fontSize = 17.sp, lineHeight = 25.sp, color = c.text2))
        Spacer(Modifier.height(22.dp))
        GroupCard {
            FactRow("Time", r.time)
            RowDivider()
            FactRow("Speed before it", r.speed)
            RowDivider()
            FactRow("Bike since then", if (r.moved) "Moved" else "Not moved", Modifier.testTag("crash-moved"))
        }
    }
}

@Composable
private fun Answers(onFine: () -> Unit, onCameOff: () -> Unit) {
    PillButton("I’m fine, false alarm", onFine, Modifier.fillMaxWidth().testTag("crash-fine"), minHeight = 72.dp, textSize = 18.sp)
    Spacer(Modifier.height(10.dp))
    PillButton("Yes, I came off", onCameOff, Modifier.fillMaxWidth().testTag("crash-came-off"), style = PillStyle.Secondary, minHeight = 72.dp, textSize = 18.sp)
    BasicText(
        "Only this phone keeps your answer. Twistgrip doesn’t call or message anyone. If someone is hurt, call 112.",
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 8.dp),
        style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 19.sp, color = Pitwall.colors.text3, textAlign = TextAlign.Center),
    )
}

/** After a yes, and again from the ride's page: what happened, now or later. */
@Composable
private fun AddNote(r: CrashRecord, onBack: () -> Unit, modifier: Modifier) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable(r.uuid) { mutableStateOf(r.note) }
    var typing by remember { mutableStateOf(false) }
    val buttons = remember { BringIntoViewRequester() }
    fun leave() { keyboard?.hide(); focus.clearFocus(); onBack() }
    // The buttons stay above the keyboard as the note grows.
    LaunchedEffect(typing, text) { if (typing) buttons.bringIntoView() }
    DetailScaffold(
        "Logged with this ride", "crash-note", onBack = null, modifier = modifier.imePadding(),
        subtitle = "${r.time}, from ${r.speed}. You can add to it now or later.",
    ) {
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(CrashChecks.NOTE_MAX) },
            textStyle = Pitwall.type.body.copy(color = c.text1),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().onFocusChanged { typing = it.isFocused }.testTag("crash-note-field"),
            decorationBox = { inner ->
                val shape = RoundedCornerShape(16.dp)
                Column(
                    Modifier.fillMaxWidth().clip(shape).background(c.bg1).border(1.dp, if (typing) c.accent else Color.Transparent, shape).padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    DataLabel("What happened")
                    Spacer(Modifier.height(2.dp))
                    Box {
                        if (text.isEmpty()) BasicText("Gravel on a left turn…", style = Pitwall.type.body.copy(color = c.text4))
                        inner()
                    }
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.bringIntoViewRequester(buttons).padding(bottom = 12.dp)) {
            PillButton("Not now", { leave() }, Modifier.weight(1f).testTag("crash-note-later"), style = PillStyle.Secondary)
            Spacer(Modifier.width(8.dp))
            PillButton("Save", { CrashChecks.note(context, r.uuid, text); leave() }, Modifier.weight(1f).testTag("crash-note-save"))
        }
    }
}
