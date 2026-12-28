package com.arunprakashg.pitwall.rides

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import com.arunprakashg.pitwall.data.Units
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Town names on the phone, from GeoNames (assets/places, built by tools/build-places.py): every place of
 * 1,000 people or more in India and of 15,000 or more elsewhere. Looked up here, so a ride's whereabouts
 * never leave the phone to get a name.
 */
object Places {
    /** Further than this from any town, a point isn't called by its name. */
    const val NEAR_KM = 10.0
    /** Up to here it's still told by its distance from one: "25 km north of Thrissur". */
    private const val FAR_KM = 60.0
    private val WAYS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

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

    /** What a point can be called: the town it's at, or how far it is from the nearest one. */
    fun at(context: Context, lat: Double, lon: Double): Place {
        nearest(context, lat, lon, NEAR_KM)?.let { (town, _) -> return Place(town.name, lat, lon) }
        val (town, km) = nearest(context, lat, lon, FAR_KM) ?: return Place(null, lat, lon)
        val angle = Math.toDegrees(atan2((lon - town.lon) * cos(Math.toRadians(lat)), lat - town.lat))
        val way = WAYS[((angle + 360 + 22.5) / 45).toInt() % 8]
        return Place(null, lat, lon, "${Units.distText(km.roundToInt(), " ")} $way of ${town.name}", town.name)
    }

    private class Town(val name: String, val lat: Double, val lon: Double)

    /** The nearest town to a point and how far it is, or null when none is within [within] km. */
    private fun nearest(context: Context, lat: Double, lon: Double, within: Double): Pair<Town, Double>? {
        val t = table(context)
        val band = (within / 111.0 * 1e5).toInt() + 1
        val target = (lat * 1e5).toInt()
        var lo = 0; var hi = t.lat.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (t.lat[mid] < target - band) lo = mid + 1 else hi = mid }
        var best = -1
        var bestKm = within
        var i = lo
        while (i < t.lat.size && t.lat[i] <= target + band) {
            val d = km(lat, lon, t.lat[i] / 1e5, t.lon[i] / 1e5)
            if (d <= bestKm) { bestKm = d; best = i }
            i++
        }
        return if (best < 0) null else Town(t.names[best], t.lat[best] / 1e5, t.lon[best] / 1e5) to bestKm
    }
}

/**
 * Somewhere a ride started, stopped or turned. [name] is the town it's at. Too far from one for that, [off] says how
 * far and which way: "25 km north of Thrissur", where Thrissur is [offTown].
 */
class Place(val name: String?, val lat: Double, val lon: Double, val off: String? = null, val offTown: String? = null) {
    val label: String? get() = name ?: off

    companion object {
        /**
         * "Thrissur → Palakkad", "Thrissur to Palakkad and back", "25 km north of Thrissur and back", "Around Thrissur".
         * [turn] is the furthest it got from [from]. Null when there's nothing to name it by.
         */
        fun between(from: Place?, to: Place?, turn: Place?): String? {
            val a = from?.label; val b = to?.label
            val back = from != null && to != null && if (from.name != null) from.name == to.name else a != null && to.name == null && km(from, to) < Places.NEAR_KM
            return when {
                back -> {
                    val out = turn?.takeIf { if (it.name != null) it.name != from!!.name else it.off != null && km(from!!, it) >= Places.NEAR_KM }
                    when {
                        out == null -> if (from!!.name != null) "Around $a" else a
                        out.name == null && out.offTown == from!!.name -> "${out.off} and back"
                        else -> "$a to ${out.label} and back"
                    }
                }
                a != null && b != null -> "$a → $b"
                a != null -> "From $a"
                b != null -> "To $b"
                else -> null
            }
        }

        private fun km(a: Place, b: Place) = Places.km(a.lat, a.lon, b.lat, b.lon)
    }
}

/**
 * Each ride's name from where it went: "Thrissur → Palakkad", "Thrissur to Palakkad and back", "Around Thrissur".
 * Worked out once per ride and kept, keyed to the ride's end and samples so a joined or re-read ride is named
 * again. A ride with no route keeps its time-of-day name.
 */
object RidePlaces {
    private const val PREFS = "ride_places"
    private const val RULES = "rules"
    /** Names an older version may have given to a ride that went far from any town. */
    private val OLD = Regex("^(Around|From|To) ")
    private val DISTANCE = Regex("\\d (km|mi) \\S+ of ")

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
            // Names from before far-off places had one are worked out again, once.
            val same = p.getInt(RULES, 1) == 2
            for ((k, v) in p.all) {
                val id = k.toLongOrNull() ?: continue
                val s = v as? String ?: continue
                val name = s.substringAfter('=', "")
                if (!same && (name.isEmpty() || OLD.containsMatchIn(name))) continue
                names[id] = s.substringBefore('=') to name
            }
            if (!same) p.edit().putInt(RULES, 2).apply()
            loaded = true
        }
    }

    /** Forgets the names that say a distance, after a change between km and miles. The next [fill] words them again. */
    fun unitsChanged(context: Context) {
        load(context)
        val off = names.filterValues { DISTANCE.containsMatchIn(it.second) }.keys.toList()
        if (off.isEmpty()) return
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (id in off) { names.remove(id); edit.remove(id.toString()) }
        edit.apply()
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
        loaded = false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** The name for a route given as (lat, lon) points in order. */
    internal fun name(context: Context, points: List<Pair<Double, Double>>): String? {
        if (points.isEmpty()) return null
        val first = points.first(); val last = points.last()
        val far = points.maxBy { Places.km(first.first, first.second, it.first, it.second) }
        return Place.between(Places.at(context, first.first, first.second), Places.at(context, last.first, last.second), Places.at(context, far.first, far.second))
    }
}
