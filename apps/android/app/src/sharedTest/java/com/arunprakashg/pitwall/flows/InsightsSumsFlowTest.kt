package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.common.forgetLastReads
import com.arunprakashg.pitwall.ui.insights.RideSumsStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/**
 * What Insights adds up across a month. A morning ride from 9:30 to 12:30 and four afternoon rides of 45 minutes
 * each: two slow ones (12 km on 3% of the tank, 100 km on 40%) and two fast ones (80 km on 25%, 60 km on 20%).
 */
@RunWith(AndroidJUnit4::class)
class InsightsSumsFlowTest {
    private fun today(h: Int, m: Int) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Every 120 readings the bike slows three times from 60: by 20 on the brake, by 20 on the engine, by 10 with the clutch in. */
    private fun morning(): List<Sample> {
        val start = today(9, 30)
        return (0..4_320).map { i ->
            val k = i % 120
            Sample(0, start + i * 2_500L,
                speedKmh = when (k) { 10, 30 -> 40; 50 -> 50; else -> 60 },
                rpm = if (k == 50) 1_200 else 4_000,
                throttlePct = if (k == 10 || k == 30 || k == 50) 0 else 20,
                gear = 4, brake = k == 10, fuelPct = null, odoKm = 12_000.0 + i * 0.04)
        }
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val dao = PitwallDb.get(ctx).rides()
            morning().let { dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = it.first().tMs), it), it) }
            listOf(Triple(12.0, 3, 30), Triple(100.0, 40, 35), Triple(80.0, 25, 60), Triple(60.0, 20, 65)).forEachIndexed { i, (km, pct, avg) ->
                val at = today(14 + i, 0)
                dao.insertWithSamples(Ride(origin = RideOrigin.BIKE, startMs = at, endMs = at + 45 * 60_000L, durationS = 45 * 60, distanceKm = km, avgSpeedKmh = avg, fuelUsedPct = pct), emptyList())
            }
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun theMonthsSumsAddUp() {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-economy-open").fetchSemanticsNodes().isNotEmpty() }

        // 112 km on 4.73 L against 140 km on 4.95 L. Averaging each ride's own figure would hand it to the slow ones.
        rule.onNodeWithTag("insight-economy-open").scrollTap()
        rule.onNode(hasText("Open roads return the most. Slower rides average 23.7 km/l, faster ones 28.3.")).performScrollTo().assertExists()

        // Half an hour of the six was before ten, though a three-hour ride started then.
        rule.onNodeWithContentDescription("8% of your riding before 10 AM").performScrollTo().assertExists()

        // Slowing with the clutch in is neither the engine's nor the brakes'.
        rule.onNodeWithTag("insight-braking-open").scrollTap()
        for (share in listOf("Engine 40%", "Brakes 40%", "Wind, hills, coasting 20%")) slowing(share)
    }

    private fun slowing(share: String) =
        rule.onNode(hasText(share, substring = true) and hasAnyAncestor(hasTestTag("slowing-split"))).performScrollTo().assertExists()

    private fun openAfterARestart() {
        rule.tab("Garage").performClick()
        rule.waitForIdle()
        forgetLastReads()
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-braking-open").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aRideIsReadOnceAndAgainWhenItChanges() {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-braking-open").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("8% of your riding before 10 AM").performScrollTo().assertExists()

        // With its samples out of the way, the morning ride's figures can only come from what was kept.
        val db = PitwallDb.get(freshApp.context)
        val ride = runBlocking { db.rides().allFinished() }.first { it.startMs == today(9, 30) }
        db.openHelper.writableDatabase.execSQL("DELETE FROM sample")
        openAfterARestart()
        rule.onNodeWithContentDescription("8% of your riding before 10 AM").performScrollTo().assertExists()
        rule.onNodeWithTag("insight-braking-open").scrollTap()
        for (share in listOf("Engine 40%", "Brakes 40%")) slowing(share)

        // Cut to what was ridden from ten, it is a different ride, and is read again.
        val later = morning().filter { it.tMs >= today(10, 0) }.map { it.copy(rideId = ride.id) }
        runBlocking {
            db.rides().insertSamples(later)
            db.rides().update(RideMath.summarise(ride.copy(startMs = later.first().tMs), later))
        }
        openAfterARestart()
        rule.waitUntil(15_000) { rule.onAllNodesWithContentDescription("0% of your riding before 10 AM").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun aYearOfRidesStaysReadyForTheTrends() {
        val context = freshApp.context
        val day = 86_400_000L
        val (kept, gone) = runBlocking {
            val dao = PitwallDb.get(context).rides()
            listOf(150, 500).map { ago ->
                val samples = morning().take(200).map { it.copy(tMs = it.tMs - ago * day) }
                dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = samples.first().tMs), samples), samples)
            }.also { ids -> RideSumsStore.of(context, ids.map { dao.get(it)!! }) }
        }
        fun file(id: Long) = File(context.noBackupFilesDir, "insights/$id")
        assertTrue(file(kept).exists() && file(gone).exists())
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { !file(gone).exists() }
        assertTrue("five months ago is still wanted", file(kept).exists())
    }
}
