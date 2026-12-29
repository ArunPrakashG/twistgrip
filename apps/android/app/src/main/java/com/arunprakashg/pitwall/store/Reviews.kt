package com.arunprakashg.pitwall.store

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.rides.Recorder
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Google Play's own question for a rating, asked after a ride and rarely. Play decides whether it really
 * shows and never says what the rider did, so the app asks nothing first and says nothing after.
 */
object Reviews {
    const val RIDES = 5
    const val DAY_MS = 86_400_000L
    const val USED_MS = 7 * DAY_MS
    const val APART_MS = 90 * DAY_MS
    /** Long enough for the page to settle first. */
    const val SETTLE_MS = 1_500L
    /** A ride from yesterday is no reason to ask today. */
    private const val FRESH_MS = 12 * 3_600_000L

    private const val TAG = "Reviews"
    private const val PREFS = "store"
    private const val RIDE = "review_ride_ms"
    private const val ASKED = "review_asked_ms"
    private const val VERSION = "review_asked_version"

    /** Tests stand in for these. */
    @Volatile var open: (Context) -> ReviewManager = { ReviewManagerFactory.create(it) }
    @Volatile var clock: () -> Long = System::currentTimeMillis
    @Volatile var troubleAt: (Context) -> Long? = ::lastTrouble

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A ride on the bike was kept. */
    fun rideSaved(context: Context) = prefs(context).edit().putLong(RIDE, clock()).apply()

    suspend fun due(context: Context): Boolean {
        val p = prefs(context)
        val now = clock()
        return now - p.getLong(RIDE, 0) in 0..FRESH_MS &&
            Play.installedThis(context) &&
            p.getLong(VERSION, 0) != Play.versionCode(context) &&
            now - p.getLong(ASKED, 0) >= APART_MS &&
            now - Play.installedAt(context) >= USED_MS &&
            !Settings(context).demoBike && Recorder.recording.value == null && BikeRepository.link.value != LinkState.STREAMING &&
            troubleAt(context)?.let { now - it < DAY_MS } != true &&
            PitwallDb.get(context).rides().bikeRides() >= RIDES
    }

    /** Call with a calm page open. Counts as asked even when Play shows nothing, because Play doesn't tell. */
    suspend fun ask(activity: Activity) {
        if (!due(activity)) return
        prefs(activity).edit().putLong(ASKED, clock()).putLong(VERSION, Play.versionCode(activity)).remove(RIDE).apply()
        try {
            val m = open(activity)
            m.launchReviewFlow(activity, m.requestReviewFlow().await()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BikeLog.i(TAG, "Google Play couldn't ask: ${e.message}")
        }
    }

    /** When the app last crashed or froze. */
    private fun lastTrouble(context: Context): Long? = runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 10)
            .filter { it.reason == ApplicationExitInfo.REASON_CRASH || it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || it.reason == ApplicationExitInfo.REASON_ANR }
            .maxOfOrNull { it.timestamp }
    }.getOrNull()
}
