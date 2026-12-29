package com.arunprakashg.pitwall.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.protocol.ModelProfile
import com.arunprakashg.pitwall.protocol.Models

/**
 * The bike models Twistgrip can talk to. A choice applies the next time the link starts.
 * Models still waiting on a capture are listed, locked, so riders can see why they're missing.
 */
@Composable
internal fun ModelPicker(modifier: Modifier = Modifier, pickedId: String? = null, onPicked: (ModelProfile) -> Unit = {}) {
    val c = Pitwall.colors
    val context = LocalContext.current
    val active by BikeRepository.model.collectAsState()
    // With [pickedId], for a bike being added: the pick is only shown, and the active bike's model stays.
    val current = if (pickedId != null) Models.byId(pickedId) else active
    var locked by remember { mutableStateOf<ModelProfile?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Models.all.forEach { m ->
            val picked = m.id == current.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(Shapes.card)
                    .background(c.bg1)
                    .border(if (picked) 1.5.dp else 1.dp, if (picked) c.accent else c.bg2, Shapes.card)
                    .clickable(role = Role.RadioButton) {
                        if (m.selectable) { if (pickedId == null) Settings(context).modelId = m.id; locked = null; onPicked(m) } else locked = m
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("model-${m.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(m.name, style = rowTitle().copy(color = if (m.selectable) c.text1 else c.text3))
                    if (m.appCodes.isNotEmpty()) BasicText(m.appCodes.take(3).joinToString(" · "), style = rowSub())
                }
                // One word beside the name; the sentence form lives in the notes below and in Settings.
                Spacer(Modifier.width(8.dp))
                Chip(m.support.chip, supportColor(m))
                Spacer(Modifier.width(8.dp))
                when {
                    picked -> Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = c.accent, modifier = Modifier.size(20.dp))
                    !m.selectable -> Icon(Icons.Outlined.Lock, contentDescription = "Needs a capture", tint = c.text4, modifier = Modifier.size(18.dp))
                }
            }
        }
        locked?.let { m ->
            Note(
                "${m.name} needs a capture",
                "Its frames differ from the RTR 310's, so Twistgrip can't decode it yet. It opens up once someone records a ride on one (see issue 15 on the project's GitHub).",
                c.warn, "model-locked-note",
            )
        }
        if (current.support == ModelProfile.Support.UNTESTED) {
            Note(
                "Live data should work",
                if (current.sendsBars) "Speed, revs, mode, battery and fuel should show, but nobody has tried a ${current.shortName} with Twistgrip yet. It sends no gear, no range and no tyre pressure."
                else "Twistgrip follows TVS's own app for the ${current.shortName}, but nobody has ridden one with it yet. Cluster extras stay off.",
                c.warn, "model-untested-note",
            )
        }
    }
}

@Composable
private fun supportColor(m: ModelProfile) = when (m.support) {
    ModelProfile.Support.VERIFIED -> Pitwall.colors.accent
    ModelProfile.Support.UNTESTED -> Pitwall.colors.warn
    ModelProfile.Support.NEEDS_CAPTURE -> Pitwall.colors.text3
}

@Composable
private fun Note(title: String, body: String, tint: androidx.compose.ui.graphics.Color, tag: String) {
    Column(
        Modifier.fillMaxWidth().clip(Shapes.card).background(tint.copy(alpha = 0.10f)).border(1.dp, tint.copy(alpha = 0.4f), Shapes.card).padding(14.dp).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(title, style = rowTitle().copy(color = tint))
        BasicText(body, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Pitwall.colors.text2))
    }
}
