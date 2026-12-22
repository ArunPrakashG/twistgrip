package com.arunprakashg.pitwall.rides

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

/** Where a ride set off and where it ended. */
data class RouteEnds(val fromLat: Double, val fromLon: Double, val toLat: Double, val toLon: Double) {
    /** How far apart two rides are, in km, by whichever end is further off. */
    fun apart(o: RouteEnds): Double =
        maxOf(Places.km(fromLat, fromLon, o.fromLat, o.fromLon), Places.km(toLat, toLon, o.toLat, o.toLon))

    /** Ends where it began: a loop, which says nothing about how long getting somewhere takes. */
    val loop: Boolean get() = Places.km(fromLat, fromLon, toLat, toLon) < 2 * RegularRoutes.NEAR_KM
}

/** A route the rider named or left out. [label] is what it was called when they did, for the list in Settings. */
data class SavedRoute(val id: String, val ends: RouteEnds, val name: String?, val label: String, val out: Boolean, val atMs: Long)

/** What most rides come to: the middle one, and the band the ones around it fall in. */
class Usual(val middle: Double, val low: Double, val high: Double) {
    companion object {
        /** The share of rides dropped at each end, so one flat tyre doesn't stretch the band. At least one goes. */
        private const val DROP = 0.15
        /** The band is never narrower than this each side of the middle: three rides alike don't make the fourth unusual. */
        private const val SLACK = 0.10

        fun of(values: List<Double>): Usual? {
            if (values.size < RegularRoutes.MIN_RIDES) return null
            val v = values.sorted()
            val drop = maxOf(1, (v.size * DROP).roundToInt())
            val mid = middle(v)
            return Usual(mid, minOf(v[drop], mid * (1 - SLACK)), maxOf(v[v.lastIndex - drop], mid * (1 + SLACK)))
        }

        fun middle(values: List<Double>): Double {
            val v = values.sorted()
            return if (v.size % 2 == 1) v[v.size / 2] else (v[v.size / 2 - 1] + v[v.size / 2]) / 2
        }
    }
}

/** Rides between the same two places in the same direction, newest first: [RegularRoutes.MIN_RIDES] or more. */
class RegularRoute(val rides: List<Ride>, val ends: RouteEnds, val saved: SavedRoute?) {
    val latest: Ride get() = rides.first()
    /** Seconds of riding. Breaks with the key off are not in it, as on the ride's own page. */
    val time: Usual = Usual.of(rides.map { it.durationS.toDouble() })!!
    val km: Double = Usual.middle(rides.map { it.distanceKm })

    /** The name the rider gave it, else what the logbook calls its rides. */
    val title: String get() = saved?.name ?: placeTitle()

    private fun placeTitle(): String {
        val place = rides.mapNotNull(RidePlaces::title).mostCommon()
        val part = rides.map { dayPart(it.startMs) }.mostCommon()!!
        return when {
            place == null -> "$part route"
            // There and back within one town are two routes: the time of day tells them apart.
            place.startsWith("Around ") -> "${part}s around ${place.removePrefix("Around ")}"
            else -> place
        }
    }

    /** Which time this was on the route, counting from the first ride logged on it. */
    fun timeNumber(r: Ride): Int = rides.count { it.startMs <= r.startMs }

    private companion object {
        fun List<String>.mostCommon(): String? = groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

        fun dayPart(ms: Long) = when (Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..20 -> "Evening"; else -> "Night"
        }
    }
}

/**
 * The routes ridden again and again, found on the phone from where each ride set off and ended. Only a ride with a
 * GPS route can be placed. It compares how long they take and never ranks them: a fastest time has no place here.
 */
object RegularRoutes {
    /** Rides on one route set off within this of each other, and end within it too. */
    const val NEAR_KM = 0.3
    const val MIN_RIDES = 3
    const val NAME_MAX = 40

    /** Worked out from the rides, so it stays out of Android's backup. */
    private const val ENDS = "route_ends"
    /** What the rider said about a route. In the backup. */
    private const val SAVED = "regular_routes"
    private const val LIST = "routes"
    private const val CHUNK = 25

