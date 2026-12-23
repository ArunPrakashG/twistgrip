package com.arunprakashg.pitwall.wear

import androidx.compose.ui.platform.LocalLocale
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import android.text.format.DateFormat
import android.graphics.RuntimeShader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.TimeText
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.WearLink
import kotlin.math.cos
import kotlin.math.sin

/** Night Circuit on the wrist: grey by default, volt means live. */
private val Volt = Color(0xFFD0FA40)
private val Ink = Color(0xFF0B0C08)
private val Tx2 = Color(0xFFBABEC6)
private val Tx3 = Color(0xFF8E929B)
private val Amber = Color(0xFFFFB02B)
private val Danger = Color(0xFFFC4B44)
private val Track = Color(0xFF18191D)

class MainActivity : ComponentActivity() {
    // The ride's ongoing activity is a notification, so it needs this before the first ride.
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WearState.load(this)
        if (savedInstanceState == null && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (intent.getBooleanExtra(EXTRA_FIND, false)) findBike()
        setContent {
            MaterialTheme(colorScheme = ColorScheme(primary = Volt, onPrimary = Ink)) {
                val ride by WearState.ride.collectAsStateWithLifecycle()
                val parked by WearState.parked.collectAsStateWithLifecycle()
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val r = ride
                    if (r != null) RideScreen(r) else ParkedScreen(parked, onFindBike = { findBike() })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_FIND, false)) findBike()
    }

    /** Hands the parked spot to the watch's maps app. */
    private fun findBike() {
        val p = WearState.parkedNow(this)
        val lat = p?.lat
        val lon = p?.lon
        if (lat == null || lon == null) {
            Toast.makeText(this, "No parking spot yet", Toast.LENGTH_SHORT).show()
            return
        }
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon(Your bike)"))
        runCatching { startActivity(geo) }.onFailure { Toast.makeText(this, "No maps app on this watch", Toast.LENGTH_SHORT).show() }
    }

    companion object {
        const val EXTRA_FIND = "find"
    }
}

/** Rev arc, gear, speed and the indicator, refreshed once a second by the phone. Icons over words: it's read at a glance. */
@Composable
private fun RideScreen(r: WearLink.Ride) {
    val left = r.indicator == Indicator.LEFT || r.indicator == Indicator.HAZARD
    val right = r.indicator == Indicator.RIGHT || r.indicator == Indicator.HAZARD
    Box(Modifier.fillMaxSize().testTag("wear-ride"), contentAlignment = Alignment.Center) {
        if (left || right) IndicatorGlow(left, right)
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val w = 10.dp.toPx()
            val inset = w / 2
            val arc = Size(size.width - w, size.height - w)
            val tl = Offset(inset, inset)
            drawArc(Track, START, SWEEP, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            val frac = (r.rpm / MAX_RPM).coerceIn(0f, 1f)
            if (frac > 0f) drawArc(Volt, START, SWEEP * frac, false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
            // Redline tick at 10,000 rpm, just outside the arc.
            val a = Math.toRadians((START + SWEEP * 10 / 12).toDouble())
            val c = center
            val r0 = size.minDimension / 2 - w * 0.2f
            val r1 = r0 - w * 1.6f
            drawLine(Danger, c + Offset((cos(a) * r1).toFloat(), (sin(a) * r1).toFloat()), c + Offset((cos(a) * r0).toFloat(), (sin(a) * r0).toFloat()), 3.dp.toPx())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(clock(), color = Tx2, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Arrow(R.drawable.ic_turn_left, "Left indicator on", left)
                Text(
                    r.shown.whole(r.speedKmh).toString(),
                    Modifier.padding(horizontal = 6.dp).semantics { contentDescription = "${r.shown.whole(r.speedKmh)} ${r.shown.distSpoken} an hour" },
                    fontSize = 46.sp, fontWeight = FontWeight.Bold,
                )
                Arrow(R.drawable.ic_turn_right, "Right indicator on", right)
            }
            Text(r.shown.speedUnit.uppercase(), color = Tx3, fontSize = 9.sp, letterSpacing = 1.sp)
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier.size(30.dp).border(1.5.dp, Volt, RoundedCornerShape(8.dp))
                    .semantics { contentDescription = if (r.gear == 0) "Neutral" else "Gear ${r.gear}" },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (r.gear == 0) "N" else r.gear.toString(), color = Volt, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                r.fuelPct?.let {
                    Fuel(it, Tx2)
                    Spacer(Modifier.width(8.dp))
                }
                Icon(painterResource(R.drawable.ic_route), null, Modifier.size(12.dp), tint = Tx3)
                Text(" ${r.shown.tenths(r.deciKm)} ${r.shown.distUnit}", color = Tx2, fontSize = 11.sp)
            }
            if (r.demo) Text("DEMO", color = Tx3, fontSize = 9.sp)
        }
    }
}

