package com.arunprakashg.pitwall.flows

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.bike3d.BikeLook
import com.arunprakashg.pitwall.bike3d.BikeLooks
import com.arunprakashg.pitwall.bike3d.BikePictures
import com.arunprakashg.pitwall.bike3d.Picture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A rider's own picture for their bike: a small copy is kept, its background cut out, and both go when no look uses them. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BikePictureFlowTest {
    @get:Rule val app = FreshApp()

    @Test fun ownPictureStaysOnlyWhileALookUsesIt() = runBlocking {
        val context = app.context
        val from = File(context.cacheDir, "sticker.png")
        val picture = Bitmap.createBitmap(1200, 1200, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply { drawColor(Color.WHITE); drawCircle(600f, 600f, 400f, Paint().apply { color = Color.RED }) }
        from.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

        val raw = BikePictures.take(context, Uri.fromFile(from))
        assertNotNull(raw)
        val small = BitmapFactory.decodeFile(BikeLooks.file(context, raw!!).path)
        assertEquals(768, small.width)

        val cut = BikePictures.cutOut(context, raw)
        assertNotNull(cut)
        val sticker = BitmapFactory.decodeFile(BikeLooks.file(context, cut!!).path)
        assertTrue("trimmed to the circle, was ${sticker.width}", sticker.width in 505..525)
        assertEquals("the corner is see-through", 0, Color.alpha(sticker.getPixel(0, 0)))
        assertEquals("the middle is not", 255, Color.alpha(sticker.getPixel(sticker.width / 2, sticker.height / 2)))

        from.writeText("not a picture")
        assertNull(BikePictures.take(context, Uri.fromFile(from)))

        // Both copies stay with the look that uses them, so that the background can be put back, and go with it.
        BikeLooks.save(context, BikeLook.DEFAULT.copy(name = null, picture = Picture(cut, raw), glass = false))
        BikeLooks.sweep(context).join()
        assertEquals(setOf(raw, cut), BikeLooks.dir(context).list()!!.toSet())
        assertEquals(cut, BikeLooks.active(context).picture?.file)
        BikeLooks.save(context, BikeLook.DEFAULT)
        BikeLooks.sweep(context).join()
        assertEquals(0, BikeLooks.dir(context).list()!!.size)
    }
}
