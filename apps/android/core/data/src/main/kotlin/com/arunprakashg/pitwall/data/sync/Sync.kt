package com.arunprakashg.pitwall.data.sync

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.Ride
import kotlinx.coroutines.flow.Flow

/** Something the backup holds that was removed here. The server keeps it as a tombstone for good. */
@Entity(tableName = "sync_tombstone", primaryKeys = ["kind", "uuid"])
data class SyncTombstone(val kind: String, val uuid: String)

object SyncKind {
    const val RIDE = "ride"
    const val FILL_UP = "fill_up"
    const val ALERT = "alert_event"
    const val SPOT = "parking_spot"
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM ride WHERE endMs IS NOT NULL AND origin != 'demo' AND rev > syncedRev ORDER BY startMs DESC LIMIT :limit")
    suspend fun pendingRides(limit: Int): List<Ride>

    /**
     * Finished rides that overlap a group ride and changed since the group last got them. Solo rides never
     * match, so they keep syncedRev 0 and deleting one leaves no tombstone: not even their id leaves the phone.
     */
    @Query(
        "SELECT * FROM ride WHERE endMs IS NOT NULL AND origin != 'demo' AND rev > syncedRev AND EXISTS " +
            "(SELECT 1 FROM live_session s WHERE s.joinedMs <= ride.endMs AND (s.leftMs IS NULL OR s.leftMs >= ride.startMs)) " +
            "ORDER BY startMs DESC LIMIT :limit",
    )
    suspend fun pendingGroupRides(limit: Int): List<Ride>

    @Query("SELECT * FROM fill_up WHERE rev > syncedRev LIMIT :limit")
    suspend fun pendingFillUps(limit: Int): List<FillUp>

    @Query("SELECT * FROM alert_event WHERE origin != 'demo' AND rev > syncedRev LIMIT :limit")
    suspend fun pendingAlerts(limit: Int): List<AlertEvent>

    @Query("SELECT * FROM parking_spot WHERE origin != 'demo' AND rev > syncedRev LIMIT :limit")
    suspend fun pendingSpots(limit: Int): List<ParkingSpot>

    @Query("SELECT * FROM sync_tombstone")
    suspend fun tombstones(): List<SyncTombstone>

    @Query("DELETE FROM sync_tombstone WHERE kind = :kind AND uuid = :uuid")
    suspend fun clearTombstone(kind: String, uuid: String)

    @Query("UPDATE ride SET syncedRev = :rev, samplesRev = :rev WHERE id = :id")
    suspend fun rideSynced(id: Long, rev: Long)

    @Query("UPDATE fill_up SET syncedRev = :rev WHERE id = :id")
    suspend fun fillUpSynced(id: Long, rev: Long)

    @Query("UPDATE alert_event SET syncedRev = :rev WHERE id = :id")
    suspend fun alertSynced(id: Long, rev: Long)

    @Query("UPDATE parking_spot SET syncedRev = :rev WHERE id = :id")
    suspend fun spotSynced(id: Long, rev: Long)

    @Query("SELECT * FROM ride WHERE uuid = :uuid")
    suspend fun rideByUuid(uuid: String): Ride?

    @Query("SELECT id FROM ride WHERE uuid = :uuid")
    suspend fun rideId(uuid: String): Long?

    @Query("SELECT uuid FROM ride WHERE id = :id")
    suspend fun rideUuid(id: Long): String?

    @Query("SELECT * FROM fill_up WHERE uuid = :uuid")
    suspend fun fillUpByUuid(uuid: String): FillUp?

    @Query("SELECT * FROM alert_event WHERE uuid = :uuid")
    suspend fun alertByUuid(uuid: String): AlertEvent?

    @Query("SELECT * FROM parking_spot WHERE uuid = :uuid")
    suspend fun spotByUuid(uuid: String): ParkingSpot?

    @Query("DELETE FROM ride WHERE uuid = :uuid")
    suspend fun deleteRide(uuid: String)

    @Query("DELETE FROM fill_up WHERE uuid = :uuid")
    suspend fun deleteFillUp(uuid: String)

    @Query("DELETE FROM alert_event WHERE uuid = :uuid")
    suspend fun deleteAlert(uuid: String)

    @Query("DELETE FROM parking_spot WHERE uuid = :uuid")
    suspend fun deleteSpot(uuid: String)

