package com.arunprakashg.pitwall.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.designsystem.Pitwall

/**
 * Arc rev gauge. [rpm] is read inside the draw lambda, so a 10 Hz stream only
 * redraws this canvas: no recomposition, no layout.
 */
@Composable
fun RevGauge(
    rpm: () -> Int,
    modifier: Modifier = Modifier,
    maxRpm: Int = 12_000,
    shiftRpm: Int = 9_500,
    redlineRpm: Int = 10_500,
) {
    val c = Pitwall.colors
    val track = c.bg3
    val accent = c.accent
    val warn = c.warn
    val danger = c.danger
    val tick = c.text4
    Canvas(modifier) {
        val stroke = 14.dp.toPx()
        val inset = stroke / 2
        val arcSize = Size(size.width - stroke, size.width - stroke)
        val topLeft = Offset(inset, inset)
        val start = 150f
        val sweep = 240f
        fun angle(r: Int) = sweep * (r.coerceIn(0, maxRpm) / maxRpm.toFloat())

        drawArc(track, start, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        // Redline band sits on the track so it is visible at idle.
        drawArc(danger.copy(alpha = 0.35f), start + angle(redlineRpm), sweep - angle(redlineRpm), false, topLeft, arcSize,
            style = Stroke(stroke, cap = StrokeCap.Butt))

        val r = rpm()
        val fill = when {
            r >= redlineRpm -> danger
            r >= shiftRpm -> warn
            else -> accent
        }
        if (r > 0) drawArc(fill, start, angle(r), false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))

        // 1k ticks inside the arc.
        val cx = size.width / 2
        val radius = arcSize.width / 2 - stroke
        for (k in 0..maxRpm step 1_000) {
            val a = Math.toRadians((start + angle(k)).toDouble())
            val len = if (k % 5_000 == 0) 10.dp.toPx() else 5.dp.toPx()
            val cos = kotlin.math.cos(a).toFloat()
            val sin = kotlin.math.sin(a).toFloat()
            drawLine(tick, Offset(cx + cos * radius, cx + sin * radius), Offset(cx + cos * (radius - len), cx + sin * (radius - len)), 2.dp.toPx())
        }
    }
}
