package com.arunprakashg.pitwall.ui.logbook

import android.content.Context
import android.util.JsonWriter
import com.arunprakashg.pitwall.analytics.Braking
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Fuels
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.FrameFile
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.protocol.TimedFrame
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.fuel.fillWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * One ride as a single self-describing JSON file for an AI video editor: a plain summary first, then the
 * clock and sync marks, the legs and stops, what happened when, and the readings at the rate the bike sent
 * them, so the agent can find the good parts, line the data up with the footage and draw a HUD.
 */
internal object VideoExport {
    const val FORMAT = "twistgrip-ride-for-video"
    const val VERSION = 1

    /** Readings closer together than this are one row: the bike sends several messages at the same moment. */
    private const val ROW_MS = 50L
    /** GPS is filled in on a straight line between fixes at most this far apart; further, it is left out. */
    private const val GPS_FILL_MS = 5_000L
    private const val NULL = Int.MIN_VALUE
    /** Runs past the shift light listed as events, longest first. */
    private const val MAX_REV_EVENTS = 10

    /** Everything the file is made from, gathered by [load]. */
    class Input(
        val ride: Ride,
        val samples: List<Sample>,
        /** The ride's frames as recorded, with [frameStart]; empty for an imported ride. */
        val frames: List<TimedFrame>,
        val frameStart: Long,
        val fills: List<FillUp>,
        val alerts: List<AlertEvent>,
        val spots: List<ParkingSpot>,
        val shiftRpm: Int,
        /** The finished rides in the logbook, for records. */
        val rides: List<Ride>,
        val zone: TimeZone = TimeZone.getDefault(),
    )

    suspend fun load(context: Context, ride: Ride): Input = withContext(Dispatchers.IO) {
        val db = PitwallDb.get(context)
        val (start, frames) = ride.framesFile?.let { FrameFile.read(File(Recorder.ridesDir(context), it)) } ?: (0L to emptyList())
        Input(
            ride, db.rides().samples(ride.id), frames, start,
            db.garage().fillUps().first().filter { RideMath.duringRide(ride, it) },
            // What the rider said about a hard knock stays on the phone.
            db.garage().alerts().first().filter { it.rideId == ride.id && it.kind != com.arunprakashg.pitwall.data.garage.AlertKind.CRASH },
            db.garage().spots().first().filter { it.rideId == ride.id },
            Settings(context).shiftRpm,
            db.rides().allFinished(),
        )
    }

    /** The readings as columns; [NULL] and NaN are unknown. */
    private class Readings(n: Int, val fromFrames: Boolean) {
        var size = 0
        val t = LongArray(n)
        val speed = IntArray(n); val rpm = IntArray(n); val throttle = IntArray(n); val gear = IntArray(n)
        val brake = IntArray(n); val indicator = IntArray(n); val fuel = IntArray(n)
        val odo = DoubleArray(n); val lat = DoubleArray(n); val lon = DoubleArray(n); val alt = DoubleArray(n)
    }

