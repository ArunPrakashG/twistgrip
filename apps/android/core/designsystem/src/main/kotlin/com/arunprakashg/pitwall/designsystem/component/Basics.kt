package com.arunprakashg.pitwall.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Space
import com.arunprakashg.pitwall.designsystem.Touch

enum class Tone { Normal, Accent, Warn, Danger, Coolant }

@Composable
fun Tone.color(): Color = when (this) {
    Tone.Normal -> Pitwall.colors.text1
    Tone.Accent -> Pitwall.colors.accent
    Tone.Warn -> Pitwall.colors.warn
    Tone.Danger -> Pitwall.colors.danger
    Tone.Coolant -> Pitwall.colors.coolant
}

/** Narrow Archivo, uppercase, tracked: the label above every number. */
@Composable
fun DataLabel(text: String, modifier: Modifier = Modifier, color: Color = Pitwall.colors.text3) {
    BasicText(text.uppercase(), modifier, style = Pitwall.type.label.copy(color = color))
}

/** A label, a big tabular number and its unit. */
@Composable
fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    tone: Tone = Tone.Normal,
    large: Boolean = false,
) {
    Column(
        modifier
            .clip(Shapes.card)
            .background(Pitwall.colors.bg2)
            .padding(Space.m),
    ) {
        DataLabel(label)
        Spacer(Modifier.height(Space.xs))
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = (if (large) Pitwall.type.numL else Pitwall.type.numM).copy(color = tone.color()))
            if (unit != null) {
                Spacer(Modifier.width(Space.xxs))
                BasicText(unit, Modifier.padding(bottom = 2.dp), style = Pitwall.type.label.copy(color = Pitwall.colors.text2))
            }
        }
    }
}

enum class PillStyle { Primary, Secondary, Danger }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PillStyle = PillStyle.Primary,
    enabled: Boolean = true,
    minHeight: Dp = Touch.standard,
    /** An icon before the text, drawn in the text's colour. */
    leading: androidx.compose.ui.graphics.vector.ImageVector? = null,
    /** Larger on a full-screen question's tall buttons. */
    textSize: androidx.compose.ui.unit.TextUnit = Pitwall.type.bodyStrong.fontSize,
) {
    val c = Pitwall.colors
    val (bg, fg) = when (style) {
        PillStyle.Primary -> c.accentFill to c.onAccent
        PillStyle.Secondary -> c.bg3 to c.text1
        PillStyle.Danger -> c.danger to c.onAccent
    }
    Box(
        modifier
            .defaultMinSize(minHeight = minHeight)
            .clip(Shapes.pill)
            .background(if (enabled) bg else c.bg3)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.xl, vertical = Space.s),
        contentAlignment = Alignment.Center,
    ) {
        val tint = if (enabled) fg else c.text4
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                androidx.compose.material3.Icon(leading, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                androidx.compose.foundation.layout.Spacer(Modifier.width(Space.s))
            }
            BasicText(text, style = Pitwall.type.bodyStrong.copy(fontSize = textSize, color = tint, textAlign = TextAlign.Center))
        }
    }
}

@Composable
fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String = { it.toString() },
) {
    val c = Pitwall.colors
    Row(
        modifier
            .clip(Shapes.pill)
            .background(c.bg2)
            .padding(Space.xxs),
        horizontalArrangement = Arrangement.spacedBy(Space.xxs),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            val bg by animateColorAsState(if (isSelected) c.bg4 else c.bg2, tween(Motion.SHORT, easing = Motion.Standard), label = "seg")
            Box(
                Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = Touch.standard - Space.xs)
                    .clip(Shapes.pill)
                    .background(bg)
                    .clickable { onSelect(option) }
                    .semantics { role = Role.Tab; this.selected = isSelected },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(label(option), style = Pitwall.type.callout.copy(color = if (isSelected) c.text1 else c.text3))
            }
        }
    }
}

enum class Link { Connected, Connecting, Searching, Off }

/** Dot plus words: the bike link at a glance. */
@Composable
fun LinkStatus(state: Link, modifier: Modifier = Modifier, detail: String? = null) {
    val c = Pitwall.colors
    val (dot, words) = when (state) {
        Link.Connected -> c.ok to "Connected"
        Link.Connecting -> c.warn to "Connecting"
        Link.Searching -> c.text3 to "Looking for bike"
        Link.Off -> c.text4 to "Not connected"
    }
    Row(
        modifier
            .clip(Shapes.pill)
            .border(1.dp, c.bg3, Shapes.pill)
            .padding(horizontal = Space.s, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(Space.xs))
        DataLabel(if (detail == null) words else "$words · $detail", color = c.text2)
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().clip(Shapes.card).background(Pitwall.colors.bg1).padding(Space.m)) { content() }
}
