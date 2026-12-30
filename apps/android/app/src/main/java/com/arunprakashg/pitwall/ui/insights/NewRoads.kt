package com.arunprakashg.pitwall.ui.insights

import android.content.Context
import com.arunprakashg.pitwall.data.rides.Fix
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.rides.Places
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.cos
import kotlin.math.floor

/** How much of the month's riding was on roads the phone had no earlier ride on. */
class NewRoads(
    val newKm: Double,
    /** What [newKm] is a share of: the distance with a route. */
    val routedKm: Double,
    /** New kilometres of each ride that had any. */
    val byRide: Map<Long, Double>,
    /** Where along those rides, as pairs of metres from the start: see [RoadStore.sketch]. */
    internal val stretches: Map<Long, FloatArray>,
) {
    val pct: Int get() = if (routedKm > 0) Math.round(newKm * 100 / routedKm).toInt() else 0

    companion object {
        /** Before the app has seen the rider's everyday roads, all of them are new to it. */
        private const val MIN_EARLIER_KM = 100

        /** [month] against every ride in [all] before it. [all] is every bike's, since a road is not new for being ridden on another. */
        suspend fun load(context: Context, month: List<Ride>, all: List<Ride>): Figure<NewRoads> {
            val from = month.minOfOrNull { it.startMs } ?: return Figure.NotYet(Need.THIS_MONTH, 0, 1)
            val found = RoadStore.of(context, all)
            val earlier = all.filter { it.startMs < from }.sumOf { found[it.id]?.routedM ?: 0.0 } / 1000
            if (earlier < MIN_EARLIER_KM) return Figure.NotYet(Need.EARLIER_KM, earlier.toInt(), MIN_EARLIER_KM)
            val mine = month.mapNotNull { r -> found[r.id]?.let { r.id to it } }
            val routed = mine.sumOf { it.second.routedM } / 1000
            if (routed <= 0) return Figure.NotYet(Need.THIS_MONTH, 0, 1)
            return Figure.Known(NewRoads(mine.sumOf { it.second.newM } / 1000, routed, mine.filter { it.second.newM > 0 }.associate { (id, f) -> id to f.newM / 1000 }, mine.associate { (id, f) -> id to f.newAt }))
        }
    }
}

/** A ride's route in metres from its top left corner, cut where it goes on to a new road or off it. */
internal class RoadSketch(val parts: List<Part>, val widthM: Float, val heightM: Float) {
    /** [xy] is x and y in turn. */
    class Part(val new: Boolean, val xy: FloatArray)
}

/**
 * Which 50 m squares have been ridden through, as one bit each: no times, no directions, no order. It never leaves the
 * phone or goes in its backup, and it goes when a ride is deleted, to be built again from the rides that are left.
 */
private class RoadMap {
    private var keys = LongArray(1 shl 10)
    private var bits = LongArray(1 shl 10)
    var size = 0
        private set

    private fun slot(key: Long): Int {
        var i = ((key * -7046029254386353131L) ushr 32).toInt() and (keys.size - 1)
        while (bits[i] != 0L && keys[i] != key) i = (i + 1) and (keys.size - 1)
        return i
    }

    fun put(key: Long, mask: Long) {
        if (mask == 0L) return
        var i = slot(key)
        if (bits[i] == 0L) {
            if ((size + 1) * 2 > keys.size) {
                val k = keys; val b = bits
                keys = LongArray(k.size * 2); bits = LongArray(k.size * 2); size = 0
                for (j in k.indices) put(k[j], b[j])
                i = slot(key)
            }
            keys[i] = key
            size++
        }
        bits[i] = bits[i] or mask
    }

    fun add(x: Int, y: Int) = put(tile(x, y), bit(x, y))

    fun has(x: Int, y: Int) = bits[slot(tile(x, y))] and bit(x, y) != 0L

    inline fun each(one: (key: Long, mask: Long) -> Unit) { for (i in keys.indices) if (bits[i] != 0L) one(keys[i], bits[i]) }

    companion object {
        fun tile(x: Int, y: Int) = ((y shr 3).toLong() shl 32) or ((x shr 3).toLong() and 0xffffffffL)
        fun bit(x: Int, y: Int) = 1L shl ((y and 7) * 8 + (x and 7))
    }
}

