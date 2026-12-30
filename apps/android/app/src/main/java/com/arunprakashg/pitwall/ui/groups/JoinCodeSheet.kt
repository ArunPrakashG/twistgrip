package com.arunprakashg.pitwall.ui.groups

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.PillButton

/** A short code to read out at a stop, for riders who can't scan or be sent a link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JoinCodeSheet(group: String, code: String, onDismiss: () -> Unit) {
    val c = Pitwall.colors
    BrightWhileOpen()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.bg1,
        contentColor = c.text1,
    ) {
        Column(
            Modifier.keepScreenOn().fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 16.dp).testTag("invite-code-sheet"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(group, style = Pitwall.type.titleM.copy(color = c.text1, textAlign = TextAlign.Center))
            Spacer(Modifier.height(24.dp))
            BasicText("CODE", style = Pitwall.type.label.copy(color = c.text2))
            Spacer(Modifier.height(6.dp))
            // One line whatever the text size: a code broken in two gets read out wrong.
            BasicText(
                code,
                Modifier.fillMaxWidth().testTag("invite-code").semantics { contentDescription = spelledOut(code) },
                style = Pitwall.type.numL.copy(color = c.accent, textAlign = TextAlign.Center),
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 28.sp, maxFontSize = Pitwall.type.numL.fontSize, stepSize = 1.sp),
            )
            Spacer(Modifier.height(24.dp))
            BasicText(
                "Riders open Groups, tap Join with a link or code, and type this. It works for 24 hours, or until you turn off old invites.",
                style = Pitwall.type.callout.copy(color = c.text2, textAlign = TextAlign.Center),
            )
            Spacer(Modifier.height(16.dp))
            PillButton("Done", onDismiss, Modifier.fillMaxWidth().testTag("invite-code-done"))
        }
    }
}

/** "K 7 M, 4 2 Q", so a screen reader says each letter. */
private fun spelledOut(code: String): String = code.split('-').joinToString { it.toList().joinToString(" ") }
