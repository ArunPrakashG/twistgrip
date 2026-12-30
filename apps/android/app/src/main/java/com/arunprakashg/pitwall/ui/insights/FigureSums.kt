package com.arunprakashg.pitwall.ui.insights

import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.analytics.Sun
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.abs

/**
 * What one ride adds to [InsightFigures], kept with its [RideSums]. It holds times, counts and heights, and no
 * positions. Bump [RideSumsStore]'s version when any of it is worked out another way.
 */
internal class FigureSums(
    /** By hour of day: standing with the key on between the first move and the last, and moving. */
    val standMs: LongArray,
    val moveMs: LongArray,
    /** Standstills of [STAND_COUNTS_MS] or more, and the longest. */
    val stands: Int,
    val longestStandMs: Long,
    /** One for each time the bike set off with its engine temperature known. */
    val warmUps: List<WarmUp>,
    /** The raw temperature the engine ran at once warm; null when the ride was too short to say. */
    val settledRaw: Int?,
    val climbM: Double,
    val descentM: Double,
    /** Distance the phone had a believable height for. */
    val heightKm: Double,
    val highestM: Double?,
    val highestAtMs: Long,
    val lowestM: Double?,
    /** The parts of the ride long enough to reach a second hour, each from a rested start. */
    val saddle: List<Saddle>,
    val burn: Burn,
    /** Riding time by whether the sun was up, and the time with no position to tell by. */
    val lightMs: Long,
    val darkMs: Long,
    val unplacedMs: Long,
) {
    /**
     * An engine warming up. Which raw reading is warm is only known from longer rides, so this keeps the moment each
     * new high was reached, and the revs up to then. The last of [steps] is the end of the ride.
     */
    class WarmUp(val startRaw: Int, val steps: List<Step>, val silentFromMs: Long?)

    /** [atMs] after the engine started: the highest raw reading by then, the top rpm, the average's parts and the time over [HIGH_COLD_RPM]. */
    class Step(val raw: Int, val atMs: Long, val topRpm: Int, val rpmMs: Long, val heldMs: Long, val highMs: Long)

    /** Jerk by hour in the saddle and speed band ([at]): the sum of its square, and how many readings. */
    class Saddle(val jerk2: DoubleArray = DoubleArray(HOURS * SPEEDS), val n: IntArray = IntArray(HOURS * SPEEDS))

    /** What [FuelFlow] says was burned, unscaled, and where. Only its shares are used. */
    class Burn(
        val townL: Double, val openL: Double, val standL: Double, val highL: Double,
        /** Shares of the ride's distance. */
        val townShare: Double,
        val highMs: Long,
        /** Time the model had revs and throttle for, of all the time the phone heard the bike. */
        val knownMs: Long, val heardMs: Long,
    )

    fun write(out: DataOutputStream) = with(out) {
        for (h in 0 until 24) { writeLong(standMs[h]); writeLong(moveMs[h]) }
        writeInt(stands); writeLong(longestStandMs)
        writeInt(warmUps.size)
        for (w in warmUps) {
            writeInt(w.startRaw); writeLong(w.silentFromMs ?: -1); writeInt(w.steps.size)
            for (s in w.steps) { writeInt(s.raw); writeLong(s.atMs); writeInt(s.topRpm); writeLong(s.rpmMs); writeLong(s.heldMs); writeLong(s.highMs) }
        }
        writeInt(settledRaw ?: -1)
        writeDouble(climbM); writeDouble(descentM); writeDouble(heightKm)
        writeDouble(highestM ?: Double.NaN); writeLong(highestAtMs); writeDouble(lowestM ?: Double.NaN)
        writeInt(saddle.size)
        for (s in saddle) for (i in s.n.indices) { writeDouble(s.jerk2[i]); writeInt(s.n[i]) }
        with(burn) { for (v in listOf(townL, openL, standL, highL, townShare)) writeDouble(v); writeLong(highMs); writeLong(knownMs); writeLong(heardMs) }
        writeLong(lightMs); writeLong(darkMs); writeLong(unplacedMs)
    }

    companion object {
        const val HOURS = 4
        const val SPEEDS = 4
        const val HOUR_MS = 3_600_000L

        /** Where a reading goes in [Saddle]: the fourth hour and later are one, and speeds are cut at 30, 60 and 90 km/h. */
        fun at(hour: Int, speedKmh: Int) = hour.coerceAtMost(HOURS - 1) * SPEEDS + (speedKmh / 30).coerceAtMost(SPEEDS - 1)

        /** A shorter standstill is a give-way, and not counted as one. */
        const val STAND_COUNTS_MS = 5_000L
        /** Standing longer than this with the key on is a stop of the rider's own, not traffic. */
        private const val PARKED_MS = 10 * 60_000L

        /** About half of what the 310 revs to: the usual advice is to stay under it until the engine is warm. */
        const val HIGH_COLD_RPM = 5_000
        private const val RUNNING_RPM = 600
        /** An engine has settled by now, and this many readings after it say where. */
        private const val SETTLED_AFTER_MS = 15 * 60_000L
        private const val SETTLED_READINGS = 200
        /** The temperature must be known this soon after setting off to call it the start. */
        private const val START_READING_MS = 60_000L

        /** Heights are taken as the middle of this long, since one GPS height is off by several metres. */
        private const val HEIGHT_WINDOW_MS = 10_000L
        private const val HEIGHT_READINGS = 3
        /** And then averaged with this many on each side. */
        private const val HEIGHT_SMOOTH = 2
        /** About two minutes of them. */
        private const val HEIGHT_RUN = 12
        private const val HEIGHT_GAP_MS = 30_000L
        /** No road is steeper; a height that moved faster is the GPS. The metres allow for its ordinary error. */
        private const val STEEPEST = 0.30
        private const val HEIGHT_ERROR_M = 12.0
        /** Only a rise or fall this big counts, or the GPS's slow drift would climb a hill on a flat road. */
        const val HILL_M = 15.0

        /** Off the bike this long, the rider starts rested. */
        private const val RESTED_MS = 15 * 60_000L

        /** Town and open road are told apart over this long, at the speed the economy page splits rides by. */
        private const val ROAD_WINDOW_MS = 120_000L
        const val OPEN_ROAD_KMH = 45
        const val HIGH_RPM = 6_000

        /** The sun moves a quarter of a degree in this time. */
        private const val SUN_EVERY_MS = 60_000L

        fun read(from: DataInputStream): FigureSums = with(from) {
            val stand = LongArray(24); val move = LongArray(24)
            for (h in 0 until 24) { stand[h] = readLong(); move[h] = readLong() }
            FigureSums(
                stand, move, readInt(), readLong(),
                warmUps = List(readInt()) {
                    val start = readInt(); val silent = readLong().takeIf { it >= 0 }
                    WarmUp(start, List(readInt()) { Step(readInt(), readLong(), readInt(), readLong(), readLong(), readLong()) }, silent)
                },
                settledRaw = readInt().takeIf { it >= 0 },
                climbM = readDouble(), descentM = readDouble(), heightKm = readDouble(),
                highestM = readDouble().takeIf { !it.isNaN() }, highestAtMs = readLong(), lowestM = readDouble().takeIf { !it.isNaN() },
                saddle = List(readInt()) { Saddle().apply { for (i in n.indices) { jerk2[i] = readDouble(); n[i] = readInt() } } },
                burn = Burn(readDouble(), readDouble(), readDouble(), readDouble(), readDouble(), readLong(), readLong(), readLong()),
                lightMs = readLong(), darkMs = readLong(), unplacedMs = readLong(),
            )
        }

        fun of(ride: Ride, samples: List<Sample>): FigureSums {
            val stretches = RideMath.stretches(samples)
            val stand = LongArray(24); val move = LongArray(24)
            var stands = 0; var longest = 0L
            for (s in stretches) standing(s, move) { from, to, ms ->
                InsightMath.addByHour(from, to, stand)
                if (ms >= STAND_COUNTS_MS) stands++
                longest = maxOf(longest, ms)
            }
            val hills = Hills().apply { RideMath.segments(samples).forEach(::add) }
            var light = 0L; var dark = 0L; var unplaced = 0L
            daylight(samples) { up, ms -> when (up) { true -> light += ms; false -> dark += ms; null -> unplaced += ms } }
            return FigureSums(
                stand, move, stands, longest,
                stretches.mapNotNull(::warmUp), stretches.maxByOrNull { it.last().tMs - it.first().tMs }?.let(::settled),
                hills.climb, hills.descent, hills.km, hills.highest, hills.highestAt, hills.lowest,
                saddle(stretches), burn(ride, samples), light, dark, unplaced,
            )
        }

        /**
         * Adds a stretch's moving time to [move] and hands each standstill inside it to [stood]. Before the first move and
         * after the last the bike is being got ready or put away, which is nobody's traffic.
         */
        private fun standing(list: List<Sample>, move: LongArray, stood: (fromMs: Long, toMs: Long, ms: Long) -> Unit) {
            val first = list.indexOfFirst { (it.speedKmh ?: 0) > 0 }
            val last = list.indexOfLast { (it.speedKmh ?: 0) > 0 }
            if (first < 0) return
            var i = first
            while (i <= last && i < list.lastIndex) {
                val moving = list[i].speedKmh?.let { it > 0 }
                var end = i
                // One run of the same state, for as long as the readings keep coming.
                while (end < list.lastIndex && end <= last && list[end].speedKmh?.let { it > 0 } == moving && RideMath.heldMs(list[end], list[end + 1]) > 0) end++
                val from = list[i].tMs; val to = list[end].tMs
                if (to > from) when (moving) {
                    true -> InsightMath.addByHour(from, to, move)
                    false -> if (to - from < PARKED_MS) stood(from, to, to - from)
                    null -> Unit
                }
                i = maxOf(end, i + 1)
            }
        }

        private fun temp(s: Sample): Int? = s.engineTempRaw?.takeIf { it in 1..254 }

        private fun warmUp(stretch: List<Sample>): WarmUp? {
            if (stretch.none { (it.speedKmh ?: 0) > 0 }) return null
            val from = stretch.indexOfFirst { (it.rpm ?: 0) >= RUNNING_RPM }.takeIf { it >= 0 } ?: return null
            val t0 = stretch[from].tMs
            val steps = ArrayList<Step>()
            var before: Int? = null
            var start: Int? = null
            var best = 0
            var silent: Long? = null
            var top = 0; var rpmMs = 0L; var held = 0L; var high = 0L
            for (i in from until stretch.size) {
                val s = stretch[i]
                val t = temp(s)
                // Two readings have to agree, so one bad byte warms nothing.
                if (t != null) {
                    before?.let { b ->
                        val sure = minOf(b, t)
                        if (start == null) { if (s.tMs - t0 > START_READING_MS) return null; start = sure }
                        if (sure > best) { best = sure; steps += Step(sure, s.tMs - t0, top, rpmMs, held, high) }
                    }
                    before = t
                }
                val next = stretch.getOrNull(i + 1) ?: continue
                if (silent == null && next.tMs - s.tMs > RideMath.STOP_GAP_MS) silent = s.tMs - t0
                val ms = RideMath.heldMs(s, next)
                val rpm = s.rpm ?: continue
                top = maxOf(top, rpm); rpmMs += rpm * ms; held += ms
                if (rpm >= HIGH_COLD_RPM) high += ms
            }
            steps += Step(best, stretch.last().tMs - t0, top, rpmMs, held, high)
            return WarmUp(start ?: return null, steps, silent)
        }

        private fun settled(stretch: List<Sample>): Int? {
            val from = stretch.first().tMs + SETTLED_AFTER_MS
            val temps = stretch.filter { it.tMs >= from && (it.speedKmh ?: 0) > 0 }.mapNotNull(::temp).sorted()
            return if (temps.size >= SETTLED_READINGS) temps[temps.size / 2] else null
        }

        /** Climbing, from GPS heights smoothed over [HEIGHT_WINDOW_MS] and counted in steps of [HILL_M]. */
        private class Hills {
            var climb = 0.0; var descent = 0.0; var km = 0.0
            var highest: Double? = null; var highestAt = 0L; var lowest: Double? = null

            private class Height(val m: Double, val atMs: Long, val alongM: Double)

            fun add(segment: List<Sample>) {
                val run = ArrayList<Height>()
                val now = ArrayList<Double>()
                var from = 0L; var along = 0.0
                fun close(atMs: Long) {
                    if (now.size >= HEIGHT_READINGS) {
                        now.sort()
                        val h = Height(now[now.size / 2], (from + atMs) / 2, along)
                        val last = run.lastOrNull()
                        if (last != null && (h.atMs - last.atMs > HEIGHT_GAP_MS || abs(h.m - last.m) > (h.alongM - last.alongM) * STEEPEST + HEIGHT_ERROR_M)) { count(run); run.clear() }
                        run += h
                    }
                    now.clear()
                }
                for (i in segment.indices) {
                    val s = segment[i]
                    val v = s.speedKmh ?: 0
                    // Standing still, a GPS height only wanders.
                    val m = s.altM?.takeIf { v > 0 && it in -500.0..9_000.0 }
                    if (m != null) {
                        if (now.isNotEmpty() && s.tMs - from >= HEIGHT_WINDOW_MS) close(s.tMs)
                        if (now.isEmpty()) from = s.tMs
                        now += m
                    }
                    if (i < segment.lastIndex) along += v / 3.6 * RideMath.heldMs(s, segment[i + 1]) / 1000
                }
                segment.lastOrNull()?.let { close(it.tMs) }
                count(run)
            }

            /** One run of heights that follow from each other. A short one between two jumps is the GPS being wrong for a while. */
            private fun count(raw: List<Height>) {
                if (raw.size < HEIGHT_RUN) return
                km += (raw.last().alongM - raw.first().alongM) / 1000
                // Each with its neighbours: a GPS height wanders for most of a minute at a time.
                val run = raw.indices.map { i ->
                    val by = minOf(HEIGHT_SMOOTH, i, raw.lastIndex - i)
                    Height((i - by..i + by).sumOf { raw[it].m } / (2 * by + 1), raw[i].atMs, raw[i].alongM)
                }
                var ref = run.first().m
                for (h in run) {
                    if (h.m - ref >= HILL_M) { climb += h.m - ref; ref = h.m }
                    if (ref - h.m >= HILL_M) { descent += ref - h.m; ref = h.m }
                }
                val top = run.maxBy { it.m }
                if (top.m > (highest ?: Double.NEGATIVE_INFINITY)) { highest = top.m; highestAt = top.atMs }
                lowest = minOf(lowest ?: Double.POSITIVE_INFINITY, run.minOf { it.m })
            }
        }

        /** The same jerk as the smoothness score's, by how long the rider had been riding since a proper rest. */
        private fun saddle(stretches: List<List<Sample>>): List<Saddle> {
            val out = ArrayList<Saddle>()
            var now = Saddle()
            var ms = 0L
            stretches.forEachIndexed { k, list ->
                if (k > 0 && list.first().tMs - stretches[k - 1].last().tMs >= RESTED_MS) { out += now; now = Saddle(); ms = 0 }
                var prev: Double? = null
                for (i in 1 until list.size) {
                    val a = list[i - 1]; val b = list[i]
                    val sa = a.speedKmh; val sb = b.speedKmh
                    val dt = (b.tMs - a.tMs) / 1000.0
                    ms += b.tMs - a.tMs
                    if (sa == null || sb == null || dt <= 0.0 || dt > 1.5 || (sa <= 5 && sb <= 5)) { prev = null; continue }
                    val acc = (sb - sa) / 3.6 / dt
                    prev?.let { val j = (acc - it) / dt; val at = at((ms / HOUR_MS).toInt(), sb); now.jerk2[at] += j * j; now.n[at]++ }
                    prev = acc
                }
            }
            out += now
            return out.filter { s -> (SPEEDS until HOURS * SPEEDS).any { s.n[it] > 0 } }
        }

        private fun burn(ride: Ride, samples: List<Sample>): Burn {
            var town = 0.0; var open = 0.0; var stand = 0.0; var high = 0.0
            var townKm = 0.0; var openKm = 0.0
            var highMs = 0L; var known = 0L; var heard = 0L
            for (list in RideMath.segments(samples)) {
                var from = 0
                while (from < list.lastIndex) {
                    var to = from + 1
                    while (to < list.lastIndex && list[to].tMs - list[from].tMs < ROAD_WINDOW_MS) to++
                    var sum = 0L; var moving = 0
                    for (i in from until to) list[i].speedKmh?.let { if (it > 0) { sum += it; moving++ } }
                    val isOpen = moving > 0 && sum >= OPEN_ROAD_KMH.toLong() * moving
                    for (i in from until to) {
                        val s = list[i]
                        val ms = RideMath.heldMs(s, list[i + 1])
                        val v = s.speedKmh ?: 0
                        heard += ms
                        val km = v * ms / 3_600_000.0
                        if (isOpen) openKm += km else townKm += km
                        val rpm = s.rpm ?: continue; val throttle = s.throttlePct ?: continue
                        known += ms
                        val litres = FuelFlow.rawLph(rpm, throttle, s.gear ?: 0, v) * ms / 3_600_000.0
                        if (isOpen) open += litres else town += litres
                        if (v == 0) stand += litres
                        if (rpm >= HIGH_RPM) { high += litres; highMs += ms }
                    }
                    from = to
                }
            }
            val km = townKm + openKm
            return Burn(town, open, stand, high, if (km > 0) townKm / km else 0.0, highMs, known, heard)
        }

        /** Each reading's time, with whether the sun was up where the bike was; null on a ride with no position at all. */
        private fun daylight(samples: List<Sample>, each: (up: Boolean?, ms: Long) -> Unit) {
            fun placed(s: Sample) = s.lat != null && s.lon != null && (s.lat != 0.0 || s.lon != 0.0)
            var at = samples.firstOrNull(::placed)
            var up: Boolean? = null
            var checked = 0L
            for (i in 0 until samples.lastIndex) {
                val s = samples[i]
                if (placed(s)) at = s
                val ms = RideMath.heldMs(s, samples[i + 1])
                if (ms == 0L) continue
                if (at != null && (up == null || s.tMs - checked >= SUN_EVERY_MS)) { up = Sun.isUp(s.tMs, at.lat!!, at.lon!!); checked = s.tMs }
                each(up, ms)
            }
        }
    }
}
