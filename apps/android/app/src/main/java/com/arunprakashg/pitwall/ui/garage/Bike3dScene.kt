package com.arunprakashg.pitwall.ui.garage

import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import com.arunprakashg.pitwall.designsystem.Motion
import com.google.android.filament.Filament
import com.google.android.filament.Material
import io.github.sceneview.DefaultCameraNode
import io.github.sceneview.EngineWarmUp
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.model.ModelInstance
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberRenderInvalidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * The 3D bike's scene: SceneView and Filament. Kept apart from [Bike3d] because SceneView's classes are built for
 * Java 21, which the JVM the flows run on can't load; nothing here is touched unless [Bike3d.available] said yes.
 */
internal object Bike3dScene {
    /** Prepares the GL context on its own thread, so the Garage's first 3D frame doesn't pay for it. */
    fun warmUp() = EngineWarmUp.start()

    /** The point the fuel leader starts from: the top of the tank, at the filler cap, in model space. */
    val TANK_TOP = Position(-0.02f, 0.99f, 0f)

    /** The model's origin: on the ground, under the middle of the wheelbase. */
    private val GROUND = Position(0f, 0f, 0f)

    /** The camera: three quarters from the front right, a touch above the tank, on a 50 mm lens. */
    private val TARGET = Position(0f, 0.6f, 0f)   // a little above mid-height, so the label clears the tank
    private const val DISTANCE = 3.0f
    private const val AZIMUTH_DEG = 30.0
    private const val ELEVATION_DEG = 8.0
    private const val LENS_MM = 50.0

    /** Key-off dims the scene by the same 0.55 the line drawing uses, through the camera's sensitivity. */
    private const val STALE_DIM = 0.55f
    private const val SHELL_ALPHA = 0.25f
    private const val TAG = "Bike3d"

    private fun cameraPosition(): Position {
        val a = Math.toRadians(AZIMUTH_DEG)
        val e = Math.toRadians(ELEVATION_DEG)
        return Position(
            TARGET.x + (DISTANCE * Math.sin(a) * Math.cos(e)).toFloat(),
            TARGET.y + (DISTANCE * Math.sin(e)).toFloat(),
            TARGET.z + (DISTANCE * Math.cos(a) * Math.cos(e)).toFloat(),
        )
    }

    private class Loaded(val instance: ModelInstance, val looks: Map<String, List<Bike3d.Look>>)

    /**
     * The 3D bike. [level] is the fuel from 0 to 1, already animated (or snapped, with Reduce Motion) by the
     * caller; with no reading ([known] false) the fuel is hidden and the glass stays. [tone] colours the fuel.
     * [onShown] fires once the bike has been drawn, [onFailed] if it can't be. [anchor] gets the tank top's
     * position in this view, in pixels, each time a frame is drawn, for the percentage's leader, and [ground]
     * the point on the ground under the middle of the wheelbase, for the stage drawn behind the bike.
     */
    @Composable
    fun View(
        level: () -> Float,
        known: Boolean,
        tone: Color,
        stale: Boolean,
        reduceMotion: Boolean,
        turnable: Boolean,
        onShown: () -> Unit,
        onFailed: () -> Unit,
        anchor: MutableState<Offset?>,
        ground: MutableState<Offset?>,
        modifier: Modifier = Modifier,
    ) {
        val context = LocalContext.current
        val engine = rememberEngine()
        val modelLoader = rememberModelLoader(engine)
        val environmentLoader = rememberEnvironmentLoader(engine)
        val invalidator = rememberRenderInvalidator()
        val cameraNode = rememberCameraNode(engine) {
            focalLength = LENS_MM
            position = cameraPosition()
            lookAt(TARGET)
        }
        val shown by rememberUpdatedState(onShown)
        val failed by rememberUpdatedState(onFailed)
        var loaded by remember { mutableStateOf<Loaded?>(null) }
        val holder = remember { arrayOfNulls<ModelNode>(1) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val turn = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()

        // Read and parse the file off the main thread; only the Filament calls run on it. Once per Garage visit.
        LaunchedEffect(modelLoader) {
            try {
                val bytes = withContext(Dispatchers.IO) { context.assets.open(Bike3d.MODEL).use { it.readBytes() } }
                val looks = withContext(Dispatchers.Default) { Bike3d.looks(bytes, setOf("tank_shell", "fuel")) }
                val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); flip() }
                loaded = Loaded(modelLoader.createModelInstance(buffer), looks)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Couldn't load ${Bike3d.MODEL}, keeping the line drawing", t)
                failed()
            }
        }
        DisposableEffect(loaded) {
            val mine = loaded
            onDispose { mine?.let { runCatching { modelLoader.destroyModel(it.instance.asset) } } }
        }
        // Key-off dims the whole scene through the camera's sensitivity, as the line drawing dims to 0.55.
        LaunchedEffect(stale) {
            cameraNode.setExposure(
                DefaultCameraNode.DEFAULT_APERTURE, DefaultCameraNode.DEFAULT_SHUTTER_SPEED,
                DefaultCameraNode.DEFAULT_ISO * if (stale) STALE_DIM else 1f,
            )
            invalidator.requestRender()
        }

