package com.arunprakashg.pitwall.bike3d

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.BikeLog
import java.nio.Buffer
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** One picture of the bike: how it is painted, from where, and with how much fuel. */
data class BikeShot(
    val look: BikeLook,
    val camera: BikeCamera,
    /** How see-through the tank is, 0 to 1. */
    val glass: Float = 0f,
    val fuel: Float = 0f,
    val lowFuel: Boolean = false,
    /** The part lit up because the rider picked it, and how brightly. */
    val picked: Int = -1,
    val glow: Float = 0f,
    val rings: Boolean = true,
)

/**
 * Draws the bike with OpenGL ES 3 on a thread of its own. Nothing is drawn unless a [Window] asks for a new shot, so
 * a bike that isn't moving costs nothing. The model and the programs are shared by every window and let go a few
 * seconds after the last one closes. If anything in it fails, [works] turns false and the app shows its drawing.
 */
object BikeGl {
    private const val TAG = "BikeGl"
    private const val LINGER_MS = 5_000L
    private const val PALETTE = 64

    /** Whether to show the bike in 3D at all. The flow tests set it, as their phone has no graphics chip. */
    var forced: Boolean? by mutableStateOf(null)
    private var works by mutableStateOf(true)

    fun supported(context: Context): Boolean = forced ?: (works && capable(context))

    private var capable: Boolean? = null
    private fun capable(context: Context) = capable ?: run {
        val am = context.getSystemService(ActivityManager::class.java)
        (am.deviceConfigurationInfo.reqGlEsVersion >= 0x30000 && !am.isLowRamDevice).also { capable = it }
    }

    private val handler by lazy { Handler(HandlerThread("bike-gl").apply { start() }.looper) }
    private var windows = 0
    private var gl: Renderer? = null
    private val letGo = Runnable { if (windows == 0) { gl?.close(); gl = null } }

    /** For the measurements in a debug build: how long the last shot took and how many have been drawn. */
    @Volatile var drawn = 0; private set
    @Volatile var lastMs = 0f; private set

    private fun <T> guarded(context: Context, what: String, run: (Renderer) -> T): T? = try {
        run(gl ?: Renderer(context.applicationContext).also { gl = it })
    } catch (e: Exception) {
        BikeLog.w(TAG, "$what: $e")
        runCatching { gl?.close() }
        gl = null
        works = false
        null
    }

    /** A place on the screen the bike is drawn in. Made and used on the main thread. */
    class Window(private val context: Context, private val surface: SurfaceTexture, private var width: Int, private var height: Int, private val onFirst: () -> Unit) {
        private val next = AtomicReference<BikeShot?>()
        private var egl: EGLSurface? = null
        private var last: BikeShot? = null
        private var first = true
        private val draw = Runnable {
            val shot = next.getAndSet(null) ?: return@Runnable
            guarded(context, "draw") { r ->
                val on = egl ?: r.window(surface).also { egl = it }
                val t = SystemClock.elapsedRealtimeNanos()
                r.draw(on, width, height, shot)
                r.show(on)
                lastMs = (SystemClock.elapsedRealtimeNanos() - t) / 1e6f
                drawn++
                last = shot
                if (first) { first = false; main.post(onFirst) }
            }
        }

        init { handler.removeCallbacks(letGo); handler.post { windows++ } }

        /** Draws [shot] as soon as the last one is done. One that comes while another waits takes its place. */
        fun show(shot: BikeShot) { if (next.getAndSet(shot) == null) handler.post(draw) }

        fun resize(w: Int, h: Int) {
            handler.post { width = w; height = h; last?.let { if (next.compareAndSet(null, it)) draw.run() } }
        }

        /** Which part of the bike is at [x], [y], in pixels from the top left. */
        fun pick(x: Int, y: Int, then: (BikePart?) -> Unit) = handler.post {
            val shot = last ?: return@post
            val on = egl ?: return@post
            val zone = guarded(context, "pick") { it.zone(on, width, height, shot, x, height - 1 - y) } ?: return@post
            main.post { then(BikePart.ofZone(zone)) }
        }

