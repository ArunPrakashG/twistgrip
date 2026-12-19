package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A rider with a ride and an alert moves between screens. Each one draws with its data on its very first frame,
 * instead of drawing empty ("No rides yet", "No alerts yet") and jumping when the database answers.
 * Made-up MAC.
 */
@RunWith(AndroidJUnit4::class)
class LoadingFlowTest {
    private val now = System.currentTimeMillis()

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking {
            val bike = Bikes.add(ctx, "02:00:00:31:00:01", "RTR310_0001", "Daily", Models.RTR_310.id)
            val db = PitwallDb.get(ctx)
            val start = now - 3 * 3_600_000L
            val ride = db.rides().insert(Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 1_800_000, durationS = 1800, distanceKm = 14.0, bikeId = bike.id))
            db.garage().insert(AlertEvent(atMs = start + 600_000, kind = AlertKind.OVERSPEED, source = AlertSource.CLUSTER,
                origin = RideOrigin.BIKE, title = "Over 110 km/h for 1 min", detail = "Peak 118 km/h.", rideId = ride))
        }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun countIn(screen: String, tag: String) =
        rule.onAllNodes(hasTestTag(tag).and(hasAnyAncestor(hasTestTag(screen))), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun textCount(text: String) = rule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size

    /** Taps, then draws frame by frame until [screen] first shows, and [check]s that frame: what the rider sees first. */
    private fun firstFrame(screen: String, tap: () -> Unit, check: () -> Unit) {
        rule.mainClock.autoAdvance = false
        tap()
        var frames = 0
        while (count(screen) == 0 && frames++ < 30) rule.mainClock.advanceTimeByFrame()
        assertEquals("$screen opened", 1, count(screen))
        check()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test @Config(qualifiers = "w411dp-h2000dp")
    fun everyScreenOpensWithItsDataOnTheFirstFrame() {
        rule.waitUntil(5_000) { count("garage-last-ride") == 1 }
        assertEquals("the empty copy never shows with a ride saved", 0, count("garage-no-rides"))

        firstFrame("logbook", { rule.tab("Logbook").performClick() }) {
            assertEquals(1, countIn("logbook", "ride-row"))
            assertEquals(0, textCount("No rides yet"))
        }

        rule.tab("Garage").performClick()
        rule.waitUntil(5_000) { count("garage-last-ride") == 1 }
        firstFrame("alerts", { rule.onNodeWithTag("garage-alerts").performClick() }) {
            assertEquals(1, textCount("Over 110 km/h for 1 min"))
            assertEquals(0, textCount("No alerts yet"))
        }
        rule.onNodeWithContentDescription("Back").scrollTap()

        rule.waitUntil(5_000) { count("garage-last-ride") == 1 }
        firstFrame("records", { rule.onNodeWithTag("tool-records").performClick() }) {
            assertEquals("the record book the Logbook worked out is there at once", 1, count("records-grid"))
            assertEquals(0, count("loading"))
        }
    }
}
