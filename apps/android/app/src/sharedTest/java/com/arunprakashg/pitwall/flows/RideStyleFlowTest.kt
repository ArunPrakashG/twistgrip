package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsActions
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * How a ride was ridden: hard stops in the ride and the month, the rider score, and the live economy bar.
 * The ride is invented: five cycles of a minute, each a cruise at 60 km/h, the throttle shut, a stop from
 * 60 to 0 in two seconds with the brake on (0.85 g, 17 m), a moment at rest and a pull away.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RideStyleFlowTest {

    private val rideStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private suspend fun seed(ctx: Context) {
        val samples = (0 until 300).map { i ->
            val k = i % 60
            val (speed, throttle, rpm, gear, brake) = when {
                k < 38 -> Row5(60, 15, 4_500, 4, false)
                k < 41 -> Row5(60, 0, 3_800, 4, false)
                k == 41 -> Row5(60, 0, 3_800, 4, true)
                k == 42 -> Row5(30, 0, 3_000, 3, true)
                k == 43 -> Row5(0, 0, 1_400, 0, true)
                k < 48 -> Row5(0, 0, 1_400, 0, false)
                else -> { val n = k - 47; Row5(n * 5, 50, 5_000, 1 + n / 4, false) }
            }
            Sample(0, rideStart + i * 1_000L, speedKmh = speed, rpm = rpm, throttlePct = throttle, gear = gear,
                brake = brake, fuelPct = 60, odoKm = 12_000.0 + i * 0.012)
        }
        PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = rideStart, endMs = rideStart + 299_000, durationS = 299, distanceKm = 3.6,
                maxSpeedKmh = 60, avgSpeedKmh = 43, maxRpm = 5_000, brakeCount = 5, hasRoute = false),
            samples,
        )
    }

    private data class Row5(val speed: Int, val throttle: Int, val rpm: Int, val gear: Int, val brake: Boolean)

    @Test fun theRideShowsItsHardStopsAndAScore() {
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row"))
        rule.onNodeWithTag("ride-row").tap()
        rule.onNodeWithTag("ride-detail").assertExists()

        // The score is worked out after the page opens.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("ride-score").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("ride-score").performScrollTo().assertExists()
        // The five stops share one row (#65); opening it lists each.
        rule.onNodeWithText("Panic stops\u00A0×5", substring = true).performScrollTo().performClick()
        val stops = rule.onAllNodesWithText("Panic stop, 0.85 g").fetchSemanticsNodes().size
        assertEquals("one hard stop per cycle", 5, stops)
        // Each stop is 60 to 0 in 2 s and covers 17 m.
        assertEquals(5, rule.onAllNodesWithText("60 to 0 km/h in 2 s, 17 m", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun insightsRateTheMonthAndCountTheStops() {
        rule.tab("Insights").performClick()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("insight-score")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("insight-score").performScrollTo().assertExists()
        // Every stop was preceded by a closed throttle, so anticipation is full marks. Each part has its own bar.
        rule.onNode(hasContentDescription("Anticipation 100 out of 100")).performScrollTo().assertExists()
        // Nothing was ridden last month, so there is no change to show and nothing moved it.
        rule.onNodeWithTag("score-delta").assertDoesNotExist()
        // The scores' meaning is behind the bars, not spread through the page.
        rule.onNodeWithText("A guide, not a measurement", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("score-all").scrollTap()
        rule.onNodeWithText("A guide, not a measurement", substring = true).performScrollTo().assertExists()
        rule.onNodeWithTag("score-anticipation").assert(hasContentDescription("Anticipation 100 out of 100"))
        // The sheet is a window of its own, so the activity's back press doesn't reach it.
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss), useUnmergedTree = true).performSemanticsAction(SemanticsActions.Dismiss)
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("score-sheet")).fetchSemanticsNodes().isEmpty() }
        // Stopping distance: from 60 km/h the bike takes 17 m, against 18 m for a 0.8 g stop; the grip used is 100%.
        val stop = "From 50–70 kilometres per hour you typically stop in 17 metres; a hard stop needs 18"
        rule.onNodeWithTag("insight-stopping").performScrollTo().assert(hasContentDescription(stop, substring = true))
        rule.onNodeWithTag("insight-braking").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("braking-page")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("hardest 0.85\u00A0g")).performScrollTo().assertExists()
        rule.onNodeWithTag("stop-band-50").performScrollTo().assert(hasContentDescription(stop))
        rule.onNode(hasContentDescription("Grip used in emergencies. 100 percent")).assertExists()
    }

    @Test fun theLiveEconomyBarFollowsTheRiding() {
        val telemetry = Telemetry()
        val frame = ByteArray(Frame.SIZE)
        fun bikeFrame(speed: Int, rpm: Int, throttle: Int) = rule.runOnUiThread {
            FrameBuilder.live(frame, speed, 120_000, fuelPct = 60, topSpeedKmh = 80, throttlePct = throttle, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm)
            if (FrameDecoder.decode(frame, telemetry, System.currentTimeMillis())) {
                if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
                Live.countFrame(Source.Bike)
                Live.publish(telemetry, Source.Bike)
            }
        }
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        // Stopped: nothing to coach.
        rule.onNode(hasTestTag("eco-bar")).assertExists()
        rule.onNode(hasContentDescription("Economy: --")).assertExists()

        // Cruising at the sweet spot on light throttle and mid revs.
        bikeFrame(60, 4_000, 15)
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Economy: economical")).fetchSemanticsNodes().isNotEmpty() }

        // Flat out in a low gear: thirsty.
        bikeFrame(35, 9_500, 95)
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Economy: thirsty")).fetchSemanticsNodes().isNotEmpty() }
    }
}
