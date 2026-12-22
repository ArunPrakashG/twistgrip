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
    /** The gauge before and after, for a fill-up logged from it; null for one the rider typed in. */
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
    const val STAND = "stand"
    const val ENGINE_HOT = "engine_hot"
    const val TYRE_LOW = "tyre_low"
    const val CHAIN_LUBE = "chain_lube"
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

    @Insert suspend fun insert(a: AlertEvent): Long

    @Query("UPDATE alert_event SET detail = :detail WHERE id = :id")
    suspend fun setAlertDetail(id: Long, detail: String)

    @Query("SELECT * FROM parking_spot ORDER BY atMs DESC LIMIT 10")
    fun spots(): Flow<List<ParkingSpot>>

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
    /** One economy figure per full fill-up that follows another full one with a known odometer. */
    data class Leg(val fill: FillUp, val km: Double, val kmpl: Double, val fuel: String = fill.fuel)

    fun legs(fills: List<FillUp>): List<Leg> {
        val sorted = fills.filter { it.odoKm != null }.sortedBy { it.odoKm }
        val out = ArrayList<Leg>()
        var lastFull: FillUp? = null
        var litres = 0.0
        for (f in sorted) {
            litres += f.litres
            val prev = lastFull
            if (f.full) {
                if (prev != null && litres > 0) {
                    val km = f.odoKm!! - prev.odoKm!!
                    if (km > 0) out += Leg(f, km, km / litres, fuel = prev.fuel)   // the tank was filled with prev's fuel
                }
                lastFull = f
                litres = 0.0
            }
        }
        return out
    }

    fun average(legs: List<Leg>): Double? =
        if (legs.isEmpty()) null else legs.sumOf { it.km } / legs.sumOf { it.km / it.kmpl }
}