        fun close() {
            handler.post {
                next.set(null)
                egl?.let { s -> gl?.release(s) }
                egl = null
                windows--
                handler.postDelayed(letGo, LINGER_MS)
            }
        }
    }

    /** A still of [shot], for a ready-made look's tile or something shared. Null when it can't be drawn. */
    fun still(context: Context, shot: BikeShot, width: Int, height: Int, then: (Bitmap?) -> Unit) {
        handler.removeCallbacks(letGo)
        handler.post {
            val b = guarded(context, "still") { it.still(shot, width, height) }
            handler.postDelayed(letGo, LINGER_MS)
            main.post { then(b) }
        }
    }

    private val main by lazy { Handler(android.os.Looper.getMainLooper()) }

    // ---- on the drawing thread from here ----

    private class Part(val name: String, val vao: Int, val count: Int, val origin: FloatArray)

    private class Program(val id: Int) {
        private val at = HashMap<String, Int>()
        operator fun get(name: String) = at.getOrPut(name) { glGetUniformLocation(id, name) }
    }

    private class Renderer(private val context: Context) {
        private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val config: EGLConfig
        private val egl: EGLContext
        private val idle: EGLSurface
        private val model = BikeModel.read(context)
        private val parts: Map<String, Part>
        private val bike: Program
        private val floor: Program
        private val buffers = IntArray(model.parts.size * 2)
        private val decals = IntArray(1)
        private var decalsOf: Any? = null
        private var picture: Pair<String, Bitmap?>? = null
        private val a = FloatArray(PALETTE * 4)
        private val b = FloatArray(PALETTE * 4)

