package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Clock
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

/** Same-kind moments share one row with a count that opens to each of them, and each still jumps the replay (#65). */
@RunWith(AndroidJUnit4::class)
class MomentsFlowTest {

    private var rideId = 0L
    private val t = 1_700_000_000_000L
    /** When each firm stop began: the last second at cruising speed. */
    private val stopsAt = ArrayList<Long>()

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    /** Five times over: cruise at 60 km/h, brake to 36 at about 0.34 g, hold, and pick up again. No location. */
    private fun speeds(): List<Pair<Int, Boolean>> {
        val out = ArrayList<Pair<Int, Boolean>>()
        repeat(5) {
            repeat(20) { out += 60 to false }
            stopsAt += t + (out.size - 1) * 1_000L
            out += 48 to true; out += 36 to true
            repeat(3) { out += 36 to false }
            listOf(40, 44, 48, 52, 56).forEach { out += it to false }
        }
        repeat(10) { out += 60 to false }
        return out
    }

    private suspend fun seed(ctx: Context) {
        val samples = speeds().mapIndexed { i, (kmh, brake) ->
            Sample(rideId = 0, tMs = t + i * 1_000L, speedKmh = kmh, rpm = 4_000, throttlePct = null, gear = 3, brake = brake,
                fuelPct = 50, odoKm = 100.0 + i * 0.015, lat = null, lon = null, altM = null, batteryV = null, engineTempRaw = null)
        }
        val dao = PitwallDb.get(ctx).rides()
        rideId = dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t, endMs = samples.last().tMs), samples), samples)
    }

    @Test fun repeatedStopsGroupIntoOneRowThatOpens() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.ride(rideId))).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("moment-group").fetchSemanticsNodes().isNotEmpty() }

            // One row for the five firm stops; top speed, a one-off, stays a row of its own.
            rule.onAllNodesWithTag("moment-group").assertCountEquals(1)
            rule.onNodeWithTag("moment-group").performScrollTo()
            rule.onNodeWithText("Firm stops ×5", substring = true).assertExists()
            rule.onAllNodesWithText("Firm stop, 0.34 g", substring = true).assertCountEquals(0)
            rule.onAllNodesWithTag("moment").assertCountEquals(1)
            rule.onNodeWithText("Top speed", substring = true).assertExists()

            // Open it: each stop is listed, and tapping one moves the replay there.
            rule.onNodeWithTag("moment-group").performClick()
            rule.waitForIdle()
            rule.onAllNodesWithText("Firm stop, 0.34 g", substring = true).assertCountEquals(5)
            rule.onAllNodesWithTag("moment").assertCountEquals(6)
            rule.onAllNodesWithText("Firm stop, 0.34 g", substring = true).onFirst().performScrollTo().performClick()
            rule.waitForIdle()
            val first = stopsAt.first()
            // The jump lands on the stop's second, or the one before it when the float position rounds down.
            val shown = listOf(first, first - 1_000).any { at ->
                rule.onAllNodesWithText(Clock.format(Clock.hms, at)).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("the replay clock moved to the first firm stop", shown)

            // And it closes again.
            rule.onNodeWithTag("moment-group").performScrollTo().performClick()
            rule.waitForIdle()
            rule.onAllNodesWithTag("moment").assertCountEquals(1)
        }
    }
}
