package com.arunprakashg.pitwall.cluster

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.graphics.createBitmap
import com.arunprakashg.pitwall.protocol.Maneuver
import com.arunprakashg.pitwall.protocol.Side
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tells which way a direction arrow points. Google Maps names the street in its notification but
 * often not the turn, so the arrow picture is the only place the turn is written.
 *
 * Each sign is described here as a few strokes. The picture is cut to its edges, scaled to a
 * [N] by [N] grid and compared with every sign by how far apart the two sets of strokes lie, so size,
 * padding and line weight don't matter. A picture close to no sign, or as close to a left turn as to
 * a right one, reads as null: no arrow is better than a wrong one.
 */
object ArrowReader {
    private const val N = 32

    /** Mean gap between strokes, in cells. The signs Maps draws come in under 0.5, unrelated pictures near 1. */
    private const val CLOSE_ENOUGH = 0.7
    private const val SIDE_MARGIN = 0.15
    private const val STROKE = 2.9

    fun read(arrow: Drawable): Maneuver? = read(mask(arrow) ?: return null)

    /** The picture as this reader sees it, for the log: 32 rows of 8 hex digits. It holds a road sign and nothing else. */
    fun fingerprint(arrow: Drawable): String = mask(arrow)?.toList()?.chunked(N)?.joinToString("") { row ->
        row.fold(0L) { bits, on -> bits shl 1 or (if (on) 1L else 0L) }.toString(16).padStart(N / 4, '0')
    } ?: "empty"

    private fun read(mask: BooleanArray): Maneuver? {
        val gaps = distances(mask)
        val ranked = signs
            .map { (maneuver, sign) -> maneuver to (mean(mask, sign.gaps) + mean(sign.mask, gaps)) / 2 }
            .sortedBy { it.second }
        val (best, score) = ranked.first()
        if (score > CLOSE_ENOUGH) return null
        val otherWay = ranked.firstOrNull { (m, _) -> m.side != best.side && m.side != Side.NONE && best.side != Side.NONE }
        return best.takeIf { otherWay == null || otherWay.second - score >= SIDE_MARGIN }
    }

    /** [arrow] drawn, cut to its edges and scaled to fill the grid, keeping its proportions. */
    private fun mask(arrow: Drawable): BooleanArray? {
        val size = 96
        val bitmap = createBitmap(size, size)
        val bounds = arrow.copyBounds()
        arrow.setBounds(0, 0, size, size)
        arrow.draw(Canvas(bitmap))
        arrow.bounds = bounds
        val px = IntArray(size * size)
        bitmap.getPixels(px, 0, size, 0, 0, size, size)
        bitmap.recycle()
        fun on(x: Int, y: Int) = x in 0 until size && y in 0 until size && Color.alpha(px[y * size + x]) > 127

        val inked = px.indices.filter { Color.alpha(px[it]) > 127 }
        if (inked.isEmpty()) return null
        val left = inked.minOf { it % size }; val right = inked.maxOf { it % size } + 1
        val top = inked.first() / size; val bottom = inked.last() / size + 1
        val span = max(right - left, bottom - top).toDouble()
        val cx = (left + right) / 2.0; val cy = (top + bottom) / 2.0
        return BooleanArray(N * N) { i ->
            on(
                floor(cx - span / 2 + (i % N + 0.5) * span / N).toInt(),
                floor(cy - span / 2 + (i / N + 0.5) * span / N).toInt(),
            )
        }
    }

    private fun mean(mask: BooleanArray, gaps: DoubleArray): Double {
        var sum = 0.0; var n = 0
        for (i in mask.indices) if (mask[i]) { sum += gaps[i]; n++ }
        return sum / n
    }

    /** How far each cell is from the nearest set one, in two passes over the grid. */
    private fun distances(mask: BooleanArray): DoubleArray {
        val d = DoubleArray(N * N) { if (mask[it]) 0.0 else 1e6 }
        val diagonal = sqrt(2.0)
        fun relax(x: Int, y: Int, dx: Int, dy: Int, cost: Double) {
            val a = x + dx; val b = y + dy
            if (a in 0 until N && b in 0 until N) d[y * N + x] = min(d[y * N + x], d[b * N + a] + cost)
        }
        for (y in 0 until N) for (x in 0 until N) {
            relax(x, y, -1, 0, 1.0); relax(x, y, 0, -1, 1.0); relax(x, y, -1, -1, diagonal); relax(x, y, 1, -1, diagonal)
        }
        for (y in N - 1 downTo 0) for (x in N - 1 downTo 0) {
            relax(x, y, 1, 0, 1.0); relax(x, y, 0, 1, 1.0); relax(x, y, 1, 1, diagonal); relax(x, y, -1, 1, diagonal)
        }
        return d
    }

    // The signs. Points are x, y with y down; every path starts at the rider and ends at the arrow's tip.

    private data class P(val x: Double, val y: Double)
    private class Sign(val mask: BooleanArray, val gaps: DoubleArray)

