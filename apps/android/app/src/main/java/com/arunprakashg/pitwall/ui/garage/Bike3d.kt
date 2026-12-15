package com.arunprakashg.pitwall.ui.garage

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.utils.Utils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor
import org.json.JSONObject

/**
 * The Garage's bike in 3D, drawn by Filament through SceneView. The line drawing stays the fallback: while the
 * model loads, where Filament can't start (Robolectric included) and if the model fails to load.
 *
 * It draws only when something changes: the model arriving, the fuel level or the key-off dimming, and while
 * the rider drags it round (then a short settle). SceneView's on-demand loop parks in between, and stops with
 * the lifecycle when the screen is off; leaving the Garage releases the model, the view and the lights.
 *
 * The model's contract (`assets/models/bike.glb`): Y up, facing +X, the left side at −Z, the origin on the
 * ground under the middle of the wheelbase. `tank_shell` is the painted tank; `tank_glass` and `fuel` sit inside
 * it, and `fuel` has the morph targets `level01`…`level10`, each the whole surface at that tenth (0 is empty).
 */
internal object Bike3d {
    const val MODEL = "models/bike.glb"

    @Volatile private var usable: Boolean? = null

    /**
     * Whether 3D can run in this process. Robolectric can't load Filament's native code, so every flow runs on
     * the line drawing; a phone without OpenGL ES 3 or whose libraries won't load gets it too. Loads the
     * libraries, so call it off the main thread.
     */
    fun available(context: Context): Boolean = usable ?: probe(context).also { usable = it }

    /** After a failure to load, the rest of this run stays on the line drawing rather than trying again. */
    fun failed() { usable = false }

    /**
     * The Garage is the start screen, and a GPU that passes [probe] could still crash while SceneView sets up its
     * surface, where nothing can catch it. So a mark is written as the 3D view joins the screen ([starting]) and
     * cleared once the bike has drawn, the app goes to the background or the Garage is left ([settled]). A mark still there at the next launch means that run died on the
     * way: this version of the app then keeps the line drawing, and the next version tries again.
     */
    private const val PREFS = "bike3d"
    private const val PENDING = "pending"
    private const val OFF_FOR = "off_for_version"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun version(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    } catch (_: Exception) { -1L }

    /** Sets the mark, on disk before returning: the 3D view is about to start. */
    fun starting(context: Context) {
        prefs(context).edit().putBoolean(PENDING, true).commit()
    }

    /** Clears the mark: the bike drew, or the Garage was left without a crash. */
    fun settled(context: Context) {
        val p = prefs(context)
        if (p.getBoolean(PENDING, false)) p.edit().putBoolean(PENDING, false).apply()
    }

    private fun probe(context: Context): Boolean {
        if (Build.FINGERPRINT == "robolectric") return false
        val gles = context.getSystemService(ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        if (gles < 0x30000) return false
        val p = prefs(context)
        val v = version(context)
        if (p.getBoolean(PENDING, false)) {
            Log.w(TAG, "The last 3D start didn't finish; keeping the line drawing for this version")
            p.edit().putBoolean(PENDING, false).putLong(OFF_FOR, v).commit()
            return false
        }
        if (p.getLong(OFF_FOR, Long.MIN_VALUE) == v) return false
        return try {
            Gltfio.init()
            Filament.init()
            Utils.init()
            // Prepares the GL context on its own thread, so the Garage's first 3D frame doesn't pay for it.
            Bike3dScene.warmUp()
            true
        } catch (t: Throwable) {   // UnsatisfiedLinkError is an Error
            Log.w(TAG, "3D bike unavailable, keeping the line drawing", t)
            false
        }
    }

    const val LEVELS = 10
    private const val TAG = "Bike3d"

    /**
     * Morph weights for a level from 0 to 1. Each target is the whole surface at its tenth, so a level between
     * two tenths blends those two: 0.64 is 0.6 of `level06` and 0.4 of `level07`, and 0 leaves the flat base.
     */
    fun weights(level: Float, count: Int = LEVELS): FloatArray {
        val w = FloatArray(count)
        val x = (level * LEVELS).coerceIn(0f, LEVELS.toFloat())
        val lo = floor(x).toInt()
        val t = x - lo
        if (lo in 1..count) w[lo - 1] = 1f - t
        if (t > 0f && lo < count) w[lo] = t
        return w
    }

    /** One primitive's material as the file has it: blended or not, and its base colour. */
    class Look(val blend: Boolean, val rgba: FloatArray)

    /** Reads the materials of the named nodes' primitives from the GLB's JSON, in primitive order. */
    fun looks(glb: ByteArray, names: Set<String>): Map<String, List<Look>> {
        val b = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        require(b.getInt(0) == 0x46546C67 && b.getInt(16) == 0x4E4F534A) { "not a GLB with a JSON chunk" }
        val json = JSONObject(String(glb, 20, b.getInt(12), Charsets.UTF_8))
        val nodes = json.getJSONArray("nodes")
        val meshes = json.getJSONArray("meshes")
        val materials = json.optJSONArray("materials")
        val out = HashMap<String, List<Look>>()
        for (i in 0 until nodes.length()) {
            val node = nodes.getJSONObject(i)
            val name = node.optString("name")
            if (name !in names || !node.has("mesh")) continue
            val prims = meshes.getJSONObject(node.getInt("mesh")).getJSONArray("primitives")
            out[name] = (0 until prims.length()).map { p ->
                val m = prims.getJSONObject(p).optInt("material", -1).takeIf { it >= 0 }?.let { materials?.getJSONObject(it) }
                val factor = m?.optJSONObject("pbrMetallicRoughness")?.optJSONArray("baseColorFactor")
                Look(
                    blend = m?.optString("alphaMode", "OPAQUE") == "BLEND",
                    rgba = FloatArray(4) { c -> factor?.optDouble(c, 1.0)?.toFloat() ?: 1f },
                )
            }
        }
        return out
    }

}
