package com.arunprakashg.pitwall.routes

import android.util.Xml
import com.arunprakashg.pitwall.protocol.Maneuver
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/** A turn written in the file, [alongM] metres from the start. [label] is what the phone says for it. */
data class RouteTurn(val alongM: Double, val maneuver: Maneuver, val label: String)

/** Where a point sits against a stretch of the line. */
class Nearest(val alongM: Double, val offM: Double, val lat: Double, val lon: Double)

/** A line to follow, with the turns its file has in it. Twistgrip never works a turn out from the shape of the line. */
class PlannedRoute(val name: String, val lats: DoubleArray, val lons: DoubleArray, turnsAt: (PlannedRoute) -> List<RouteTurn>) {
    /** Metres from the start to each point. */
    val along = DoubleArray(lats.size).also { a -> for (i in 1 until a.size) a[i] = a[i - 1] + metres(lats[i - 1], lons[i - 1], lats[i], lons[i]) }
    val lengthM: Double get() = along.last()
    val turns: List<RouteTurn> = turnsAt(this)

    /**
     * The closest place on the line between [fromM] and [toM]. With a [heading], the way out and the way back along one
     * road are told apart by which way each runs.
     */
    fun nearest(lat: Double, lon: Double, fromM: Double = 0.0, toM: Double = lengthM, heading: Double? = null): Nearest {
        val kx = M_PER_DEG * cos(lat * PI / 180)
        var best = Double.MAX_VALUE; var bestOff = best; var at = fromM; var bLat = lats[0]; var bLon = lons[0]
        for (i in 1 until lats.size) {
            if (along[i] < fromM || along[i - 1] > toM) continue
            val ax = (lons[i - 1] - lon) * kx; val ay = (lats[i - 1] - lat) * M_PER_DEG
            val dx = (lons[i] - lons[i - 1]) * kx; val dy = (lats[i] - lats[i - 1]) * M_PER_DEG
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val off = hypot(ax + t * dx, ay + t * dy)
            if (off >= best) continue
            val d = if (heading != null && runsAgainst(i, heading)) off + AGAINST_M else off
            if (d < best) {
                best = d; bestOff = off; at = along[i - 1] + t * (along[i] - along[i - 1])
                bLat = lats[i - 1] + t * (lats[i] - lats[i - 1]); bLon = lons[i - 1] + t * (lons[i] - lons[i - 1])
            }
        }
        return Nearest(at, bestOff, bLat, bLon)
    }

    /** Whether the piece of line that ends at point [i] runs back towards where a bike with this [heading] came from. */
    private fun runsAgainst(i: Int, heading: Double): Boolean =
        along[i] > along[i - 1] && abs(turned(heading, bearing(lats[i - 1], lons[i - 1], lats[i], lons[i]))) > 120

    /**
     * The first place after [fromM] where the line passes within [withinM] of a point, so that a road the route uses
     * twice is met in the order it is ridden. Null when it never comes that close.
     */
    fun firstWithin(lat: Double, lon: Double, withinM: Double, fromM: Double = 0.0): Nearest? {
        val kx = M_PER_DEG * cos(lat * PI / 180)
        var start = -1
        for (i in 1 until lats.size) {
            if (along[i] < fromM) continue
            val ax = (lons[i - 1] - lon) * kx; val ay = (lats[i - 1] - lat) * M_PER_DEG
            val dx = (lons[i] - lons[i - 1]) * kx; val dy = (lats[i] - lats[i - 1]) * M_PER_DEG
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val close = hypot(ax + t * dx, ay + t * dy) <= withinM
            if (close && start < 0) start = i
            if (!close && start >= 0) return nearest(lat, lon, maxOf(fromM, along[start - 1]), along[i - 1])
        }
        return if (start >= 0) nearest(lat, lon, maxOf(fromM, along[start - 1])) else null
    }

    /** The same road the other way, where every left is a right. Which side to keep at a fork means nothing from its far end. */
    fun reversed(): PlannedRoute = PlannedRoute(name, lats.reversedArray(), lons.reversedArray()) { back ->
        turns.asReversed().mapNotNull { t ->
            val m = MIRROR[t.maneuver] ?: return@mapNotNull null
            RouteTurn(back.lengthM - t.alongM, m, if (m == Maneuver.UNKNOWN) ROUNDABOUT else m.label)
        }
    }

