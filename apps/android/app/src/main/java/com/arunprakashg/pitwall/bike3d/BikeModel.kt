package com.arunprakashg.pitwall.bike3d

import android.content.Context
import android.graphics.Path
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The bike's shape from `assets/bike3d`: our own model, made for the app. The file is "TGB1", the number of parts,
 * each part's name, origin and sizes, then every part's corners (12 bytes each: place, material, shade, facing) and
 * then every part's triangles. The JSON beside it holds the materials, in the order the corners count them, and the
 * height of the fuel at every tenth of a tank.
 */
class BikeModel private constructor(val data: ByteBuffer, val parts: List<Part>, val materials: List<Material>, private val fuelZ: FloatArray) {
    class Part(val name: String, val origin: FloatArray, val vertices: Int, val indices: Int) {
        var vertexAt = 0; internal set
        var indexAt = 0; internal set
    }
    class Material(val name: String, val rgb: Int, val metal: Float, val rough: Float, val glow: Float)

    fun fuelHeight(level: Float): Float {
        val at = level.coerceIn(0f, 1f) * 10
        val i = at.toInt().coerceAtMost(9)
        return fuelZ[i] + (fuelZ[i + 1] - fuelZ[i]) * (at - i)
    }

    /**
     * The right side of [materials] in [part], flat, for the pad where a picture is placed: one outline per material,
     * in a [rect] of the bike (left, bottom, width, height in metres) scaled to 0..1 with the top at 0.
     */
    fun flatSide(part: String, materials: List<String>, rect: FloatArray): Map<String, Path> {
        val p = parts.first { it.name == part }
        val names = this.materials.map { it.name }
        val out = materials.associateWith { Path() }
        fun x(i: Int) = (data.getShort(p.vertexAt + i * VERTEX) / SCALE + p.origin[0] - rect[0]) / rect[2]
        fun y(i: Int) = 1 - (data.getShort(p.vertexAt + i * VERTEX + 4) / SCALE + p.origin[2] - rect[1]) / rect[3]
        fun index(i: Int) = data.getShort(p.indexAt + i * 2).toInt() and 0xFFFF
        for (t in 0 until p.indices step 3) {
            val a = index(t)
            val path = out[names[data.get(p.vertexAt + a * VERTEX + 6).toInt() and 0xFF]] ?: continue
            if (data.getShort(p.vertexAt + a * VERTEX + 2) >= 0) continue   // the far side
            val b = index(t + 1)
            val c = index(t + 2)
            // All wound the same way, so that two that overlap don't cancel each other out.
            val turned = (x(b) - x(a)) * (y(c) - y(a)) - (x(c) - x(a)) * (y(b) - y(a)) < 0
            path.moveTo(x(a), y(a))
            for (i in if (turned) intArrayOf(c, b) else intArrayOf(b, c)) path.lineTo(x(i), y(i))
            path.close()
        }
        return out
    }

    companion object {
        const val VERTEX = 12
        const val SCALE = 28_000f

        fun read(context: Context): BikeModel {
            val data = ByteBuffer.wrap(context.assets.open("bike3d/rtr310.tgb").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
            check(data.getInt(0) == 0x31424754) { "not a bike model" }
            data.position(4)
            val parts = List(data.get().toInt()) {
                val name = ByteArray(data.get().toInt()).also(data::get).decodeToString()
                Part(name, FloatArray(3) { data.getFloat() }, data.getInt(), data.getInt())
            }
            var at = (data.position() + 3) and 3.inv()
            for (p in parts) { p.vertexAt = at; at += p.vertices * VERTEX }
            for (p in parts) { p.indexAt = at; at += (p.indices * 2 + 3) and 3.inv() }
            val j = JSONObject(context.assets.open("bike3d/rtr310.json").use { it.readBytes().decodeToString() })
            val palette = j.getJSONArray("palette")
            val materials = List(palette.length()) { i ->
                val m = palette.getJSONObject(i)
                Material(m.getString("name"), m.getString("color").drop(1).toInt(16), m.getDouble("metal").toFloat(), m.getDouble("rough").toFloat(), m.getDouble("glow").toFloat())
            }
            val z = j.getJSONArray("fuel_z")
            return BikeModel(data, parts, materials, FloatArray(z.length()) { z.getDouble(it).toFloat() })
        }
    }
}
