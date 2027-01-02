package com.arunprakashg.pitwall.ui.logbook

import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Units
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.share.Lockup
import com.arunprakashg.pitwall.share.SharedBike
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

/** GPX, CSV and the share card for one ride, all built from its samples. */
internal object RideFiles {

    fun hasGpx(samples: List<Sample>) = samples.any { it.lat != null && it.lon != null }

    /** What a ride's files are called, without the ending. */
    fun baseName(ride: Ride) = "twistgrip-ride-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(ride.startMs))

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** [bike] is the model the ride was on, such as "Apache RTR 310". */
    fun writeGpx(ride: Ride, samples: List<Sample>, bike: String, out: OutputStream) {
        val title = xml(rideTitle(ride))
        val w = out.bufferedWriter(Charsets.UTF_8)
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        w.write("<gpx version=\"1.1\" creator=\"Twistgrip\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        w.write("  <metadata><name>$title</name><link href=\"https://${Lockup.ADDRESS}\"><text>Twistgrip</text></link><time>${Instant.ofEpochMilli(ride.startMs)}</time></metadata>\n")
        w.write("  <trk>\n    <name>$title</name>\n    <desc>${xml(bike)}, logged with Twistgrip</desc>\n    <trkseg>\n")
        for (s in samples) {
            val lat = s.lat ?: continue
            val lon = s.lon ?: continue
            w.write("      <trkpt lat=\"${f("%.6f", lat)}\" lon=\"${f("%.6f", lon)}\">")
            s.altM?.let { w.write("<ele>${f("%.1f", it)}</ele>") }
            w.write("<time>${Instant.ofEpochMilli(s.tMs)}</time>")
            s.speedKmh?.let { w.write("<extensions><speed>${f("%.2f", it / 3.6)}</speed></extensions>") }
            w.write("</trkpt>\n")
        }
        w.write("    </trkseg>\n  </trk>\n</gpx>\n")
        w.flush()
    }

    fun writeCsv(samples: List<Sample>, out: OutputStream) {
        val w = out.bufferedWriter(Charsets.UTF_8)
        w.write("t_ms,speed_kmh,rpm,throttle_pct,gear,brake,fuel_pct,odo_km,lat,lon,alt_m\n")
        for (s in samples) {
            w.write(listOf(
                s.tMs, s.speedKmh, s.rpm, s.throttlePct, s.gear, s.brake?.let { if (it) 1 else 0 }, s.fuelPct,
                s.odoKm?.let { f("%.1f", it) }, s.lat?.let { f("%.6f", it) }, s.lon?.let { f("%.6f", it) }, s.altM?.let { f("%.1f", it) },
            ).joinToString(",") { it?.toString() ?: "" })
            w.write("\n")
        }
        w.flush()
    }

    /** Card looks offered on the share screen. */
    enum class CardStyle(val label: String, val bg: Int, val ink: Int, val ink2: Int, val line: IntArray) {
        Night("Night", 0xFF0F1014.toInt(), 0xFFF4F5F8.toInt(), 0xFF8E929B.toInt(), intArrayOf(0xFFD0FA40.toInt(), 0xFFD0FA40.toInt())),
        Heat("Heat", 0xFF140D0B.toInt(), 0xFFF4F5F8.toInt(), 0xFF9B8E8A.toInt(), intArrayOf(0xFFFFB02B.toInt(), 0xFFFC4B44.toInt())),
        Volt("Volt", 0xFFD0FA40.toInt(), 0xFF07080B.toInt(), 0xFF3C4A10.toInt(), intArrayOf(0xFF07080B.toInt(), 0xFF07080B.toInt())),
        Paper("Paper", 0xFFF4F1EA.toInt(), 0xFF07080B.toInt(), 0xFF6B6860.toInt(), intArrayOf(0xFF07080B.toInt(), 0xFF07080B.toInt())),
    }

    /** What goes on the card. [hideEnds] trims 500 m off each end of the route, and keeps the start and end places out of the title, so home stays private. */
    data class CardOptions(val style: CardStyle = CardStyle.Night, val hideEnds: Boolean = true, val showTop: Boolean = true, val showFuel: Boolean = true, val showBike: Boolean = true)

    /** The card written to a PNG in the cache, ready for a share intent. */
    suspend fun shareCard(context: Context, ride: Ride, samples: List<Sample>, options: CardOptions = CardOptions()): File {
        val bmp = renderCard(context, ride, samples, options)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "${baseName(ride)}.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return file
    }

