package com.arunprakashg.pitwall.ui.firstrun

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes

/** Back button, five progress bars and "n / 5". [step] 0 hides the bars (a screen opened from Settings). */
@Composable
internal fun StepHeader(step: Int, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 12.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.bg2).clickable(onClickLabel = "Back", onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = c.text1, modifier = Modifier.size(20.dp)) }
        }
        if (step > 0) {
            Row(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Step $step of 5" },
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                repeat(5) { i ->
                    val col by animateColorAsState(if (i < step) c.accentFill else c.bg3, tween(Motion.MEDIUM, easing = Motion.Standard), label = "step")
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(col))
                }
            }
            BasicText("$step / 5", style = Pitwall.type.label.copy(letterSpacing = 1.1.sp, color = c.text3))
        }
    }
}

/** The 31 sp title and the line under it, as on every first-run board. */
@Composable
internal fun StepTitle(title: String, sub: String, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(
            title,
            Modifier.semantics { heading() },
            style = Pitwall.type.heading.copy(color = c.text1),
        )
        BasicText(sub, style = Pitwall.type.body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = c.text2))
    }
}

/** The 56 dp pill at the foot of each step. Disabled, it reads as a hint rather than a button. */
@Composable
internal fun Cta(
    text: String,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    arrow: Boolean = true,
    fill: Color = Pitwall.colors.accentFill,
) {
    val c = Pitwall.colors
    Row(
        modifier.fillMaxWidth().height(56.dp).clip(Shapes.pill).background(if (enabled) fill else c.bg2)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text,
            style = Pitwall.type.bodyStrong.copy(
                fontSize = if (enabled) 16.sp else 15.sp,
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.SemiBold,
                color = if (enabled) c.onAccent else c.text3,
            ),
        )
        if (enabled && arrow) {
            Spacer(Modifier.width(10.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = c.onAccent, modifier = Modifier.size(18.dp))
        }
    }
}

/** A quiet text button under a [Cta]. */
@Composable
internal fun TextLink(text: String, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).clip(Shapes.pill).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = Pitwall.type.bodyStrong.copy(fontSize = 14.sp, color = Pitwall.colors.text2))
    }
}

/** Mono, tracked, uppercase: the small labels on the boards. */
@Composable
internal fun Mono(text: String, modifier: Modifier = Modifier, color: Color = Pitwall.colors.text3, size: Int = 10, tracking: Float = 1.2f) {
    BasicText(text, modifier, style = Pitwall.type.label.copy(fontSize = size.sp, letterSpacing = tracking.sp, color = color))
}