        Box(modifier.onSizeChanged { size = it }) {
            val frames = remember { IntArray(1) }
            SceneView(
                modifier = Modifier.fillMaxSize(),
                surfaceType = SurfaceType.TextureSurface,   // inline with the page: scrolls with it and sits under its text
                engine = engine,
                modelLoader = modelLoader,
                environmentLoader = environmentLoader,
                isOpaque = false,
                renderInvalidator = invalidator,
                autoCenterContent = false,   // turn about the wheelbase's middle, where the model's origin is
                cameraNode = cameraNode,
                cameraManipulator = null,   // no orbit, pan or zoom: the drag below only turns the bike
                onGestureListener = null,
                onFrame = {
                    val node = holder[0]
                    if (node != null && size.width > 0) {
                        // A couple of frames with the bike in them before the drawing gives way.
                        if (frames[0] < 2 && ++frames[0] == 2) shown()
                        val v = cameraNode.worldToView(node.getWorldPosition(TANK_TOP))
                        if (v != null) {
                            val p = Offset(v.x * size.width, (1f - v.y) * size.height)
                            val was = anchor.value
                            if (was == null || (was - p).getDistance() > 0.5f) anchor.value = p
                        }
                        // The bike turns about this point, so it only moves if the view is resized.
                        val g = cameraNode.worldToView(node.getWorldPosition(GROUND))
                        if (g != null) {
                            val p = Offset(g.x * size.width, (1f - g.y) * size.height)
                            val was = ground.value
                            if (was == null || (was - p).getDistance() > 0.5f) ground.value = p
                        }
                    }
                },
            ) {
                val model = loaded
                if (model != null) {
                    ModelNode(modelInstance = model.instance, autoAnimate = false, apply = { holder[0] = this })
                    // The fuel is looked up in the effects, which run once the node exists, not while it's composed.
                    LaunchedEffect(model) {
                        val node = holder[0] ?: return@LaunchedEffect
                        try {
                            setUpTank(node, model.looks)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (t: Throwable) {
                            Log.w(TAG, "Couldn't set up the tank, keeping the line drawing", t)
                            failed()
                            return@LaunchedEffect
                        }
                        invalidator.requestRender()
                    }
                    // The fuel's colour follows the accent, amber when low; no reading hides it and keeps the glass.
                    LaunchedEffect(model, known, tone) {
                        val fuel = part(holder[0], "fuel") ?: return@LaunchedEffect
                        fuel.isVisible = known
                        val alpha = model.looks["fuel"]?.firstOrNull()?.rgba?.get(3) ?: 0.9f
                        val linear = tone.convert(ColorSpaces.LinearSrgb)
                        for (i in 0 until fuel.primitiveCount) {
                            fuel.getMaterialInstanceAt(i).setParameter("baseColorFactor", linear.red, linear.green, linear.blue, alpha)
                        }
                        invalidator.requestRender()
                    }
                    // The level moves the surface through the morph targets; each write asks for its own frame.
                    LaunchedEffect(model) {
                        val fuel = part(holder[0], "fuel") ?: return@LaunchedEffect
                        val names = runCatching { fuel.morphTargetNames }.getOrDefault(emptyList())
                        val count = fuel.morphTargetCount
                        // Targets by name when the file names them, so a re-export in another order still works.
                        val order = (1..Bike3d.LEVELS).map { n -> names.indexOf("level%02d".format(n)) }
                            .takeIf { o -> o.all { it >= 0 } } ?: (0 until minOf(Bike3d.LEVELS, count)).toList()
                        snapshotFlow { level() }.collect { l ->
                            val w = Bike3d.weights(l, order.size)
                            val out = FloatArray(count)
                            order.forEachIndexed { i, target -> if (target < count) out[target] = w[i] }
                            fuel.setMorphWeights(out)
                        }
                    }
                    LaunchedEffect(model) {
                        snapshotFlow { turn.value }.collect { holder[0]?.rotation = Rotation(y = it) }
                    }
                }
            }
            // Drag sideways to turn the bike about its upright axis; a tap falls through to the tank's own click.
            // On release it eases back to the three-quarter view, or with Reduce Motion stays where it was left.
            // Always on top, so the scene's own view never takes a touch, even while the bike is still loading.
            Box(
                Modifier.fillMaxSize().pointerInput(reduceMotion, turnable) {
                    if (!turnable) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { scope.launch { turn.stop() } },
                        onDragEnd = { if (!reduceMotion) scope.launch { settle(turn) } },
                        onDragCancel = { if (!reduceMotion) scope.launch { settle(turn) } },
                    ) { change, dx ->
                        change.consume()
                        scope.launch { turn.snapTo(turn.value + dx / size.width.coerceAtLeast(1) * 180f) }
                    }
                },
            )
        }
    }

    private fun part(node: ModelNode?, name: String): ModelNode.RenderableNode? {
        val parts = node?.renderableNodes ?: return null
        for (p in parts) if (p.name == name) return p
        return null
    }

    private suspend fun settle(turn: Animatable<Float, *>) {
        val home = (turn.value / 360f).roundToInt() * 360f
        turn.animateTo(home, tween(Motion.LONG, easing = Motion.Standard))
    }

    /**
     * Makes the painted shell see-through so the fuel shows. A shell exported as BLEND keeps its paint at a
     * quarter alpha; an opaque one can't be faded, so it's hidden and the glass inside carries the tank's form.
     * The fuel draws before the glass and the shell, so the nested see-through parts sort inside out.
     */
    private fun setUpTank(node: ModelNode, looks: Map<String, List<Bike3d.Look>>) {
        val shell = part(node, "tank_shell")
        if (shell != null) {
            val parts = looks["tank_shell"].orEmpty()
            val count = shell.primitiveCount
            // The file says BLEND; where Filament also reports the material (it may not), it must agree.
            val blended = count > 0 && parts.size == count && (0 until count).all { i ->
                parts[i].blend && runCatching { shell.getMaterialInstanceAt(i).material?.blendingMode }.getOrNull().let {
                    it == null || (it != Material.BlendingMode.OPAQUE && it != Material.BlendingMode.MASKED)
                }
            }
            if (blended) {
                for (i in 0 until count) {
                    val c = parts[i].rgba
                    shell.getMaterialInstanceAt(i).setParameter("baseColorFactor", c[0], c[1], c[2], SHELL_ALPHA)
                }
                shell.setPriority(6)
            } else {
                shell.isVisible = false
            }
        }
        part(node, "fuel")?.setPriority(3)
    }
}
