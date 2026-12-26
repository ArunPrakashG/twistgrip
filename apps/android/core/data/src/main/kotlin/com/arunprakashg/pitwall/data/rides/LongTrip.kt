package com.arunprakashg.pitwall.data.rides

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Several days' rides the rider put together. It holds days and not rides: a ride that is deleted, joined or restored
 * is simply in it or not, and deleting a trip can't touch a ride.
 */
@Entity(tableName = "long_trip", indices = [Index("bikeId")])
data class LongTrip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Empty when the rider gave it none; it goes by its days then. */
    val name: String,
    /** Days since 1970, both included. */
    val firstDay: Long,
    val lastDay: Long,
    /** Days in between the rider left out, as "20804,20806". */
    val leftOut: String = "",
    val bikeId: Long? = null,
) {
    val out: Set<Long> get() = leftOut.split(',').mapNotNull { it.toLongOrNull() }.toSet()
    fun has(day: Long) = day in firstDay..lastDay && day !in out
}

enum class TripCostKind(val key: String, val label: String) { Stay("stay", "Stay"), Rest("rest", "Food and the rest") }

/** What a trip cost besides fuel. Not a running cost: the bike's cost per kilometre never sees it. */
@Entity(
    tableName = "trip_cost", indices = [Index("tripId")],
    foreignKeys = [ForeignKey(entity = LongTrip::class, parentColumns = ["id"], childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)],
)
data class TripCost(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    /** A [TripCostKind.key]. */
    val kind: String,
    val amountRs: Double,
    val note: String? = null,
) {
    val what: TripCostKind get() = TripCostKind.entries.firstOrNull { it.key == kind } ?: TripCostKind.Rest
}

@Dao
interface LongTripDao {
    @Query("SELECT * FROM long_trip ORDER BY firstDay DESC, id DESC")
    fun all(): Flow<List<LongTrip>>

    @Query("SELECT * FROM trip_cost WHERE tripId = :id ORDER BY kind = 'rest', id")
    fun costs(id: Long): Flow<List<TripCost>>

    @Insert suspend fun insert(t: LongTrip): Long
    @Update suspend fun update(t: LongTrip)
    @Query("DELETE FROM long_trip WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM long_trip") suspend fun deleteAll()

    @Insert suspend fun insert(c: TripCost): Long
    @Update suspend fun update(c: TripCost)
    @Query("DELETE FROM trip_cost WHERE id = :id") suspend fun deleteCost(id: Long)

    @Query("UPDATE long_trip SET bikeId = :id WHERE bikeId IS NULL")
    suspend fun claim(id: Long)
}
