package com.arunprakashg.pitwall.ui.cockpit

import com.arunprakashg.pitwall.data.Units
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import com.arunprakashg.pitwall.analytics.Eco
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.PitwallColors
import com.arunprakashg.pitwall.designsystem.component.DataLabel
import com.arunprakashg.pitwall.designsystem.component.RollingDigits
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.gearText
import com.arunprakashg.pitwall.ui.common.rememberScooter
import kotlin.math.cos
import kotlin.math.sin

internal const val MAX_RPM = 12_000
internal const val REDLINE_RPM = 10_000
private const val LED_STEP_RPM = Settings.SHIFT_FILL_RPM / 14

/** Gauge fill: the rider's accent at night, ink in sunlight (accents wash out in the sun). */
internal val PitwallColors.gaugeFill: Color get() = if (isNight) accent else text1

/** Shift lights between the two indicator arrows. Everything is read in the draw phase. */
@Composable
internal fun ShiftLights(rpm: () -> Float, shiftRpm: Int, modifier: Modifier = Modifier, thick: Boolean = false, steady: Boolean = false) {
    val c = Pitwall.colors
    val blink by rememberInfiniteTransition(label = "blink").animateFloat(
        0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart), label = "blink",
    )
    val off = c.bg3
    val ledColors = listOf(c.gaugeFill, c.warn, c.danger)
    val arrowOn = c.gaugeFill
    Canvas(modifier.fillMaxWidth().height(if (thick) 28.dp else 20.dp)) {
        val arrowW = (if (thick) 32 else 24).dp.toPx()
        val gap = 12.dp.toPx()
        val ind = Live.indicator.intValue
        val on = blink < 0.5f
        val left = (ind == Indicator.LEFT || ind == Indicator.HAZARD) && on
        val right = (ind == Indicator.RIGHT || ind == Indicator.HAZARD) && on
        drawArrow(Offset(0f, 0f), Size(arrowW, size.height), pointLeft = true, if (left) arrowOn else off)
        drawArrow(Offset(size.width - arrowW, 0f), Size(arrowW, size.height), pointLeft = false, if (right) arrowOn else off)

        val r = rpm()
        // Under Reduce Motion the lights hold at full instead of flashing.
        val flash = !steady && r >= shiftRpm && blink % 0.25f < 0.125f
        val x0 = arrowW + gap
        val w = size.width - 2 * (arrowW + gap)
        val ledGap = 4.dp.toPx()
        val ledW = (w - ledGap * 14) / 15
        val ledH = (if (thick) 14 else 8).dp.toPx()
        val y = (size.height - ledH) / 2
        for (i in 0 until 15) {
            val lit = r >= shiftRpm - Settings.SHIFT_FILL_RPM + i * LED_STEP_RPM
            val col = if (lit) ledColors[i / 5] else off
            drawRoundRect(
                col, Offset(x0 + i * (ledW + ledGap), y), Size(ledW, ledH), CornerRadius(3.dp.toPx()),
                alpha = if (lit && flash) 0.2f else 1f,
            )
        }
    }
}

private fun DrawScope.drawArrow(at: Offset, s: Size, pointLeft: Boolean, color: Color) {
    val w = s.width
    val h = s.height
    val p = Path().apply {
        if (pointLeft) {
            moveTo(at.x, at.y + h / 2); lineTo(at.x + w * 0.45f, at.y)
            lineTo(at.x + w * 0.45f, at.y + h * 0.27f); lineTo(at.x + w, at.y + h * 0.27f)
            lineTo(at.x + w, at.y + h * 0.73f); lineTo(at.x + w * 0.45f, at.y + h * 0.73f)
            lineTo(at.x + w * 0.45f, at.y + h)
        } else {
            moveTo(at.x + w, at.y + h / 2); lineTo(at.x + w * 0.55f, at.y)
            lineTo(at.x + w * 0.55f, at.y + h * 0.27f); lineTo(at.x, at.y + h * 0.27f)
            lineTo(at.x, at.y + h * 0.73f); lineTo(at.x + w * 0.55f, at.y + h * 0.73f)
            lineTo(at.x + w * 0.55f, at.y + h)
        }
        close()
    }
    drawPath(p, color)
}

/**
 * The 260° rev arc from the Cockpit board, scaled from its 390 px reference.
 * Only the draw phase reads [rpm].
 */
