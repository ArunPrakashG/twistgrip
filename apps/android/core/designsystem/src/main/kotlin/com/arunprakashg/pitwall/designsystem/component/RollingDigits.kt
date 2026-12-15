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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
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
    val ink = rememberDigitInk(style)
    val pad = with(LocalDensity.current) { 2.dp.toPx() }
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = value.toString() }
            // The line box is taller than the numerals, so clip to the numerals' own height: a rolling digit
            // then appears and leaves at the number's edges instead of showing in the space above and below.
            .drawWithContent {
                if (ink == null) drawContent()
                else clipRect(top = (ink.first - pad).coerceAtLeast(0f), bottom = (ink.second + pad).coerceAtMost(size.height)) {
                    this@drawWithContent.drawContent()
                }
            },
    ) {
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

/**
 * Where the digits' ink sits in a line of [style], in px from the top of the text box: the top of the tallest
 * digit and the bottom of the lowest. Null if the typeface isn't ready, and then the line box clips as before.
 */
@Composable
private fun rememberDigitInk(style: TextStyle): Pair<Float, Float>? {
    val measurer = rememberTextMeasurer()
    val resolver = LocalFontFamilyResolver.current
    val density = LocalDensity.current
    return remember(style, density, resolver) {
        val typeface = resolver.resolve(
            style.fontFamily,
            style.fontWeight ?: FontWeight.Normal,
            style.fontStyle ?: FontStyle.Normal,
            style.fontSynthesis ?: FontSynthesis.All,
        ).value as? android.graphics.Typeface ?: return@remember null
        val paint = android.graphics.Paint().apply {
            this.typeface = typeface
            textSize = with(density) { style.fontSize.toPx() }
        }
        val bounds = android.graphics.Rect()
        paint.getTextBounds(DIGITS, 0, DIGITS.length, bounds)
        val baseline = measurer.measure(DIGITS, style).firstBaseline
        (baseline + bounds.top) to (baseline + bounds.bottom)
    }
}

private const val DIGITS = "0123456789"