    /** Rebuilds the readings from the bike's frames, about 10 a second, or takes the logbook's once-a-second samples without them. */
    private fun readings(input: Input): Readings {
        val r = input.ride
        val end = r.endMs ?: input.samples.lastOrNull()?.tMs ?: r.startMs
        if (input.frames.isEmpty()) {
            val s = input.samples
            return Readings(s.size, fromFrames = false).apply {
                s.forEachIndexed { i, x ->
                    t[i] = x.tMs; speed[i] = x.speedKmh ?: NULL; rpm[i] = x.rpm ?: NULL; throttle[i] = x.throttlePct ?: NULL
                    gear[i] = x.gear ?: NULL; brake[i] = x.brake?.let { if (it) 1 else 0 } ?: NULL; indicator[i] = NULL; fuel[i] = x.fuelPct ?: NULL
                    odo[i] = x.odoKm ?: Double.NaN; lat[i] = x.lat ?: Double.NaN; lon[i] = x.lon ?: Double.NaN; alt[i] = x.altM ?: Double.NaN
                }
                size = s.size
            }
        }
        val model = Models.byId(r.modelId)
        val tel = Telemetry()
        val out = Readings(input.frames.size, fromFrames = true)
        fun v(f: Int) = if (tel.has(f)) tel[f] else NULL
        for (f in input.frames) {
            val at = input.frameStart + f.atMs
            if (!FrameDecoder.decode(f.bytes, tel, at, model) || at < r.startMs || at > end) continue
            // Messages arriving together make one row, holding the state after the last of them.
            val i = if (out.size > 0 && at - out.t[out.size - 1] < ROW_MS) out.size - 1 else out.size++.also { out.t[it] = at }
            out.speed[i] = v(Field.SPEED_KMH); out.rpm[i] = v(Field.RPM); out.throttle[i] = v(Field.THROTTLE_PCT)
            out.gear[i] = v(Field.GEAR); out.brake[i] = v(Field.BRAKE); out.indicator[i] = v(Field.INDICATOR); out.fuel[i] = v(Field.FUEL_PCT)
            out.odo[i] = v(Field.ODO_DECI_KM).let { if (it == NULL) Double.NaN else it / 10.0 }
        }
        // GPS comes once a second at best, from the phone: fill in between nearby fixes.
        val geo = input.samples.filter { it.lat != null && it.lon != null }
        var g = 0
        for (i in 0 until out.size) {
            val at = out.t[i]
            while (g + 1 < geo.size && geo[g + 1].tMs <= at) g++
            out.lat[i] = Double.NaN; out.lon[i] = Double.NaN; out.alt[i] = Double.NaN
            if (geo.isEmpty() || geo[g].tMs > at) continue
            val a = geo[g]; val b = geo.getOrNull(g + 1)
            if (b != null && b.tMs - a.tMs <= GPS_FILL_MS) {
                val k = (at - a.tMs).toDouble() / (b.tMs - a.tMs)
                fun mid(x: Double?, y: Double?) = if (x != null && y != null) x + (y - x) * k else Double.NaN
                out.lat[i] = mid(a.lat, b.lat); out.lon[i] = mid(a.lon, b.lon); out.alt[i] = mid(a.altM, b.altM)
            } else if (at - a.tMs <= 1_000) {
                out.lat[i] = a.lat!!; out.lon[i] = a.lon!!; out.alt[i] = a.altM ?: Double.NaN
            }
        }
        return out
    }

    private class Event(val atMs: Long, val type: String, val title: String, val seconds: Long? = null, val extra: Map<String, Any?> = emptyMap())
    private class Mark(val atMs: Long, val kind: String, val how: String)

    fun write(input: Input, out: OutputStream) {
        val r = input.ride
        val start = r.startMs
        val end = r.endMs ?: input.samples.lastOrNull()?.tMs ?: start
        val rd = readings(input)
        val legs = RideMath.legs(input.samples)
        val stops = if (legs.size >= 2) RideMath.between(legs) else emptyList()
        val fuel = RideMath.fuelStops(stops, input.fills)
        val zone = input.zone
        val local = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).apply { timeZone = zone }
        val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val clock = SimpleDateFormat("HH:mm:ss", Locale.UK).apply { timeZone = zone }
        val offset = zone.getOffset(start).let { o -> "%s%02d:%02d".format(Locale.US, if (o < 0) "-" else "+", abs(o) / 3_600_000, abs(o) / 60_000 % 60) }

