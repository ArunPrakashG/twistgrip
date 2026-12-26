package com.arunprakashg.pitwall.data.garage

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** A fill-up the rider logged. [full] means the tank was brimmed, so economy can be worked out to the last full one. */
@Entity(tableName = "fill_up", indices = [Index("uuid", unique = true)])
data class FillUp(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMs: Long,
    val odoKm: Double?,
    val litres: Double,
    val pricePerLitre: Double? = null,
    val full: Boolean = true,
    /** Logged by Twistgrip from the fuel gauge, so the litres are an estimate until the rider corrects them. */
    @ColumnInfo(defaultValue = "0") val auto: Boolean = false,
    /** Which fuel went in: E20 petrol unless the rider picked a premium one or named their own. */
    @ColumnInfo(defaultValue = FillUp.E20) val fuel: String = E20,
    /** The gauge before and after, when it was read around the fill-up; null when it wasn't. */
    val fromPct: Int? = null,
    val toPct: Int? = null,
    /** For backup: stable across reinstalls, and which revision of this the backup holds. */
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "1") val rev: Long = 1,
    @ColumnInfo(defaultValue = "0") val syncedRev: Long = 0,
    /** Which of the rider's bikes it went into. */
    val bikeId: Long? = null,
) {
    companion object {
        const val E20 = "E20"
    }
}

/** Something worth telling the rider about. [source] says whose rule it was; [origin] is bike or demo. */
@Entity(tableName = "alert_event", indices = [Index("atMs"), Index("uuid", unique = true)])
data class AlertEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMs: Long,
    val kind: String,
    val source: String,
    val origin: String,
    val title: String,
    val detail: String,
    val rideId: Long? = null,
    /** For backup: stable across reinstalls, and which revision of this the backup holds. */
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "1") val rev: Long = 1,
    @ColumnInfo(defaultValue = "0") val syncedRev: Long = 0,
    /** Which of the rider's bikes it was about; null for the demo's. */
    val bikeId: Long? = null,
)

/** Where the bike was left: the GPS fix at key-off. */
@Entity(tableName = "parking_spot", indices = [Index("atMs"), Index("uuid", unique = true)])
data class ParkingSpot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val atMs: Long,
    val lat: Double,
    val lon: Double,
    val origin: String,
    val odoKm: Double? = null,
    val rideId: Long? = null,
    /** GPS accuracy of the fix, in metres. */
    val accuracyM: Float? = null,
    /** For backup: stable across reinstalls, and which revision of this the backup holds. */
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
    @ColumnInfo(defaultValue = "1") val rev: Long = 1,
    @ColumnInfo(defaultValue = "0") val syncedRev: Long = 0,
    /** Which of the rider's bikes was left there; null for the demo's. */
    val bikeId: Long? = null,
)

object AlertSource {
    const val PITWALL = "pitwall"
    const val CLUSTER = "cluster"
}

object AlertKind {
    const val INDICATOR = "indicator"
    const val NOT_CHARGING = "not_charging"
    const val BATTERY_LOW = "battery_low"
    const val MIL = "mil"
    const val FUEL_LOW = "fuel_low"
    const val OVERSPEED = "overspeed"
    const val SERVICE = "service"
    const val SENSOR = "sensor"
    const val WALKED_AWAY = "walked_away"
    const val KEY_REMINDER = "key_reminder"
    const val BREAK_REMINDER = "break_reminder"
    const val STAND = "stand"
    const val ENGINE_HOT = "engine_hot"
    const val TYRE_LOW = "tyre_low"
    const val CHAIN_LUBE = "chain_lube"
    /** A hard knock and a sudden stop, and what the rider said about it. */
    const val CRASH = "crash"
}

@Dao
interface GarageDao {
    @Query("SELECT * FROM fill_up ORDER BY atMs DESC")
    fun fillUps(): Flow<List<FillUp>>

    /** The last fill-up of [fuel] with a price: what that fuel cost last time. */
    @Query("SELECT * FROM fill_up WHERE pricePerLitre IS NOT NULL AND fuel = :fuel ORDER BY atMs DESC LIMIT 1")
    fun lastPriced(fuel: String): Flow<FillUp?>

    @Insert suspend fun insert(f: FillUp): Long

    @Update suspend fun update(f: FillUp)

    @Query("DELETE FROM fill_up WHERE id = :id")
    suspend fun deleteFillUp(id: Long)

    @Query("SELECT * FROM alert_event ORDER BY atMs DESC LIMIT 200")
    fun alerts(): Flow<List<AlertEvent>>

    /** The newest alerts about [bike], with the demo's and those no bike is known for, so another bike's can't crowd them out. */
    @Query("SELECT * FROM alert_event WHERE bikeId IS NULL OR bikeId = :bike ORDER BY atMs DESC LIMIT 200")
    fun alerts(bike: Long?): Flow<List<AlertEvent>>

