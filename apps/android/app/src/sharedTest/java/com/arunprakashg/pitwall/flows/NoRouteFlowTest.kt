package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A ride without a route says why there is no map (#31), in one line rather than an empty map-sized card (#65),
 * and still replays the speed, gear and revs.
 */
@RunWith(AndroidJUnit4::class)
class NoRouteFlowTest {

    private var noFixes = 0L
    private var parked = 0L
    private var routed = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    /** Ten minutes at 40 km/h; [at] gives each second its position, or null for none. Placeholder coordinates in open sea. */
    private fun samples(t: Long, at: (Int) -> Pair<Double, Double>?) = (0 until 600).map { i ->
        val p = at(i)
        Sample(rideId = 0, tMs = t + i * 1_000L, speedKmh = 40, rpm = 4_000, throttlePct = null, gear = 3, brake = false,
            fuelPct = 50, odoKm = 100.0 + i * 0.011, lat = p?.first, lon = p?.second, altM = null, batteryV = null, engineTempRaw = null)
    }

    private suspend fun seed(ctx: Context) {
        val dao = PitwallDb.get(ctx).rides()
        val t = 1_700_000_000_000L
        suspend fun add(start: Long, s: List<Sample>) = dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 600_000), s), s)
        noFixes = add(t, samples(t) { null })
        // The phone sat still in a pocket: every fix within a few metres.
        parked = add(t + 3_600_000, samples(t + 3_600_000) { i -> 0.5 + (i % 3) * 1e-6 to 0.5 })
        routed = add(t + 7_200_000, samples(t + 7_200_000) { i -> 0.5 + i * 1e-4 to 0.5 + i * 5e-5 })
    }

    private fun open(id: Long, check: () -> Unit) =
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.ride(id))).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("replay-play").fetchSemanticsNodes().isNotEmpty() }
            check()
        }

    /** The reason is one short line, not a placeholder the size of a map; the readout and charts stay. */
    private fun assertCompact() {
        val line = rule.onNodeWithTag("no-route").performScrollTo().getBoundsInRoot()
        val height = line.bottom - line.top
        assertTrue("no-route line is $height tall", height < 80.dp)
        rule.onNodeWithText("No route for this ride").assertDoesNotExist()
        rule.onNodeWithTag("replay-readout").assertExists()
        rule.onNodeWithTag("replay-charts").assertExists()
    }

    @Test fun aRideWithNoLocationSaysSo() = open(noFixes) {
        assertCompact()
        rule.onNodeWithText("No location was recorded on this ride.", substring = true).assertExists()
    }

    @Test fun aRideThatNeverMovedFarSaysSo() = open(parked) {
        assertCompact()
        rule.onNodeWithText("You didn't move far enough to draw a route.", substring = true).assertExists()
    }

    @Test fun aRideWithARouteDrawsTheMap() = open(routed) {
        rule.onNodeWithContentDescription("Route of the ride").assertExists()
        rule.onNodeWithTag("no-route").assertDoesNotExist()
    }

    /** The page header is the route itself (#33), or the speed over the ride when there is none. */
    @Test fun theHeaderIsTheRouteOrElseTheSpeed() {
        open(routed) {
            rule.onNodeWithTag("ride-hero").assertExists()
            rule.onNodeWithContentDescription("Outline of the route").assertExists()
            rule.onNodeWithText("6.6").assertExists()          // distance
            rule.onNodeWithText("10").assertExists()           // minutes riding
        }
        open(noFixes) {
            rule.onNodeWithContentDescription("Speed over the ride").assertExists()
            rule.onNodeWithText("SPEED, NO ROUTE").assertExists()
        }
    }

    /** Sharing is at the top of the page, beside the export (#53). */
    @Test fun shareIsInTheHeader() = open(routed) {
        rule.onNodeWithContentDescription("Share this ride").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("share-ride").fetchSemanticsNodes().isNotEmpty() }
    }
}
