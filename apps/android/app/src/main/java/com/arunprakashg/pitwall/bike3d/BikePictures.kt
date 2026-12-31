package com.arunprakashg.pitwall.bike3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import com.arunprakashg.pitwall.data.BikeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The rider's own pictures for the bike: a small copy of what they pick, and one with its plain background cut out. */
object BikePictures {
    /** Long side of a kept picture: sharp on the tank at any size a phone shows it. */
    private const val MAX_PX = 768

    /** Keeps a small copy of the picture at [from] and returns its name, or null when it isn't one. Leaves out where it was taken. */
    suspend fun take(context: Context, from: Uri): String? = withContext(Dispatchers.IO) {
        // By way of a file: a provider may only hand out a stream, and a big photo shouldn't sit in memory whole.
        val whole = File.createTempFile("bike-picture", null, context.cacheDir)
        runCatching {
            context.contentResolver.openInputStream(from)!!.use { input -> whole.outputStream().use { input.copyTo(it) } }
            val bytes = FileInputStream(whole).channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
            val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)) { d, info, _ ->
                val k = minOf(1f, MAX_PX.toFloat() / max(info.size.width, info.size.height))
                d.setTargetSize(max(1, (info.size.width * k).roundToInt()), max(1, (info.size.height * k).roundToInt()))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            keep(context, picture)
        }.onFailure { BikeLog.w("BikePictures", "take: $it") }.getOrNull().also { whole.delete() }
    }

    private fun keep(context: Context, picture: Bitmap): String {
        val name = "${UUID.randomUUID()}.webp"
        BikeLooks.dir(context).mkdirs()
        BikeLooks.file(context, name).outputStream().use { check(picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it)) }
        return name
    }

    /**
     * A copy of [name] without its background: everything joined to the edge that is close to the corners' colour, with
     * what is left trimmed to its size. Null when nothing would be left, as with a photo on no plain background.
     */
    suspend fun cutOut(context: Context, name: String): String? = withContext(Dispatchers.Default) {
        val file: File = BikeLooks.file(context, name)
        runCatching {
            val from = BitmapFactory.decodeFile(file.path) ?: return@runCatching null
            val w = from.width
            val h = from.height
            val px = IntArray(w * h).also { from.getPixels(it, 0, w, 0, 0, w, h) }
            val corners = intArrayOf(px[0], px[w - 1], px[(h - 1) * w], px[w * h - 1])
            val r = corners.map(Color::red).average()
            val g = corners.map(Color::green).average()
            val b = corners.map(Color::blue).average()
            fun far(p: Int): Double {
                val dr = Color.red(px[p]) - r
                val dg = Color.green(px[p]) - g
                val db = Color.blue(px[p]) - b
                return sqrt(dr * dr + dg * dg + db * db)
            }
            val out = BooleanArray(w * h)
            val queue = IntArray(w * h)
            var n = 0
            fun add(p: Int) { if (!out[p] && far(p) < LOOSE) { out[p] = true; queue[n++] = p } }
            for (x in 0 until w) { add(x); add((h - 1) * w + x) }
            for (y in 0 until h) { add(y * w); add(y * w + w - 1) }
            var at = 0
            while (at < n) {
                val p = queue[at++]
                val x = p % w
                if (x > 0) add(p - 1)
                if (x < w - 1) add(p + 1)
                if (p >= w) add(p - w)
                if (p < w * (h - 1)) add(p + w)
            }
            var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
            for (p in px.indices) {
                if (out[p]) {
                    val d = far(p)
                    val alpha = if (d < TIGHT) 0 else ((d - TIGHT) / (LOOSE - TIGHT) * 255).roundToInt()   // a soft edge
                    px[p] = (px[p] and 0xFFFFFF) or (alpha.coerceAtMost(Color.alpha(px[p])) shl 24)
                }
                if (Color.alpha(px[p]) > 40) {
                    val x = p % w
                    val y = p / w
                    if (x < x0) x0 = x
                    if (x > x1) x1 = x
                    if (y < y0) y0 = y
                    if (y > y1) y1 = y
                }
            }
            if (x1 <= x0 || y1 <= y0) return@runCatching null
            keep(context, Bitmap.createBitmap(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888), x0, y0, x1 - x0 + 1, y1 - y0 + 1))
        }.onFailure { BikeLog.w("BikePictures", "cut: $it") }.getOrNull()
    }

    private const val TIGHT = 34.0
    private const val LOOSE = 70.0
}