    @Insert suspend fun insert(a: AlertEvent): Long

    @Query("UPDATE alert_event SET detail = :detail WHERE id = :id")
    suspend fun setAlertDetail(id: Long, detail: String)

    /** Every alert on one ride, however old: [alerts] stops at the newest 200. */
    @Query("SELECT * FROM alert_event WHERE rideId = :rideId ORDER BY atMs DESC")
    fun alertsOfRide(rideId: Long): Flow<List<AlertEvent>>

    @Query("SELECT uuid FROM alert_event WHERE kind = :kind")
    suspend fun alertUuids(kind: String): List<String>

    @Query("SELECT uuid FROM alert_event WHERE kind = :kind AND rideId = :rideId")
    suspend fun alertUuids(kind: String, rideId: Long): List<String>

    @Query("UPDATE alert_event SET title = :title WHERE uuid = :uuid")
    suspend fun setAlertTitle(uuid: String, title: String)

    @Query("DELETE FROM alert_event WHERE uuid = :uuid")
    suspend fun deleteAlert(uuid: String)

    @Query("DELETE FROM alert_event WHERE kind = :kind AND (rideId IS NULL OR rideId NOT IN (SELECT id FROM ride))")
    suspend fun deleteAlertsWithoutRide(kind: String)

    @Query("SELECT * FROM parking_spot ORDER BY atMs DESC LIMIT 10")
    fun spots(): Flow<List<ParkingSpot>>

    /** The newest spots [bike] was left at, with those no bike is known for, and the demo's when there is no bike. */
    @Query("SELECT * FROM parking_spot WHERE (bikeId IS NULL OR bikeId = :bike) AND (origin != 'demo' OR :bike IS NULL) ORDER BY atMs DESC LIMIT 10")
    fun spots(bike: Long?): Flow<List<ParkingSpot>>

    /** Every spot saved on one ride, however old: [spots] stops at the newest 10. */
    @Query("SELECT * FROM parking_spot WHERE rideId = :rideId ORDER BY atMs DESC")
    fun spotsOfRide(rideId: Long): Flow<List<ParkingSpot>>

    @Query("SELECT * FROM parking_spot ORDER BY atMs DESC LIMIT 1")
    suspend fun latestSpot(): ParkingSpot?

    @Insert suspend fun insert(p: ParkingSpot): Long

    /** Rides joined across a stop: the earlier leg's spot is stale, and the later legs' things move to the survivor. */
    @Query("DELETE FROM parking_spot WHERE rideId = :rideId")
    suspend fun deleteSpotsOfRide(rideId: Long)

    @Query("UPDATE parking_spot SET rideId = :to WHERE rideId = :from")
    suspend fun moveSpots(from: Long, to: Long)

    @Query("UPDATE alert_event SET rideId = :to WHERE rideId = :from")
    suspend fun moveAlerts(from: Long, to: Long)

    @Query("UPDATE parking_spot SET rideId = :to WHERE rideId = :from AND atMs >= :fromMs")
    suspend fun moveSpotsFrom(from: Long, to: Long, fromMs: Long)

    @Query("UPDATE alert_event SET rideId = :to WHERE rideId = :from AND atMs >= :fromMs")
    suspend fun moveAlertsFrom(from: Long, to: Long, fromMs: Long)
}

object FuelMath {
    /**
     * From one full tank to the next, both with a known odometer: [km] on every litre that went in after the first,
     * over [fills] fill-ups. [fuel] is what those kilometres burned, or null when more than one fuel went in.
     * [measured] when every litre came from a pump and none was read off the gauge.
     */
    data class Leg(val fill: FillUp, val km: Double, val kmpl: Double, val fuel: String?, val fills: Int, val measured: Boolean)

    /**
     * Every leg in [fills], one bike's. A full tank with no odometer can't end a leg, but its litres were burned all
     * the same, so they count towards the leg that ends at the next one that has it.
     */
    fun legs(fills: List<FillUp>): List<Leg> {
        val out = ArrayList<Leg>()
        var from: FillUp? = null
        var litres = 0.0
        var count = 0
        var measured = true
        val burned = HashSet<String>()
        for (f in fills.sortedBy { it.atMs }) {
            litres += f.litres
            count++
            if (f.auto) measured = false
            val odo = f.odoKm
            if (f.full && odo != null) {
                val start = from
                val km = if (start != null) odo - start.odoKm!! else 0.0
                if (km > 0 && litres > 0) out += Leg(f, km, km / litres, burned.singleOrNull(), count, measured)
                from = f
                litres = 0.0
                count = 0
                measured = true
                burned.clear()
            }
            // What went in now is burned from here on.
            burned += f.fuel
        }
        return out
    }

    fun average(legs: List<Leg>): Double? =
        if (legs.isEmpty()) null else legs.sumOf { it.km } / legs.sumOf { it.km / it.kmpl }
}
