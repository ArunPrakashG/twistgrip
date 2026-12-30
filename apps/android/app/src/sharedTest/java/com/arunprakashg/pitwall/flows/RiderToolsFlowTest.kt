package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** Alerts, insights, find my bike and the launch timer, as a rider reaches them from the garage. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RiderToolsFlowTest {

    // Invented data only: a demo-origin ride this month starting at 07:00 with clean upshifts at
    // 6,000 rpm, an overspeed warning from the cluster on it, and a spot near the demo loop.
    private val rideStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val parkedAt = earlierToday(20)

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        val samples = (0 until 600).map { i ->
            val gear = 1 + (i / 20) % 5                // up a gear every 20 s, back to first after fifth
            val rpm = 3_000 + (i % 20) * 158            // climbs to 6,002 just before each change
            Sample(0, rideStart + i * 1_000L, speedKmh = 20 + gear * 10, rpm = rpm, throttlePct = 40, gear = gear,
                brake = false, fuelPct = 60, odoKm = 12_000.0 + i * 0.01)
        }
        val id = db.rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = rideStart, endMs = rideStart + 599_000, durationS = 599, distanceKm = 5.99,
                maxSpeedKmh = 70, avgSpeedKmh = 50, maxRpm = 6_002, brakeCount = 4, hasRoute = false),
            samples,
        )
        db.garage().insert(AlertEvent(atMs = rideStart + 300_000, kind = AlertKind.OVERSPEED, source = AlertSource.CLUSTER,
            origin = RideOrigin.DEMO, title = "Over 110 km/h for 2 min 10 s", detail = "Peak 126 km/h. The cluster warned you.", rideId = id))
        db.garage().insert(ParkingSpot(atMs = parkedAt, lat = 12.9716, lon = 77.5946, origin = RideOrigin.DEMO, odoKm = 12_006.0, rideId = id))
    }

    @Test fun alertsListHistoryAndRulesCanBeSwitchedOff() {
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts").assertExists()
        rule.awaitNode(hasText("Over 110 km/h for 2 min 10 s"))
        // A demo alert carries the small demo mark, not a word.
        rule.onNodeWithTag("demo-mark", useUnmergedTree = true).assertContentDescriptionEquals("Demo")
        rule.onNodeWithText("1 new since your last look").assertExists()
        // The switches sit behind the gear, not on the list.
        rule.onNodeWithText("WHAT TWISTGRIP WATCHES").assertDoesNotExist()

        // The newest alert opens with its ride a tap away.
        rule.onNodeWithText("See it on the replay").scrollTap()
        rule.onNodeWithTag("ride-detail").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()

        // Turn off the indicator rule behind the gear; it stays off.
        rule.onNodeWithContentDescription("Alert settings").performClick()
        rule.onNodeWithTag("alert-settings-page").assertExists()
        rule.onNodeWithText("WHAT TWISTGRIP WATCHES").assertExists()
        rule.onNodeWithText("Indicator left on").scrollTap()
        assertFalse(Settings(rule.activity).flag(Settings.KEY_ALERT_INDICATOR))
    }

    @Test fun repeatsOfOneAlertShareARowThatOpens() {
        // Seven of the same indicator alert after the overspeed one, all from the demo, and two from a real bike.
        val dao = PitwallDb.get(rule.activity).garage()
        runBlocking {
            repeat(7) { k ->
                dao.insert(AlertEvent(atMs = rideStart + 400_000 + k * 60_000L, kind = AlertKind.INDICATOR, source = AlertSource.PITWALL,
                    origin = RideOrigin.DEMO, title = "Left indicator on for 25 s", detail = "Blinking above 15 km/h. Cancel it if you're not turning."))
            }
            repeat(2) { k ->
                dao.insert(AlertEvent(atMs = rideStart - 3_600_000 + k * 60_000L, kind = AlertKind.INDICATOR, source = AlertSource.PITWALL,
                    origin = RideOrigin.BIKE, title = "Right indicator on for 25 s", detail = "Blinking above 15 km/h. Cancel it if you're not turning."))
            }
        }
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts").assertExists()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("alert-group").fetchSemanticsNodes().isNotEmpty() }

        // One row with a count, still marked as demo; the real bike's two keep a row of their own, with no demo
        // mark; the overspeed alert keeps its own card.
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("alert-group").fetchSemanticsNodes().size == 2 }
        rule.onNodeWithText("Indicator left on\u00A0×7").assertExists()
        rule.onNodeWithText("Indicator left on\u00A0×2").assertExists()
        rule.onAllNodes(hasTestTag("demo-mark").and(hasAnyAncestor(hasTestTag("alert-group"))), useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("Left indicator on for 25 s").assertCountEquals(0)
        rule.onAllNodesWithTag("alert").assertCountEquals(1)

        // A tap opens the seven; each is its own alert again.
        rule.onNodeWithText("Indicator left on\u00A0×7").scrollTap()
        rule.onAllNodesWithText("Left indicator on for 25 s").assertCountEquals(7)
        rule.onAllNodesWithTag("alert").assertCountEquals(8)

        // The speed alert is a tap away, behind the gear.
        rule.onNodeWithContentDescription("Alert settings").performClick()
        rule.onNodeWithTag("speed-alert").performScrollTo().assertExists()
    }

    @Test fun insightsSummariseTheMonth() {
        rule.tab("Insights").performClick()
        rule.onNodeWithTag("insights").assertExists()
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Typical upshift at 6,000 rpm", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        // Each subject is one tile, with the rest on a page of its own.
        rule.onAllNodesWithTag("rev-band").assertCountEquals(0)
        rule.onNodeWithTag("insight-shifts").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("shifting-page").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("From 24 upshifts").assertExists()
        assertTrue(rule.onAllNodesWithTag("rev-band").fetchSemanticsNodes().isNotEmpty())
        // The month's fuel cost is on Fuel, not here.
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("insight-when").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("insight-cost").assertDoesNotExist()
        rule.onNodeWithTag("insight-when").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Before 10 AM. 100% of your riding")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun findMyBikeShowsWhereTheRideEnded() {
        val time = twelveHour("h:mm a", parkedAt)
        // Garage's Find bike tool shows when the bike was parked, and opens Find my bike.
        rule.onNodeWithTag("tool-find-bike").performScrollTo()
        rule.awaitNode(hasText(time).and(hasAnyAncestor(hasTestTag("tool-find-bike"))), unmerged = true)
        rule.onNodeWithTag("tool-find-bike").tap()
        rule.onNodeWithTag("find-bike").assertExists()
        rule.awaitNode(hasTestTag("spot-headline"))
        rule.onNodeWithContentDescription("Map with the bike parked at $time").assertExists()
        rule.onNodeWithText("Saved at $time at key-off", substring = true).assertExists()
        rule.onNodeWithText("Walk there").assertExists()
    }

    private val runTime = SemanticsMatcher("a finished run") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()?.startsWith("Run took") == true
    }

    @Test fun launchTimerTimesTheDemoPullingAway() {
        // The demo idles for 8 s, then pulls away like the real bike: about 0-60 in 2.9 s.
        rule.onNodeWithTag("demo-toggle").scrollTap()
        rule.onNodeWithTag("tool-launch").scrollTap()
        rule.onNodeWithText("Arm the timer").scrollTap()
        rule.waitUntil(30_000) { rule.onAllNodes(runTime).fetchSemanticsNodes().isNotEmpty() }
        // The demo's time is shown and not kept: it is nobody's best.
        rule.onNodeWithText("DEMO RUN · NOT SAVED").assertExists()
        val secs = rule.onNode(runTime).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first()
            .removePrefix("Run took ").removeSuffix(" seconds").toDouble()
        assertTrue("0-60 took $secs s", secs in 2.4..3.4)
        rule.onNodeWithText("The cluster's own 0–60 timer says 4.8 s.").performScrollTo().assertExists()
    }
}
