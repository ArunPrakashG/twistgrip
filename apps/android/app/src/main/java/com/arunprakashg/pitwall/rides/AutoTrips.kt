package com.arunprakashg.pitwall.rides

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** Where a ride set off and where it ended: the first and last GPS fix, and the nearest town to each. */
class RideEnds(val from: Place?, val to: Place?)

class Place(val name: String?, val lat: Double, val lon: Double)

/** A stop between two rides of a trip, and the fill-up made there, if any. */
class TripStop(val before: Ride, val after: Ride, val place: String?, val fill: FillUp?) {
    val fromMs get() = before.endMs ?: before.startMs
    val toMs get() = after.startMs
    val seconds get() = ((toMs - fromMs) / 1000).coerceAtLeast(0)
}

/**
 * A trip, worked out from the rides: from one place the rider stayed [AutoTrips.STAY_MS] or more to the next.
 * Only groups rides, so it holds nothing of its own beyond a name the rider gave it.
 */
class AutoTrip(
    /** Oldest first. */
    val rides: List<Ride>,
    val ends: Map<Long, RideEnds>,
    /** Fill-ups made during a ride, by ride id. */
    val rideFills: Map<Long, List<FillUp>>,
    val stops: List<TripStop>,
    /** The name the rider gave it, if any. */
    val givenName: String?,
    /** Starts where the rider chose "End the trip here" on the trip before. */
    val endedByHand: Boolean,
) {
    /** The first ride's uuid: stays the same however the trip is renamed or cut short. */
    val key: String get() = rides.first().uuid
    val startMs: Long get() = rides.first().startMs
    val endMs: Long get() = rides.last().endMs ?: rides.last().startMs
    val km: Double get() = rides.sumOf { it.distanceKm }
    val ridingS: Long get() = rides.sumOf { it.durationS.toLong() }
    val stoppedS: Long get() = ((endMs - startMs) / 1000 - ridingS).coerceAtLeast(0)
    val topKmh: Int get() = rides.maxOf { it.maxSpeedKmh }
    /** The fuel the rides used, in % of the tank; null when no ride knows. */
    val fuelPct: Int? get() = rides.mapNotNull { it.fuelUsedPct }.filter { it > 0 }.takeIf { it.isNotEmpty() }?.sum()
    val fills: List<FillUp> get() = rideFills.values.flatten() + stops.mapNotNull { it.fill }
    /** Money spent on fuel during the trip; null when no fill-up the rider entered has a price. One read off the gauge is a guess. */
    val spent: Double? get() = fills.filter { !it.auto }.mapNotNull { f -> f.pricePerLitre?.let { it * f.litres } }.takeIf { it.isNotEmpty() }?.sum()
    val from: Place? get() = ends[rides.first().id]?.from
    val to: Place? get() = ends[rides.last().id]?.to
    /** Every town the trip set off from or reached, in order. */
    val places: List<String> get() = rides.flatMap { r -> listOfNotNull(ends[r.id]?.from?.name, ends[r.id]?.to?.name) }
}

/** A row on the Trips list: one trip, or a run of short ones folded into a single row. */
sealed interface TripRow {
    val startMs: Long
    class One(val trip: AutoTrip) : TripRow { override val startMs get() = trip.startMs }
    /** Newest first, like the list. */
    class Folded(val trips: List<AutoTrip>) : TripRow {
        override val startMs get() = trips.last().startMs
        val endMs get() = trips.first().endMs
        val km get() = trips.sumOf { it.km }
        val rides get() = trips.sumOf { it.rides.size }
        /** The towns it moved around, most visited first: "Thrissur and Veluthur". */
        val towns: List<String> get() = trips.flatMap { it.places }.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }
    }
}

object AutoTrips {
    /** A stay this long or longer ends a trip, so fuel and tea stops stay inside it. */
    const val STAY_MS = 2 * 3_600_000L
    /** Trips shorter than this, two or more in a row, fold into one row: the daily commute, errands in town. */
    const val FOLD_KM = 15.0

    private const val PREFS = "trips"   // shares the trip meters' file, so Android's backup takes both
    private const val NAMES = "auto_names"
    private const val ENDS = "auto_ends"

    /** Names the rider gave, by trip key, and the rides a trip was ended before by hand. Read once. */
    var names by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var endsByHand by mutableStateOf<Set<String>>(emptySet()); private set
    @Volatile private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            names = runCatching { JSONObject(p.getString(NAMES, "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
            endsByHand = runCatching { JSONArray(p.getString(ENDS, "[]")!!).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }.getOrDefault(emptySet())
            loaded = true
        }
    }

    private fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(NAMES, JSONObject(names).toString())
            .putString(ENDS, JSONArray(endsByHand.toList()).toString())
            .apply()
    }

    /** Renames a trip; a blank name goes back to the one worked out from its places. */
    fun rename(context: Context, key: String, name: String) {
        load(context)
        names = if (name.isBlank()) names - key else names + (key to name.trim())
        save(context)
    }

    /** Ends a trip at the stop before [nextRide], which starts a trip of its own. */
    fun endBefore(context: Context, nextRide: Ride) {
        load(context)
        endsByHand = endsByHand + nextRide.uuid
        save(context)
    }

    /** Undoes [endBefore]: the trip starting with [firstRide] joins the one before it again. */
    fun joinBack(context: Context, firstRide: Ride) {
        load(context)
        endsByHand = endsByHand - firstRide.uuid
        names = names - firstRide.uuid
        save(context)
    }

    /** Drops names and hand-made ends whose rides are gone. [all] must be every finished ride. */
    fun prune(context: Context, all: List<Ride>) {
        load(context)
        if (all.isEmpty()) return
        val uuids = all.mapTo(HashSet()) { it.uuid }
        val n = names.filterKeys { it in uuids }
        val e = endsByHand.filterTo(HashSet()) { it in uuids }
        if (n.size != names.size || e.size != endsByHand.size) { names = n; endsByHand = e; save(context) }
    }

