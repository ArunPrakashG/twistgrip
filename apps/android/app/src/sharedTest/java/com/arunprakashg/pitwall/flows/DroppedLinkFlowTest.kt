package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A ride the phone lost the bike in the middle of says so on its page, and counts what it can. */
@RunWith(AndroidJUnit4::class)
class DroppedLinkFlowTest {

    private val t0 = earlierToday(60)

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx: Context -> runBlocking { seed(ctx) } })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    /** 5 minutes at 60 km/h, 5 more with the link down while the gauge went from 58% to 55%, and 5 more. */
    private suspend fun seed(ctx: Context) {
        val samples = ((0..300) + (600..900)).map { s ->
            Sample(0, t0 + s * 1_000L, speedKmh = 60, rpm = 5_000, throttlePct = 30, gear = 4, brake = false, fuelPct = 60 - s / 120, odoKm = 5_000 + s / 60.0)
        }
        PitwallDb.get(ctx).rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t0), samples), samples)
    }

    @Test fun theRidePageSaysWhatThePhoneMissed() {
        val r = runBlocking { PitwallDb.get(freshApp.context).rides().allFinished() }.single()
        assertEquals(15.0, r.distanceKm, 0.01)
        assertEquals(900L, r.durationS)
        assertEquals("the gauge's drop with the link down counts", 7, r.fuelUsedPct)

        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
        rule.onAllNodesWithTag("ride-row").onFirst().tap()
        rule.awaitNode(hasTestTag("ride-unheard"))
        rule.onNodeWithTag("ride-unheard").performScrollTo()
        rule.onNode(hasText("5.0 km of this was ridden while the phone wasn't connected, over 5 min.", substring = true)).assertExists()
        // Riding all the way, so nothing calls it a stop.
        assertEquals(0, rule.onAllNodesWithTag("ride-stops").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithTag("legs").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("Stopped for", substring = true)).fetchSemanticsNodes().size)

        // The replay goes over the silence instead of sitting in it: at a minute a second, 15 minutes with 5 left out.
        rule.onNode(hasContentDescription("Play replay")).performScrollTo().performClick()
        rule.waitUntil(20_000) { rule.onAllNodes(hasContentDescription("Play replay")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(rule.onAllNodesWithTag("replay-charts").fetchSemanticsNodes().isNotEmpty())
    }
}