        init {
            val v = IntArray(2)
            check(EGL14.eglInitialize(display, v, 0, v, 1)) { "no display" }
            config = pick(4, 24) ?: pick(4, 16) ?: pick(0, 24) ?: pick(0, 16) ?: error("no config")
            egl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            check(egl != EGL14.EGL_NO_CONTEXT) { "no context" }
            idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            on(idle)
            bike = program(BikeShaders.BIKE_V, BikeShaders.BIKE_F)
            floor = program(BikeShaders.FLOOR_V, BikeShaders.FLOOR_F)
            val vaos = IntArray(model.parts.size)
            glGenVertexArrays(vaos.size, vaos, 0)
            glGenBuffers(buffers.size, buffers, 0)
            parts = model.parts.mapIndexed { i, p ->
                glBindVertexArray(vaos[i])
                glBindBuffer(GL_ARRAY_BUFFER, buffers[i * 2])
                glBufferData(GL_ARRAY_BUFFER, p.vertices * BikeModel.VERTEX, slice(p.vertexAt), GL_STATIC_DRAW)
                glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_SHORT, false, BikeModel.VERTEX, 0)
                glEnableVertexAttribArray(1); glVertexAttribIPointer(1, 1, GL_UNSIGNED_BYTE, BikeModel.VERTEX, 6)
                glEnableVertexAttribArray(2); glVertexAttribPointer(2, 1, GL_UNSIGNED_BYTE, true, BikeModel.VERTEX, 7)
                glEnableVertexAttribArray(3); glVertexAttribPointer(3, 3, GL_BYTE, true, BikeModel.VERTEX, 8)
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, buffers[i * 2 + 1])
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, p.indices * 2, slice(p.indexAt), GL_STATIC_DRAW)
                Part(p.name, vaos[i], p.indices, p.origin)
            }.associateBy { it.name }
            glBindVertexArray(0)
            glGenTextures(1, decals, 0)
        }

        private fun slice(at: Int): Buffer = model.data.duplicate().position(at)

        private fun pick(samples: Int, depth: Int): EGLConfig? {
            val out = arrayOfNulls<EGLConfig>(1)
            val n = IntArray(1)
            val wants = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40 /* ES 3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, depth,
                EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
            )
            return if (EGL14.eglChooseConfig(display, wants, 0, out, 0, 1, n, 0) && n[0] > 0) out[0] else null
        }

        private fun on(s: EGLSurface) = check(EGL14.eglMakeCurrent(display, s, s, egl)) { "make current ${EGL14.eglGetError()}" }

        fun window(surface: SurfaceTexture): EGLSurface =
            EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "no surface" } }

        fun show(s: EGLSurface) {
            // A window going away under us is normal; losing the context isn't.
            if (!EGL14.eglSwapBuffers(display, s)) check(EGL14.eglGetError() != EGL14.EGL_CONTEXT_LOST) { "context lost" }
        }

        fun release(s: EGLSurface) { on(idle); EGL14.eglDestroySurface(display, s) }

        private fun program(vertex: String, fragment: String): Program {
            val p = glCreateProgram()
            for ((type, source) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
                val s = glCreateShader(type)
                glShaderSource(s, source)
                glCompileShader(s)
                val ok = IntArray(1)
                glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
                check(ok[0] != 0) { "shader: ${glGetShaderInfoLog(s)}" }
                glAttachShader(p, s)
                glDeleteShader(s)
            }
            glLinkProgram(p)
            val ok = IntArray(1)
            glGetProgramiv(p, GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "program: ${glGetProgramInfoLog(p)}" }
            return Program(p)
        }

        private fun paint(look: BikeLook) {
            model.materials.forEachIndexed { i, m ->
                val part = PART_OF[m.name]
                val front = look.of(BikePart.TankFront)
                val rgb = when {
                    part != null -> look.of(part)
                    // The lamp's surround goes with the tank's front, a touch lighter than ink so its edges still show.
                    m.name == "mask" -> if (front == INK) 0x1D1F22 else front
                    m.name == "vent" -> 0x7D7F80
                    else -> m.rgb
                }
                val rough = when {
                    part != null && part.painted -> look.finish.rough
                    part == BikePart.Forks -> .36f
                    part != null -> .42f
                    m.name == "mask" -> maxOf(.3f, look.finish.rough)
                    m.name == "cowl" -> .5f
                    else -> m.rough
                }
                val zone = part?.zone ?: when (m.name) { "mask" -> BikePart.TankFront.zone; "cowl" -> TAIL_ZONE; else -> 0 }
                linear(rgb, a, i * 4)
                a[i * 4 + 3] = m.metal
                b[i * 4] = rough; b[i * 4 + 1] = m.glow; b[i * 4 + 2] = zone.toFloat()
            }
        }

        private fun mark(look: BikeLook) {
            if (decalsOf == look.markings) return
            val p = look.picture
            if (p == null) picture = null
            else if (picture?.first != p.file) picture = p.file to runCatching { BitmapFactory.decodeFile(BikeLooks.file(context, p.file).path) }.getOrNull()
            val drawn = if (look.marked) BikeDecals.texture(context, look, picture?.second) else Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            glBindTexture(GL_TEXTURE_2D, decals[0])
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, drawn, 0)
            glGenerateMipmap(GL_TEXTURE_2D)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            drawn.recycle()
            decalsOf = look.markings
        }

        fun draw(s: EGLSurface, w: Int, h: Int, shot: BikeShot, picking: Boolean = false) {
            on(s)
            paint(shot.look)
            mark(shot.look)
            val view = shot.camera.view(w.toFloat(), h.toFloat())
            val fade = if (shot.rings) h * .16f else .001f   // the stage melts into the page under it
            val c = FloatArray(4)
            glViewport(0, 0, w, h)
            glClearColor(0f, 0f, 0f, 0f)
            glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
            glEnable(GL_DEPTH_TEST); glDepthFunc(GL_LESS); glDepthMask(true); glDisable(GL_BLEND); glDisable(GL_CULL_FACE)
            glUseProgram(bike.id)
            glUniformMatrix4fv(bike["uM"], 1, false, view.matrix, 0)
            glUniform3fv(bike["uE"], 1, view.eye, 0)
            glUniform4fv(bike["uA"], PALETTE, a, 0)
            glUniform4fv(bike["uB"], PALETTE, b, 0)
            glUniform2f(bike["uYaw"], cos(shot.camera.yaw), sin(shot.camera.yaw))
            glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, decals[0]); glUniform1i(bike["uTex"], 0)
            glUniform1i(bike["uStripe"], shot.look.stripe.ordinal)
            linear(shot.look.stripeRgb, c, 0); glUniform3fv(bike["uStripeC"], 1, c, 0)
            linear(if (shot.lowFuel) 0xFFB02B else 0xD0FA40, c, 0); glUniform3fv(bike["uFuel"], 1, c, 0)
            glUniform1i(bike["uPick"], if (picking) 1 else 0)
            glUniform1f(bike["uLevel"], model.fuelHeight(shot.fuel))
            glUniform1f(bike["uFade"], fade)
            glUniform2f(bike["uSel"], shot.picked.toFloat(), shot.glow)
            fun go(name: String, mode: Int, alpha: Float = 1f) {
                val p = parts.getValue(name)
                glUniform1i(bike["uMode"], mode); glUniform1f(bike["uAlpha"], alpha); glUniform3fv(bike["uO"], 1, p.origin, 0)
                glBindVertexArray(p.vao)
                glDrawElements(GL_TRIANGLES, p.count, GL_UNSIGNED_SHORT, 0)
            }
            go("body", 0); go("wheel_f", 0); go("wheel_r", 0)
            val solid = picking || shot.glass < .02f
            if (solid) go("tank", 0)
            if (!picking) {
                glUseProgram(floor.id)
                glUniformMatrix4fv(floor["uM"], 1, false, view.matrix, 0)
                glUniform1f(floor["uRing"], if (shot.rings) 1f else 0f)
                glUniform1f(floor["uFade"], fade)
                glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA); glDepthMask(false)
                glBindVertexArray(0)
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
                glDepthMask(true)
                glUseProgram(bike.id)
                if (!solid) {
                    glDisable(GL_BLEND)
                    go("fuel", 1)
                    // The glass: its nearest surface only, over the fuel.
                    glEnable(GL_BLEND)
                    glColorMask(false, false, false, false); go("tank", 0); glColorMask(true, true, true, true)
                    glDepthFunc(GL_LEQUAL); go("tank", 2, shot.glass); glDepthFunc(GL_LESS)
                }
                go("clear", 3)
            }
            glBindVertexArray(0)
            val e = glGetError()
            check(e == GL_NO_ERROR) { "gl error $e" }
        }

        fun zone(s: EGLSurface, w: Int, h: Int, shot: BikeShot, x: Int, y: Int): Int {
            draw(s, w, h, shot, picking = true)   // on the hidden buffer: it is never shown
            val px = ByteBuffer.allocateDirect(4)
            glReadPixels(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1), 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px)
            return if (px.get(3).toInt() == 0) 0 else ((px.get(0).toInt() and 255) + 5) / 10
        }

        fun still(shot: BikeShot, w: Int, h: Int): Bitmap? {
            val s = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, h, EGL14.EGL_NONE), 0)
            // Too big for this phone is no reason to stop showing the bike on the Garage.
            if (s == null || s == EGL14.EGL_NO_SURFACE) { EGL14.eglGetError(); return null }
            try {
                draw(s, w, h, shot)
                val px = ByteBuffer.allocateDirect(w * h * 4)
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, px)
                val upsideDown = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(px.rewind()) }
                val flip = android.graphics.Matrix().apply { postScale(1f, -1f) }
                return Bitmap.createBitmap(upsideDown, 0, 0, w, h, flip, false).also { if (it !== upsideDown) upsideDown.recycle() }
            } finally {
                release(s)
            }
        }

        /** Takes the context down, and every buffer, texture and program with it. */
        fun close() {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, idle)
            EGL14.eglDestroyContext(display, egl)
            EGL14.eglReleaseThread()
        }
    }

    private const val TAIL_ZONE = 9
    private val PART_OF = BikePart.entries.flatMap { p -> p.materials.map { it to p } }.toMap()

    /** sRGB to the light the shader adds up, into [out] at [at]. */
    private fun linear(rgb: Int, out: FloatArray, at: Int) {
        for (i in 0..2) {
            val v = (rgb shr (16 - i * 8) and 255) / 255f
            out[at + i] = if (v <= .04045f) v / 12.92f else ((v + .055f) / 1.055f).pow(2.4f)
        }
    }
}