    /** The trips in [rides] (any order), newest first. Demo rides are left out. */
    fun build(rides: List<Ride>, ends: Map<Long, RideEnds>, fills: List<FillUp>, cuts: Set<String> = endsByHand, given: Map<String, String> = names): List<AutoTrip> {
        val sorted = rides.filter { it.endMs != null && it.origin != RideOrigin.DEMO }.sortedBy { it.startMs }
        val groups = ArrayList<MutableList<Ride>>()
        for (r in sorted) {
            val last = groups.lastOrNull()?.last()
            val gap = last?.let { r.startMs - (it.endMs ?: it.startMs) }
            // A ride on another bike starts a trip of its own, however soon after.
            if (last == null || gap!! >= STAY_MS || r.uuid in cuts || r.bikeId != last.bikeId) groups += mutableListOf(r) else groups.last() += r
        }
        val used = HashSet<FillUp>()
        return groups.map { rs ->
            val rideFills = rs.associate { r -> r.id to fills.filter { f -> f !in used && RideMath.duringRide(r, f) }.also { used += it } }
                .filterValues { it.isNotEmpty() }
            val stops = rs.zipWithNext { a, b ->
                val stop = TripStop(a, b, ends[a.id]?.to?.name ?: ends[b.id]?.from?.name, null)
                val fill = fills.firstOrNull { f -> f !in used && f.atMs in stop.fromMs..stop.toMs }?.also { used += it }
                TripStop(a, b, stop.place, fill)
            }
            AutoTrip(rs, ends, rideFills, stops, given[rs.first().uuid], rs.first().uuid in cuts)
        }.reversed()
    }

    /** The list's rows: runs of two or more short trips in the same month fold into one. [trips] newest first. */
    fun rows(trips: List<AutoTrip>): List<TripRow> {
        val out = ArrayList<TripRow>()
        var run = ArrayList<AutoTrip>()
        fun flush() {
            if (run.size >= 2) out += TripRow.Folded(run) else run.forEach { out += TripRow.One(it) }
            run = ArrayList()
        }
        for (t in trips) {
            val short = t.km < FOLD_KM && t.givenName == null
            if (!short || (run.isNotEmpty() && monthKey(run.last().startMs) != monthKey(t.startMs))) flush()
            if (short) run += t else out += TripRow.One(t)
        }
        flush()
        return out
    }

    /** What the trip is called: its given name, else where it went. [fallback] names a trip with no places. */
    fun title(t: AutoTrip, rideName: (Ride) -> String?, fallback: (Long) -> String): String {
        t.givenName?.let { return it }
        if (t.rides.size == 1) return rideName(t.rides.first()) ?: fallback(t.startMs)
        val a = t.from; val b = t.to
        return when {
            a?.name != null && b?.name != null && a.name != b.name -> "${a.name} → ${b.name}"
            a?.name != null && b?.name == a.name -> {
                // Out and back: named by the stop furthest from home.
                val far = t.stops.mapNotNull { s -> t.ends[s.before.id]?.to }.filter { it.name != null && it.name != a.name }
                    .maxByOrNull { Places.km(a.lat, a.lon, it.lat, it.lon) }
                if (far != null) "${a.name} to ${far.name} and back" else "Around ${a.name}"
            }
            a?.name != null -> "From ${a.name}"
            b?.name != null -> "To ${b.name}"
            else -> fallback(t.startMs)
        }
    }

    /** "2 rides · 1 h 30 min at Chalakudy", "3 rides · stops at Thrissur and Chalakudy · 1 fuel stop". */
    fun summary(t: AutoTrip, duration: (Long) -> String): String {
        val parts = ArrayList<String>()
        parts += if (t.rides.size == 1) "1 ride" else "${t.rides.size} rides"
        when (t.stops.size) {
            0 -> Unit
            1 -> t.stops[0].let { s -> parts += if (s.place != null) "${duration(s.seconds)} at ${s.place}" else "stopped ${duration(s.seconds)}" }
            else -> {
                val named = t.stops.mapNotNull { it.place }.distinct()
                parts += if (named.isEmpty()) "${t.stops.size} stops" else "stops at ${and(named)}"
            }
        }
        val fuel = t.fills.size
        if (fuel > 0) parts += if (fuel == 1) "1 fuel stop" else "$fuel fuel stops"
        return parts.joinToString(" · ")
    }

    /** "A", "A and B", "A, B and C". */
    fun and(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }

    private val endsCache = HashMap<String, RideEnds>()

    /** Each ride's ends, read from two samples per ride and kept for as long as the ride is unchanged. */
    suspend fun ends(context: Context, rides: List<Ride>): Map<Long, RideEnds> = withContext(Dispatchers.IO) {
        val dao = PitwallDb.get(context).rides()
        rides.filter { it.hasRoute && it.origin != RideOrigin.DEMO }.associate { r ->
            val key = "${r.id}:${r.endMs}:${r.samplesRev}"
            r.id to synchronized(endsCache) { endsCache[key] }.let { kept ->
                kept ?: run {
                    fun place(lat: Double?, lon: Double?) = if (lat == null || lon == null) null else Place(Places.nearest(context, lat, lon), lat, lon)
                    val a = dao.firstFix(r.id); val b = dao.lastFix(r.id)
                    RideEnds(place(a?.lat, a?.lon), place(b?.lat, b?.lon)).also { synchronized(endsCache) { endsCache[key] = it } }
                }
            }
        }
    }

    private fun monthKey(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }.let { it.get(Calendar.YEAR) * 12 + it.get(Calendar.MONTH) }
}