    /**
     * A 1080×1350 card: the route (or the speed trace when there is no GPS), the title and up to four figures.
     * Drawn straight onto a bitmap so the preview and the shared image are the same on every phone.
     */
    suspend fun renderCard(context: Context, ride: Ride, samples: List<Sample>, options: CardOptions): Bitmap {
        val w = 1080; val h = 1350
        val st = options.style
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(st.bg)
        val fuel = if (options.showFuel) runCatching { com.arunprakashg.pitwall.data.FuelCost.of(context, ride) }.getOrNull() else null
        val display = font(context, "archivo") ?: Typeface.DEFAULT_BOLD

        fun text(s: String, x: Float, y: Float, size: Float, color: Int, face: Typeface, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT, label: Boolean = false) {
            cv.drawText(s, x, y, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color; typeface = face; textAlign = align; isFakeBoldText = bold
                // Labels match the app's: Archivo a little narrow and semibold, tracked out.
                if (label) { fontVariationSettings = "'wdth' 87, 'wght' 600"; letterSpacing = 0.1f }
            })
        }

        val bike = SharedBike.of(context, ride.bikeId)
        Lockup.draw(cv, context, display, 80f, 84f, 52f, st.ink)
        text(java.text.SimpleDateFormat("dd.MM.yy", Locale.UK).format(java.util.Date(ride.startMs)), w - 80f, 130f, 30f, st.ink2, display, label = true, align = Paint.Align.RIGHT)
        // A place name can run long: the title shrinks to the card's width rather than off its edge.
        // With the ends hidden the card mustn't name them either: it keeps the time-of-day name.
        val title = if (options.hideEnds) rideTitleAt(ride.startMs) else rideTitle(ride)
        val titleSize = Paint().apply { typeface = display; isFakeBoldText = true; textSize = 78f }
            .let { pt -> val wide = pt.measureText(title); if (wide <= w - 160f) 78f else maxOf(44f, 78f * (w - 160f) / wide) }
        text(title, 80f, 228f, titleSize, st.ink, display, bold = true)
        val end = ride.endMs ?: (ride.startMs + ride.durationS * 1000)
        val hm = Clock.formatter(Clock.hm)
        text("${java.text.SimpleDateFormat("EEEE", Locale.UK).format(java.util.Date(ride.startMs))} · ${hm.format(java.util.Date(ride.startMs))} – ${hm.format(java.util.Date(end))}", 80f, 284f, 34f, st.ink2, display)

        // The bike stands side on, with its wheels on the line over the figures, and the route keeps clear of it.
        val parked = if (options.showBike) bike.still(context) else null