@Composable
internal fun RevArc(rpm: () -> Float, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = Pitwall.type.label.copy(fontSize = 12.sp, letterSpacing = 0.sp)
    val labels = remember(c) {
        (0..12).map { k -> measurer.measure(k.toString(), labelStyle.copy(color = if (k >= 10) c.danger else c.text3)) }
    }
    val fill = c.gaugeFill
    val tip = if (c.isNight) c.text1 else c.danger
    val night = c.isNight
    Canvas(modifier) {
        val s = size.width / 390f
        val center = Offset(size.width / 2, 170 * s)
        val a0 = 140f
        val sweep = 260f
        val frac = (rpm() / MAX_RPM).coerceIn(0f, 1f)

        if (night && frac > 0f) {
            drawCircle(
                Brush.radialGradient(
                    0f to fill.copy(alpha = 0.15f), 0.42f to fill.copy(alpha = 0.04f), 0.68f to Color.Transparent,
                    center = center, radius = 220 * s,
                ),
                radius = 220 * s, center = center, alpha = 0.3f + 0.7f * frac,
            )
        }

        fun ticks(r0: Float, r1: Float, n: Int, width: Float, keep: (Int) -> Boolean, color: (Int) -> Color) {
            for (i in 0..n) {
                if (!keep(i)) continue
                val a = Math.toRadians((a0 + sweep * i / n).toDouble())
                val cs = cos(a).toFloat(); val sn = sin(a).toFloat()
                drawLine(color(i), center + Offset(cs * r0 * s, sn * r0 * s), center + Offset(cs * r1 * s, sn * r1 * s), width * s, StrokeCap.Round)
            }
        }
        ticks(160f, 165f, 48, 1.5f, { it % 4 != 0 }) { if (it > 40) c.danger.copy(alpha = 0.55f) else c.bg4 }
        ticks(158f, 170f, 12, 2.5f, { true }) { if (it >= 10) c.danger else c.text3 }

        val r = 152 * s
        val tl = center - Offset(r, r)
        val sz = Size(2 * r, 2 * r)
        drawArc(c.bg2, a0, sweep, false, tl, sz, style = Stroke(12 * s))
        drawArc(c.danger.copy(alpha = 0.3f), a0 + sweep * 10 / 12, sweep * 2 / 12, false, tl, sz, style = Stroke(12 * s))
        if (frac > 0f) {
            if (night) drawArc(fill.copy(alpha = 0.13f), a0, sweep * frac, false, tl, sz, style = Stroke(28 * s))
            drawArc(fill, a0, sweep * frac, false, tl, sz, style = Stroke(12 * s))
        }
        rotate(a0 + sweep * frac, center) {
            drawLine(tip, center + Offset(140 * s, 0f), center + Offset(174 * s, 0f), 3 * s, StrokeCap.Round)
        }
        drawCircle(c.text1.copy(alpha = 0.05f), 120 * s, center, style = Stroke(1f))

        labels.forEachIndexed { k, l ->
            val a = Math.toRadians((a0 + sweep * k / 12).toDouble())
            val p = center + Offset(cos(a).toFloat() * 132 * s, sin(a).toFloat() * 132 * s)
            drawText(l, topLeft = p - Offset(l.size.width / 2f, l.size.height / 2f))
        }
    }
}

/** Flat rev bar for the focus and landscape layouts. */
@Composable
internal fun RevBar(rpm: () -> Float, modifier: Modifier = Modifier, height: Dp = 10.dp, labels: IntProgression = 0..12 step 2) {
    val c = Pitwall.colors
    val fill = c.gaugeFill
    // Where a scooter's red zone starts isn't known, so none is drawn.
    val redFrom = if (rememberScooter() == null) REDLINE_RPM else Int.MAX_VALUE
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2))) {
            drawRect(c.bg3)
            if (redFrom < MAX_RPM) {
                val red = size.width * redFrom / MAX_RPM
                drawRect(c.danger.copy(alpha = 0.35f), Offset(red, 0f), Size(size.width - red, size.height))
            }
            val x = size.width * (rpm() / MAX_RPM).coerceIn(0f, 1f)
            drawRect(fill, size = Size(x, size.height))
            // Where the needle would be.
            if (x > 0f) drawRect(c.text1, Offset((x - 1.dp.toPx()).coerceAtLeast(0f), 0f), Size(2.dp.toPx(), size.height))
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(14.dp)) {
            val list = labels.toList()
            list.forEach { k ->
                val bias = k / 12f * 2 - 1
                Box(Modifier.align(androidx.compose.ui.BiasAlignment(bias, 0f))) {
                    BasicText(k.toString(), style = Pitwall.type.label.copy(fontSize = 10.sp, color = if (k * 1000 >= redFrom) c.danger else c.text3))
                }
            }
        }
    }
}

/** The live economy level, 0 to 1, shared by the cockpit layouts; negative while stopped. Written by the cockpit from [Eco.Meter]. */
internal object EcoLive {
    val level = androidx.compose.runtime.mutableFloatStateOf(-1f)
}

/**
 * A bar like the rev bar, for fuel: the fuller it is, the kinder the riding is to the tank right now
 * (speed near the sweet spot, mid revs, light throttle, no hard pulls; a closed throttle in gear is full).
 */
