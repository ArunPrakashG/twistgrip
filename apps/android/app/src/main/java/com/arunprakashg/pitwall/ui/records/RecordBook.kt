package com.arunprakashg.pitwall.ui.records

import android.content.Context
import com.arunprakashg.pitwall.analytics.Eco
import com.arunprakashg.pitwall.analytics.EfficiencyScore
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import kotlinx.coroutines.flow.MutableSharedFlow
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** The records a rider can set, in the order the logbook shows them. */
enum class Kind(val key: String, val label: String) {
    TopSpeed("top-speed", "Top speed"),
    Longest("longest", "Longest ride"),
    Day("day", "Most in a day"),
    Smoothest("smoothest", "Smoothest ride"),
    Month("month", "Biggest month"),
    Streak("streak", "Riding streak");

    companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
}

/**
 * One entry a record is kept over: a ride, a day, a month or a run of days.
 * [rideId] is set when the entry is a single ride; [fromMs]..[toMs] are the first and last ride's start.
 */
class Entry(val value: Double, val fromMs: Long, val toMs: Long, val rideId: Long?, val rides: Int)

/** A record: every entry that beat all before it, oldest first, and the best entry it didn't come from. */
class Record(val kind: Kind, val climb: List<Entry>, val nextBest: Entry?) {
    val best get() = climb.last()
    val previous get() = climb.getOrNull(climb.size - 2)
}

/** Everything the records screens show, worked out from the logbook in one pass. */
class Book(
    val records: Map<Kind, Record>,
    /** Best 0–60 km/h from the launch timer, 0 when not run. */
    val launchMs: Long,
    /** The run of riding days that reaches today or yesterday, 0 if it has lapsed. */
    val streakNow: Int,
    /** The median distance of a day with riding. */
    val usualDayKm: Double?,
    val thisMonthKm: Double,
    /** Rides that hold a record of their own, beaten at least once. */
    val holders: Set<Long>,
    /** Whether any ride counts at all: demo rides don't. */
    val anyRides: Boolean,
    /** Each counted ride's distance and time, for the lines under a record. */
    val rideKm: Map<Long, Double>,
    val rideSeconds: Map<Long, Long>,
) {
    val set get() = records.size + if (launchMs > 0) 1 else 0
    companion object { const val TOTAL = 7 }
}

/** A record a ride just set, for the new-record screen and notification. */
class NewRecord(val kind: Kind, val value: Double, val old: Entry, val nth: Int)

object RecordBook {
    /** A ride shorter than this is too short to judge for smoothness. */
    const val SMOOTH_MIN_KM = 5.0

    private val zone: ZoneId get() = ZoneId.systemDefault()
    fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun month(ms: Long): YearMonth = YearMonth.from(day(ms))

    /** Rides that count: finished, and not the demo bike. Imported rides count; they were real. */
    fun counted(rides: List<Ride>): List<Ride> = rides.filter { it.origin != RideOrigin.DEMO && it.endMs != null }.sortedBy { it.startMs }

    /** Each entry that beat everything before it. A tie doesn't break a record. */
    private fun climb(entries: List<Entry>): List<Entry> {
        var best = 0.0
        return entries.filter { e -> (e.value > best).also { if (it) best = e.value } }
    }

    private fun record(kind: Kind, entries: List<Entry>): Record? {
        val climb = climb(entries).takeIf { it.isNotEmpty() } ?: return null
        val holder = climb.last()
        return Record(kind, climb, entries.filter { it !== holder }.maxByOrNull { it.value })
    }

    private fun ride(r: Ride, v: Double) = Entry(v, r.startMs, r.startMs, r.id, 1)
    private fun group(v: Double, rs: List<Ride>) = Entry(v, rs.first().startMs, rs.last().startMs, rs.singleOrNull()?.id, rs.size)

    /** Runs of consecutive riding days, oldest first. */
    private fun runs(rides: List<Ride>): List<List<Ride>> {
        val out = ArrayList<MutableList<Ride>>()
        var last: LocalDate? = null
        for (r in rides) {
            val d = day(r.startMs)
            when {
                last == d -> out.last().add(r)
                last != null && last.plusDays(1) == d -> out.last().add(r)
                else -> out.add(mutableListOf(r))
            }
            last = d
        }
        return out
    }

