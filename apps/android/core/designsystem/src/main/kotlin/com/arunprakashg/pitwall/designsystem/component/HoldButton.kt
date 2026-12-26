package com.arunprakashg.pitwall.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.Shapes
import com.arunprakashg.pitwall.designsystem.Touch
import kotlinx.coroutines.launch

/** A press and hold in progress: 0 to 1 over [Touch.HOLD_TO_CONFIRM_MS]. */
class Hold internal constructor(internal val progress: Animatable<Float, AnimationVector1D>, internal val gesture: Modifier) {
    val holding: Boolean get() = progress.isRunning && progress.targetValue == 1f
}

/**
 * The hold behind [HoldButton], for a control of another shape: put [holdToConfirm] on it. [label] is what
 * accessibility services call the plain click they get instead.
 */
@Composable
fun rememberHold(label: String, onConfirm: () -> Unit): Hold {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val confirm by rememberUpdatedState(onConfirm)
    val gesture = Modifier
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                val run = scope.launch {
                    progress.animateTo(1f, tween((Touch.HOLD_TO_CONFIRM_MS * (1f - progress.value)).toInt(), easing = LinearEasing))
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    confirm()
                    progress.snapTo(0f)
                }
                waitForUpOrCancellation()
                if (run.isActive) {
                    run.cancel()
                    scope.launch { progress.animateTo(0f, tween(Motion.MEDIUM, easing = Motion.Standard)) }
                }
            }
        }
        .semantics(mergeDescendants = true) {
            role = Role.Button
            onClick(label = label) { confirm(); true }
        }
    return Hold(progress, gesture)
}

/** Takes the hold and draws its red fill. Goes after the clip and the background. */
@Composable
fun Modifier.holdToConfirm(hold: Hold): Modifier {
    val c = Pitwall.colors
    val tint = c.danger.copy(alpha = if (c.isNight) 0.22f else 0.14f)
    val bar = c.danger
    return drawBehind {
        val w = size.width * hold.progress.value
        drawRect(tint, size = Size(w, size.height))
        drawRect(bar, topLeft = Offset(0f, size.height - 3.dp.toPx()), size = Size(w, 3.dp.toPx()))
    }.then(hold.gesture)
}

/**
 * Press and hold for [Touch.HOLD_TO_CONFIRM_MS] to fire [onConfirm]. A red fill
 * sweeps across while held and falls back if released early, so a brush with a
 * glove never ends a ride. Accessibility services get a plain click action.
 */
@Composable
fun HoldButton(
    text: String,
    holdingText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Pitwall.colors
    val hold = rememberHold(text, onConfirm)
    Box(
        modifier
            .height(Touch.cockpit)
            .clip(Shapes.pill)
            .background(c.bg2)
            .border(1.dp, c.bg3, Shapes.pill)
            .holdToConfirm(hold),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).clip(Shapes.chip).background(c.danger))
            Spacer(Modifier.width(10.dp))
            HoldLabel(if (hold.holding) holdingText else text)
        }
    }
}

@Composable
private fun HoldLabel(text: String) {
    BasicText(text, style = Pitwall.type.bodyStrong.copy(color = Pitwall.colors.text1))
}
