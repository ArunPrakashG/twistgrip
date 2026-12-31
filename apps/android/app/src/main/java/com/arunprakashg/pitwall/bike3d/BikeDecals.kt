package com.arunprakashg.pitwall.bike3d

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint as Brush
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import com.arunprakashg.pitwall.designsystem.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Draws the decals and the rider's picture. On the bike they come from one texture: the tank's right side, its left
 * side, then both sides of the tail. The left side is laid out so that words and pictures read the right way round there too.
 */
internal object BikeDecals {
    const val WIDTH = 1024
    const val HEIGHT = 1400
    private const val TANK_H = 436
    private const val TAIL_W = 512
    private const val TAIL_H = 334

    /** The part of the bike each side of the texture covers: left, bottom, width, height in metres. */
    val TANK = floatArrayOf(-.19f, .73f, .61f, .26f)
    val TAIL = floatArrayOf(-.83f, .66f, .43f, .28f)

    @Volatile private var face: Typeface? = null
    private fun face(context: Context) = face ?: (
        runCatching {
            val font = Font.Builder(context.resources, R.font.archivo).setFontVariationSettings("'wght' 800").build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).build()
        }.getOrNull() ?: Typeface.DEFAULT_BOLD
        ).also { face = it }

    fun texture(context: Context, look: BikeLook, picture: Bitmap?): Bitmap {
        val out = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = look.picture.takeIf { picture != null }
        for (left in listOf(false, true)) {
            c.within(0f, if (left) TANK_H.toFloat() else 0f, WIDTH, TANK_H) {
                if (p?.spot == PictureSpot.Whole) place(c, p, picture!!, WIDTH.toFloat(), TANK_H.toFloat(), left)
                decal(context, c, look, WIDTH.toFloat(), TANK_H.toFloat(), left)
                if (p?.spot == PictureSpot.Sticker) place(c, p, picture!!, WIDTH.toFloat(), TANK_H.toFloat(), left)
            }
            c.within(if (left) TAIL_W.toFloat() else 0f, 2f * TANK_H, TAIL_W, TAIL_H) {
                if (p?.spot == PictureSpot.Tail) place(c, p, picture!!, TAIL_W.toFloat(), TAIL_H.toFloat(), left)
                // The tail is nearly black whatever the paint, so its number is always light. It sits between the lamp and the seat bracket.
                if (look.decal == Decal.Number) text(context, c, look.number, if (look.number.length > 2) 52f else 64f, if (left) TAIL_W - 122f else 122f, 68f, 0xECEAE3)
            }
        }
        return out
    }

    private inline fun Canvas.within(x: Float, y: Float, w: Int, h: Int, draw: () -> Unit) {
        save(); translate(x, y); clipRect(0, 0, w, h)
        draw()
        restore()
    }

    /** The picture at its place in a [w] by [h] side. */
    fun place(c: Canvas, p: Picture, picture: Bitmap, w: Float, h: Float, left: Boolean, alpha: Float = 1f) {
        val k = if (p.spot == PictureSpot.Whole) max(w / picture.width, h / picture.height) * max(1f, p.size)
        else h * p.size / max(picture.width, picture.height) * 1.25f
        val m = Matrix().apply {
            postTranslate(-picture.width / 2f, -picture.height / 2f)
            postScale(k, k)
            postRotate(p.turn)
            postTranslate(w * if (left) 1 - p.x else p.x, h * p.y)
        }
        c.drawBitmap(picture, m, Brush(Brush.ANTI_ALIAS_FLAG or Brush.FILTER_BITMAP_FLAG).apply { this.alpha = (alpha * 255).toInt() })
    }

    /** One of our own decals over a [w] by [h] side. Drawings face the same way as the bike; words read left to right on both sides. */
    fun decal(context: Context, c: Canvas, look: BikeLook, w: Float, h: Float, left: Boolean) {
        val b = Brush(Brush.ANTI_ALIAS_FLAG).apply { color = Color.BLACK or look.decalRgb }
        when (look.decal) {
            Decal.None -> return
            Decal.Number -> return text(context, c, look.number, h * .62f, w * if (left) .60f else .40f, h * .56f, look.decalRgb, w * .62f)
            Decal.Name -> return text(context, c, look.words, h * .40f, w * if (left) .60f else .40f, h * .60f, look.decalRgb, w * .62f)
            else -> Unit
        }
        c.save()
        if (left) { c.translate(w, 0f); c.scale(-1f, 1f) }
        when (look.decal) {
            Decal.Slashes -> for (i in 0 until 7) {
                val a = .14f + i * .085f
                val t = .050f - i * .0055f
                c.drawPath(shape(w, h, a + .20f to .10f, a + .20f + t to .10f, a + t to .86f, a to .86f, close = true), b)
            }
            Decal.Peaks -> {
                val ridge = arrayOf(0f to .95f, .10f to .74f, .17f to .80f, .30f to .44f, .36f to .55f, .42f to .47f, .56f to .72f, .64f to .62f, .82f to .86f, 1f to .90f)
                c.drawPath(shape(w, h, *ridge, 1f to 1f, 0f to 1f, close = true), b)
                b.style = Brush.Style.STROKE; b.strokeWidth = h * .022f
                c.drawPath(shape(w, h, *Array(ridge.size) { ridge[it].first to ridge[it].second - .10f }, close = false), b)
            }
            Decal.Contours -> {
                b.style = Brush.Style.STROKE; b.strokeWidth = h * .013f
                for (k in 1..10) c.drawPath(
                    shape(
                        w, h,
                        *Array(120) { i ->
                            val t = (i / 120f * 2 * PI).toFloat()
                            val r = k * .062f * (1 + .20f * sin(2 * t + .6f) + .10f * sin(3 * t + k * .22f) + .05f * sin(5 * t))
                            .42f + r * cos(t) * .72f to .52f + r * sin(t) * 1.15f
                        },
                        close = true,
                    ), b,
                )
            }
            Decal.Route -> {
                b.style = Brush.Style.STROKE; b.strokeWidth = h * .045f; b.strokeCap = Brush.Cap.ROUND; b.strokeJoin = Brush.Join.ROUND
                c.drawPath(
                    Path().apply {
                        moveTo(w * .14f, h * .72f)
                        cubicTo(w * .24f, h * .30f, w * .30f, h * .95f, w * .40f, h * .60f)
                        cubicTo(w * .47f, h * .30f, w * .52f, h * .42f, w * .55f, h * .58f)
                        cubicTo(w * .6f, h * .8f, w * .68f, h * .55f, w * .74f, h * .42f)
                    }, b,
                )
                b.style = Brush.Style.FILL
                c.drawCircle(w * .14f, h * .72f, h * .075f, b)
                c.drawCircle(w * .74f, h * .42f, h * .075f, b)
            }
            else -> Unit
        }
        c.restore()
    }

    private fun shape(w: Float, h: Float, vararg points: Pair<Float, Float>, close: Boolean) = Path().apply {
        points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(w * x, h * y) else lineTo(w * x, h * y) }
        if (close) close()
    }

    /** [text] with its middle at [x], [y], smaller when it would be wider than [most]. */
    private fun text(context: Context, c: Canvas, text: String, size: Float, x: Float, y: Float, rgb: Int, most: Float = Float.MAX_VALUE) {
        val b = Brush(Brush.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK or rgb; typeface = face(context); textSize = size; textSkewX = -.22f; textAlign = Brush.Align.CENTER
        }
        val wide = b.measureText(text)
        if (wide > most) b.textSize = size * most / wide
        c.drawText(text, x, y - (b.ascent() + b.descent()) / 2, b)
    }
}
