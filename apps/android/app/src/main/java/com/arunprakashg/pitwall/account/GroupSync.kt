package com.arunprakashg.pitwall.account

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.sync.RideBlob
import com.arunprakashg.pitwall.data.sync.SyncKind
import org.json.JSONObject
import java.io.IOException

/**
 * Sends a group what it needs from this phone: each ride recorded during one of its group rides, with its
 * readings, so the group can show routes and efficiency. No other ride leaves the phone. Only runs for riders
 * with a group account.
 */
object GroupSync {
    private const val TAG = "GroupSync"
    private const val WORK = "group-sync"

    fun kick(context: Context) {
        if (!Account(context).exists) return
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        // Best effort: the next start or ride kicks it again. WorkManager isn't there in some test setups.
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<GroupSyncWorker>().setConstraints(constraints).build())
        }.onFailure { BikeLog.w(TAG, "couldn't schedule: ${it.message}") }
    }

    fun cancel(context: Context) {
        runCatching { WorkManager.getInstance(context.applicationContext).cancelUniqueWork(WORK) }
    }

    /** True when there's nothing left to retry. */
    internal suspend fun runOnce(context: Context): Boolean {
        val app = context.applicationContext
        if (!Account(app).exists) return true
        val named = RiderName.sync(app)
        return try {
            GroupSyncEngine(Accounts.api(app), PitwallDb.get(app), Settings(app).modelId).run()
            named
        } catch (e: ApiError) {
            BikeLog.w(TAG, "stopped: ${e.message}")
            e.status >= 500 || e.status == 401
        } catch (e: IOException) {
            BikeLog.w(TAG, "interrupted: ${e.message}")
            false
        }
    }
}

class GroupSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = if (GroupSync.runOnce(applicationContext)) Result.success() else Result.retry()
}

private const val BATCH = 50

/**
 * One pass: removals first, then new and changed group rides. Solo rides are never looked at or marked, so
 * deleting one sends nothing. Being cut off at any point just means the next pass carries on.
 */
internal class GroupSyncEngine(private val api: Api, private val db: PitwallDb, private val fallbackModel: String) {
    private val sync = db.sync()

    suspend fun run() {
        for (t in sync.tombstones()) {
            // Fill-ups, alerts and parking spots are no longer sent anywhere; an old copy goes with the account.
            if (t.kind == SyncKind.RIDE) api.deleteRide(t.uuid)
            sync.clearTombstone(t.kind, t.uuid)
        }
        val refused = HashSet<String>()
        while (true) {
            val batch = sync.pendingGroupRides(BATCH).filter { it.uuid !in refused }
            if (batch.isEmpty()) return
            for (r in batch) {
                // Same overlap rule as the query, so there is always one.
                val session = db.live().sessionDuring(r.startMs, r.endMs ?: r.startMs) ?: continue
                try {
                    // The server links the ride to the session only if this rider really was in it.
                    api.putRide(r.uuid, r.toJson().apply { getJSONObject("meta").put("session", session) })
                    val samples = db.rides().samples(r.id)
                    if (samples.isNotEmpty()) api.putSamples(r.uuid, r.rev, RideBlob.encode(samples))
                    sync.rideSynced(r.id, r.rev)
                } catch (e: ApiError) {
                    if (e.code != "deleted") throw e
                    refused += r.uuid
                }
            }
        }
    }

    private fun Ride.toJson() = JSONObject()
        .put("rev", rev).put("origin", origin).put("start_ms", startMs).put("end_ms", endMs).put("duration_s", durationS).put("distance_km", distanceKm)
        .put("meta", JSONObject()
            .put("max_speed_kmh", maxSpeedKmh).put("avg_speed_kmh", avgSpeedKmh).put("max_rpm", maxRpm).put("brake_count", brakeCount)
            .put("fuel_used_pct", fuelUsedPct ?: JSONObject.NULL).put("has_route", hasRoute).put("upshifts", upshifts).put("clutchless_upshifts", clutchlessUpshifts)
            .put("model", modelId ?: fallbackModel))
}
