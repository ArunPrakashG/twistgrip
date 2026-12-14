package com.arunprakashg.pitwall.rides

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Town names on the phone, from GeoNames (assets/places, built by tools/build-places.py): every place of
 * 1,000 people or more in India and of 15,000 or more elsewhere. Looked up here, so a ride's whereabouts
 * never leave the phone to get a name.
 */
object Places {
    /** Further than this from any town, a point has no name. */
    const val NEAR_KM = 10.0

    private class Table(val names: Array<String>, val lat: IntArray, val lon: IntArray)

    @Volatile private var table: Table? = null

    private fun table(context: Context): Table = table ?: synchronized(this) {
        table ?: load(context).also { table = it }
    }

    private fun load(context: Context): Table {
        val names = ArrayList<String>(40_000)
        val lat = ArrayList<Int>(40_000)
        val lon = ArrayList<Int>(40_000)
        context.assets.open("places/places.tsv").bufferedReader().useLines { lines ->
            for (line in lines) {
                val a = line.indexOf('\t'); val b = line.indexOf('\t', a + 1)
                if (a <= 0 || b <= a) continue
                names += line.substring(0, a)
                lat += line.substring(a + 1, b).toInt()
                lon += line.substring(b + 1).toInt()
            }
        }
        // The file is sorted by latitude, which the lookup's band search relies on.
        return Table(names.toTypedArray(), lat.toIntArray(), lon.toIntArray())
    }

    /** Distance in km, flat-earth: fine at the few kilometres that matter here. */
    fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = Math.toRadians(lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
        val y = Math.toRadians(lat2 - lat1)
        return 6371.0 * hypot(x, y)
    }

    /** The nearest town to a point, or null when none is within [NEAR_KM]. */
    fun nearest(context: Context, lat: Double, lon: Double): String? {
        val t = table(context)
        val band = (NEAR_KM / 111.0 * 1e5).toInt() + 1
        val target = (lat * 1e5).toInt()
        var lo = 0; var hi = t.lat.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (t.lat[mid] < target - band) lo = mid + 1 else hi = mid }
        var best: String? = null
        var bestKm = NEAR_KM
        var i = lo
        while (i < t.lat.size && t.lat[i] <= target + band) {
            val d = km(lat, lon, t.lat[i] / 1e5, t.lon[i] / 1e5)
            if (d <= bestKm) { bestKm = d; best = t.names[i] }
            i++
        }
        return best
    }
}

/**
 * Each ride's name from where it went: "Thrissur → Palakkad", "Thrissur to Palakkad and back", "Around Thrissur".
 * Worked out once per ride and kept, keyed to the ride's end and samples so a joined or re-read ride is named
 * again. A ride with no route keeps its time-of-day name.
 */
object RidePlaces {
    private const val PREFS = "ride_places"

    /** Ride id to (stamp, name). The name is empty when the ride has nowhere to name it by. */
    private val names = mutableStateMapOf<Long, Pair<String, String>>()
    @Volatile private var loaded = false
    private val lock = Mutex()

    private fun stamp(r: Ride) = "${r.endMs}:${r.samplesRev}"

    /** Reads the kept names. Cheap, and safe to call again. */
    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            for ((k, v) in p.all) {
                val id = k.toLongOrNull() ?: continue
                val s = v as? String ?: continue
                names[id] = s.substringBefore('=') to s.substringAfter('=', "")
            }
            loaded = true
        }
    }

    /** The ride's place name, or null when it has none yet or never will. */
    fun title(r: Ride): String? = names[r.id]?.takeIf { it.first == stamp(r) }?.second?.takeIf { it.isNotEmpty() }

    /** Names every finished ride that needs it, reading the route only of those. */
    suspend fun fill(context: Context, rides: List<Ride>? = null) = withContext(Dispatchers.IO) {
        load(context)
        lock.withLock {
            val all = rides ?: PitwallDb.get(context).rides().allFinished()
            val todo = all.filter { it.endMs != null && it.origin != RideOrigin.DEMO && names[it.id]?.first != stamp(it) }
            if (todo.isEmpty()) return@withLock
            val dao = PitwallDb.get(context).rides()
            val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            for (r in todo) {
                val name = if (!r.hasRoute) "" else runCatching {
                    name(context, dao.samples(r.id).mapNotNull { s -> s.lat?.let { la -> s.lon?.let { lo -> la to lo } } }.filter { it.first != 0.0 || it.second != 0.0 })
                }.getOrNull().orEmpty()
                names[r.id] = stamp(r) to name
                edit.putString(r.id.toString(), "${stamp(r)}=$name")
            }
            edit.apply()
        }
    }

    /** Names one ride now, for the moment it is saved. */
    suspend fun fillOne(context: Context, id: Long) {
        val r = PitwallDb.get(context).rides().get(id) ?: return
        fill(context, listOf(r))
    }

    /** Forgets every name, for a fresh start. */
    fun clear(context: Context) {
        names.clear()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** The name for a route given as (lat, lon) points in order. */
    internal fun name(context: Context, points: List<Pair<Double, Double>>): String? {
        if (points.isEmpty()) return null
        val first = points.first(); val last = points.last()
        val start = Places.nearest(context, first.first, first.second)
        val end = Places.nearest(context, last.first, last.second)
        return when {
            start != null && end != null && start != end -> "$start → $end"
            start != null && end == start -> {
                // Out and back: named by the furthest it got.
                val far = points.maxBy { Places.km(first.first, first.second, it.first, it.second) }
                val turn = Places.nearest(context, far.first, far.second)
                if (turn != null && turn != start) "$start to $turn and back" else "Around $start"
            }
            start != null -> "From $start"
            end != null -> "To $end"
            else -> null
        }
    }
}