/**
 * Each ride's distance on roads no earlier ride was on. Working it out needs every ride's route once, so the squares
 * ridden so far are kept, and a new ride is only checked against them.
 */
internal object RoadStore {
    private const val VERSION = 2
    private const val CELL_M = 50.0
    /** The line is measured in steps this long. In shorter ones each fix's error of a few metres would add to the distance. */
    private const val STEP_M = 40.0
    /** Further than this between two fixes, nobody knows the road in between. */
    private const val LOST_M = 300.0
    /** Back on a stretch of this ride's own from this long ago is the way home, not a new road. */
    private const val AGAIN_M = 1_000.0
    /** Saved this often while catching up, so stopping halfway loses little. */
    private const val SAVE_EVERY = 100

    /** [newAt] is where each new stretch starts and ends, in metres of route from the start. */
    class Found(val newM: Double, val routedM: Double, val newAt: FloatArray = FloatArray(0))
    private class Done(val id: Long, val stamp: Long, val found: Found)

    private val lock = Mutex()

    private fun file(context: Context) = File(context.noBackupFilesDir, "insight_roads")

    fun clear(context: Context) { file(context).delete() }

    private fun stamp(r: Ride): Long = listOf(r.startMs, r.endMs, r.samplesRev, r.distanceKm, r.hasRoute).fold(17L) { h, v -> h * 1_000_003 + v.hashCode() }

    suspend fun of(context: Context, rides: List<Ride>): Map<Long, Found> = lock.withLock {
        val order = rides.sortedWith(compareBy({ it.startMs }, { it.id }))
        val done = ArrayList<Done>()
        val map = RoadMap()
        // A ride that changed, went, or arrived in the middle changes what was new after it: then all of it is worked out again.
        val fits = { kept: List<Done> -> kept.size <= order.size && kept.indices.all { kept[it].id == order[it].id && kept[it].stamp == stamp(order[it]) } }
        runCatching {
            val f = file(context)
            if (f.exists()) DataInputStream(f.inputStream().buffered()).use { from ->
                if (from.readInt() != VERSION) return@use
                val kept = List(from.readInt()) { Done(from.readLong(), from.readLong(), Found(from.readDouble(), from.readDouble(), FloatArray(from.readInt()) { from.readFloat() })) }
                if (!fits(kept)) return@use
                // Nothing new to check: the squares can stay on disk.
                if (kept.size < order.size) repeat(from.readInt()) { map.put(from.readLong(), from.readLong()) }
                done += kept
            }
        }.onFailure { return@withLock build(context, order, ArrayList(), RoadMap()) }
        build(context, order, done, map)
    }

    private suspend fun build(context: Context, order: List<Ride>, done: ArrayList<Done>, map: RoadMap): Map<Long, Found> {
        val dao = PitwallDb.get(context).rides()
        var unsaved = 0
        for (r in order.drop(done.size)) {
            currentCoroutineContext().ensureActive()
            done += Done(r.id, stamp(r), ride(if (r.hasRoute) dao.line(r.id) else emptyList(), map))
            if (++unsaved == SAVE_EVERY) { save(context, done, map); unsaved = 0 }
        }
        if (unsaved > 0) save(context, done, map)
        return done.associate { it.id to it.found }
    }

    private fun save(context: Context, done: List<Done>, map: RoadMap) {
        runCatching {
            val f = file(context)
            val part = File(f.path + ".part")
            DataOutputStream(part.outputStream().buffered()).use { out ->
                out.writeInt(VERSION)
                out.writeInt(done.size)
                for (d in done) { out.writeLong(d.id); out.writeLong(d.stamp); out.writeDouble(d.found.newM); out.writeDouble(d.found.routedM); out.writeInt(d.found.newAt.size); d.found.newAt.forEach(out::writeFloat) }
                out.writeInt(map.size)
                map.each { key, mask -> out.writeLong(key); out.writeLong(mask) }
            }
            part.renameTo(f)
        }
    }

