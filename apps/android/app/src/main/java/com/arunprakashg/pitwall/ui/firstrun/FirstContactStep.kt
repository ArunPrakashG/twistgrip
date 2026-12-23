package com.arunprakashg.pitwall.ui.firstrun

import com.arunprakashg.pitwall.ui.common.EconomyText
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.designsystem.Motion
import com.arunprakashg.pitwall.designsystem.Palette
import com.arunprakashg.pitwall.designsystem.Pitwall
import com.arunprakashg.pitwall.designsystem.component.RollingDigits
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry
import java.util.Locale
import androidx.compose.runtime.collectAsState
import com.arunprakashg.pitwall.data.Units

/**
 * Step 3: the first things read from the bike, so the rider can check the link is reading
 * their bike and reading it right.
 */
@Composable
internal fun FirstContactStep(onBack: () -> Unit, onNext: () -> Unit, onDiagnostics: () -> Unit) {
    val c = Pitwall.colors
    val bike by BikeRepository.state.collectAsState()
    val odoDeci = Live.odoDeciKm.intValue
    val reading = Live.source != Source.None && odoDeci != Telemetry.UNKNOWN
    val demo = Live.source == Source.Demo
    val model by BikeRepository.model.collectAsState()

    Column(Modifier.fillMaxSize().background(c.bg0).statusBarsPadding().navigationBarsPadding().testTag("firstrun-firstcontact")) {
        StepHeader(4, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(20.dp))
            StepTitle(
                "Meet your ${model.shortName}",
                when {
                    !reading -> "Waiting for the first frames from the bike."
                    demo -> "Everything below was just read from the demo bike."
                    else -> "Everything below was just read from the bike."
                },
            )
            Spacer(Modifier.height(12.dp))
            BikeDrawing(Modifier.padding(horizontal = 35.dp).fillMaxWidth().aspectRatio(360f / 214f))
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Mono("ODOMETER", tracking = 1.6f)
                Odometer(if (reading) odoDeci / 10 else null)
                val vin = Live.vin?.take(3)
                val sw = Live.clusterSw.intValue
                Mono(
                    listOfNotNull(
                        vin?.let { "VIN $it •••• •••• ••••" },
                        if (sw != Telemetry.UNKNOWN) "CLUSTER SW $sw" else null,
                    ).joinToString(" · ").ifEmpty { "VIN AND CLUSTER ARRIVE WITH THE FIRST FRAMES" },
                    tracking = 0.8f,
                )
            }
            Spacer(Modifier.height(16.dp))
            // A bike being paired is usually on its stand, where the gauge reads high: show it, and say so.
            val onStand = Live.uprightFuelPct.intValue == Telemetry.UNKNOWN && Live.standFuelPct.intValue != Telemetry.UNKNOWN
            val fuel = if (onStand) Live.standFuelPct.intValue else Live.uprightFuelPct.intValue
            val range = Live.uprightRangeKm.intValue
            val volts = Live.batteryV.intValue
            val faults = Live.sensorFaults.intValue
            val mil = Live.mil.intValue
            val kmpl = Live.avgKmpl.intValue.takeIf { it != Telemetry.UNKNOWN } ?: bike.avgKmpl
            Column(Modifier.padding(horizontal = 24.dp).testTag("firstcontact-facts"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact("FUEL", if (onStand) "ON THE STAND" else if (range != Telemetry.UNKNOWN) Units.distText(range, " ").uppercase() else "", known(fuel), "%", Modifier.weight(1f))
                    Fact("BATTERY", if (Live.rpm.intValue == 0) "ENGINE OFF" else "RUNNING", known(volts), "V", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact("TOP SPEED", "RECORD", bike.topSpeedKmh?.let { Units.speed(it).toString() } ?: "—", Units.speedUnit, Modifier.weight(1f))
                    Fact("0–60 KM/H", "BEST", bike.zeroTo60s?.let { String.format(Locale.US, "%.1f", it) } ?: "—", "s", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact("ECONOMY", "AVERAGE", kmpl?.let { EconomyText.value(it) } ?: "—", EconomyText.unit, Modifier.weight(1f))
                    val known = mil != Telemetry.UNKNOWN && faults != Telemetry.UNKNOWN
                    val noFaults = mil == 0 && faults == 0
                    Fact(
                        "FAULTS", if (!known) "" else if (mil == 1) "MIL ON" else "MIL OFF",
                        when { !known -> "—"; noFaults -> "None"; faults > 0 -> "$faults"; else -> "Check" }, "",
                        Modifier.weight(1f),
                        asideColor = if (!known) c.text3 else if (noFaults) c.accent else c.danger,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Cta("Looks right", onNext, tag = "firstcontact-next")
            TextLink("Something looks off? Open diagnostics", onDiagnostics, tag = "firstcontact-diagnostics")
        }
    }
}

private fun known(v: Int) = if (v == Telemetry.UNKNOWN) "—" else v.toString()

@Composable
private fun Fact(label: String, aside: String, value: String, unit: String, modifier: Modifier, asideColor: Color = Pitwall.colors.text3) {
    val c = Pitwall.colors
    Column(
        modifier.height(58.dp).clip(RoundedCornerShape(16.dp)).background(c.bg1).padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Mono(label, Modifier.weight(1f), tracking = 1f)
            Mono(aside, color = asideColor, tracking = 1f)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(value, style = Pitwall.type.numM.copy(fontSize = 23.sp, lineHeight = 23.sp, color = c.text1), maxLines = 1)
            if (unit.isNotEmpty() && value != "—") {
                Spacer(Modifier.width(4.dp))
                BasicText(unit, style = Pitwall.type.callout.copy(fontSize = 13.sp, lineHeight = 15.sp, color = c.text3))
            }
        }
    }
}

/** Five rolling digit wheels, a thousands mark after the second, then km, or miles when the rider reads those. */
@Composable
private fun Odometer(km: Int?) {
    val c = Pitwall.colors
    val digits = Units.dist(km ?: 0).coerceIn(0, 99_999).toString().padStart(5, '0')
    Row(
        Modifier.semantics(mergeDescendants = true) {
            contentDescription = if (km == null) "Odometer not read yet" else "Odometer ${String.format(Locale.US, "%,d", Units.dist(km))} ${Units.distSpoken}"
        },
        verticalAlignment = Alignment.Bottom,
    ) {
        digits.forEachIndexed { i, ch ->
            Box(
                Modifier.size(44.dp, 58.dp).clip(RoundedCornerShape(10.dp)).background(c.bg1)
                    .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                RollingDigits(
                    if (km == null) 0 else ch.digitToInt(),
                    Pitwall.type.numM.copy(fontSize = 48.sp, lineHeight = 52.sp, color = if (km == null) c.text4 else c.text1),
                )
            }
            if (i == 1) {
                Box(Modifier.padding(start = 6.dp, end = 3.dp, bottom = 4.dp).size(3.dp, 10.dp).clip(RoundedCornerShape(2.dp)).background(c.text4))
            } else if (i < 4) Spacer(Modifier.width(5.dp))
        }
        BasicText(Units.distUnit, Modifier.padding(start = 6.dp, bottom = 6.dp), style = Pitwall.type.body.copy(color = c.text3))
    }
}

/** One stroke of the drawing; [drawn] strokes trace on, the rest fade in. Board units, 360 × 214. */
private class Part(
    val d: String,
    val delay: Int,
    val stroke: Color = Palette.Tx3,
    val width: Float = 1.3f,
    val fill: Color? = null,
    val drawn: Boolean = true,
    val dash: FloatArray? = null,
)

private fun circle(cx: Float, cy: Float, r: Float) =
    "M${cx - r} $cy A $r $r 0 1 1 ${cx + r} $cy A $r $r 0 1 1 ${cx - r} $cy"

private val G6 = Color(0xFF656971)
private val G5 = Color(0xFF4A4E56)
private val G3 = Color(0xFF3A3D44)

private val PARTS = listOf(
    Part("M8 205.5 L352 205.5", 100, stroke = Color(0xFF23252A), drawn = false),
    Part(circle(78f, 160f, 45f), 150), Part(circle(78f, 160f, 38.5f), 260, stroke = G5),
    Part(circle(78f, 160f, 18f), 900, stroke = G6, drawn = false, dash = floatArrayOf(1.6f, 2.4f)),
    Part(circle(78f, 160f, 5f), 500),
    Part(circle(284f, 160f, 45f), 200), Part(circle(284f, 160f, 38.5f), 310, stroke = G5),
    Part(circle(284f, 160f, 26f), 950, stroke = G6, drawn = false, dash = floatArrayOf(1.6f, 2.4f)),
    Part(circle(284f, 160f, 21f), 560, stroke = G3), Part(circle(284f, 160f, 5f), 540),
    Part("M260.8 153.8 A 24 24 0 0 1 267 143", 1000, width = 4.5f),
    Part("M71.8 176.9 A 18 18 0 0 1 64.2 171.6", 1000, width = 4f),
    Part("M80 145 L176 128 M80 175 L178 140", 1050, stroke = G5, drawn = false, dash = floatArrayOf(2f, 2.2f)),
    Part("M162 128 L80 153 M167 140 L82 167 M80 153 C 73 155, 74 166, 82 167", 420),
    Part(circle(164f, 134f, 4.5f), 700),
    Part("M238 116 C 248 126, 249 146, 240 158 L 230 166", 620),
    Part("M232 162 L186 167 L183 178 L229 174 Z", 680, fill = Color(0xFF0C0D10)),
    Part("M186 167 L183 178", 800, stroke = G6),
    Part("M170 112 L200 100 L226 98 L238 112 L232 126 C 240 134, 238 150, 226 156 L 188 158 C 172 158, 164 146, 166 130 Z", 480, fill = Color(0xFF0C0D10)),
    Part(circle(194f, 138f, 11f), 760), Part(circle(194f, 138f, 4.5f), 880, stroke = G6),
    Part(circle(221f, 142f, 6f), 900, stroke = G6), Part(circle(176f, 133f, 4f), 920, stroke = G6),
    Part("M206 106 L232 108 M204 112 L234 115 M204 118 L232 121", 860, stroke = G6),
    Part("M190 86 L166 128", 560),
    Part("M186 68 C 172 71, 154 72, 140 70 L 133 64 C 124 61, 112 58, 96 53 L 103 62 C 116 68, 128 74, 146 80 L 188 84", 380, fill = Color(0xFF0E0F12)),
    Part("M146 80 L188 84 L182 98 L154 96 Z", 640, fill = Color(0xFF0C0D10)),
    Part("M112 66 L100 86", 700),
    Part("M90 84 L104 86 L102 97 L88 95 Z", 760),
    Part("M186 68 C 198 54, 226 48, 246 58 L 256 70 L 262 102 L 250 108 L 236 100 C 222 96, 204 92, 190 86 Z", 300, fill = Color(0xFF111317)),
    Part("M246 60 C 242 74, 240 88, 240 100", 820, stroke = G6),
    Part("M200 64 C 214 56, 230 55, 242 62", 860, stroke = G5),
    Part("M255.9 80.4 L274.1 124.8 M248.1 83.6 L266.3 128 M272.6 125.4 L286.4 159 M267.8 127.4 L281.6 161", 340),
    Part("M244.5 85 L258.5 79.2", 700),
    Part("M254.8 118.2 A 51 51 0 0 1 320.1 123.9", 620),
    Part("M250 78 L232 68 L225 67 M234 69 L230 49", 740),
    Part("M220 47 L238 44 L239 48 L221 51 Z", 840),
    Part("M242 68 L252 62 L257 69 L247 75 Z", 880),
    Part("M256 70 L276 76 L280 92 L270 102 L258 96 Z", 520, fill = Color(0xFF0E0F12)),
    Part("M95 54 L101 60", 1500, stroke = Palette.Red, width = 2f, drawn = false),
)

private const val DRAW_MS = 1_300
private val DrawEase = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

/** The bike traces itself on, then a scan line passes over it. Decoration only. */
@Composable
private fun BikeDrawing(modifier: Modifier) {
    val c = Pitwall.colors
    val paths = remember { PARTS.map { PathParser().parsePathString(it.d).toPath() } }
    val lengths = remember { paths.map { p -> PathMeasure().apply { setPath(p, false) }.length } }
    val t = remember { Animatable(0f) }
    val scan = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        t.animateTo(2_400f, tween(2_400, easing = LinearEasing))
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1_150)
        scan.animateTo(1f, tween(1_300, easing = DrawEase))
    }
    val headlight = c.accent
    BoxWithScan(modifier, scan.value) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 360f
            scale(u, u, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                val now = t.value
                PARTS.forEachIndexed { i, part ->
                    val p = ((now - part.delay) / if (part.drawn) DRAW_MS else 500).coerceIn(0f, 1f)
                    if (p <= 0f) return@forEachIndexed
                    val path = paths[i]
                    if (part.fill != null) drawPath(path, part.fill, alpha = p, style = Fill)
                    val stroke = Stroke(
                        width = part.width, cap = StrokeCap.Round, join = StrokeJoin.Round,
                        pathEffect = when {
                            part.dash != null -> PathEffect.dashPathEffect(part.dash)
                            part.drawn && p < 1f -> PathEffect.dashPathEffect(floatArrayOf(lengths[i] * DrawEase.transform(p), lengths[i] + 1f))
                            else -> null
                        },
                    )
                    drawPath(path, part.stroke, alpha = if (part.drawn) 1f else p, style = stroke)
                }
                val h = ((now - 1_500) / 500f).coerceIn(0f, 1f)
                if (h > 0f) {
                    val head = PathParser().parsePathString("M260 79 L275 83").toPath()
                    drawPath(head, headlight.copy(alpha = 0.25f * h), style = Stroke(7f, cap = StrokeCap.Round))
                    drawPath(head, headlight.copy(alpha = h), style = Stroke(1.6f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@Composable
private fun BoxWithScan(modifier: Modifier, scan: Float, content: @Composable () -> Unit) {
    val accent = Pitwall.colors.accent
    val density = LocalDensity.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        content()
        val a = when { scan <= 0f || scan >= 1f -> 0f; scan < 0.12f -> scan / 0.12f; scan > 0.88f -> (1f - scan) / 0.12f; else -> 1f }
        if (a > 0f) {
            val x = with(density) { (constraints.maxWidth * scan).toDp() }
            Box(
                Modifier.offset(x = x).width(2.dp).fillMaxHeight().alpha(a)
                    .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0f), accent, accent.copy(alpha = 0f)))),
            )
        }
    }
}
