package com.arunprakashg.pitwall.data.live

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** A group ride this phone was part of. Rides overlapping [joinedMs]..[leftMs] are linked to it when they sync. */
@Entity(tableName = "live_session")
data class LiveSession(
    @PrimaryKey val id: String,
    val groupId: String,
    val title: String,
    val joinedMs: Long,
    val leftMs: Long? = null,
)

/**
 * A trail point on its way to the server. They're kept until the ride ends, not just until acknowledged: after a
 * server restart the whole trail is what rebuilds the room.
 */
@Entity(tableName = "live_trail", primaryKeys = ["sessionId", "seq"])
data class LiveTrailPoint(val sessionId: String, val seq: Long, val lat: Double, val lon: Double)

@Dao
interface LiveDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(session: LiveSession)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun add(point: LiveTrailPoint)

    @Query("SELECT * FROM live_session WHERE leftMs IS NULL ORDER BY joinedMs DESC LIMIT 1")
    suspend fun current(): LiveSession?

    @Query("UPDATE live_session SET leftMs = :atMs WHERE id = :id AND leftMs IS NULL")
    suspend fun left(id: String, atMs: Long)

    /** The group ride a ride belongs to, if any. A ride only belongs to one. */
    @Query("SELECT id FROM live_session WHERE joinedMs <= :endMs AND (leftMs IS NULL OR leftMs >= :startMs) ORDER BY joinedMs DESC LIMIT 1")
    suspend fun sessionDuring(startMs: Long, endMs: Long): String?

    @Query("SELECT * FROM live_trail WHERE sessionId = :session AND seq > :after ORDER BY seq LIMIT :limit")
    suspend fun trailAfter(session: String, after: Long, limit: Int): List<LiveTrailPoint>

    @Query("SELECT * FROM live_trail WHERE sessionId = :session ORDER BY seq DESC LIMIT 1")
    suspend fun lastPoint(session: String): LiveTrailPoint?

    @Query("DELETE FROM live_trail WHERE sessionId = :session")
    suspend fun clearTrail(session: String)

    @Query("DELETE FROM live_session WHERE leftMs IS NOT NULL AND leftMs < :beforeMs")
    suspend fun forgetBefore(beforeMs: Long)
}
