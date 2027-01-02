package com.arunprakashg.pitwall.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.bike3d.BikeCamera
import com.arunprakashg.pitwall.bike3d.BikeGl
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikeShot
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.protocol.Models
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/** The bike that goes on what a rider shares: its name, and how it is painted when there is a model of it to draw. */
internal data class SharedBike(val name: String, val look: BikeLook?) {
    /** The rider has changed it from the look every bike starts with. */
    val painted: Boolean get() = look != null && look != BikeLook.DEFAULT

    /** Side on, a little from the front, so a number or a picture on the tank can be read; or as in a showroom. */
    enum class Pose(val camera: BikeCamera) { Side(BikeCamera(.16f, .05f, .56f)), Show(BikeCamera(.62f, .12f, .52f)) }

    /** A drawing of the bike on nothing, with its shadow. [solid] is the bike itself in it, without the shadow. */
    class Still(val bitmap: Bitmap, val solid: Rect) {
        /** Draws it [width] wide with its wheels on [floor] and its front ending at [right]. */
        fun draw(cv: Canvas, right: Float, floor: Float, width: Float) {
            val k = width / solid.width()
            val left = right - solid.right * k
            val top = floor - solid.bottom * k
            cv.drawBitmap(bitmap, null, RectF(left, top, left + bitmap.width * k, top + bitmap.height * k), SMOOTH)
        }
        fun height(width: Float) = solid.height() * width / solid.width()
    }

    /** Null when there is no model of this bike, or this phone can't draw it. The last one of each pose is kept: a picture is drawn again at every switch. */
    suspend fun still(context: Context, pose: Pose = Pose.Side): Still? {
        val look = look ?: return null
        return lock.withLock {
            kept[pose]?.takeIf { it.first == look }?.second ?: run {
                val b = suspendCancellableCoroutine { c ->
                    BikeGl.still(context, BikeShot(look, pose.camera, rings = false), STILL_W, STILL_H) { if (c.isActive) c.resume(it) }
                }
                b?.let(::still)?.also { kept[pose] = look to it }
            }
        }
    }

    companion object {
        /** More than any picture shows, so its edges stay clean. */
        private const val STILL_W = 1440
        private const val STILL_H = 900
        private val SMOOTH = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        private val lock = Mutex()
        private val kept = HashMap<Pose, Pair<BikeLook, Still>>()

        /** The bike [bikeId] names, else the active one. */
        suspend fun of(context: Context, bikeId: Long?): SharedBike {
            val settings = Settings(context)
            val id = bikeId ?: settings.bikeId
            val model = PitwallDb.get(context).bikes().get(id)?.let { Models.byId(it.modelId) } ?: Models.byId(settings.modelId)
            return SharedBike(
                // A profile that covers several models is named for the picker; a picture takes its short name.
                name = if (model == Models.APACHE_NEWER || model == Models.NTORQ) model.shortName else model.name,
                look = if (model.id == Models.RTR_310.id && BikeGl.supported(context)) BikeLooks.of(context, id) else null,
            )
        }

        /** Finds the bike in its drawing: the shadow under it is never quite solid. */
        private fun still(b: Bitmap): Still? {
            val row = IntArray(b.width)
            val r = Rect(b.width, b.height, -1, -1)
            for (y in 0 until b.height) {
                b.getPixels(row, 0, b.width, 0, y, b.width, 1)
                val first = row.indexOfFirst { Color.alpha(it) > 250 }
                if (first < 0) continue
                r.left = minOf(r.left, first); r.right = maxOf(r.right, row.indexOfLast { Color.alpha(it) > 250 } + 1)
                r.top = minOf(r.top, y); r.bottom = y + 1
            }
            if (r.right <= r.left) return null
            fadeSides(b, r)
            return Still(b, r)
        }

        /** The shadow runs wider than the drawing: it thins out to nothing at both sides rather than being cut off. */
        private fun fadeSides(b: Bitmap, solid: Rect) {
            val w = b.width.toFloat()
            val clear = intArrayOf(Color.TRANSPARENT, Color.BLACK, Color.BLACK, Color.TRANSPARENT)
            val at = floatArrayOf(0f, solid.left / w, solid.right / w, 1f)
            Canvas(b).drawRect(0f, 0f, w, b.height.toFloat(), Paint().apply {
                shader = LinearGradient(0f, 0f, w, 0f, clear, at, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            })
        }
    }
}

/** The app's icon and name, as they head everything that is shared. */
internal object Lockup {
    const val ADDRESS = "twistgrip.arunprakashg.com"
    private const val NAME = "Twistgrip"

    /** [height] is the icon's. */
    fun draw(cv: Canvas, context: Context, face: Typeface, x: Float, top: Float, height: Float, ink: Int) {
        icon(cv, context, x, top, height)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            typeface = face; textSize = height * .81f; color = ink; fontVariationSettings = "'wdth' 112, 'wght' 700"; letterSpacing = -.015f
        }
        cv.drawText(NAME, x + height * 1.31f, top + height * .79f, p)
    }

    fun icon(cv: Canvas, context: Context, x: Float, top: Float, size: Float) {
        // Drawn big and scaled down: a drawable only takes whole pixels, and in a PDF a whole pixel is a point.
        val whole = 108
        cv.save()
        cv.translate(x, top)
        cv.scale(size / whole, size / whole)
        cv.clipPath(Path().apply { addRoundRect(0f, 0f, whole.toFloat(), whole.toFloat(), 27f, 27f, Path.Direction.CW) })
        for (id in intArrayOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            ContextCompat.getDrawable(context, id)?.run { setBounds(0, 0, whole, whole); draw(cv) }
        }
        cv.restore()
    }
}