    companion object {
        private const val M_PER_DEG = 111_320.0
        internal const val ROUNDABOUT = "Roundabout"
        /** A stretch that runs against the way the bike is heading counts as this much further away. */
        private const val AGAINST_M = 40.0

        internal fun bearing(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
            atan2((bLon - aLon) * cos(aLat * PI / 180), bLat - aLat) * 180 / PI

        /** How far bearing [b] is round from [a]: -180 to 180, negative to the left. */
        internal fun turned(a: Double, b: Double): Double = ((b - a) % 360 + 540) % 360 - 180

        internal fun metres(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
            val x = (bLon - aLon) * M_PER_DEG * cos((aLat + bLat) / 2 * PI / 180)
            val y = (bLat - aLat) * M_PER_DEG
            return sqrt(x * x + y * y)
        }

        private val MIRROR = buildMap {
            listOf(
                Maneuver.LEFT to Maneuver.RIGHT, Maneuver.SHARP_LEFT to Maneuver.SHARP_RIGHT, Maneuver.SLIGHT_LEFT to Maneuver.SLIGHT_RIGHT,
            ).forEach { (a, b) -> put(a, b); put(b, a) }
            listOf(Maneuver.UTURN_LEFT, Maneuver.UTURN_RIGHT, Maneuver.UNKNOWN).forEach { put(it, it) }
        }
    }
}

/** Why a file can't be followed, in words for the rider. */
class GpxProblem(message: String) : Exception(message)

/**
 * Reads a GPX file. Its line is the longest track, or the route when it has no track. The turns come from the route
 * points, or failing those the waypoints, in the forms OsmAnd, BRouter, GraphHopper and the like write them.
 */
object Gpx {
    const val MAX_BYTES = 20L * 1024 * 1024
    private const val MAX_POINTS = 200_000
    /** Further apart than this on average, the points are places to visit and not the road between them. */
    private const val SPARSE_M = 1_000.0
    private const val MIN_M = 200.0
    /** A turn has to sit this close to the line to belong to it. */
    private const val TURN_M = 40.0

    private class Pt(val lat: Double, val lon: Double) {
        /** What each child element said, by its name without a prefix. */
        val says = HashMap<String, String>(2)
    }