/** A small arrow by the speed: amber when that side is on, the glow does the flashing. */
@Composable
private fun Arrow(icon: Int, label: String, on: Boolean) {
    Icon(
        painterResource(icon),
        if (on) label else null,
        Modifier.size(22.dp).then(if (on) Modifier.testTag("wear-indicator") else Modifier),
        tint = if (on) Amber else Track,
    )
}

/**
 * The sequential indicator, as light: a soft amber front sweeps from the middle out to the bezel
 * on the signalling side, the lit part trails it, then the side fades. Hazards light both halves.
 * Same curve as docs/design/watch-face.js.
 */
@Composable
private fun IndicatorGlow(left: Boolean, right: Boolean) {
    val phase by rememberInfiniteTransition(label = "indicator")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(GLOW_PERIOD_MS, easing = LinearEasing)), label = "phase")
    val shader = remember { runCatching { RuntimeShader(GLOW_AGSL) }.getOrNull() }
    Canvas(Modifier.fillMaxSize()) {
        if (shader != null) {
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("phase", phase)
            shader.setFloatUniform("sides", if (left) 1f else 0f, if (right) 1f else 0f)
            drawRect(ShaderBrush(shader))
        } else {
            // No AGSL (tests): the same idea with plain gradients.
            val fade = 1f - ((phase - 0.6f) / 0.4f).coerceIn(0f, 1f)
            val glow = Amber.copy(alpha = 0.6f * fade)
            if (left) drawRect(Brush.horizontalGradient(listOf(glow, Color.Transparent), 0f, size.width / 2), size = Size(size.width / 2, size.height))
            if (right) drawRect(Brush.horizontalGradient(listOf(Color.Transparent, glow), size.width / 2, size.width), Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
        }
    }
}

private const val GLOW_PERIOD_MS = 680

private const val GLOW_AGSL = """
uniform float2 size;
uniform float phase;
uniform float2 sides;

half4 main(float2 p) {
    float2 c = size * 0.5;
    float r = min(c.x, c.y);
    float x = (p.x - c.x) / r;
    float d = abs(x);
    float on = x < 0.0 ? sides.x : sides.y;
    float front = smoothstep(0.0, 0.55, phase) * 1.25;
    float fade = 1.0 - smoothstep(0.6, 1.0, phase);
    float lit = smoothstep(0.0, 0.35, front - d);
    float a = on * lit * fade * pow(min(d, 1.0), 1.8) * 0.95;
    a *= 1.0 - smoothstep(0.96, 1.0, length(p - c) / r);
    return half4(1.0, 0.69, 0.17, 1.0) * a;
}
"""

@Composable
private fun Fuel(pct: Int, color: Color) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "Fuel $pct%" }, verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_fuel), null, Modifier.size(12.dp), tint = color)
        Text(" $pct%", color = color, fontSize = 11.sp)
    }
}

/** The time, in the watch's 12 or 24 hour setting, ticking over on the minute. */
@Composable
private fun clock(): String {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - now % 60_000)
            now = System.currentTimeMillis()
        }
    }
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    return SimpleDateFormat(pattern, LocalLocale.current.platformLocale).format(Date(now))
}

private const val START = 140f
private const val SWEEP = 260f
private const val MAX_RPM = 12_000f

/** Range, fuel and a way back to the bike. */
@Composable
private fun ParkedScreen(p: WearLink.Parked?, onFindBike: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        TimeText()
        Column(
            Modifier.fillMaxSize().padding(14.dp).testTag("wear-parked"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(10.dp))
            when {
                p?.demo == true -> Text("DEMO", color = Tx3, fontSize = 11.sp)
                p?.fuelPct != null -> Fuel(p.fuelPct!!, Tx3)
                else -> Text("--", color = Tx3, fontSize = 11.sp)
            }
            Text(
                p?.rangeKm?.let { p.shown.whole(it).toString() } ?: "--",
                Modifier.semantics { contentDescription = p?.rangeKm?.let { "${p.shown.whole(it)} ${p.shown.distSpoken} range" } ?: "Range unknown" },
                fontSize = 44.sp, fontWeight = FontWeight.Bold,
            )
            Text("${p.shown.distUnit.uppercase()} RANGE", color = Tx3, fontSize = 11.sp)
            p?.lastRideRs?.let { Text("Last ride ≈ ₹ %,d".format(it), Modifier.testTag("wear-last-ride"), color = Tx3, fontSize = 11.sp) }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onFindBike,
                enabled = p?.lat != null,
                icon = { Icon(painterResource(R.drawable.ic_place), null, Modifier.size(18.dp)) },
                colors = ButtonDefaults.buttonColors(containerColor = Volt, contentColor = Ink, iconColor = Ink),
            ) { Text("Find bike") }
        }
    }
}
