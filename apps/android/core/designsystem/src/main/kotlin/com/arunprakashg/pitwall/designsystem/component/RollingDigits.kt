package com.arunprakashg.pitwall.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.ReduceMotion

/**
 * A number whose changed digits roll (up when rising, down when falling). Digits
 * are tabular, so nothing shifts sideways. Unchanged digits do not recompose. Under
 * [ReduceMotion] they cross-fade in place instead.
 */
@Composable
fun RollingDigits(value: Int, style: TextStyle, modifier: Modifier = Modifier, minDigits: Int = 1) {
    val text = value.toString().padStart(minDigits, ' ')
    val reduced = ReduceMotion.on()
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = value.toString() }) {
        text.forEachIndexed { i, ch ->
            // Key by place value so the ones digit stays the ones digit when the width changes.
            androidx.compose.runtime.key(text.length - i) {
                AnimatedContent(
                    targetState = ch,
                    modifier = Modifier.clipToBounds(),
                    transitionSpec = {
                        if (reduced) return@AnimatedContent fadeIn(tween(Motion.FAST)).togetherWith(fadeOut(tween(Motion.FAST)))
                        val up = targetState > initialState
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(Motion.DIGIT_ROLL, easing = Motion.Roll)
                        (slideInVertically(spec) { h -> if (up) h else -h })
                            .togetherWith(slideOutVertically(spec) { h -> if (up) -h else h })
                    },
                    label = "digit",
                ) { c -> BasicText(c.toString(), style = style) }
            }
        }
    }
}