    private fun days(rs: List<Ride>) = rs.map { day(it.startMs) }.distinct().size

    /** Every entry each record is kept over, oldest first. */
    private fun entries(rides: List<Ride>, scores: Map<Long, Int>): Map<Kind, List<Entry>> = mapOf(
        Kind.TopSpeed to rides.filter { it.maxSpeedKmh > 0 }.map { ride(it, it.maxSpeedKmh.toDouble()) },
        Kind.Longest to rides.filter { it.distanceKm > 0 }.map { ride(it, it.distanceKm) },
        Kind.Day to rides.groupBy { day(it.startMs) }.values.map { rs -> group(rs.sumOf { it.distanceKm }, rs) },
        Kind.Smoothest to rides.filter { it.distanceKm >= SMOOTH_MIN_KM }.mapNotNull { r -> scores[r.id]?.let { ride(r, it.toDouble()) } },
        Kind.Month to rides.groupBy { month(it.startMs) }.values.map { rs -> group(rs.sumOf { it.distanceKm }, rs) },
        Kind.Streak to runs(rides).map { rs -> group(days(rs).toDouble(), rs) },
    )

    /** The book for [all] rides; [scores] holds each ride's rider score where known. */
    fun build(all: List<Ride>, scores: Map<Long, Int>, launchMs: Long, now: Long = System.currentTimeMillis()): Book {
        val rides = counted(all)
        val out = LinkedHashMap<Kind, Record>()
        for ((k, es) in entries(rides, scores)) record(k, es)?.let { out[k] = it }
        val today = day(now)
        val streakNow = runs(rides).lastOrNull()?.takeIf { day(it.last().startMs) >= today.minusDays(1) }?.let(::days) ?: 0
        val dayKm = rides.groupBy { day(it.startMs) }.values.map { rs -> rs.sumOf { it.distanceKm } }.sorted()
        val usual = if (dayKm.isEmpty()) null else if (dayKm.size % 2 == 1) dayKm[dayKm.size / 2] else (dayKm[dayKm.size / 2 - 1] + dayKm[dayKm.size / 2]) / 2
        val thisMonth = month(now)
        // A record only reads as one once it has beaten an earlier best: a first ride holds them all by default.
        val holders = listOf(Kind.TopSpeed, Kind.Longest, Kind.Smoothest).mapNotNullTo(HashSet()) { k -> out[k]?.takeIf { it.climb.size > 1 }?.best?.rideId }
        return Book(out, launchMs, streakNow, usual, rides.filter { month(it.startMs) == thisMonth }.sumOf { it.distanceKm }, holders, rides.isNotEmpty(),
            rides.associate { it.id to it.distanceKm }, rides.associate { it.id to it.durationS })
    }

    /** Which of the records [ride] holds, best first, for the order the new-record screen picks from. */
    private val CEREMONY = listOf(Kind.Longest, Kind.TopSpeed, Kind.Day, Kind.Month, Kind.Streak, Kind.Smoothest)

    /**
     * The record [rideId] set, if it set one: the best of the same bike's rides before it, which it took past.
     * A first ride sets nothing (there was no record to beat), nor does a demo ride.
     * A day, month or streak is measured against the best other one, and only the ride that takes it
     * past that sets the record, not every ride after.
     */
    fun setBy(all: List<Ride>, rideId: Long, scores: Map<Long, Int>): NewRecord? {
        val ride = all.firstOrNull { it.id == rideId }?.takeIf { it.origin != RideOrigin.DEMO && it.endMs != null } ?: return null
        val earlier = counted(all.filter { it.id != rideId && it.startMs < ride.startMs && (it.bikeId == null || it.bikeId == ride.bikeId) })
        val before = entries(earlier, scores)
        val after = entries(earlier + ride, scores)
        for (k in CEREMONY) {
            val es = after.getValue(k)
            val mine = es.lastOrNull { ride.startMs in it.fromMs..it.toMs } ?: continue
            val old = es.filter { it !== mine }.maxByOrNull { it.value } ?: continue
            if (mine.value <= old.value) continue
            // The same day, month or streak without this ride. Already past the old best: an earlier ride set it.
            val without = before.getValue(k).firstOrNull { it.fromMs == mine.fromMs }
            if (without != null && without.value > old.value) continue
            return NewRecord(k, mine.value, old, climb(es).size)
        }
        return null
    }
}