        // What happened, and when.
        val events = ArrayList<Event>()
        stops.forEachIndexed { i, s ->
            val f = fuel[i]
            if (f == null) events += Event(s.fromMs, "stop", "Stopped for ${duration(s.seconds)}", s.seconds)
            else events += Event(s.fromMs, "fuel_stop", "Fuel stop, ${duration(s.seconds)}: ${fillWords(f)}", s.seconds, fillFacts(f))
        }
        for (b in Braking.detect(input.samples)) events += Event(b.atMs, "hard_brake",
            "${b.level.label} stop from ${b.fromKmh} to ${b.toKmh} km/h, %.2f g".format(Locale.US, b.peakG), b.seconds.toLong(),
            mapOf("from_kmh" to b.fromKmh, "to_kmh" to b.toKmh, "peak_g" to round(b.peakG, 2), "distance_m" to b.distanceM, "brake_on" to b.braked))
        (0 until rd.size).filter { rd.speed[it] != NULL }.maxByOrNull { rd.speed[it] }?.takeIf { rd.speed[it] > 0 }?.let { i ->
            events += Event(rd.t[i], "top_speed", "Top speed, ${rd.speed[i]} km/h", extra = mapOf("speed_kmh" to rd.speed[i], "gear" to rd.gear[i].orNull()))
        }
        fastestMinute(input.samples)?.let { (from, avg, top) ->
            events += Event(from, "fastest_minute", "Fastest minute: $avg km/h on average, top $top km/h", 60L, mapOf("avg_speed_kmh" to avg, "top_speed_kmh" to top))
        }
        // A hard-ridden lap can pass the shift light every few seconds: the longest runs are the ones worth a look.
        val revRuns = highRevs(rd, input.shiftRpm)
        for ((from, to, peak) in revRuns.sortedByDescending { it.second - it.first }.take(MAX_REV_EVENTS)) {
            val s = ((to - from) / 1000.0).roundToInt().coerceAtLeast(1).toLong()
            events += Event(from, "high_revs", "Held above ${input.shiftRpm} rpm for $s s, peak $peak rpm", s, mapOf("peak_rpm" to peak))
        }
        input.alerts.forEach { a -> events += Event(a.atMs, "alert", listOf(a.title, a.detail).filter { it.isNotBlank() }.joinToString(": "), extra = mapOf("kind" to a.kind)) }
        input.spots.filter { it.atMs < end - 5_000 }.forEach { s -> events += Event(s.atMs, "location_tag", "Location tagged by the rider") }
        val others = input.rides.filter { it.id != r.id }
        if (r.maxSpeedKmh > 0 && others.all { it.maxSpeedKmh < r.maxSpeedKmh }) {
            val at = (0 until rd.size).firstOrNull { rd.speed[it] == r.maxSpeedKmh }?.let { rd.t[it] } ?: start
            events += Event(at, "record", "Fastest of all ${input.rides.size} rides in the logbook: ${r.maxSpeedKmh} km/h")
        }
        if (r.distanceKm > 0 && others.all { it.distanceKm < r.distanceKm }) events += Event(end, "record", "Longest of all ${input.rides.size} rides in the logbook: %.1f km".format(Locale.US, r.distanceKm))
        events.sortBy { it.atMs }

        // Moments a camera can also see, to line the footage up with the data.
        val marks = ArrayList<Mark>()
        for (i in 1 until rd.size) {
            val was = rd.indicator[i - 1]; val now = rd.indicator[i]
            if (now == NULL || now == Indicator.OFF || now == was) continue
            val which = when (now) { Indicator.LEFT -> "left"; Indicator.RIGHT -> "right"; else -> "hazard" }
            marks += Mark(rd.t[i], "indicator_$which",
                if (which == "hazard") "Hazard lights switched on: the first blink of both indicators, and the dash lamps, is this moment. The clearest mark to sync on."
                else "${which.replaceFirstChar { it.uppercase() }} indicator switched on: its first blink, on the bike or the dash, is this moment.")
        }
        input.spots.filter { it.atMs < end - 5_000 }.forEach { marks += Mark(it.atMs, "location_tag", "The rider tagged the spot from the phone's notification; within a second or so.") }
        marks.sortBy { it.atMs }

        val w = JsonWriter(out.bufferedWriter(Charsets.UTF_8))
        w.beginObject()
        w.name("format").value(FORMAT)
        w.name("version").value(VERSION.toLong())
        w.name("read_me").value(
            "One motorcycle ride recorded by the Twistgrip app, for editing a video of it. Read summary first. " +
                "Every time is given as t_ms, milliseconds after ride.start_utc, and events also carry UTC and local times. " +
                "events says what happened and when; legs and stops split the ride where the rider got off. " +
                "To line the data up with footage, find a sync_marks moment in the video and set that frame to its t_ms. " +
                "readings has the bike's state over time for a HUD; its columns are named, with units, in readings.columns, and null is unknown.",
        )
        w.name("summary").value(summary(input, legs.size, stops.size, fuel.size, revRuns.size, events, local))