    fun read(input: InputStream, fallbackName: String): PlannedRoute {
        val tracks = ArrayList<MutableList<Pt>>()
        val routes = ArrayList<MutableList<Pt>>()
        val places = ArrayList<Pt>()
        var fileName: String? = null
        var lineName: String? = null
        var gpx = false
        var count = 0
        try {
            val x = Xml.newPullParser().apply { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false); setInput(input, null) }
            var point: Pt? = null
            val path = ArrayDeque<String>()
            val text = StringBuilder()
            while (true) {
                when (x.next()) {
                    XmlPullParser.END_DOCUMENT -> break
                    XmlPullParser.START_TAG -> {
                        val tag = x.name.substringAfterLast(':').lowercase()
                        path.addLast(tag); text.setLength(0)
                        when (tag) {
                            "gpx" -> gpx = true
                            "trk" -> tracks += ArrayList<Pt>()
                            "rte" -> routes += ArrayList<Pt>()
                            "trkpt", "rtept", "wpt" -> {
                                val lat = x.getAttributeValue(null, "lat")?.toDoubleOrNull()
                                val lon = x.getAttributeValue(null, "lon")?.toDoubleOrNull()
                                if (lat != null && lon != null && abs(lat) <= 90 && abs(lon) <= 180) {
                                    if (++count > MAX_POINTS) throw GpxProblem("This file has too many points to follow.")
                                    point = Pt(lat, lon)
                                    when (tag) { "trkpt" -> tracks.lastOrNull(); "rtept" -> routes.lastOrNull(); else -> places }?.add(point)
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> text.append(x.text)
                    XmlPullParser.END_TAG -> {
                        val tag = path.removeLast()
                        val said = text.toString().trim()
                        text.setLength(0)
                        when {
                            tag == "trkpt" || tag == "rtept" || tag == "wpt" -> point = null
                            said.isEmpty() -> Unit
                            point != null -> point.says[tag] = said
                            tag == "name" && path.lastOrNull() == "metadata" -> fileName = said
                            tag == "name" && (path.lastOrNull() == "trk" || path.lastOrNull() == "rte") && lineName == null -> lineName = said
                        }
                    }
                }
            }
        } catch (e: GpxProblem) {
            throw e
        } catch (e: Exception) {
            throw GpxProblem("Twistgrip couldn't read this file. It may be damaged, or not a GPX file.")
        }
        if (!gpx) throw GpxProblem("This isn't a GPX file.")

        val track = tracks.maxByOrNull { length(it) }?.takeIf { it.size > 1 }
        val route = routes.maxByOrNull { length(it) }?.takeIf { it.size > 1 }
        val line = track ?: route ?: throw GpxProblem("There's no route in this file.")
        val length = length(line)
        if (length < MIN_M) throw GpxProblem("The route in this file is too short to follow.")
        if (length / (line.size - 1) > SPARSE_M) throw GpxProblem("This file only has places in it, not the road between them, so it can't be followed.")

        val name = listOf(lineName, fileName, fallbackName).firstNotNullOf { n -> n?.replace(Regex("\\s+"), " ")?.trim()?.take(60)?.takeIf(String::isNotEmpty) }
        return PlannedRoute(name, DoubleArray(line.size) { line[it].lat }, DoubleArray(line.size) { line[it].lon }) { made ->
            var after = 0.0
            // In the order they are ridden: the next one is looked for after the last.
            val inOrder = routes.flatten().mapNotNull { p ->
                val (m, label) = turn(p) ?: return@mapNotNull null
                val at = made.firstWithin(p.lat, p.lon, TURN_M, after) ?: return@mapNotNull null
                after = at.alongM
                RouteTurn(at.alongM, m, label)
            }
            // A track's own points can carry them too, and some apps write them as waypoints, in any order.
            inOrder.ifEmpty { line.withIndex().mapNotNull { (i, p) -> turn(p)?.let { (m, label) -> RouteTurn(made.along[i], m, label) } } }
                .ifEmpty { places.mapNotNull { p -> turn(p)?.let { (m, label) -> made.nearest(p.lat, p.lon).takeIf { it.offM <= TURN_M }?.let { RouteTurn(it.alongM, m, label) } } }.sortedBy { it.alongM } }
        }
    }

    private fun length(l: List<Pt>): Double = (1 until l.size).sumOf { PlannedRoute.metres(l[it - 1].lat, l[it - 1].lon, l[it].lat, l[it].lon) }

    /** The turn a point is marked with: a code first, then plain words. Null for a point with none, and for "straight on". */
    private fun turn(p: Pt): Pair<Maneuver, String>? {
        if (p.says.isEmpty()) return null
        p.says["turn"]?.let { code -> return ofCode(code.uppercase()) }
        p.says["sign"]?.toIntOrNull()?.let { return ofSign(it) }
        // Only the short fields may be a bare "Left": in a sentence that could be half of a place's name.
        listOf("type", "sym").forEach { f -> p.says[f]?.lowercase()?.replace(Regex("[^a-z]"), "")?.let { w -> BARE[w]?.let { return it to it.label } } }
        listOf("desc", "cmt", "name", "type", "sym").forEach { f -> p.says[f]?.let { s -> words(s.lowercase())?.let { return it } } }
        return null
    }

    /** OsmAnd's and BRouter's codes. */
    private fun ofCode(c: String): Pair<Maneuver, String>? {
        if (c.startsWith("RND") || c.startsWith("RNLB")) {
            val exit = c.dropWhile { !it.isDigit() }.takeWhile { it.isDigit() }
            return Maneuver.UNKNOWN to if (exit.isEmpty()) PlannedRoute.ROUNDABOUT else "Roundabout, exit $exit"
        }
        return when (c) {
            "TL" -> Maneuver.LEFT; "TR" -> Maneuver.RIGHT
            "TSLL" -> Maneuver.SLIGHT_LEFT; "TSLR" -> Maneuver.SLIGHT_RIGHT
            "TSHL" -> Maneuver.SHARP_LEFT; "TSHR" -> Maneuver.SHARP_RIGHT
            "KL" -> Maneuver.KEEP_LEFT; "KR" -> Maneuver.KEEP_RIGHT
            "TU", "TLU" -> Maneuver.UTURN_LEFT; "TRU" -> Maneuver.UTURN_RIGHT
            else -> null
        }?.let { it to it.label }
    }

    /** GraphHopper's numbers. */
    private fun ofSign(n: Int): Pair<Maneuver, String>? = when (n) {
        -98, -8 -> Maneuver.UTURN_LEFT; 8 -> Maneuver.UTURN_RIGHT
        -7 -> Maneuver.KEEP_LEFT; 7 -> Maneuver.KEEP_RIGHT
        -3 -> Maneuver.SHARP_LEFT; 3 -> Maneuver.SHARP_RIGHT
        -2 -> Maneuver.LEFT; 2 -> Maneuver.RIGHT
        -1 -> Maneuver.SLIGHT_LEFT; 1 -> Maneuver.SLIGHT_RIGHT
        6 -> return Maneuver.UNKNOWN to PlannedRoute.ROUNDABOUT
        else -> null
    }?.let { it to it.label }

    private val BARE = mapOf(
        "left" to Maneuver.LEFT, "right" to Maneuver.RIGHT, "slightleft" to Maneuver.SLIGHT_LEFT, "slightright" to Maneuver.SLIGHT_RIGHT,
        "sharpleft" to Maneuver.SHARP_LEFT, "sharpright" to Maneuver.SHARP_RIGHT,
    )
    private val TURN = Regex("""\b(turn|go|make a|take a|slight|sharp|hard|keep|bear)[ -]?(slight|sharp|hard)?[ -]?(left|right)\b""")
    private val UTURN = Regex("""\b(u-?turn|make a u|turn around)\b""")

    private fun words(s: String): Pair<Maneuver, String>? {
        if (UTURN.containsMatchIn(s)) return Maneuver.UTURN_RIGHT.let { it to it.label }
        if (Regex("""\b(roundabout|rotary)\b""").containsMatchIn(s)) return Maneuver.UNKNOWN to PlannedRoute.ROUNDABOUT
        val m = TURN.find(s) ?: return null
        val left = m.groupValues[3] == "left"
        val how = m.groupValues[2].ifEmpty { m.groupValues[1] }
        return when (how) {
            "slight", "bear" -> if (left) Maneuver.SLIGHT_LEFT else Maneuver.SLIGHT_RIGHT
            "sharp", "hard" -> if (left) Maneuver.SHARP_LEFT else Maneuver.SHARP_RIGHT
            "keep" -> if (left) Maneuver.KEEP_LEFT else Maneuver.KEEP_RIGHT
            else -> if (left) Maneuver.LEFT else Maneuver.RIGHT
        }.let { it to it.label }
    }
}