    private val signs: List<Pair<Maneuver, Sign>> by lazy {
        val drawn = buildList {
            add(Maneuver.STRAIGHT to listOf(path(0, 24, 0, 0), head(0.0, 0.0, 0.0, 7.0)))
            both(Maneuver.LEFT, Maneuver.RIGHT, listOf(path(0, 18, 0, 5, -16, 5), head(-16.0, 5.0, -90.0, 7.0)))
            both(Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT, listOf(path(0, 20, 0, 9, -9, 0), head(-9.0, 0.0, -45.0, 8.0)))
            both(Maneuver.SLIGHT_LEFT, Maneuver.SLIGHT_RIGHT, listOf(path(0, 18, 0, 13, -3, 9, -16, 3), head(-16.0, 3.0, -70.0, 7.0)))
            both(Maneuver.SHARP_LEFT, Maneuver.SHARP_RIGHT, listOf(path(0, 20, 0, 0, -13, 13), head(-13.0, 13.0, -135.0, 7.0)))
            both(Maneuver.KEEP_LEFT, Maneuver.KEEP_RIGHT, listOf(path(0, 20, 0, 16, -6, 8, -6, 0), head(-6.0, 0.0, 0.0, 6.0)))
            both(
                Maneuver.UTURN_LEFT, Maneuver.UTURN_RIGHT,
                listOf(path(0, 9, 0, 0) + arc(-5.6, 0.0, 5.6, 0.0, -180.0) + P(-11.2, 7.0), head(-11.2, 7.0, 180.0, 6.0)),
            )
            add(Maneuver.MERGE to listOf(path(-7, 22, -6, 17, 0, 10, 0, 0), path(7, 22, 6, 17, 0, 10), head(0.0, 0.0, 0.0, 6.0)))
            // The destination pin: an outline with a dot.
            add(Maneuver.DESTINATION to listOf(listOf(P(0.0, 22.0)) + arc(0.0, 8.0, 8.0, 140.0, 400.0) + P(0.0, 22.0), listOf(P(-0.8, 8.0), P(0.8, 8.0))))
            both(Maneuver.COUNTERCLOCKWISE_STRAIGHT, Maneuver.CLOCKWISE_STRAIGHT, roundabout(0.0))
            both(Maneuver.COUNTERCLOCKWISE_LEFT, Maneuver.CLOCKWISE_RIGHT, roundabout(-90.0))
            both(Maneuver.COUNTERCLOCKWISE_RIGHT, Maneuver.CLOCKWISE_LEFT, roundabout(90.0))
            both(Maneuver.COUNTERCLOCKWISE_SLIGHT_LEFT, Maneuver.CLOCKWISE_SLIGHT_RIGHT, roundabout(-45.0))
            both(Maneuver.COUNTERCLOCKWISE_SLIGHT_RIGHT, Maneuver.CLOCKWISE_SLIGHT_LEFT, roundabout(45.0))
            both(Maneuver.COUNTERCLOCKWISE_SHARP_LEFT, Maneuver.CLOCKWISE_SHARP_RIGHT, roundabout(-135.0))
            both(Maneuver.COUNTERCLOCKWISE_SHARP_RIGHT, Maneuver.CLOCKWISE_SHARP_LEFT, roundabout(135.0))
            both(
                Maneuver.COUNTERCLOCKWISE_UTURN, Maneuver.CLOCKWISE_UTURN,
                listOf(path(3, 20, 3, 10) + arc(0.0, 5.0, 5.8, 60.0, -240.0) + P(-3.0, 16.0), head(-3.0, 16.0, 180.0, 6.0)),
            )
        }
        drawn.map { (maneuver, strokes) -> raster(strokes).let { maneuver to Sign(it, distances(it)) } }
    }

    private fun MutableList<Pair<Maneuver, List<List<P>>>>.both(left: Maneuver, right: Maneuver, strokes: List<List<P>>) {
        add(left to strokes)
        add(right to strokes.map { line -> line.map { P(-it.x, it.y) } })
    }

    private fun path(vararg xy: Int): List<P> = xy.toList().chunked(2) { (x, y) -> P(x.toDouble(), y.toDouble()) }

    private fun arc(cx: Double, cy: Double, r: Double, from: Double, to: Double): List<P> = (0..24).map {
        val a = (from + (to - from) * it / 24) * PI / 180
        P(cx + r * cos(a), cy + r * sin(a))
    }

    /** An open arrowhead with its tip at [x], [y], pointing along [heading] (0 is up, 90 right). */
    private fun head(x: Double, y: Double, heading: Double, length: Double): List<P> {
        fun arm(spread: Double) = ((heading - 90 + spread) * PI / 180).let { P(x - length * cos(it), y - length * sin(it)) }
        return listOf(arm(-45.0), P(x, y), arm(45.0))
    }

    /** In from below, round counterclockwise, out along [exit]. */
    private fun roundabout(exit: Double): List<List<P>> {
        val wide = exit == 0.0 || exit == 45.0 || exit == -45.0
        val r = if (wide) 5.2 else 4.4
        val tip = r + if (wide) 9 else 11
        val lead = r + if (wide) 3 else 5
        var to = exit - 90
        while (to >= 90) to -= 360
        val a = to * PI / 180
        val end = P(tip * cos(a), tip * sin(a))
        return listOf(listOf(P(0.0, lead)) + arc(0.0, 0.0, r, 90.0, to) + end, head(end.x, end.y, exit, if (wide) 8.0 else 6.5))
    }

    private fun raster(strokes: List<List<P>>): BooleanArray {
        val all = strokes.flatten()
        val left = all.minOf { it.x } - STROKE / 2; val right = all.maxOf { it.x } + STROKE / 2
        val top = all.minOf { it.y } - STROKE / 2; val bottom = all.maxOf { it.y } + STROKE / 2
        val span = max(right - left, bottom - top)
        val segments = strokes.flatMap { it.zipWithNext() }
        return BooleanArray(N * N) { i ->
            val x = (left + right - span) / 2 + (i % N + 0.5) * span / N
            val y = (top + bottom - span) / 2 + (i / N + 0.5) * span / N
            segments.any { (a, b) ->
                val dx = b.x - a.x; val dy = b.y - a.y
                val len = dx * dx + dy * dy
                val t = if (len == 0.0) 0.0 else (((x - a.x) * dx + (y - a.y) * dy) / len).coerceIn(0.0, 1.0)
                val ex = x - a.x - t * dx; val ey = y - a.y - t * dy
                ex * ex + ey * ey <= STROKE * STROKE / 4
            }
        }
    }
}
