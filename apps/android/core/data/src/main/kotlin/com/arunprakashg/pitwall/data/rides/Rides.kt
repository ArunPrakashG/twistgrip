package com.arunprakashg.pitwall.data.rides

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseDao
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.GarageDao
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.live.LiveDao
import com.arunprakashg.pitwall.data.live.LiveSession
import com.arunprakashg.pitwall.data.live.LiveTrailPoint
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.bikes.BikeDao
import com.arunprakashg.pitwall.data.sync.Migration5To6
import com.arunprakashg.pitwall.data.sync.SyncDao
import com.arunprakashg.pitwall.data.sync.SyncTombstone
import com.arunprakashg.pitwall.data.sync.SyncTriggers
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Where a ride came from. Demo rides use invented data and are marked as such everywhere. */
object RideOrigin {
    const val BIKE = "bike"
    const val DEMO = "demo"
    const val IMPORT = "import"   // CSV rides from the app before Pitwall
}

/** One ride. [endMs] stays null while it is being recorded; the logbook only shows finished rides. */
@Entity(tableName = "ride", indices = [Index("uuid", unique = true)])
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val origin: String,
    val startMs: Long,
    val endMs: Long? = null,
    val durationS: Long = 0,
    val distanceKm: Double = 0.0,
    val maxSpeedKmh: Int = 0,
    val avgSpeedKmh: Int = 0,      // while moving, from the speedometer; beside a time show RideMath.averageKmh
    val maxRpm: Int = 0,
    val brakeCount: Int = 0,
    val fuelUsedPct: Int? = null,
    val hasRoute: Boolean = false,
    val framesFile: String? = null, // name inside filesDir/rides, null for imported rides
    /** Gear changes up by one while moving, counted as the frames arrived. */
    @ColumnInfo(defaultValue = "0") val upshifts: Int = 0,
    /** Of those, the ones made with the throttle held open: no clutch, as a quickshifter does it. An estimate. */
    @ColumnInfo(defaultValue = "0") val clutchlessUpshifts: Int = 0,
    /** Stable across phones and reinstalls, unlike [id]. */
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    /** Bumped by a database trigger whenever the ride's figures change; see SyncTriggers. */
    @ColumnInfo(defaultValue = "1") val rev: Long = 1,
    /** The [rev] the backup holds; behind [rev] means it needs uploading. */
    @ColumnInfo(defaultValue = "0") val syncedRev: Long = 0,
    /** Which revision of the samples this phone has, and which one a restore still has to download. */
    @ColumnInfo(defaultValue = "0") val samplesRev: Long = 0,
    @ColumnInfo(defaultValue = "0") val samplesWanted: Long = 0,
    /** The bike model it was ridden on; null for rides from before this was kept. */
    val modelId: String? = null,
    /** Which of the rider's bikes ([com.arunprakashg.pitwall.data.bikes.Bike]); null for demo rides. */
    val bikeId: Long? = null,
)

