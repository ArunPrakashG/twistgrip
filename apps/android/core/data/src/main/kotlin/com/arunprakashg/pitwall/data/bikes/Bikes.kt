package com.arunprakashg.pitwall.data.bikes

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

/**
 * A bike the rider added. Rides, fill-ups, alerts and parking spots carry its [id], so each bike keeps its own.
 * Forgetting a bike clears [paired] and keeps the row and its [address], so its rides still have somewhere to
 * belong, and pairing the same bike again (or after a restore onto a new phone) finds it.
 */
@Entity(tableName = "bike", indices = [Index("uuid", unique = true)])
data class Bike(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The rider's name for it, such as "My RTR 310". */
    val name: String,
    /** Picked once when it was added: Twistgrip can't tell the model from the bike itself. */
    val modelId: String,
    /** Its Bluetooth address; null for a bike made from rides alone, before any pairing. */
    val address: String? = null,
    /** Paired on this phone. A restore or "Forget" clears it; pairing the bike again sets it. */
    @ColumnInfo(defaultValue = "0") val paired: Boolean = false,
    /** What Android called it when it was paired, such as RTR310_0A1B. */
    val pairedAs: String? = null,
    val addedMs: Long,
    @ColumnInfo(defaultValue = "") val uuid: String = UUID.randomUUID().toString(),
)

@Dao
interface BikeDao {
    @Query("SELECT * FROM bike ORDER BY addedMs, id")
    fun all(): Flow<List<Bike>>

    @Query("SELECT * FROM bike ORDER BY addedMs, id")
    suspend fun list(): List<Bike>

    @Query("SELECT * FROM bike WHERE id = :id")
    suspend fun get(id: Long): Bike?

    @Query("SELECT * FROM bike WHERE address = :address COLLATE NOCASE LIMIT 1")
    suspend fun byAddress(address: String): Bike?

    @Insert
    suspend fun insert(bike: Bike): Long

    @Update
    suspend fun update(bike: Bike)

    /** Gives [id] every ride that has no bike yet, demo rides aside. */
    @Query("UPDATE ride SET bikeId = :id WHERE bikeId IS NULL AND origin != 'demo'")
    suspend fun claimRides(id: Long): Int

    @Query("UPDATE fill_up SET bikeId = :id WHERE bikeId IS NULL")
    suspend fun claimFillUps(id: Long): Int

    @Query("UPDATE alert_event SET bikeId = :id WHERE bikeId IS NULL AND origin != 'demo'")
    suspend fun claimAlerts(id: Long): Int

    @Query("UPDATE parking_spot SET bikeId = :id WHERE bikeId IS NULL AND origin != 'demo'")
    suspend fun claimSpots(id: Long): Int

    /** Alerts from before they carried a bike take the one their ride was on. */
    @Query("UPDATE alert_event SET bikeId = (SELECT ride.bikeId FROM ride WHERE ride.id = alert_event.rideId) WHERE bikeId IS NULL AND rideId IS NOT NULL AND origin != 'demo'")
    suspend fun alertsFollowRides(): Int

    @Query("UPDATE parking_spot SET bikeId = (SELECT ride.bikeId FROM ride WHERE ride.id = parking_spot.rideId) WHERE bikeId IS NULL AND rideId IS NOT NULL AND origin != 'demo'")
    suspend fun spotsFollowRides(): Int
}
