package com.arunprakashg.pitwall.widgets

import androidx.compose.runtime.getValue
import com.arunprakashg.pitwall.data.BikeRepository
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.Snapshot
import com.arunprakashg.pitwall.surfaces.Snapshots
import com.arunprakashg.pitwall.surfaces.Surfaces
import com.arunprakashg.pitwall.ui.common.LOW_BARS
import com.arunprakashg.pitwall.ui.findbike.distance
import com.arunprakashg.pitwall.ui.findbike.distanceText
import com.arunprakashg.pitwall.ui.findbike.lastKnown
import com.arunprakashg.pitwall.ui.findbike.walkMinutes
import com.arunprakashg.pitwall.ui.logbook.rideTitleAt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Home-screen widgets. Each draws from [Surfaces.state], which changes at most once every
 * [Surfaces.TICK_MS] or when a ride starts or ends. Ride time is a system chronometer that ticks
 * on its own, so a ride never forces a redraw just to move the clock.
 */
object Widgets {
    internal suspend fun update(context: Context, s: Snapshot, old: Snapshot?) {
        val m = GlanceAppWidgetManager(context)
        suspend fun placed(c: Class<out GlanceAppWidget>) = m.getGlanceIds(c).isNotEmpty()
        val bike = old == null || s.copy(muted = false) != old.copy(muted = false)
        val fuel = old == null || s.fuelPct != old.fuelPct || s.rangeKm != old.rangeKm || s.fuelFromDemo != old.fuelFromDemo || s.miles != old.miles ||
            s.fuelBars != old.fuelBars || s.barsOf != old.barsOf
        val find = old == null || s.spot != old.spot || s.riding != old.riding || s.clock24 != old.clock24
        if (bike && placed(BikeWidget::class.java)) BikeWidget().updateAll(context)
        if (fuel && placed(FuelWidget::class.java)) FuelWidget().updateAll(context)
        if (find && placed(FindBikeWidget::class.java)) FindBikeWidget().updateAll(context)
    }
}

/** Night Circuit, fixed: widgets sit on any wallpaper, so they keep their own dark card. */
private object W {
    val card = ColorProvider(Color(0xFF0F1014))
    val raised = ColorProvider(Color(0xFF18191D))
    val tx1 = ColorProvider(Color(0xFFF4F5F8))
    val tx2 = ColorProvider(Color(0xFFBABEC6))
    val tx3 = ColorProvider(Color(0xFF8E929B))
    val volt = ColorProvider(Color(0xFFD0FA40))
    val amber = ColorProvider(Color(0xFFFFB02B))
    val voltDim = ColorProvider(Color(0xFF23280F))
}

private abstract class PitwallWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val first = Surfaces.state.value ?: Snapshots.read(context)
        provideContent {
            val s = Surfaces.state.collectAsState().value ?: first
            Content(s)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { Content(Snapshot.preview) }
    }

    @Composable abstract fun Content(s: Snapshot)
}