@Composable
internal fun EcoBar(modifier: Modifier = Modifier, height: Dp = 10.dp) {
    val c = Pitwall.colors
    val target = EcoLive.level.floatValue
    val level by androidx.compose.animation.core.animateFloatAsState(target.coerceAtLeast(0f), tween(Motion.STREAM, easing = Motion.Stream), label = "eco")
    val word = when {
        target < 0f -> "--"
        target < 0.35f -> "THIRSTY"
        target < 0.6f -> "MODERATE"
        else -> "ECONOMICAL"
    }
    val tone = when { target < 0f -> c.text3; target < 0.35f -> c.warn; target < 0.6f -> c.text2; else -> c.gaugeFill }
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "Economy: " + word.lowercase() }.testTag("eco-bar")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MonoText("ECO", c.text3)
            Spacer(Modifier.weight(1f))
            MonoText(word, tone)
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height / 2))) {
            drawRect(c.bg3)
            if (target >= 0f) drawRect(tone, size = Size(size.width * level.coerceIn(0f, 1f), size.height))
            // Where "economical" starts.
            val good = size.width * Eco.GOOD
            drawRect(c.text1.copy(alpha = 0.35f), Offset(good - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
        }
    }
}

/** Speed with rolling digits; isolated so only this recomposes on speed changes. */
@Composable
internal fun SpeedReadout(size: TextUnit, modifier: Modifier = Modifier) {
    if (Live.source == Source.None) {   // no bike, so no speed: 0 would say it stands still
        val style = Pitwall.type.numL.copy(fontSize = size, lineHeight = size, color = Pitwall.colors.text3)
        BasicText("--", modifier.semantics { contentDescription = "Speed unknown" }, style = style)
        return
    }
    val speed = Units.speed(Live.speed.intValue)
    Box(modifier.semantics(mergeDescendants = true) { contentDescription = "$speed ${if (Units.miles) "miles" else "kilometres"} per hour" }) {
        RollingDigits(speed, Pitwall.type.numL.copy(fontSize = size, lineHeight = size, color = Pitwall.colors.text1))
    }
}

/** N, 1..6, or -- before the bike has said, rolling vertically like the board's gear drum. */
@Composable
internal fun GearReadout(size: TextUnit, modifier: Modifier = Modifier) {
    val gear = Live.gear.intValue
    val c = Pitwall.colors
    AnimatedContent(
        targetState = gear,
        modifier = modifier.clipToBounds().semantics { contentDescription = when (gear) { Telemetry.UNKNOWN -> "Gear unknown"; 0 -> "Neutral"; else -> "Gear $gear" } },
        transitionSpec = {
            val up = targetState > initialState
            val spec = tween<IntOffset>(220, easing = Motion.Roll)
            slideInVertically(spec) { h -> if (up) h else -h } togetherWith slideOutVertically(spec) { h -> if (up) -h else h }
        },
        label = "gear",
    ) { g ->
        BasicText(
            gearText(g),
            style = Pitwall.type.numL.copy(fontSize = size, lineHeight = size, color = when (g) { Telemetry.UNKNOWN -> c.text3; 0 -> c.gaugeFill; else -> c.text1 }),
        )
    }
}

@Composable
internal fun ModeChip(modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val mode = Live.rideMode.intValue
    Row(
        modifier.height(24.dp).clip(CircleShape).border(1.dp, c.bg4, CircleShape).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(c.gaugeFill))
        DataLabel(if (mode == Telemetry.UNKNOWN) "MODE --" else "MODE $mode", color = c.text2)
    }
}

/** A cockpit stat card: mono label, number, optional unit and a 3 px bar underneath. */
@Composable
internal fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    height: Dp = 72.dp,
    valueSize: TextUnit = 24.sp,
    valueColor: Color = Pitwall.colors.text1,
    bar: (DrawScope.() -> Unit)? = null,
) {
    val c = Pitwall.colors
    Column(
        modifier.height(height).clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(start = 12.dp, end = 12.dp, top = 11.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // One line, shrinking a little before it would wrap: a wrapped label pushes the value out of a narrow tile.
        BasicText(
            label.uppercase(), style = Pitwall.type.label.copy(color = c.text3), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = Pitwall.type.label.fontSize, stepSize = 0.5.sp),
        )
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = valueSize, lineHeight = valueSize, color = valueColor))
            if (unit != null) {
                BasicText(" $unit", style = Pitwall.type.callout.copy(fontSize = 13.sp, color = c.text3))
            }
        }
        Box(Modifier.fillMaxWidth().height(3.dp).then(if (bar != null) Modifier.drawBehind(bar) else Modifier))
    }
}

internal fun DrawScope.fractionBar(frac: Float, track: Color, fill: Color) {
    drawRoundRect(track, cornerRadius = CornerRadius(2.dp.toPx()))
    drawRoundRect(fill, size = Size(size.width * frac.coerceIn(0f, 1f), size.height), cornerRadius = CornerRadius(2.dp.toPx()))
}

internal fun fmtUnknown(v: Int, distance: Boolean = false): String =
    if (v == Telemetry.UNKNOWN) "--" else (if (distance) Units.dist(v) else v).toString()

@Composable
internal fun MonoText(text: String, color: Color, size: TextUnit = 10.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = Pitwall.type.label.copy(fontSize = size, color = color))
}

