package com.arunprakashg.pitwall.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Touch

/** Pick one of a few, side by side, wrapping onto more lines as they need. [tag] names each for the flow tests. */
@Composable
fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, tag: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val c = Pitwall.colors
    FlowRow(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier.heightIn(min = Touch.standard).clip(Shapes.pill).background(if (on) c.accentFill else c.bg2)
                    .selectable(on, role = Role.RadioButton) { onPick(o) }
                    .testTag(tag(o)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    label(o), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, lineHeight = 20.sp, color = if (on) c.onAccent else c.text2),
                )
            }
        }
    }
}