/** 4 × 2: range when parked; ride time and the ride's name, then trip, fuel and range on a ride. */
private class BikeWidget : PitwallWidget() {
    @Composable override fun Content(s: Snapshot) {
        val model by BikeRepository.model.collectAsState()
        Card(if (s.riding) DeepLink.COCKPIT else DeepLink.GARAGE) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(model.shortName, style = TextStyle(color = W.tx1, fontSize = 15.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.defaultWeight())
                Pill(pill(s), live = s.riding || s.link == LinkState.STREAMING)
            }
            if (s.riding) {
                Spacer(GlanceModifier.height(10.dp))
                AndroidRemoteViews(
                    RemoteViews(LocalContext.current.packageName, R.layout.widget_ride_time).apply {
                        val base = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - s.rideStartMs)
                        setChronometer(R.id.chronometer, base, null, true)
                        setTextViewText(R.id.ride_name, if (s.demo) "Demo ride" else rideTitleAt(s.rideStartMs))
                    },
                    // Without a height the host stretches the view and pushes the stats off the card.
                    GlanceModifier.fillMaxWidth().height(46.dp),
                )
                Label("RIDE TIME · SINCE ${hhmm(s.rideStartMs)}")
                Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth()) {
                    Stat("TRIP", Units.distText(s.rideDeciKm / 10.0), GlanceModifier.defaultWeight())
                    Stat("FUEL", s.fuelShort ?: "--", GlanceModifier.defaultWeight())
                    if (s.barsOf == 0) Stat("RANGE", s.rangeKm?.let { Units.distText(it) } ?: "--", GlanceModifier.defaultWeight())
                }
            } else {
                Spacer(GlanceModifier.defaultWeight())
                Row(verticalAlignment = Alignment.Bottom, modifier = GlanceModifier.semantics { contentDescription = rangeDescription(s) }) {
                    Text((if (s.barsOf > 0) s.fuelBars?.toString() else s.rangeKm?.let { Units.dist(it).toString() }) ?: "--", style = TextStyle(color = W.tx1, fontSize = 44.sp, fontWeight = FontWeight.Bold))
                    Spacer(GlanceModifier.width(6.dp))
                    Text(
                        if (s.barsOf > 0) "of ${s.barsOf} bars of fuel" else "${Units.distUnit} range" + (s.fuelPct?.let { " · fuel $it%" } ?: ""),
                        modifier = GlanceModifier.padding(bottom = 8.dp),
                        style = TextStyle(color = W.tx2, fontSize = 13.sp),
                    )
                }
                s.spot?.let { Label("PARKED ${dated(it.atMs).uppercase()}" + (s.lastRideRs?.let { rs -> " · LAST RIDE ≈ ₹ %,d".format(rs) } ?: "")) }
            }
        }
    }

    private fun pill(s: Snapshot): String = when {
        s.riding && s.demo -> "DEMO RIDE"
        s.riding -> "RIDING"
        s.demo -> "DEMO"
        !s.paired -> "NOT PAIRED"
        s.link == LinkState.STREAMING -> "LINKED"
        else -> "PARKED"
    }

    private fun rangeDescription(s: Snapshot) =
        if (s.barsOf > 0) s.fuelBars?.let { "Fuel, $it of ${s.barsOf} bars" } ?: "Fuel unknown"
        else (s.rangeKm?.let { "${Units.dist(it)} ${Units.distSpoken} range" } ?: "Range unknown") + (s.fuelPct?.let { ", fuel $it percent" } ?: "")
}

