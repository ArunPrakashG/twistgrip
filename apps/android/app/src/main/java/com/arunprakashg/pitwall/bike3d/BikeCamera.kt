package com.arunprakashg.pitwall.bike3d

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * Where the bike is seen from. The model is in metres, Z up, facing +X with its left at +Y; [yaw] 0 looks at its
 * right side. The bike is always framed whole, whatever the shape of the view.
 */
data class BikeCamera(val yaw: Float, val pitch: Float, val targetZ: Float) {
    class View(val matrix: FloatArray, val eye: FloatArray)

    fun view(width: Float, height: Float): View {
        val cp = cos(pitch); val sp = sin(pitch); val cy = cos(yaw); val sy = sin(yaw)
        val dir = floatArrayOf(sy * cp, -cy * cp, sp)
        val target = floatArrayOf(-.01f, 0f, targetZ)
        val aspect = width / height
        val dist = max(2.2f * F / (2 * aspect), 1.26f * F / 2) + .15f + .5f * max(0f, pitch - .2f)   // from above, the near wheel reaches further down
        val eye = FloatArray(3) { target[it] + dir[it] * dist }
        val right = floatArrayOf(cy, sy, 0f)
        val up = floatArrayOf(-sp * sy, sp * cy, cp)
        // Column by column, as OpenGL takes them.
        val v = floatArrayOf(
            right[0], up[0], dir[0], 0f, right[1], up[1], dir[1], 0f, right[2], up[2], dir[2], 0f,
            -dot(right, eye), -dot(up, eye), -dot(dir, eye), 1f,
        )
        val p = floatArrayOf(F / aspect, 0f, 0f, 0f, 0f, F, 0f, 0f, 0f, 0f, -(FAR + NEAR) / (FAR - NEAR), -1f, 0f, 0f, -2 * FAR * NEAR / (FAR - NEAR), 0f)
        val m = FloatArray(16)
        for (c in 0..3) for (r in 0..3) m[c * 4 + r] = (0..3).fold(0f) { s, k -> s + p[k * 4 + r] * v[c * 4 + k] }
        return View(m, eye)
    }

    /** Where a point of the bike is in a view of this size, from its top left. */
    fun project(x: Float, y: Float, z: Float, width: Float, height: Float): Pair<Float, Float> {
        val m = view(width, height).matrix
        fun row(r: Int) = m[r] * x + m[4 + r] * y + m[8 + r] * z + m[12 + r]
        val w = row(3)
        return (row(0) / w * .5f + .5f) * width to (.5f - row(1) / w * .5f) * height
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    companion object {
        private val F = 1 / tan(.19f)
        private const val NEAR = .5f
        private const val FAR = 20f
        const val YAW = .42f
        const val PITCH = .10f
        val PITCHES = -.02f..1.1f
        /** The wheels' middles, front and back of the origin. */
        const val AXLE_X = .679f
    }
}
