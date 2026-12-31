package com.arunprakashg.pitwall.bike3d

import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import kotlinx.coroutines.channels.Channel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The bike on a screen: where it is turned to and how it is painted. It eases from where it is to where it should be,
 * one shot a frame, and then stops: nothing is drawn while nothing moves.
 */
@Stable
class BikeStage(look: BikeLook, glass: Boolean, private val targetZ: Float) {
    /** Where the bike is seen from now, for anything placed over it. */
    var camera by mutableStateOf(BikeCamera(BikeCamera.YAW, BikeCamera.PITCH, targetZ)); private set
    /** The first shot is on the screen. */
    var ready by mutableStateOf(false); internal set

    private var yaw = BikeCamera.YAW
    private var pitch = BikeCamera.PITCH
    private var spin = 0f
    private var held = false
    private var heldAt = 0L
    private var glassNow = if (glass) 1f else 0f
    private var picked = -1
    private var glow = 0f
    internal var calm = false
    internal var window: BikeGl.Window? = null
    private val kicks = Channel<Unit>(Channel.CONFLATED)

    var look: BikeLook = look; set(v) { if (field != v) { field = v; kick() } }
    var glass: Boolean = glass; set(v) { if (field != v) { field = v; kick() } }
    var fuel: Float = 0f; set(v) { if (field != v) { field = v; kick() } }
    var lowFuel: Boolean = false; set(v) { if (field != v) { field = v; kick() } }

    internal fun kick() { kicks.trySend(Unit) }

    private fun shot() = BikeShot(look, camera, glassNow, fuel, lowFuel, picked, glow)

    /** Turns to look from [yaw] and [pitch], the short way round. */
    fun turnTo(yaw: Float, pitch: Float) {
        this.yaw = yaw + ((this.yaw - yaw) / TURN).roundToInt() * TURN
        this.pitch = pitch
        spin = 0f
        kick()
    }

    /** Lights [part] up for a moment and turns to it. */
    fun point(part: BikePart) {
        picked = part.zone
        glow = if (calm) 0f else .9f
        turnTo(part.yaw, part.pitch)
    }

    /** Puts out a part that was lit up, so that its new colour shows at once. */
    fun unlight() { glow = 0f }

    internal fun turn(dx: Float, dy: Float) {
        held = true
        heldAt = System.nanoTime()
        spin = -dx * .0085f
        yaw += spin
        pitch = (pitch + dy * .006f).coerceIn(BikeCamera.PITCHES)
        kick()
    }

    internal fun letGo() {
        held = false
        if (calm || System.nanoTime() - heldAt > 80_000_000L) spin = 0f   // the finger had stopped
        kick()
    }

    /** Runs for as long as the bike is on the screen. */
    internal suspend fun run() {
        for (kick in kicks) {
            var before = 0L
            do {
                var more = false
                withFrameNanos { now ->
                    val frames = if (before == 0L) 1f else ((now - before) / 16_666_667f).coerceIn(.1f, 4f)
                    before = now
                    more = step(frames)
                }
                window?.show(shot())
            } while (more)
        }
    }

    /** One step of the easing, [frames] sixtieths of a second long. Returns whether there is more to do. */
    private fun step(frames: Float): Boolean {
        var more = false
        if (!held && abs(spin) > .0005f) { yaw += spin * frames; spin *= .93f.pow(frames); more = true }
        val share = if (calm) 1f else 1 - .78f.pow(frames)
        fun ease(from: Float, to: Float): Float = if (abs(to - from) < .0015f) to else { more = true; from + (to - from) * share }
        camera = BikeCamera(ease(camera.yaw, yaw), ease(camera.pitch, pitch), targetZ)
        glassNow = ease(glassNow, if (glass) 1f else 0f)
        if (glow > 0) { glow = max(0f, glow - .035f * frames); more = true }
        return more
    }

    fun pick(at: Offset, then: (BikePart?) -> Unit) { window?.pick(at.x.toInt(), at.y.toInt(), then) }

    private companion object { const val TURN = (2 * PI).toFloat() }
}

/** The view [stage] is drawn in. See-through, so the page's own background shows around the bike. */
@Composable
fun BikeStageView(stage: BikeStage, modifier: Modifier = Modifier) {
    stage.calm = ReduceMotion.on()
    LaunchedEffect(stage) { stage.run() }
    val surface = androidx.compose.runtime.remember(stage) { StageSurface(stage) }
    // Nothing is kept for a bike nobody can see: the drawing side is let go while the app is in the background.
    LifecycleStartEffect(surface) {
        surface.started = true
        surface.open()
        onStopOrDispose { surface.started = false; surface.close() }
    }
    AndroidView(
        { context -> TextureView(context).apply { isOpaque = false; surface.view = this; surfaceTextureListener = surface } },
        modifier.fillMaxSize().graphicsLayer { alpha = if (stage.ready) 1f else 0f },
    )
}

private class StageSurface(private val stage: BikeStage) : TextureView.SurfaceTextureListener {
    var view: TextureView? = null
    var started = false

    fun open() {
        val v = view ?: return
        val t = v.surfaceTexture ?: return
        if (!started || stage.window != null) return
        stage.window = BikeGl.Window(v.context, t, v.width, v.height) { stage.ready = true }
        stage.kick()
    }

    fun close() { stage.window?.close(); stage.window = null }

    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) = open()
    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) { stage.window?.resize(w, h) }
    override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureUpdated(s: SurfaceTexture) = Unit
}

/**
 * A finger turning the bike. With [free] any drag turns it; without, only one that starts sideways does, so that a
 * page the bike sits on still scrolls. A tap goes to [onTap] when there is one, and is left alone otherwise.
 */
suspend fun PointerInputScope.turnBike(stage: BikeStage, free: Boolean, onTap: ((Offset) -> Unit)? = null) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val take: (PointerInputChange, Any) -> Unit = { change, _ -> change.consume() }
    val start = if (free) awaitTouchSlopOrCancellation(down.id) { c, o -> take(c, o) } else awaitHorizontalTouchSlopOrCancellation(down.id) { c, o -> take(c, o) }
    if (start == null) {
        val still = currentEvent.changes.all { !it.pressed && !it.isConsumed }
        if (still && onTap != null) onTap(down.position)
        return@awaitEachGesture
    }
    drag(start.id) { c ->
        val d = c.positionChange()
        c.consume()
        stage.turn(d.x / density, d.y / density)
    }
    stage.letGo()
}