/** One reading of a ride, taken a little over a second after the last. Unknown values are null; position is null without a GPS fix. */
@Entity(
    tableName = "sample",
    primaryKeys = ["rideId", "tMs"],
    foreignKeys = [ForeignKey(entity = Ride::class, parentColumns = ["id"], childColumns = ["rideId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("rideId")],
)
data class Sample(
    val rideId: Long,
    val tMs: Long,
    val speedKmh: Int?,
    val rpm: Int?,
    val throttlePct: Int?,
    val gear: Int?,
    val brake: Boolean?,
    val fuelPct: Int?,
    val odoKm: Double?,
    val lat: Double? = null,
    val lon: Double? = null,
    val altM: Double? = null,
    /** Battery, whole volts as the cluster sends them. */
    val batteryV: Int? = null,
    /** The cluster's raw engine temperature byte; its offset is unconfirmed, so it is kept raw. */
    val engineTempRaw: Int? = null,
)

/** What the odometer read at the start and end of one ride, and whose bike it was. */
data class RideOdo(val bikeId: Long?, val startMs: Long, val endMs: Long, val firstKm: Double, val lastKm: Double)

/** One GPS fix of a ride, without the rest of its reading. */
data class Fix(val lat: Double, val lon: Double)

@Dao
interface RideDao {
    /** Where the ride went, in order. */
    @Query("SELECT lat, lon FROM sample WHERE rideId = :id AND lat IS NOT NULL AND lon IS NOT NULL AND (lat != 0 OR lon != 0) ORDER BY tMs")
    suspend fun line(id: Long): List<Fix>

    /** When the bike was moving at [kmh] or more, in order. */
    @Query("SELECT tMs FROM sample WHERE rideId = :id AND speedKmh >= :kmh ORDER BY tMs")
    suspend fun movingAt(id: Long, kmh: Int): List<Long>

    /** The odometer over every real ride, oldest first. It reads the whole sample table, so only for a page that asks for it. */
    @Query(
        "SELECT r.bikeId AS bikeId, r.startMs AS startMs, r.endMs AS endMs, MIN(s.odoKm) AS firstKm, MAX(s.odoKm) AS lastKm " +
            "FROM ride r JOIN sample s ON s.rideId = r.id WHERE s.odoKm IS NOT NULL AND r.endMs IS NOT NULL AND r.origin != 'demo' " +
            "GROUP BY r.id ORDER BY r.startMs",
    )
    suspend fun odometers(): List<RideOdo>

    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL ORDER BY startMs DESC")
    fun finished(): Flow<List<Ride>>

    @Query("SELECT * FROM ride WHERE id = :id")
    fun observe(id: Long): Flow<Ride?>

    @Query("SELECT * FROM ride WHERE id = :id")
    suspend fun get(id: Long): Ride?

    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL ORDER BY startMs DESC LIMIT 1")
    suspend fun lastFinished(): Ride?

    /** The latest ride of [bike] that isn't the demo's; one with no bike counts for every bike. */
    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL AND origin != 'demo' AND (bikeId IS NULL OR bikeId = :bike) ORDER BY startMs DESC LIMIT 1")
    suspend fun lastOwn(bike: Long?): Ride?

    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL ORDER BY startMs")
    suspend fun allFinished(): List<Ride>

    @Query("SELECT * FROM sample WHERE rideId = :id ORDER BY tMs DESC LIMIT 1")
    suspend fun lastSample(id: Long): Sample?

    @Query("SELECT * FROM sample WHERE rideId = :id ORDER BY tMs LIMIT 1")
    suspend fun firstSample(id: Long): Sample?

    /** The ride's first sample with a GPS fix: where it set off. */
    @Query("SELECT * FROM sample WHERE rideId = :id AND lat IS NOT NULL AND lon IS NOT NULL AND (lat != 0 OR lon != 0) ORDER BY tMs LIMIT 1")
    suspend fun firstFix(id: Long): Sample?

    /** The ride's last sample with a GPS fix: where it ended. */
    @Query("SELECT * FROM sample WHERE rideId = :id AND lat IS NOT NULL AND lon IS NOT NULL AND (lat != 0 OR lon != 0) ORDER BY tMs DESC LIMIT 1")
    suspend fun lastFix(id: Long): Sample?

    @Query("UPDATE OR IGNORE sample SET rideId = :to WHERE rideId = :from")
    suspend fun moveSamples(from: Long, to: Long)

    @Query("UPDATE OR IGNORE sample SET rideId = :to WHERE rideId = :from AND tMs >= :fromMs")
    suspend fun moveSamplesFrom(from: Long, to: Long, fromMs: Long)

    /** Rides recorded on a bike: not the demo's, nor ones brought in from a file. */
    @Query("SELECT COUNT(*) FROM ride WHERE endMs IS NOT NULL AND origin = 'bike'")
    suspend fun bikeRides(): Int

    @Query("SELECT * FROM ride WHERE endMs IS NULL")
    suspend fun unfinished(): List<Ride>

    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL AND startMs >= :fromMs ORDER BY startMs")
    fun finishedSince(fromMs: Long): Flow<List<Ride>>

    /** Finished rides that started in [fromMs, toMs): a past month, for comparing against. */
    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL AND startMs >= :fromMs AND startMs < :toMs ORDER BY startMs")
    suspend fun finishedBetween(fromMs: Long, toMs: Long): List<Ride>

    @Query("SELECT * FROM sample WHERE rideId = :id ORDER BY tMs")
    suspend fun samples(id: Long): List<Sample>

    @Insert suspend fun insert(ride: Ride): Long
    @Update suspend fun update(ride: Ride)
    @Insert suspend fun insertSamples(samples: List<Sample>)

    @Query("DELETE FROM ride WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM ride WHERE endMs IS NOT NULL")
    suspend fun deleteFinished()

    @Transaction
    suspend fun insertWithSamples(ride: Ride, samples: List<Sample>): Long {
        val id = insert(ride)
        insertSamples(samples.map { it.copy(rideId = id) })
        return id
    }
}

@Database(
    entities = [Bike::class, Ride::class, Sample::class, FillUp::class, AlertEvent::class, ParkingSpot::class, SyncTombstone::class, LiveSession::class, LiveTrailPoint::class, Expense::class, LongTrip::class, TripCost::class],
    version = 12,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10), AutoMigration(from = 10, to = 11), AutoMigration(from = 11, to = 12)],
)
abstract class PitwallDb : RoomDatabase() {
    abstract fun rides(): RideDao
    abstract fun garage(): GarageDao
    abstract fun sync(): SyncDao
    abstract fun live(): LiveDao
    abstract fun bikes(): BikeDao
    abstract fun expenses(): ExpenseDao
    abstract fun longTrips(): LongTripDao

    companion object {
        @Volatile private var instance: PitwallDb? = null

        fun get(context: Context): PitwallDb = instance ?: synchronized(this) {
            instance ?: open(context, "pitwall.db").also { instance = it }
        }

        /** The database file [name] opened the way the app opens its own, migrations and triggers included. */
        fun open(context: Context, name: String): PitwallDb =
            Room.databaseBuilder(context.applicationContext, PitwallDb::class.java, name)
                .addMigrations(Migration5To6)
                .addCallback(SyncTriggers)
                .build()
    }
}

/** Ride figures from its samples; the same maths for recording, crash recovery and import. */
object RideMath {
    const val MIN_DURATION_S = 60L
    const val MIN_DISTANCE_KM = 0.2

    /**
     * Samples are a second apart while recording, so across a hole this long the ride was joined. It is a stop, unless
     * the bike [rodeOn] through it.
     */
    const val STOP_GAP_MS = 60_000L

    /** The odometer reads in 0.1 km: moved no further than this, the bike is where it was left. */
    private const val SAME_PLACE_KM = 0.2
    /** Faster than this and the odometer moved for another reason than riding on. */
    private const val TOP_KMH = 200.0
    /** Slower than this over a long silence, and the bike stood for most of it. */
    private const val RODE_ON_KMH = 10.0

    /** The longest one reading is taken to hold. A longer silence is a gap, and nobody knows what the bike did in it. */
    const val READING_HOLDS_MS = 3_000L

    /**
     * How long the reading at [a] held: until the next one, [b], or nothing across a gap. Times are added up from
     * this and not by counting samples, which arrive 1.2 s apart or so, not one a second.
     */
    fun heldMs(a: Sample, b: Sample): Long = (b.tMs - a.tMs).let { if (it in 1..READING_HOLDS_MS) it else 0L }

    /** The bike stood still from [fromMs] to [toMs], at [lat]/[lon] when the route has a fix there. */
    class Stop(val fromMs: Long, val toMs: Long, val lat: Double?, val lon: Double?) {
        val seconds: Long get() = (toMs - fromMs) / 1000
    }

    /** The bike rode on for [km] between [fromMs] and [toMs], and the phone heard nothing of it. */
    class Unheard(val fromMs: Long, val toMs: Long, val km: Double) {
        val seconds: Long get() = (toMs - fromMs) / 1000
    }

    /**
     * Whether the bike rode on through the silence from [a] to [b]: it was moving when the link dropped, and by the time
     * it came back the odometer had moved on by as much as riding would have. How fast it went in between isn't known.
     */
    private fun rodeOn(a: Sample, b: Sample): Boolean {
        val km = (b.odoKm ?: return false) - (a.odoKm ?: return false)
        val hours = (b.tMs - a.tMs) / 3_600_000.0
        return (a.speedKmh ?: 0) > 0 && km > SAME_PLACE_KM && km >= hours * RODE_ON_KMH && km <= hours * TOP_KMH
    }

    private fun silence(a: Sample, b: Sample) = b.tMs - a.tMs > STOP_GAP_MS

    /** The parts of the ride the phone heard nothing of. The distance and the time count them, and nothing else can. */
    fun unheard(samples: List<Sample>): List<Unheard> = samples.zipWithNext { a, b ->
        if (silence(a, b) && rodeOn(a, b)) Unheard(a.tMs, b.tMs, b.odoKm!! - a.odoKm!!) else null
    }.filterNotNull()

    private inline fun cut(samples: List<Sample>, at: (Sample, Sample) -> Boolean): List<List<Sample>> {
        val out = ArrayList<List<Sample>>()
        var from = 0
        for (i in 1 until samples.size) if (at(samples[i - 1], samples[i])) { out += samples.subList(from, i); from = i }
        if (from < samples.size) out += samples.subList(from, samples.size)
        return out
    }

    /** The samples cut at each long silence, so nothing is measured across one (the speed before it against the speed after). */
    fun segments(samples: List<Sample>): List<List<Sample>> = cut(samples) { a, b -> silence(a, b) }

    /** The samples cut at each stop, and not where the bike [rodeOn] unheard. */
    fun stretches(samples: List<Sample>): List<List<Sample>> = cut(samples) { a, b -> silence(a, b) && !rodeOn(a, b) }

    /** One stretch of a joined ride between two stops. */
    class Leg(val fromMs: Long, val toMs: Long, val km: Double, val topKmh: Int) {
        val seconds: Long get() = (toMs - fromMs) / 1000
    }

    /**
     * The ride's legs, one per stretch between stops. A stretch too short to be a ride of its own (under
     * [MIN_DISTANCE_KM] or [MIN_DURATION_S]), such as a restart that went nowhere, is folded into the stop
     * next to it. A ride that was never joined has one leg.
     */
    fun legs(samples: List<Sample>): List<Leg> {
        val all = stretches(samples).map { stretch ->
            val odo = stretch.mapNotNull { it.odoKm }
            Leg(
                stretch.first().tMs, stretch.last().tMs,
                if (odo.size >= 2) (odo.last() - odo.first()).coerceAtLeast(0.0) else 0.0,
                stretch.maxOf { it.speedKmh ?: 0 },
            )
        }
        val kept = all.filter { it.km >= MIN_DISTANCE_KM && it.seconds >= MIN_DURATION_S }
        return when {
            kept.isNotEmpty() -> kept
            all.isEmpty() -> emptyList()
            else -> listOf(Leg(all.first().fromMs, all.last().toMs, all.sumOf { it.km }, all.maxOf { it.topKmh }))
        }
    }

    /** The time off the bike between one leg and the next. */
    fun between(legs: List<Leg>): List<Stop> = legs.zipWithNext { a, b -> Stop(a.toMs, b.fromMs, null, null) }

    /**
     * How long after a stop a fill-up made there can still be noticed: the gauge has to settle once the
     * bike is on again, and the new level may only hold once riding. On the rides recorded so far, every
     * fill-up made at a stop was noticed within a minute of riding off.
     */
    const val FUEL_STOP_GRACE_MS = 3 * 60_000L

    /** Which fill-up was made at each of [stops], by the stop's index: one noticed during the stop or just after it. */
    fun fuelStops(stops: List<Stop>, fills: List<FillUp>): Map<Int, FillUp> {
        val out = HashMap<Int, FillUp>()
        for (f in fills.sortedBy { it.atMs }) {
            val i = stops.indices.firstOrNull { it !in out && f.atMs in stops[it].fromMs..stops[it].toMs + FUEL_STOP_GRACE_MS } ?: continue
            out[i] = f
        }
        return out
    }

    /**
     * Whether [f] was made during [r] (or just after it ended, at the pump it rode to) rather than while parked
     * between rides. Only a ride with stops can place it at one; otherwise it is still shown with the ride.
     */
    fun duringRide(r: Ride, f: FillUp): Boolean =
        r.endMs != null && f.atMs in r.startMs..r.endMs + FUEL_STOP_GRACE_MS

    /** Whether the ride has stops at all, from its figures alone: its time leaves out the stops. */
    fun maybeJoined(r: Ride): Boolean = r.endMs != null && (r.endMs - r.startMs) / 1000 - r.durationS > STOP_GAP_MS / 1000

    fun stops(samples: List<Sample>): List<Stop> {
        val out = ArrayList<Stop>()
        for (i in 1 until samples.size) {
            val a = samples[i - 1]; val b = samples[i]
            if (!silence(a, b) || rodeOn(a, b)) continue
            val at = (i - 1 downTo maxOf(0, i - 60)).map { samples[it] }.firstOrNull { it.lat != null && it.lon != null }
                ?: b.takeIf { it.lat != null && it.lon != null }
            out += Stop(a.tMs, b.tMs, at?.lat, at?.lon)
        }
        return out
    }

    /**
     * Whether a ride that starts at [nextStartMs] carries on from one that ended at [prevEndMs], within [windowMs]. Either
     * the bike is [where it was left][stoodStill], or the link dropped while it was moving and the odometer has gone on no
     * further than it could have since. No evidence, no join.
     */
    fun continues(prevEndMs: Long, nextStartMs: Long, windowMs: Long, prevLast: Sample?, nextFirst: Sample?): Boolean {
        if (stoodStill(prevEndMs, nextStartMs, windowMs, prevLast, nextFirst)) return true
        val gap = nextStartMs - prevEndMs
        if (gap !in 1..windowMs || (prevLast?.speedKmh ?: 0) <= 0) return false
        val km = (nextFirst?.odoKm ?: return false) - (prevLast?.odoKm ?: return false)
        return km > 0 && km <= gap / 3_600_000.0 * TOP_KMH
    }

    /**
     * Whether the bike was where it was left after a break of at most [windowMs]. The odometer says so best (it does not
     * move while the bike is parked); without it, a GPS fix within 300 m will do.
     */
    fun stoodStill(prevEndMs: Long, nextStartMs: Long, windowMs: Long, prevLast: Sample?, nextFirst: Sample?): Boolean {
        val gap = nextStartMs - prevEndMs
        if (windowMs <= 0 || gap < 0 || gap > windowMs || prevLast == null || nextFirst == null) return false
        val a = prevLast.odoKm; val b = nextFirst.odoKm
        if (a != null && b != null) return Math.abs(b - a) <= SAME_PLACE_KM
        val la = prevLast.lat; val lo = prevLast.lon; val lb = nextFirst.lat; val lp = nextFirst.lon
        if (la != null && lo != null && lb != null && lp != null) {
            val dy = (lb - la) * 111_320.0
            val dx = (lp - lo) * 111_320.0 * Math.cos(Math.toRadians(la))
            return Math.hypot(dx, dy) <= 300.0
        }
        return false
    }

    /** How long the bike has to stand still with the key on before it can have been filled up there. */
    private const val PUMP_STOP_MS = 30_000L
    /** Moving readings compared on each side of a standstill, and the fewest that say anything. */
    private const val PUMP_READINGS = 20
    private const val PUMP_MIN_READINGS = 5
    /** The level has to settle this much higher after a standstill to be fuel going in, not the sender wobbling. */
    private const val PUMP_MIN_PTS = 3

    /**
     * The samples cut where fuel may have gone in: at every stop, and at a standstill with the key on that the gauge
     * came out of higher. The gauge only falls within one of these, so its drop there is what was burned.
     */
    fun fuelStretches(samples: List<Sample>): List<List<Sample>> = stretches(samples).flatMap { stretch ->
        val moving = stretch.indices.filter { (stretch[it].speedKmh ?: 0) > 0 && stretch[it].fuelPct != null }
        fun level(at: List<Int>) = at.map { stretch[it].fuelPct!! }.sorted()[at.size / 2]
        val out = ArrayList<List<Sample>>()
        var from = 0
        var start = 0
        for (k in 1 until moving.size) {
            val a = moving[k - 1]; val b = moving[k]
            if (stretch[b].tMs - stretch[a].tMs < PUMP_STOP_MS) continue
            // Standing the whole time, and not just moving with no gauge reading.
            if ((a + 1 until b).any { (stretch[it].speedKmh ?: 0) > 0 }) continue
            val before = moving.subList(maxOf(start, k - PUMP_READINGS), k)
            val after = moving.subList(k, minOf(moving.size, k + PUMP_READINGS))
            if (before.size < PUMP_MIN_READINGS || after.size < PUMP_MIN_READINGS || level(after) - level(before) < PUMP_MIN_PTS) continue
            out += stretch.subList(from, b)
            from = b
            start = k
        }
        out += stretch.subList(from, stretch.size)
        out
    }

    /**
     * The gauge's drop over a ride, from readings taken while moving: its sender reads the tank at a lean, so
     * on the side stand it shows several percent more than upright. Each of the [fuelStretches] counts alone.
     * Null when none has a moving reading.
     */
    fun fuelUsedPct(samples: List<Sample>): Int? {
        val drops = fuelStretches(samples).mapNotNull { stretch ->
            val moving = stretch.filter { (it.speedKmh ?: 0) > 0 }.mapNotNull { it.fuelPct }
            if (moving.isEmpty()) null else (moving.first() - moving.last()).coerceAtLeast(0)
        }
        return if (drops.isEmpty()) null else drops.sum()
    }

    fun summarise(ride: Ride, samples: List<Sample>): Ride {
        if (samples.isEmpty()) return ride.copy(endMs = ride.endMs ?: ride.startMs)
        var maxSpeed = 0; var sum = 0L; var moving = 0; var maxRpm = 0; var brakes = 0; var prevBrake = false
        var firstOdo: Double? = null; var lastOdo: Double? = null
        var fixes = 0
        for (s in samples) {
            s.speedKmh?.let { if (it > maxSpeed) maxSpeed = it; if (it > 0) { sum += it; moving++ } }
            s.rpm?.let { if (it > maxRpm) maxRpm = it }
            if (s.brake == true && !prevBrake) brakes++
            s.brake?.let { prevBrake = it }
            s.odoKm?.let { if (firstOdo == null) firstOdo = it; lastOdo = it }
            if (s.lat != null && s.lon != null) fixes++
        }
        val first = samples.first().tMs
        val last = samples.last().tMs
        val dist = if (firstOdo != null && lastOdo != null) (lastOdo - firstOdo).coerceAtLeast(0.0) else 0.0
        return ride.copy(
            endMs = ride.endMs ?: last,
            durationS = ((last - first - stops(samples).sumOf { it.toMs - it.fromMs }) / 1000).coerceAtLeast(0),
            distanceKm = Math.round(dist * 1000) / 1000.0,
            maxSpeedKmh = maxSpeed,
            avgSpeedKmh = if (moving > 0) Math.round(sum.toDouble() / moving).toInt() else 0,
            maxRpm = maxRpm,
            brakeCount = brakes,
            fuelUsedPct = fuelUsedPct(samples),
            hasRoute = fixes >= 2,
        )
    }

    /** The ride's distance over its time, km/h: the average that agrees with the two shown beside it. */
    fun averageKmh(r: Ride): Int = if (r.durationS > 0) Math.round(r.distanceKm * 3600 / r.durationS).toInt() else 0

    /** How long the wheels were turning, which leaves out red lights as well as the stops. */
    fun movingSeconds(samples: List<Sample>): Long = samples.zipWithNext { a, b ->
        (b.tMs - a.tMs).takeIf { (a.speedKmh ?: 0) > 0 && (!silence(a, b) || rodeOn(a, b)) } ?: 0
    }.sum() / 1000

    fun worthKeeping(r: Ride) = r.durationS >= MIN_DURATION_S && r.distanceKm >= MIN_DISTANCE_KM
}
