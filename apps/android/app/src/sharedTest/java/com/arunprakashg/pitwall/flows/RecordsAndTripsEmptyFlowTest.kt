package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records and Trips before any ride counts: one line, not a page of empty cards, and the trip explanation behind an ⓘ. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RecordsAndTripsEmptyFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun demoRide() {
        val start = System.currentTimeMillis() - 2 * 86_400_000L
        val r = Ride(
            origin = RideOrigin.DEMO, startMs = start, endMs = start + 3_600_000L, durationS = 3_600, distanceKm = 40.0,
            maxSpeedKmh = 120, avgSpeedKmh = 40, maxRpm = 9_000, brakeCount = 4, hasRoute = false,
        )
        runBlocking { PitwallDb.get(freshApp.context).rides().insertWithSamples(r, emptyList()) }
    }

    private fun openRecords() {
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("records-empty").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun assertNoEmptyCards() {
        rule.onNodeWithText("RIDER SCORE BY WEEK").assertDoesNotExist()
        rule.onNodeWithText("GEARS, LAST 30 DAYS").assertDoesNotExist()
        rule.onNodeWithTag("records-grid").assertDoesNotExist()
    }

    @Test fun noRidesMeansOneLine() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Records")).use {
            openRecords()
            rule.onNode(hasTestTag("records-empty") and hasText("Your records start with your first ride.")).assertExists()
            assertNoEmptyCards()
        }
    }

    @Test fun demoRidesAloneSayTheyDontCount() {
        demoRide()
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Records")).use {
            openRecords()
            rule.onNode(hasTestTag("records-empty") and hasText("Demo rides don't count", substring = true)).assertExists()
            assertNoEmptyCards()
        }
    }

    @Test fun whatATripIsSitsBehindTheInfoButton() {
        demoRide()
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Trips")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("trip-meters").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("trips-about").assertDoesNotExist()
            rule.onNodeWithContentDescription("About trips").performClick()
            rule.onNode(hasTestTag("trips-about") and hasText("2 hours or more", substring = true)).assertExists()
            rule.onNodeWithContentDescription("About trips").performClick()
            rule.onNodeWithTag("trips-about").assertDoesNotExist()
            // Demo rides are saved but never make trips, and the empty line says so.
            rule.onNodeWithText("Demo rides don't make trips", substring = true).assertExists()
            // The hand-run trip meters are still one tap away.
            rule.onNodeWithTag("trip-meters").assertExists()
        }
    }
}