        // Faint contour rings behind the route, as on a topo map.
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = st.ink; alpha = 18 }
        val up = if (parked == null) 0f else 130f
        listOf(140f, 230f, 320f).forEach { cv.drawCircle(w * 0.36f, 690f - up, it, ring) }
        listOf(90f, 160f).forEach { cv.drawCircle(w * 0.7f, 760f - up, it, ring) }

        val box = RectF(120f, 360f, w - 120f, if (parked == null) 1010f else PARKED_TOP)
        val shader = LinearGradient(box.left, box.top, box.right, box.bottom, st.line[0], st.line[1], Shader.TileMode.CLAMP)
        // The speed stands in when there is no route, or too little of one is left without its ends.
        val route = samples.takeIf(::hasGpx)?.let { if (options.hideEnds) withoutEnds(it) else it }?.let { routePath(it, box) } ?: speedPath(samples, box)
        if (st == CardStyle.Night || st == CardStyle.Heat) {
            cv.drawPath(route, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 34f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                this.shader = LinearGradient(box.left, box.top, box.right, box.bottom, st.line[0], st.line[1], Shader.TileMode.CLAMP); alpha = 46
            })
        }
        cv.drawPath(route, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 12f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.shader = shader
        })

        parked?.draw(cv, right = w - 92f, floor = 1087f, width = 552f)
        cv.drawRect(80f, 1086f, w - 80f, 1088f, Paint().apply { color = st.ink; alpha = 40 })
        val cols = buildList {
            add(km(ride.distanceKm) to Units.distUnit.uppercase())
            add((ride.durationS / 60).toString() to "MIN")
            if (options.showTop) add(Units.speed(ride.maxSpeedKmh).toString() to "TOP ${Units.speedUnit.uppercase()}")
            add(Units.speed(RideMath.averageKmh(ride)).toString() to "AVG ${Units.speedUnit.uppercase()}")
        }
        val colW = (w - 160f) / cols.size
        cols.forEachIndexed { i, (value, label) ->
            val x = 80f + i * colW
            text(value, x, 1186f, 64f, st.ink, display, bold = true)
            text(label, x, 1236f, 24f, st.ink2, display, label = true)
        }
        // Mileage and what the ride cost, from the fuel gauge; left off when the gauge never moved.
        val line = listOfNotNull(
            com.arunprakashg.pitwall.ui.common.EconomyText.ofRide(ride)?.let { com.arunprakashg.pitwall.ui.common.EconomyText.text(it) },
            fuel?.costRs?.let { c -> "≈ ₹ %,.0f".format(Locale.US, c) + (ride.distanceKm.takeIf { it >= 1 }?.let { d -> " · ₹ %.1f/%s".format(Locale.US, Units.perDist(c / d), Units.distUnit) } ?: "") },
        ).takeIf { options.showFuel }?.joinToString("   ·   ")
        if (!line.isNullOrEmpty()) text(line, 80f, 1274f, 30f, st.ink, display)
        text(Lockup.ADDRESS.uppercase(Locale.UK), 80f, 1316f, 22f, st.ink2, display, label = true)
        text(listOfNotNull(originTag(ride), bike.name.uppercase(Locale.UK)).joinToString(" · "), w - 80f, 1316f, 22f, st.ink2, display, label = true, align = Paint.Align.RIGHT)
        return bmp
    }

    /** Where the route ends when the bike is under it. */
    private const val PARKED_TOP = 735f

    /** How far from the start and the finish a picture hides the route, in metres. */
    private const val HIDDEN_M = 500f

    /**
     * The part of a route that is [HIDDEN_M] or more from its start and its finish, from the first such fix to the last.
     * Measured straight and not along the road, so fixes that wander while the bike is parked at home don't use the
     * distance up. Null when too little is left to draw: the ends then stay hidden by drawing no route at all.
     */
    fun withoutEnds(samples: List<Sample>): List<Sample>? {
        val geo = samples.filter { it.lat != null && it.lon != null }
        if (geo.isEmpty()) return null
        val out = FloatArray(1)
        fun metres(a: Sample, b: Sample): Float {
            android.location.Location.distanceBetween(a.lat!!, a.lon!!, b.lat!!, b.lon!!, out)
            return out[0]
        }
        val from = geo.indexOfFirst { metres(it, geo.first()) >= HIDDEN_M }
        val to = geo.indexOfLast { metres(it, geo.last()) >= HIDDEN_M }
        if (from < 0 || from >= to) return null
        val kept = geo.subList(from, to + 1)
        return kept.takeIf { it.zipWithNext { a, b -> metres(a, b).toDouble() }.sum() >= HIDDEN_M / 2 }
    }

    /** The GPS track scaled into [box], keeping its shape. */
    fun routePath(samples: List<Sample>, box: RectF): Path {
        val pts = samples.filter { it.lat != null && it.lon != null }
        val path = Path()
        if (pts.size < 2) return path
        val cosLat = kotlin.math.cos(Math.toRadians(pts.first().lat!!))
        val xs = pts.map { it.lon!! * cosLat }
        val ys = pts.map { -it.lat!! }
        val minX = xs.min(); val maxX = xs.max(); val minY = ys.min(); val maxY = ys.max()
        val scale = minOf(box.width() / (maxX - minX).coerceAtLeast(1e-9), box.height() / (maxY - minY).coerceAtLeast(1e-9))
        val ox = box.left + (box.width() - (maxX - minX) * scale) / 2
        val oy = box.top + (box.height() - (maxY - minY) * scale) / 2
        pts.indices.forEach { i ->
            val x = (ox + (xs[i] - minX) * scale).toFloat()
            val y = (oy + (ys[i] - minY) * scale).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    private fun speedPath(samples: List<Sample>, box: RectF): Path {
        val path = Path()
        if (samples.size < 2) return path
        val top = (samples.maxOf { it.speedKmh ?: 0 }).coerceAtLeast(1)
        samples.forEachIndexed { i, s ->
            val x = box.left + box.width() * i / (samples.size - 1)
            val y = box.bottom - box.height() * (s.speedKmh ?: 0) / top
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        return path
    }

    private fun font(context: Context, name: String): Typeface? {
        val id = context.resources.getIdentifier(name, "font", context.packageName)
        return if (id == 0) null else runCatching { ResourcesCompat.getFont(context, id) }.getOrNull()
    }

    private fun f(fmt: String, v: Double) = String.format(Locale.US, fmt, v)
}