    /** Newest first, so the rides a rider is most likely to open come back soonest. */
    @Query("SELECT * FROM ride WHERE samplesWanted > 0 ORDER BY startMs DESC LIMIT 1")
    suspend fun nextSamplesToFetch(): Ride?

    @Query("UPDATE ride SET samplesRev = samplesWanted, samplesWanted = 0 WHERE id = :id")
    suspend fun samplesFetched(id: Long)

    @Query("DELETE FROM sample WHERE rideId = :id")
    suspend fun clearSamples(id: Long)

    @Query("SELECT count(*) FROM ride WHERE endMs IS NOT NULL AND origin != 'demo' AND syncedRev > 0 AND rev = syncedRev")
    fun backedUpCount(): Flow<Int>

    @Query("SELECT count(*) FROM ride WHERE endMs IS NOT NULL AND origin != 'demo' AND rev > syncedRev")
    fun waitingCount(): Flow<Int>

    @Query("SELECT count(*) FROM ride WHERE samplesWanted > 0")
    fun restoringCount(): Flow<Int>

    /** A different account signed in: what is on this phone hasn't been backed up to it. */
    @Query("UPDATE ride SET syncedRev = 0, samplesWanted = 0")
    suspend fun forgetRideSync()
    @Query("UPDATE fill_up SET syncedRev = 0")
    suspend fun forgetFillUpSync()
    @Query("UPDATE alert_event SET syncedRev = 0")
    suspend fun forgetAlertSync()
    @Query("UPDATE parking_spot SET syncedRev = 0")
    suspend fun forgetSpotSync()
    @Query("DELETE FROM sync_tombstone")
    suspend fun forgetTombstones()
}

private const val NEW_UUID =
    "lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || " +
        "substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6)))"

/** Gives every existing row the identity it needs for backup. Every row starts as not yet backed up. */
object Migration5To6 : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE ride ADD COLUMN samplesRev INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE ride ADD COLUMN samplesWanted INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE ride ADD COLUMN modelId TEXT")
        for (table in listOf("ride", "fill_up", "alert_event", "parking_spot")) {
            db.execSQL("ALTER TABLE $table ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE $table ADD COLUMN rev INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE $table ADD COLUMN syncedRev INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE $table SET uuid = $NEW_UUID")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_${table}_uuid ON $table (uuid)")
        }
        db.execSQL("CREATE TABLE IF NOT EXISTS sync_tombstone (kind TEXT NOT NULL, uuid TEXT NOT NULL, PRIMARY KEY(kind, uuid))")
    }
}

/**
 * Change tracking in the database itself, so no write path in the app can forget it. A changed figure
 * bumps `rev`, unless the writer already raised it (a restore). A removed row that the backup holds leaves
 * a tombstone. `rev` and `syncedRev` are put back from the old row, so a stale copy held in memory
 * can't rewind them.
 */
object SyncTriggers : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        track(db, "ride", SyncKind.RIDE, listOf("origin", "startMs", "endMs", "durationS", "distanceKm", "maxSpeedKmh", "avgSpeedKmh", "maxRpm", "brakeCount", "fuelUsedPct", "hasRoute", "upshifts", "clutchlessUpshifts"))
        track(db, "fill_up", SyncKind.FILL_UP, listOf("atMs", "odoKm", "litres", "pricePerLitre", "full", "auto", "fuel"))
        track(db, "alert_event", SyncKind.ALERT, listOf("atMs", "kind", "source", "origin", "title", "detail", "rideId"))
        track(db, "parking_spot", SyncKind.SPOT, listOf("atMs", "lat", "lon", "origin", "odoKm", "rideId", "accuracyM"))
    }

    private fun track(db: SupportSQLiteDatabase, table: String, kind: String, columns: List<String>) {
        val changed = columns.joinToString(" OR ") { "NEW.$it IS NOT OLD.$it" }
        // Made again on every open, so a column added to a table later is tracked on phones that had the old trigger.
        db.execSQL("DROP TRIGGER IF EXISTS ${table}_rev")
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS ${table}_rev AFTER UPDATE ON $table WHEN NEW.rev <= OLD.rev AND ($changed) " +
                "BEGIN UPDATE $table SET rev = OLD.rev + 1, syncedRev = OLD.syncedRev WHERE id = NEW.id; END",
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS ${table}_gone AFTER DELETE ON $table WHEN OLD.syncedRev > 0 " +
                "BEGIN INSERT OR IGNORE INTO sync_tombstone (kind, uuid) VALUES ('$kind', OLD.uuid); END",
        )
    }
}
