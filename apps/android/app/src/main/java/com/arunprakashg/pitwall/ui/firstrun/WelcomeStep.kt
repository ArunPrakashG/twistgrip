package com.arunprakashg.pitwall.ui.firstrun

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Palette
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.RollingDigits
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private const val A0 = 140f
private const val SWEEP = 260f
private const val MAX_RPM = 12_000f
private const val IDLE_RPM = 1_480f

/**
 * The first screen: the rev gauge sweeps to the limiter and settles at idle, the way the
 * cluster does at key-on, then the rider pairs or explores with the demo bike.
 */
@Composable
internal fun WelcomeStep(onPair: () -> Unit, onDemo: () -> Unit) {
    val c = Pitwall.colors
    val scope = rememberCoroutineScope()
    // 0 dark, 1 sweeping up, 2 falling back, 3 idling
    var phase by remember { mutableIntStateOf(0) }
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(520)
        phase = 1
        sweep.animateTo(MAX_RPM, tween(820, easing = Motion.Out))
        phase = 2
        sweep.animateTo(0f, tween(640, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        phase = 3
    }
    val wobble by rememberInfiniteTransition(label = "idle").animateFloat(
        0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(860, easing = LinearEasing), RepeatMode.Restart), label = "idle",
    )
    val rpm = if (phase == 3) maxOf(IDLE_RPM + sin(wobble) * 45f, sweep.value) else sweep.value
    fun blip() {
        if (phase < 3) return
        scope.launch {
            sweep.animateTo(9_300f, tween(200, easing = Motion.Out))
            sweep.animateTo(0f, tween(900, easing = Motion.Standard))
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg0)) {
        // Faint grid and an accent glow behind the gauge.
        val glow = c.accent
        val gridIn by animateFloatAsState(if (phase >= 1) 1f else 0f, tween(1200), label = "grid")
        Canvas(Modifier.fillMaxWidth().height(520.dp).alpha(gridIn)) {
            val step = 26.dp.toPx()
            val line = Color.White.copy(alpha = 0.035f)
            var x = step / 2
            while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
            var y = 5.dp.toPx() + step
            while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
            val centre = Offset(size.width / 2, size.height * 0.45f)
            drawRect(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, c.bg0), centre, size.minDimension * 0.62f))
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.11f), glow.copy(alpha = 0.03f), Color.Transparent), centre, size.width * 0.8f))
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Short screens and large text scroll the story; the two choices stay put.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(16.dp))
                ShiftStrip(rpm, allOn = phase == 1, Modifier.padding(horizontal = 48.dp))
                Box(
                    Modifier.padding(horizontal = 24.dp).padding(top = 12.dp).fillMaxWidth().aspectRatio(342f / 272f)
                        .clip(RoundedCornerShape(28.dp))
                        .clickable(onClickLabel = "Blip the throttle", role = Role.Button) { blip() }
                        .semantics { contentDescription = "Rev gauge. Tap to blip the throttle" },
                ) {
                    WelcomeGauge(rpm, Modifier.fillMaxSize())
                    GaugeCentre(phase)
                }

                Spacer(Modifier.height(12.dp))
                Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BasicText(
                        buildAnnotatedString {
                            append("TWIST"); withStyle(SpanStyle(color = c.accent)) { append("GRIP") }
                        },
                        style = Pitwall.type.titleL.copy(fontSize = 52.sp, lineHeight = 52.sp, color = c.text1),
                        maxLines = 1,
                        // One line on every phone: 52 sp where it fits, smaller on narrow screens.
                        autoSize = TextAutoSize.StepBased(minFontSize = 32.sp, maxFontSize = 52.sp),
                    )
                    BasicText("The pit wall in your pocket.", style = Pitwall.type.body.copy(fontSize = 20.sp, lineHeight = 26.sp, color = c.text2))
                    BasicText(
                        "For TVS bikes with a Bluetooth cluster. Tested first on the Apache RTR 310.",
                        Modifier.testTag("firstrun-bikes"),
                        style = Pitwall.type.callout.copy(fontSize = 14.sp, lineHeight = 20.sp, color = c.text3),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Feature(Icons.Outlined.Speed, "A live cockpit", "Speed, revs, gear and shift lights")
                    Feature(Icons.Outlined.Route, "Every ride, replayable", "Route, speed and revs, saved for you")
                    Feature(Icons.Outlined.Build, "Health before you ride", "Battery, faults and service at a glance")
                }
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Cta("Pair my bike", onPair, tag = "firstrun-pair")
                Box(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onDemo)
                        .testTag("firstrun-demo"),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("Explore with a demo bike", style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, color = c.text1))
                }
            }
            BasicText(
                "Independent app. Not affiliated with or endorsed by TVS Motor Company.",
                Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 12.dp),
                style = Pitwall.type.callout.copy(fontSize = 11.sp, lineHeight = 16.sp, color = c.text3, textAlign = TextAlign.Center),
            )
        }
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, sub: String) {
    val c = Pitwall.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.bg2), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = c.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = Pitwall.type.bodyStrong.copy(fontSize = 15.sp, lineHeight = 20.sp, color = c.text1))
            BasicText(sub, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 18.sp, color = c.text3))
        }
    }
}

