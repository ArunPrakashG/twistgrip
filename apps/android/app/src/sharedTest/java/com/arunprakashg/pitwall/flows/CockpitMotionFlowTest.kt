package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The cockpit's self-test sweep when a bike connects, Reduce Motion, and values that go stale when the frames stop. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CockpitMotionFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    /** One frame from the real bike, as the link thread hands it to the screens. */
    private fun bikeFrame(speed: Int) = rule.runOnUiThread {
        FrameBuilder.live(frame, speed, 120_000, fuelPct = 60, topSpeedKmh = 80, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 4_000)
        val now = System.currentTimeMillis()
        if (FrameDecoder.decode(frame, telemetry, now)) {
            if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
            Live.countFrame(Source.Bike)
            Live.publish(telemetry, Source.Bike)
        }
    }

    private fun openCockpit() {
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
    }

    @Test fun theGaugeSweepsWhenABikeConnectsUnlessMotionIsReduced() {
        ReduceMotion.forced = false
        openCockpit()
        rule.onNodeWithTag("self-test").assertDoesNotExist()

        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { Live.switchTo(Source.Bike) }
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("self-test").assertExists()
        rule.onNodeWithText("SELF-TEST").assertExists()
        // 820 ms out to the limiter and 640 ms back, then the live scale returns.
        rule.mainClock.advanceTimeBy(1_600)
        rule.onNodeWithTag("self-test").assertDoesNotExist()
        rule.onNodeWithText("× 1000 RPM").assertExists()

        // With animations removed, the next connect skips the sweep.
        rule.runOnUiThread { ReduceMotion.forced = true; Live.switchTo(Source.None) }
        rule.mainClock.advanceTimeBy(100)
        rule.runOnUiThread { Live.switchTo(Source.Bike) }
        rule.mainClock.advanceTimeBy(200)
        rule.onNodeWithTag("self-test").assertDoesNotExist()
        rule.mainClock.autoAdvance = true
    }

    @Test fun valuesDimAndSayHowOldTheyAreWhenTheFramesStop() {
        ReduceMotion.forced = true   // no sweep in the way
        bikeFrame(speed = 42)
        openCockpit()
        rule.onNodeWithTag("stale-note").assertDoesNotExist()

        // The cluster goes quiet: after 3 s the cockpit says when it last heard from it.
        rule.waitUntil(8_000) { rule.onAllNodesWithTagExists("stale-note") }
        rule.onNode(hasText("LAST FRAME", substring = true), useUnmergedTree = true).assertExists()

        // A fresh frame and it is live again.
        bikeFrame(speed = 43)
        rule.waitUntil(3_000) { !rule.onAllNodesWithTagExists("stale-note") }
    }
}

private fun AndroidComposeTestRule<*, *>.onAllNodesWithTagExists(tag: String) =
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