        w.name("ride").beginObject()
        w.name("title").value(rideTitle(r))
        w.name("bike").value(Models.byId(r.modelId).name)
        w.name("start_utc").value(utc.format(Date(start)))
        w.name("end_utc").value(utc.format(Date(end)))
        w.name("start_local").value(local.format(Date(start)))
        w.name("distance_km").value(round(r.distanceKm, 1))
        w.name("riding_s").value(r.durationS)
        w.name("moving_s").value(RideMath.movingSeconds(input.samples))
        w.name("elapsed_s").value((end - start) / 1000)
        w.name("avg_moving_speed_kmh").value(r.avgSpeedKmh.toLong())
        w.name("top_speed_kmh").value(r.maxSpeedKmh.toLong())
        w.name("top_rpm").value(r.maxRpm.toLong())
        w.endObject()

        w.name("clock").beginObject()
        w.name("source").value("The phone's clock, set from the network. The bike has no clock of its own.")
        w.name("time_zone").value(zone.id)
        w.name("utc_offset").value(offset)
        w.name("t_ms").value("Milliseconds after ride.start_utc.")
        w.name("sync").value(
            "If the camera's clock was right, a video frame's own time lines up with start_utc plus t_ms. Otherwise use a sync mark: " +
                "switch on the hazard lights where the camera can see them at the start of filming. The high beam and horn are not sent by the bike, so they can't be used.",
        )
        w.endObject()

        w.name("sync_marks").beginArray()
        for (m in marks) {
            w.beginObject()
            w.name("t_ms").value(m.atMs - start)
            w.name("utc").value(utc.format(Date(m.atMs)))
            w.name("local").value(clock.format(Date(m.atMs)))
            w.name("kind").value(m.kind)
            w.name("what_to_look_for").value(m.how)
            w.endObject()
        }
        w.endArray()

        w.name("legs").beginArray()
        legs.forEachIndexed { i, l ->
            w.beginObject()
            w.name("n").value((i + 1).toLong())
            w.name("t_ms_start").value(l.fromMs - start); w.name("t_ms_end").value(l.toMs - start)
            w.name("start_utc").value(utc.format(Date(l.fromMs))); w.name("end_utc").value(utc.format(Date(l.toMs)))
            w.name("distance_km").value(round(l.km, 1))
            w.name("top_speed_kmh").value(l.topKmh.toLong())
            w.endObject()
        }
        w.endArray()

        w.name("stops").beginArray()
        stops.forEachIndexed { i, s ->
            w.beginObject()
            w.name("after_leg").value((i + 1).toLong())
            w.name("t_ms_start").value(s.fromMs - start); w.name("t_ms_end").value(s.toMs - start)
            w.name("seconds").value(s.seconds)
            w.name("fuel")
            val f = fuel[i]
            if (f == null) w.nullValue() else { w.beginObject(); for ((k, v) in fillFacts(f)) { w.name(k); put(w, v) }; w.endObject() }
            w.endObject()
        }
        w.endArray()

        w.name("events").beginArray()
        for (e in events) {
            w.beginObject()
            w.name("t_ms").value(e.atMs - start)
            w.name("utc").value(utc.format(Date(e.atMs)))
            w.name("local").value(clock.format(Date(e.atMs)))
            w.name("type").value(e.type)
            w.name("title").value(e.title)
            e.seconds?.let { w.name("seconds").value(it) }
            for ((k, v) in e.extra) { w.name(k); put(w, v) }
            w.endObject()
        }
        w.endArray()