/** Fifteen shift lights: accent, then amber, then red. */
@Composable
internal fun ShiftStrip(rpm: Float, allOn: Boolean, modifier: Modifier = Modifier, gap: Int = 4, sunlight: Boolean = false) {
    val c = Pitwall.colors
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
        repeat(15) { i ->
            val on = allOn || rpm >= 6_400 + i * 190
            val lit = if (sunlight) when { i < 5 -> Palette.Ink1; i < 10 -> Palette.AmberInk; else -> Palette.RedInk }
            else when { i < 5 -> c.accent; i < 10 -> Palette.Amber; else -> Palette.Red }
            val off = if (sunlight) Color(0xFFE2E3DC) else Color(0xFF1C1D22)
            Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(2.dp)).background(if (on) lit else off))
        }
    }
}

@Composable
private fun GaugeCentre(phase: Int) {
    val c = Pitwall.colors
    val digits by animateFloatAsState(if (phase >= 1) 1f else 0f, tween(300), label = "digits")
    val ready by animateFloatAsState(if (phase == 3) 1f else 0f, tween(400, easing = Motion.Standard), label = "ready")
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800, easing = Motion.Standard), RepeatMode.Restart), label = "pulse",
    )
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.fillMaxHeight(0.27f))
        Mono("RTR", Modifier.alpha(digits), color = c.text3, size = 11, tracking = 3.5f)
        Spacer(Modifier.height(4.dp))
        RollingDigits(
            if (phase >= 1) 310 else 0,
            Pitwall.type.numL.copy(fontSize = 96.sp, lineHeight = 96.sp, color = c.text1),
            Modifier.alpha(digits),
            minDigits = 3,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.alpha(ready), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(7.dp).scale(1f + pulse * 1.6f).alpha(0.7f * (1 - pulse)).clip(CircleShape).background(c.accent))
                Box(Modifier.size(7.dp).clip(CircleShape).background(c.accent))
            }
            Spacer(Modifier.width(9.dp))
            Mono("READY TO PAIR", color = c.text2, size = 11, tracking = 1.5f)
        }
    }
}

/** The board's gauge: 0 to 12 over 260°, red from 10. Drawn in the board's 342 × 272 units. */
@Composable
private fun WelcomeGauge(rpm: Float, modifier: Modifier = Modifier) {
    val c = Pitwall.colors
    val measurer = rememberTextMeasurer()
    val numStyle = Pitwall.type.label.copy(fontSize = 11.sp, letterSpacing = 0.sp)
    Canvas(modifier) {
        val u = size.width / 342f
        val centre = Offset(171f * u, 160f * u)
        fun arc(r: Float, from: Float, to: Float, color: Color, width: Float) {
            drawArc(color, from, to - from, false, Offset(centre.x - r * u, centre.y - r * u), Size(2 * r * u, 2 * r * u), style = Stroke(width * u))
        }
        fun tick(r0: Float, r1: Float, deg: Float, color: Color, width: Float) {
            val a = Math.toRadians(deg.toDouble())
            val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
            drawLine(color, centre + Offset(dx * r0 * u, dy * r0 * u), centre + Offset(dx * r1 * u, dy * r1 * u), width * u, StrokeCap.Round)
        }
        arc(128f, A0, A0 + SWEEP, c.bg2, 10f)
        arc(128f, A0 + SWEEP * 10 / 12, A0 + SWEEP, Palette.Red.copy(alpha = 0.3f), 10f)
        for (i in 0..48) {
            if (i % 4 == 0 || i == 40) continue
            tick(141f, 146f, A0 + SWEEP * i / 48, if (i > 40) Palette.Red.copy(alpha = 0.5f) else c.bg4, 1.4f)
        }
        for (k in 0..12) tick(139f, 152f, A0 + SWEEP * k / 12, if (k >= 10) Palette.Red else c.text4, 2f)
        val frac = (rpm / MAX_RPM).coerceIn(0f, 1f)
        if (frac > 0f) {
            arc(128f, A0, A0 + SWEEP * frac, c.accent.copy(alpha = 0.13f), 28f)
            arc(128f, A0, A0 + SWEEP * frac, c.accent, 10f)
        }
        tick(118f, 154f, A0 + SWEEP * frac, c.text1, 3f)
        for (k in 0..12) {
            val a = Math.toRadians((A0 + SWEEP * k / 12).toDouble())
            val p = centre + Offset(cos(a).toFloat() * 106f * u, sin(a).toFloat() * 106f * u)
            val t = measurer.measure(k.toString(), numStyle.copy(color = if (k >= 10) Palette.Red else c.text3))
            drawText(t, topLeft = p - Offset(t.size.width / 2f, t.size.height / 2f))
        }
    }
}