    /** Ride id to (stamp, ends). The ends are null when the ride has no route to go by. */
    var ends by mutableStateOf<Map<Long, Pair<String, RouteEnds?>>>(emptyMap()); private set
    var saved by mutableStateOf<List<SavedRoute>>(emptyList()); private set
    @Volatile private var loaded = false
    private val lock = Mutex()

    private fun stamp(r: Ride) = "${r.endMs}:${r.samplesRev}"

    private fun endsOf(r: Ride): RouteEnds? = ends[r.id]?.takeIf { it.first == stamp(r) }?.second

    /** Reads what is kept. Cheap, and safe to call again. */
    fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            ends = context.getSharedPreferences(ENDS, Context.MODE_PRIVATE).all.mapNotNull { (k, v) ->
                val id = k.toLongOrNull() ?: return@mapNotNull null
                val s = v as? String ?: return@mapNotNull null
                id to (s.substringBefore('=') to parseEnds(s.substringAfter('=', "")))
            }.toMap()
            saved = runCatching {
                val a = JSONArray(context.getSharedPreferences(SAVED, Context.MODE_PRIVATE).getString(LIST, "[]"))
                (0 until a.length()).mapNotNull { i ->
                    val o = a.getJSONObject(i)
                    val e = parseEnds(o.getString("ends")) ?: return@mapNotNull null
                    SavedRoute(o.getString("id"), e, o.optString("name").ifEmpty { null }, o.getString("label"), o.optBoolean("out"), o.optLong("at"))
                }
            }.getOrDefault(emptyList())
            loaded = true
        }
    }

    private fun parseEnds(s: String): RouteEnds? =
        s.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 4 }?.let { RouteEnds(it[0], it[1], it[2], it[3]) }

    private fun write(e: RouteEnds) = "%.5f,%.5f,%.5f,%.5f".format(Locale.US, e.fromLat, e.fromLon, e.toLat, e.toLon)

    /** Finds the ends of every ride that needs it, newest first, and drops those of rides that are gone. [all] must be every finished ride. */
    suspend fun fill(context: Context, all: List<Ride>? = null) = withContext(Dispatchers.IO) {
        load(context)
        lock.withLock {
            val dao = PitwallDb.get(context).rides()
            val rides = (all ?: dao.allFinished()).filter { it.endMs != null && it.origin != RideOrigin.DEMO }
            val ids = rides.mapTo(HashSet()) { it.id }
            val edit = context.getSharedPreferences(ENDS, Context.MODE_PRIVATE).edit()
            val gone = ends.keys - ids
            if (gone.isNotEmpty()) { gone.forEach { edit.remove(it.toString()) }; ends = ends - gone; edit.apply() }
            rides.filter { ends[it.id]?.first != stamp(it) }.sortedByDescending { it.startMs }.chunked(CHUNK).forEach { some ->
                val found = some.associate { r ->
                    val a = if (r.hasRoute) dao.firstFix(r.id) else null
                    val b = if (a != null) dao.lastFix(r.id) else null
                    val e = if (a?.lat != null && a.lon != null && b?.lat != null && b.lon != null) RouteEnds(a.lat!!, a.lon!!, b.lat!!, b.lon!!) else null
                    edit.putString(r.id.toString(), "${stamp(r)}=${e?.let(::write).orEmpty()}")
                    r.id to (stamp(r) to e)
                }
                ends = ends + found
                edit.apply()
            }
        }
    }

    /** The saved route a ride with these [e] is on: the nearest within reach. */
    private fun savedFor(e: RouteEnds, among: List<SavedRoute>): SavedRoute? =
        among.minByOrNull { it.ends.apart(e) }?.takeIf { it.ends.apart(e) <= NEAR_KM }

    /** The name the rider gave the route this ride is on, or null. */
    fun title(r: Ride): String? {
        if (saved.isEmpty()) return null
        return endsOf(r)?.let { savedFor(it, saved) }?.takeIf { !it.out }?.name
    }

    /** The regular routes in [rides], the most ridden first. Ones left out are not in it. */
    fun build(rides: List<Ride>, saved: List<SavedRoute> = this.saved): List<RegularRoute> {
        val placed = rides.mapNotNull { r -> endsOf(r)?.takeIf { !it.loop }?.let { r to it } }.sortedByDescending { it.first.startMs }
        val (known, free) = placed.map { it to savedFor(it.second, saved) }.partition { it.second != null }
        val out = known.groupBy({ it.second!! }, { it.first.first })
            .filter { (s, list) -> !s.out && list.size >= MIN_RIDES }.mapTo(ArrayList()) { (s, list) -> RegularRoute(list, s.ends, s) }

        // A first pass gathers rides around whichever came first; the middle of each gathering then takes the ones near it.
        val around = ArrayList<MutableList<Pair<Ride, RouteEnds>>>()
        for ((p, _) in free) (around.firstOrNull { it.first().second.apart(p.second) <= NEAR_KM } ?: ArrayList<Pair<Ride, RouteEnds>>().also { around += it }) += p
        val left = free.mapTo(LinkedHashSet()) { it.first }
        for (g in around.filter { it.size > 1 }.sortedByDescending { it.size }) {
            val still = g.filter { it in left }
            if (still.size < 2) continue
            val mid = RouteEnds(
                Usual.middle(still.map { it.second.fromLat }), Usual.middle(still.map { it.second.fromLon }),
                Usual.middle(still.map { it.second.toLat }), Usual.middle(still.map { it.second.toLon }),
            )
            val near = left.filter { it.second.apart(mid) <= NEAR_KM }
            if (near.size < MIN_RIDES) continue
            left -= near.toSet()
            out += RegularRoute(near.map { it.first }, mid, null)
        }
        return out.sortedWith(compareByDescending<RegularRoute> { it.rides.size }.thenByDescending { it.latest.startMs })
    }

    /** Names a route; a blank name goes back to the one from its places. */
    fun rename(context: Context, route: RegularRoute, name: String) {
        val given = name.trim().take(NAME_MAX).ifEmpty { null }
        put(context, route, given, out = false)
    }

    /** Takes a route out of the logbook's list and off its rides' pages. Its rides stay. */
    fun leaveOut(context: Context, route: RegularRoute) = put(context, route, route.saved?.name, out = true)

    private fun put(context: Context, route: RegularRoute, name: String?, out: Boolean) {
        load(context)
        val others = saved.filter { it.id != route.saved?.id }
        keep(context, if (name == null && !out) others else {
            others + SavedRoute(route.saved?.id ?: UUID.randomUUID().toString(), route.ends, name, name ?: route.title, out, System.currentTimeMillis())
        })
    }

    fun bringBack(context: Context, route: SavedRoute) {
        load(context)
        keep(context, saved.mapNotNull { if (it.id != route.id) it else if (it.name == null) null else it.copy(out = false) })
    }

    private fun keep(context: Context, list: List<SavedRoute>) {
        saved = list
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("ends", write(it.ends)).put("name", it.name.orEmpty()).put("label", it.label).put("out", it.out).put("at", it.atMs)) }
        context.getSharedPreferences(SAVED, Context.MODE_PRIVATE).edit().putString(LIST, a.toString()).apply()
    }

    /** Forgets every place it knows, the named ones too: for when the ride history is deleted. */
    fun clear(context: Context) {
        ends = emptyMap(); saved = emptyList()
        listOf(ENDS, SAVED).forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
    }

    /**
     * Seconds a ride stood still with the engine on between first moving and last moving, so warming up at home isn't
     * traffic. Null when the bike gave no engine speed.
     */
    fun standingS(samples: List<Sample>): Long? {
        val from = samples.indexOfFirst { (it.speedKmh ?: 0) > 0 }
        val to = samples.indexOfLast { (it.speedKmh ?: 0) > 0 }
        if (from < 0 || samples.none { it.rpm != null }) return null
        return (from until to).sumOf { i -> samples[i].let { if (it.speedKmh == 0 && (it.rpm ?: 0) > 0) RideMath.heldMs(it, samples[i + 1]) else 0L } } / 1000
    }
}