    /** One ride against [map], which then has its roads too. */
    private fun ride(line: List<Fix>, map: RoadMap): Found {
        if (line.size < 2) return Found(0.0, 0.0)
        var new = 0.0; var routed = 0.0
        val newAt = ArrayList<Float>()
        /** When this ride was first in each square, in metres from its start. */
        val mine = HashMap<Long, Double>()
        fun key(x: Int, y: Int) = (y.toLong() shl 32) or (x.toLong() and 0xffffffffL)
        fun visit(lat: Double, lon: Double) = square(lat, lon) { x, y -> mine.putIfAbsent(key(x, y), routed) }
        var at = line.first()
        visit(at.lat, at.lon)
        for (next in line) {
            val m = Places.km(at.lat, at.lon, next.lat, next.lon) * 1000
            if (m < STEP_M) continue
            if (m <= LOST_M) {
                // The road is judged at its middle, against the squares around it, since a GPS fix can be a lane or two off.
                square((at.lat + next.lat) / 2, (at.lon + next.lon) / 2) { x, y ->
                    if (!near(x, y) { a, b -> map.has(a, b) } && !near(x, y) { a, b -> mine[key(a, b)]?.let { routed - it >= AGAIN_M } == true }) {
                        new += m
                        if (newAt.isNotEmpty() && newAt.last() == routed.toFloat()) newAt.removeAt(newAt.lastIndex) else newAt += routed.toFloat()
                        newAt += (routed + m).toFloat()
                    }
                }
                routed += m
                val parts = (m / (CELL_M / 2)).toInt()
                for (k in 1..parts) visit(at.lat + (next.lat - at.lat) * k / (parts + 1), at.lon + (next.lon - at.lon) * k / (parts + 1))
            }
            visit(next.lat, next.lon)
            at = next
        }
        for (k in mine.keys) map.add(k.toInt(), (k shr 32).toInt())
        return Found(new, routed, newAt.toFloatArray())
    }

    /** A ride's route to draw, its new stretches apart from the rest, stepping along it as [ride] did. */
    suspend fun sketch(context: Context, rideId: Long, newAt: FloatArray): RoadSketch? {
        val line = PitwallDb.get(context).rides().line(rideId)
        if (line.size < 2) return null
        val origin = line.first()
        val across = 111_320.0 * cos(Math.toRadians(origin.lat))
        var left = 0f; var right = 0f; var top = 0f; var bottom = 0f
        val parts = ArrayList<RoadSketch.Part>()
        var isNew = false
        val xy = ArrayList<Float>()
        fun point(f: Fix) {
            val x = ((f.lon - origin.lon) * across).toFloat(); val y = ((origin.lat - f.lat) * 111_320.0).toFloat()
            xy += x; xy += y
            left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
        }
        fun close() { if (xy.size >= 4) parts += RoadSketch.Part(isNew, xy.toFloatArray()); xy.clear() }
        var routed = 0.0
        var k = 0
        var at = origin
        for (next in line) {
            val m = Places.km(at.lat, at.lon, next.lat, next.lon) * 1000
            if (m < STEP_M) continue
            if (m <= LOST_M) {
                val middle = routed + m / 2
                while (k + 1 < newAt.size && newAt[k + 1] < middle) k += 2
                val now = k + 1 < newAt.size && newAt[k] <= middle
                if (now != isNew || xy.isEmpty()) { close(); isNew = now; point(at) }
                point(next)
                routed += m
            } else close()
            at = next
        }
        close()
        if (parts.isEmpty()) return null
        for (p in parts) for (i in p.xy.indices step 2) { p.xy[i] -= left; p.xy[i + 1] -= top }
        return RoadSketch(parts, right - left, bottom - top)
    }

    private inline fun near(x: Int, y: Int, test: (Int, Int) -> Boolean): Boolean {
        for (dy in -1..1) for (dx in -1..1) if (test(x + dx, y + dy)) return true
        return false
    }

    /**
     * The square a point is in, on a map (the sinusoidal one) where every square covers the same ground and the next
     * one along is always next to it. Far from the equator and Greenwich the squares lean, by less than their neighbours cover.
     */
    private inline fun square(lat: Double, lon: Double, use: (x: Int, y: Int) -> Unit) {
        val metresPerDegree = 111_320.0
        use(floor(lon * metresPerDegree * cos(Math.toRadians(lat)) / CELL_M).toInt(), floor(lat * metresPerDegree / CELL_M).toInt())
    }
}