        w.name("gear_changes").beginObject()
        w.name("columns").beginArray().value("t_ms").value("from_gear").value("to_gear").endArray()
        w.name("rows").beginArray()
        var lastGear = NULL
        for (i in 0 until rd.size) {
            val gnow = rd.gear[i]
            if (gnow == NULL) continue
            if (lastGear != NULL && gnow != lastGear) w.beginArray().value(rd.t[i] - start).value(lastGear.toLong()).value(gnow.toLong()).endArray()
            lastGear = gnow
        }
        w.endArray()
        w.endObject()

        w.name("readings").beginObject()
        // The rate while the bike was sending: gaps of more than 2 s are stops, not slow readings.
        var span = 0.0; var steps = 0
        for (i in 1 until rd.size) { val d = rd.t[i] - rd.t[i - 1]; if (d <= 2_000) { span += d / 1000.0; steps++ } }
        w.name("source").value(if (rd.fromFrames) "Rebuilt from the messages the bike sent." else "The logbook's once-a-second samples: this ride was imported, so the bike's own messages were not kept.")
        w.name("per_second").value(if (span > 0) round(steps / span, 1) else 0.0)
        w.name("count").value(rd.size.toLong())
        w.name("columns").beginArray()
        for ((name, unit) in COLUMNS) { w.beginObject(); w.name("name").value(name); w.name("unit").value(unit); w.endObject() }
        w.endArray()
        w.name("rows").beginArray()
        for (i in 0 until rd.size) {
            w.beginArray()
            w.value(rd.t[i] - start)
            int(w, rd.speed[i]); int(w, rd.rpm[i]); int(w, rd.throttle[i]); int(w, rd.gear[i]); int(w, rd.brake[i])
            when (rd.indicator[i]) { NULL -> w.nullValue(); Indicator.OFF -> w.value("off"); Indicator.LEFT -> w.value("left"); Indicator.RIGHT -> w.value("right"); else -> w.value("hazard") }
            int(w, rd.fuel[i]); num(w, rd.odo[i], 1); num(w, rd.lat[i], 6); num(w, rd.lon[i], 6); num(w, rd.alt[i], 1)
            w.endArray()
        }
        w.endArray()
        w.endObject()
        w.endObject()
        w.flush()
    }

    private val COLUMNS = listOf(
        "t_ms" to "milliseconds after ride.start_utc",
        "speed_kmh" to "km/h, as the bike's speedometer reads",
        "rpm" to "engine revolutions per minute",
        "throttle_pct" to "percent open, 0 to 100",
        "gear" to "1 to 6, 0 is neutral",
        "brake" to "1 while either brake lever or pedal is on, else 0",
        "indicator" to "off, left, right or hazard (null when the ride was imported)",
        "fuel_pct" to "fuel gauge, percent of the tank; it reads in steps",
        "odo_km" to "odometer, km",
        "lat" to "degrees, from the phone's GPS; filled in on a straight line between fixes up to 5 s apart",
        "lon" to "degrees, as lat",
        "alt_m" to "metres above sea level, from the phone's GPS",
    )

    private fun summary(input: Input, legs: Int, stops: Int, fuelStops: Int, revs: Int, events: List<Event>, local: SimpleDateFormat): String {
        val r = input.ride
        val end = r.endMs ?: r.startMs + r.durationS * 1000
        val day = SimpleDateFormat("EEEE d MMMM yyyy", Locale.UK).apply { timeZone = input.zone }.format(Date(r.startMs))
        val hm = Clock.formatter(Clock.hm, input.zone)
        val parts = ArrayList<String>()
        parts += "${rideTitle(r)} on ${Models.byId(r.modelId).name}, $day, ${hm.format(Date(r.startMs))} to ${hm.format(Date(end))} local time (UTC${local.format(Date(r.startMs)).takeLast(6)})."
        parts += "%.1f km in %s of riding, %s of it moving at %d km/h on average, top speed %d km/h."
            .format(Locale.US, r.distanceKm, duration(r.durationS), duration(RideMath.movingSeconds(input.samples)), r.avgSpeedKmh, r.maxSpeedKmh)
        if (legs >= 2) parts += "$legs legs with $stops ${if (stops == 1) "stop" else "stops"} off the bike" + (if (fuelStops > 0) ", $fuelStops of them for fuel." else ".")
        else parts += "Ridden in one go, without getting off."
        val brakes = events.count { it.type == "hard_brake" }
        listOfNotNull(
            brakes.takeIf { it > 0 }?.let { "$it hard ${if (it == 1) "stop" else "stops"}" },
            revs.takeIf { it > 0 }?.let { "$it ${if (it == 1) "run" else "runs"} past the shift light" + if (it > MAX_REV_EVENTS) " (the $MAX_REV_EVENTS longest are in events)" else "" },
            events.firstOrNull { it.type == "fastest_minute" }?.let { "the fastest minute starts ${hm.format(Date(it.atMs))}" },
        ).takeIf { it.isNotEmpty() }?.let { parts += it.joinToString(", ").replaceFirstChar { c -> c.uppercase() } + "." }
        events.filter { it.type == "record" }.forEach { parts += it.title + "." }
        return parts.joinToString(" ")
    }

    /** The 60 seconds with the highest average speed, as (start, average km/h, top km/h); null for a ride shorter than that. */
    private fun fastestMinute(samples: List<Sample>): Triple<Long, Int, Int>? {
        var best: Triple<Long, Int, Int>? = null
        var bestAvg = -1.0
        var j = 0; var sum = 0L
        for (i in samples.indices) {
            while (j < samples.size && samples[j].tMs < samples[i].tMs + 60_000) { sum += samples[j].speedKmh ?: 0; j++ }
            if (j >= samples.size && samples.last().tMs - samples[i].tMs < 59_000) break
            val n = j - i
            // A window with a gap in it is not a minute of riding.
            if (n >= 50) {
                val avg = sum.toDouble() / n
                if (avg > bestAvg) { bestAvg = avg; best = Triple(samples[i].tMs, avg.roundToInt(), (i until j).maxOf { samples[it].speedKmh ?: 0 }) }
            }
            sum -= samples[i].speedKmh ?: 0
        }
        return best?.takeIf { it.second > 0 }
    }

    /** Runs of at least a second at or above [shiftRpm], as (start, end, peak rpm). */
    private fun highRevs(rd: Readings, shiftRpm: Int): List<Triple<Long, Long, Int>> {
        val out = ArrayList<Triple<Long, Long, Int>>()
        var from = -1L; var last = -1L; var peak = 0
        fun close() { if (from >= 0 && last - from >= 1_000) out += Triple(from, last, peak); from = -1; peak = 0 }
        for (i in 0 until rd.size) {
            val rpm = rd.rpm[i]
            if (rpm == NULL) continue
            if (from >= 0 && rd.t[i] - last > 2_000) close()
            if (rpm >= shiftRpm) { if (from < 0) from = rd.t[i]; last = rd.t[i]; peak = maxOf(peak, rpm) } else if (from >= 0) { last = rd.t[i]; close() }
        }
        close()
        return out
    }

    private fun fillFacts(f: FillUp): Map<String, Any?> = mapOf(
        "fuel" to Fuels.label(f.fuel),
        "litres" to round(f.litres, 1),
        "litres_estimated" to f.auto,
        "paid_rs" to f.pricePerLitre?.let { (it * f.litres).roundToInt() },
        "gauge_before_pct" to f.fromPct,
        "gauge_after_pct" to f.toPct,
    )

    private fun Int.orNull(): Int? = takeIf { it != NULL }
    private fun int(w: JsonWriter, v: Int) { if (v == NULL) w.nullValue() else w.value(v.toLong()) }
    private fun num(w: JsonWriter, v: Double, places: Int) { if (v.isNaN()) w.nullValue() else w.value(round(v, places)) }
    private fun round(v: Double, places: Int): Double { var k = 1.0; repeat(places) { k *= 10 }; return Math.round(v * k) / k }
    private fun put(w: JsonWriter, v: Any?) {
        when (v) {
            null -> w.nullValue()
            is Boolean -> w.value(v)
            is Int -> w.value(v.toLong())
            is Long -> w.value(v)
            is Double -> w.value(v)
            else -> w.value(v.toString())
        }
    }
}
