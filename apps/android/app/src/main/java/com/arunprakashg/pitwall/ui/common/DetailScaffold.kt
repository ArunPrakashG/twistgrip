package com.arunprakashg.pitwall.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.component.DataLabel

/**
 * Room a tab screen leaves at the end of its scrolling content for the floating bottom bar and the
 * system navigation bar, so content scrolls under the translucent bar instead of stopping above it.
 * 0 on pushed screens.
 */
val LocalBarClearance = staticCompositionLocalOf { 0.dp }

/** A pushed screen: back button, optional label on the right, a title, a line under it, then [content]. */
@Composable
fun DetailScaffold(
    title: String,
    tag: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleColor: Color = Pitwall.colors.text2,
    trailing: @Composable RowScope.() -> Unit = {},
    leading: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Pitwall.colors
    Column(
        modifier.fillMaxSize().background(c.bg0).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).testTag(tag),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1) }
            }
            leading()
            Spacer(Modifier.weight(1f))
            trailing()
        }
        Spacer(Modifier.height(8.dp))
        BasicText(title, Modifier.semantics { heading() }, style = Pitwall.type.heading.copy(color = c.text1))
        if (subtitle != null) {
            Spacer(Modifier.height(4.dp))
            BasicText(subtitle, style = Pitwall.type.callout.copy(color = subtitleColor))
        }
        Spacer(Modifier.height(20.dp))
        content()
        Spacer(Modifier.height(32.dp + LocalBarClearance.current))
    }
}

/** A dark card with a mono label on top. */
@Composable
fun Panel(label: String?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}, bold: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Pitwall.colors
    Column(modifier.fillMaxWidth().clip(Shapes.card).background(c.bg1).padding(16.dp)) {
        if (label != null) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                // Bold sentence-case titles on Health, Fuel, Alerts and Find my bike; mono labels elsewhere.
                if (bold) BasicText(label, Modifier.semantics { heading() }, style = Pitwall.type.bodyStrong.copy(fontSize = 17.sp, color = c.text1))
                else DataLabel(label)
                Spacer(Modifier.weight(1f))
                trailing()
            }
            Spacer(Modifier.height(12.dp))
        }
        content()
    }
}

/** A small uppercase chip, like HEALTHY or DEMO. */
@Composable
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(Shapes.pill).border(1.dp, color.copy(alpha = 0.5f), Shapes.pill).padding(horizontal = 10.dp, vertical = 4.dp)) {
        DataLabel(text, color = color)
    }
}

/** Label on the left, value on the right; merged so a screen reader reads them together. */
@Composable
fun FactRow(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Pitwall.colors.text1) {
    val c = Pitwall.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        BasicText(label, Modifier.weight(1f), style = Pitwall.type.body.copy(color = c.text2))
        Spacer(Modifier.width(12.dp))
        BasicText(value, style = Pitwall.type.bodyStrong.copy(color = valueColor))
    }
}

/** A note in smaller, quieter type. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    BasicText(text, modifier.padding(top = 8.dp), style = Pitwall.type.callout.copy(color = Pitwall.colors.text3))
}