/** Each ride's rider score, kept so the logbook doesn't read every ride's samples each time it opens. */
object RideScores {
    private const val PREFS = "ride_scores"

    /** The economy speed the ride's own page and Insights judge by: the one found on the bike it was ridden on. */
    private fun sweetOf(context: Context): (Ride) -> Int {
        val settings = Settings(context)
        val byBike = HashMap<Long?, Int>()
        return { r -> byBike.getOrPut(r.bikeId) { settings.sweetKmh(r.bikeId).takeIf { it > 0 } ?: Eco.DEFAULT_SWEET_KMH } }
    }

    /** Changes when the ride does (merged, trimmed or its samples arrive), and when the sums or the economy speed do. */
    private fun stamp(r: Ride, sweet: Int) = "${EfficiencyScore.FORMULA}:${RiderMetrics.VERSION}:$sweet:${r.endMs}:${r.samplesRev}:${r.distanceKm}"

    fun cached(context: Context, rides: List<Ride>): Map<Long, Int> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val sweetOf = sweetOf(context)
        return rides.mapNotNull { r ->
            val v = p.getString(r.id.toString(), null) ?: return@mapNotNull null
            if (v.substringBeforeLast('=') != stamp(r, sweetOf(r))) return@mapNotNull null
            v.substringAfterLast('=').toIntOrNull()?.takeIf { it >= 0 }?.let { r.id to it }
        }.toMap()
    }

    /** As the ride's own page works it out: hard stops over the kilometres they could be seen in. */
    private fun scoreOf(samples: List<Sample>, km: Double, sweet: Int) = RiderMetrics.of(samples, km - RideMath.unheard(samples).sumOf { it.km }, sweet).overall

    /** Scores every ride long enough to judge, reading samples only for rides not scored before. */
    suspend fun all(context: Context, rides: List<Ride>): Map<Long, Int> {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val dao = PitwallDb.get(context).rides()
        val sweetOf = sweetOf(context)
        val out = HashMap<Long, Int>()
        val edit = p.edit()
        for (r in RecordBook.counted(rides)) {
            if (r.distanceKm < RecordBook.SMOOTH_MIN_KM) continue
            val v = p.getString(r.id.toString(), null)
            val sweet = sweetOf(r)
            val score = if (v != null && v.substringBeforeLast('=') == stamp(r, sweet)) v.substringAfterLast('=').toIntOrNull() ?: -1
            else (scoreOf(dao.samples(r.id), r.distanceKm, sweet) ?: -1).also { edit.putString(r.id.toString(), "${stamp(r, sweet)}=$it") }
            if (score >= 0) out[r.id] = score
        }
        edit.apply()
        return out
    }
}

/** Opens the new-record screen when a ride sets a record while the app is on screen. */
object RecordMoments {
    val open = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    /** True while the app is on screen to show it, false when a notification should say it instead. */
    val watched get() = open.subscriptionCount.value > 0

    private const val PREFS = "record_moments"

    /** The record [rideId] set, once: a ride that stops for tea and carries on isn't celebrated twice. */
    suspend fun firstTime(context: Context, rideId: Long): NewRecord? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (p.getBoolean(rideId.toString(), false)) return null
        val dao = PitwallDb.get(context).rides()
        if (dao.get(rideId)?.origin != RideOrigin.BIKE) return null
        val all = dao.allFinished()
        val scores = RideScores.all(context, all)
        val rec = RecordBook.setBy(all, rideId, scores) ?: return null
        p.edit().putBoolean(rideId.toString(), true).apply()
        return rec
    }
}
