package com.arunprakashg.pitwall.ui.look

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.arunprakashg.pitwall.bike3d.BikeDecals
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikeModel
import com.arunprakashg.pitwall.bike3d.BikePart
import com.arunprakashg.pitwall.bike3d.Picture
import com.arunprakashg.pitwall.bike3d.PictureSpot
import com.arunprakashg.pitwall.designsystem.Pitwall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The parts a picture goes on, laid flat: their outlines by material, 0 to 1 each way. */
private class Flat(val tank: Map<String, Path>, val tail: Map<String, Path>) {
    companion object {
        @Volatile private var kept: Flat? = null
        suspend fun of(context: Context): Flat? = kept ?: withContext(Dispatchers.Default) {
            runCatching {
                val m = BikeModel.read(context)
                Flat(m.flatSide("tank", TANK, BikeDecals.TANK), m.flatSide("body", TAIL, BikeDecals.TAIL))
            }.getOrNull()?.also { kept = it }
        }
        val TANK = listOf("body_tank", "body_tank_red")
        val TAIL = listOf("cowl")
    }
}

/**
 * The side of the tank or the tail laid flat, with the picture on it. One finger moves the picture, two size and turn
 * it. What falls outside the part shows faintly.
 */
@Composable
internal fun PicturePad(look: BikeLook, picture: Picture, onDone: () -> Unit, onChange: (Picture) -> Unit) {
    val context = LocalContext.current
    val flat by produceState<Flat?>(null) { value = Flat.of(context) }
    val bitmap by produceState<Bitmap?>(null, picture.file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(BikeLooks.file(context, picture.file).path) }
    }
    val now by rememberUpdatedState(picture)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val tail = picture.spot == PictureSpot.Tail
    val inside = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) } }
    val c = Pitwall.colors
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(if (tail) BikeDecals.TAIL[2] / BikeDecals.TAIL[3] else BikeDecals.TANK[2] / BikeDecals.TANK[3])
            .clip(RoundedCornerShape(16.dp)).background(c.bg1)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // Taken at once: the page under it would otherwise scroll away with the picture.
                    awaitFirstDown().consume()
                    do {
                        val e = awaitPointerEvent()
                        val pan = e.calculatePan()
                        val p = now
                        val moved = p.copy(
                            x = (p.x + pan.x / size.width).coerceIn(0f, 1f), y = (p.y + pan.y / size.height).coerceIn(0f, 1f),
                            size = (p.size * e.calculateZoom()).coerceIn(p.sizes), turn = wrap(p.turn + e.calculateRotation()),
                        )
                        if (moved != p) change(moved)
                        e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    done()
                }
            }
            .semantics { contentDescription = "Where the picture sits. Drag to move it, two fingers to size and turn it." }
            .testTag("look-pad"),
    ) {
        val f = flat ?: return@Canvas
        val b = bitmap
        drawIntoCanvas { canvas ->
            val n: Canvas = canvas.nativeCanvas
            if (b != null) BikeDecals.place(n, picture, b, size.width, size.height, left = false, alpha = .28f)
            val layer = n.saveLayer(0f, 0f, size.width, size.height, null)
            val scale = Matrix().apply { setScale(size.width, size.height) }
            val fill = Paint(Paint.ANTI_ALIAS_FLAG)
            for ((material, path) in if (tail) f.tail else f.tank) {
                fill.color = when (material) {
                    "body_tank" -> Color.BLACK or look.of(BikePart.TankFront)
                    "body_tank_red" -> Color.BLACK or look.of(BikePart.Tank)
                    else -> Color.rgb(0x3A, 0x3D, 0x44)   // the tail, a little lighter than it is so its edge shows
                }
                n.drawPath(Path().also { path.transform(scale, it) }, fill)
            }
            if (b != null) {
                val top = n.saveLayer(0f, 0f, size.width, size.height, inside)
                BikeDecals.place(n, picture, b, size.width, size.height, left = false)
                n.restoreToCount(top)
            }
            n.restoreToCount(layer)
        }
    }
}

/** An angle between -180 and 180. */
private fun wrap(a: Float) = (a + 540) % 360 - 180
