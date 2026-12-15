package com.arunprakashg.pitwall.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Pitwall

/**
 * The ⓘ beside a figure: it shows or hides the explanation, which the caller puts inline below.
 * A 48 dp target, read out as "About [topic]".
 */
@Composable
fun InfoButton(topic: String, open: Boolean, onToggle: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Box(
        modifier.size(48.dp).clip(CircleShape).toggleable(open, role = Role.Button, onValueChange = onToggle),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Outlined.Info, contentDescription = "About $topic", tint = if (open) c.accent else c.text2, modifier = Modifier.size(20.dp)) }
}