/** 2 × 2: a fuel ring and the range left. Opens Fuel. */
private class FuelWidget : PitwallWidget() {
    @Composable override fun Content(s: Snapshot) {
        val settings = Settings(LocalContext.current)
        val bars = s.barsOf > 0
        val low = if (bars) settings.lowFuelBars * 100 / s.barsOf else settings.lowFuelAlertPct
        val pct = if (bars) s.fuelBars?.let { it * 100 / s.barsOf } else s.fuelPct
        val isLow = if (bars) (s.fuelBars ?: s.barsOf) <= LOW_BARS else (s.fuelPct ?: 100) <= LOW_TONE_PCT
        Card(DeepLink.FUEL, centred = true) {
            Box(
                GlanceModifier.size(96.dp).semantics { contentDescription = if (bars) s.fuelBars?.let { "Fuel, $it of ${s.barsOf} bars" } ?: "Fuel unknown" else s.fuelPct?.let { "Fuel $it percent" } ?: "Fuel unknown" },
                contentAlignment = Alignment.Center,
            ) {
                Image(ImageProvider(fuelRing(pct, low, isLow)), contentDescription = null, modifier = GlanceModifier.fillMaxSize())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        s.fuelShort ?: "--",
                        style = TextStyle(color = if (isLow) W.amber else W.tx1, fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    )
                    Label(if (s.fuelFromDemo) "DEMO" else "FUEL")
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            Text(if (bars) "bars of fuel" else s.rangeKm?.let { "${Units.distText(it)} left" } ?: "Range unknown", style = TextStyle(color = W.tx2, fontSize = 13.sp))
        }
    }
}

/** 2 × 2: where the bike was left, over a sketch of streets. Opens Find my bike. */
private class FindBikeWidget : PitwallWidget() {
    @Composable override fun Content(s: Snapshot) {
        val context = LocalContext.current
        val spot = s.spot
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(W.card)
                .clickable(actionStartActivity(DeepLink.intent(context, DeepLink.FIND_BIKE).setData(Uri.parse("pitwall://open/${DeepLink.FIND_BIKE}")))),
        ) {
            Image(ImageProvider(streets()), contentDescription = null, modifier = GlanceModifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Column(GlanceModifier.fillMaxSize().padding(16.dp)) {
                Spacer(GlanceModifier.defaultWeight())
                when {
                    s.riding -> {
                        Text("With you", style = TextStyle(color = W.tx1, fontSize = 20.sp, fontWeight = FontWeight.Bold))
                        Text("Saves where you park", style = TextStyle(color = W.tx2, fontSize = 12.sp))
                    }
                    spot != null -> {
                        val metres = runCatching { lastKnown(context) }.getOrNull()?.let { distance(it.latitude, it.longitude, spot.lat, spot.lon) }
                        Text(
                            metres?.let { distanceText(it).removeSuffix(" away") } ?: hhmm(spot.atMs),
                            style = TextStyle(color = W.tx1, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                        )
                        Text(
                            metres?.let { "Saved ${dated(spot.atMs)} · ${walkMinutes(it)} min walk" } ?: "Saved ${Clock.format("d MMM", spot.atMs)} · tap for the map",
                            style = TextStyle(color = W.tx2, fontSize = 12.sp),
                        )
                    }
                    else -> {
                        Text("No spot yet", style = TextStyle(color = W.tx1, fontSize = 20.sp, fontWeight = FontWeight.Bold))
                        Text("Saved when a ride ends", style = TextStyle(color = W.tx2, fontSize = 12.sp))
                    }
                }
            }
        }
    }
}

/** Amber from here down, as in the app. */
private const val LOW_TONE_PCT = 15

/** The fuel arc on a dark track, with a tick where the low-fuel alert sits. */
private fun fuelRing(pct: Int?, lowPct: Int, low: Boolean): Bitmap {
    val px = 192
    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val cv = Canvas(b)
    val stroke = 16f
    val r = RectF(stroke, stroke, px - stroke, px - stroke)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    paint.color = 0xFF24262C.toInt()
    cv.drawArc(r, 0f, 360f, false, paint)
    if (pct != null && pct > 0) {
        paint.color = if (low) 0xFFFFB02B.toInt() else 0xFFD0FA40.toInt()
        cv.drawArc(r, -90f, 360f * pct.coerceAtMost(100) / 100f, false, paint)
    }
    val a = Math.toRadians(-90.0 + 360.0 * lowPct / 100)
    val c = px / 2f
    val r0 = c - stroke * 1.9f
    val r1 = c - stroke * 0.1f
    paint.apply { color = 0xFFFFB02B.toInt(); strokeWidth = 4f; strokeCap = Paint.Cap.BUTT }
    cv.drawLine(c + (cos(a) * r0).toFloat(), c + (sin(a) * r0).toFloat(), c + (cos(a) * r1).toFloat(), c + (sin(a) * r1).toFloat(), paint)
    return b
}

/** A few dark streets, a block and the bike's dot. Not a real map: just enough to read as one. */
private fun streets(): Bitmap {
    val w = 320
    val h = 320
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = Canvas(b)
    cv.drawColor(0xFF121318.toInt())
    val road = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF23252B.toInt(); strokeWidth = 18f; strokeCap = Paint.Cap.SQUARE }
    cv.drawLine(130f, -10f, 150f, 330f, road)
    cv.drawLine(-10f, 70f, 330f, 40f, road)
    cv.drawLine(-10f, 200f, 330f, 220f, road)
    road.strokeWidth = 8f
    cv.drawLine(150f, 120f, 330f, 110f, road)
    val block = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B1D22.toInt() }
    cv.drawRoundRect(RectF(200f, 130f, 300f, 190f), 12f, 12f, block)
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33D0FA40 }
    cv.drawCircle(142f, 128f, 22f, dot)
    dot.color = 0xFFD0FA40.toInt()
    cv.drawCircle(142f, 128f, 9f, dot)
    return b
}

@Composable
private fun Card(route: String, centred: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().cornerRadius(24.dp).background(W.card).padding(16.dp)
            .clickable(actionStartActivity(DeepLink.intent(LocalContext.current, route).setData(Uri.parse("pitwall://open/$route")))),
    ) {
        Column(
            GlanceModifier.fillMaxSize(),
            horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start,
            verticalAlignment = if (centred) Alignment.CenterVertically else Alignment.Top,
        ) { content() }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = TextStyle(color = W.tx3, fontSize = 11.sp, fontWeight = FontWeight.Medium))
}

@Composable
private fun Pill(text: String, live: Boolean) {
    Box(GlanceModifier.cornerRadius(10.dp).background(if (live) W.voltDim else W.raised).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(if (live) "● $text" else text, style = TextStyle(color = if (live) W.volt else W.tx2, fontSize = 10.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: GlanceModifier) {
    Column(modifier) {
        Label(label)
        Text(value, style = TextStyle(color = W.tx1, fontSize = 17.sp, fontWeight = FontWeight.Bold))
    }
}

private fun hhmm(ms: Long) = Clock.time(ms)

/** With the date, always: a parked bike's widget may not be drawn again for days, so "yesterday" would go wrong. */
private fun dated(ms: Long) = Clock.format("d MMM, ${Clock.hm}", ms)

class BikeWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = BikeWidget() }
class FuelWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = FuelWidget() }
class FindBikeWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = FindBikeWidget() }
