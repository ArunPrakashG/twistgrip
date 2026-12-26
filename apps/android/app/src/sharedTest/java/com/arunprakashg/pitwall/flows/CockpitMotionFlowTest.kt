package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.designsystem.ReduceMotion
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The cockpit's self-test sweep when a bike connects, Reduce Motion, values that go stale when the frames stop, and warning tiles. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CockpitMotionFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    /** One frame from the real bike, as the link thread hands it to the screens. */
    private fun bikeFrame(speed: Int, rpm: Int = 4_000) = publish {
        FrameBuilder.live(frame, speed, 120_000, fuelPct = 60, topSpeedKmh = 80, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm)
    }

    /** The bike's status frame: battery volts and the engine light. */
    private fun statusFrame(batteryV: Int, mil: Boolean) = publish {
        FrameBuilder.status(frame, gear = 3, engineTempC = 80, batteryV = batteryV, mil = mil)
    }

    private fun publish(build: () -> Unit) = rule.runOnUiThread {
        build()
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
        rule.mainClock.advanceTimeUntil(1_000) { rule.onAllNodesWithTagExists("self-test") }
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

    /** A small phone with navigation buttons (#230): the last tiles once kept their labels and lost their values. */
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun everythingFitsOnASmallPhone() {
        ReduceMotion.forced = true
        bikeFrame(speed = 40)
        openCockpit()
        rule.waitForIdle()
        fun box(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val end = rule.onNodeWithText("Hold to leave cockpit", useUnmergedTree = true).getUnclippedBoundsInRoot().top
        val fuel = box("60")
        assertTrue("the fuel figure is ${fuel.bottom - fuel.top} high", fuel.bottom - fuel.top >= 14.dp)
        assertTrue("it ends at ${fuel.bottom}, the button's text starts at $end", fuel.bottom < end)
        assertTrue(box("FUEL").bottom <= fuel.top + 2.dp)
        assertTrue(rule.onNodeWithTag("eco-bar").getUnclippedBoundsInRoot().bottom <= box("THIS RIDE").top)

        // The focus layout too, which once lost its last tile.
        rule.onNodeWithContentDescription("Focus layout").performClick()
        rule.waitForIdle()
        assertTrue(rule.onNodeWithTag("eco-bar").getUnclippedBoundsInRoot().bottom <= box("RANGE").top)
        val ride = box("THIS RIDE")
        assertTrue("THIS RIDE is ${ride.bottom - ride.top} high", ride.bottom - ride.top >= 6.dp)
        assertTrue(box("60").bottom <= ride.top)
        assertTrue(ride.bottom + 14.dp < end)
    }

    @Test fun engineAndBatteryTilesShowOnlyWhenSomethingIsWrong() {
        ReduceMotion.forced = true   // no sweep or crossfade in the way
        bikeFrame(speed = 40)
        openCockpit()
        rule.mainClock.autoAdvance = false
        fun shown(tag: String) = rule.onAllNodesWithTagExists(tag)
        fun ride(ms: Long) = rule.mainClock.advanceTimeBy(ms)

        // No status frame yet: the bike hasn't said, so no warning and no "Normal" either. The usual four tiles.
        ride(1_000)
        for (label in listOf("THIS RIDE", "RANGE", "FUEL", "TOP SPEED")) rule.onNodeWithText(label).assertExists()
        assertFalse(shown("cockpit-engine")); assertFalse(shown("cockpit-battery"))
        rule.onNodeWithText("Normal").assertDoesNotExist()

        // 14 V and the light off, for a good while: still nothing to say.
        statusFrame(batteryV = 14, mil = false)
        ride(40_000)
        assertFalse(shown("cockpit-engine")); assertFalse(shown("cockpit-battery"))

        // The engine light with the engine running: not straight away, since every start lights it for a moment.
        statusFrame(batteryV = 14, mil = true)
        ride(5_000)
        assertFalse(shown("cockpit-engine"))
        ride(6_000)
        rule.onNodeWithTag("cockpit-engine").assert(hasText("Check"))
        assertFalse(shown("cockpit-battery"))
        rule.onNodeWithText("TOP SPEED").assertExists()

        // 12 V at riding revs is a battery not charging, after the alert's 30 s.
        statusFrame(batteryV = 12, mil = true)
        ride(20_000)
        assertFalse(shown("cockpit-battery"))
        ride(11_000)
        rule.onNodeWithTag("cockpit-battery").assert(hasText("12"))

        // Easing to idle revs, and a reading flicking up to 13 and back, don't make it blink.
        bikeFrame(speed = 0, rpm = 1_400)
        ride(10_000)
        statusFrame(batteryV = 13, mil = true); ride(1_000)
        statusFrame(batteryV = 12, mil = true); ride(1_000)
        statusFrame(batteryV = 13, mil = true); ride(1_000)
        statusFrame(batteryV = 12, mil = true); ride(10_000)
        assertTrue(shown("cockpit-battery"))

        // The link drops: nothing is known now, so neither tile stays to warn about it.
        rule.runOnUiThread { Live.switchTo(Source.None) }
        ride(100)
        assertFalse(shown("cockpit-engine")); assertFalse(shown("cockpit-battery"))

        // A new link, still with the same faults: they show again once they have held.
        telemetry.reset()
        bikeFrame(speed = 40)
        statusFrame(batteryV = 12, mil = true)
        ride(31_000)
        assertTrue(shown("cockpit-engine")); assertTrue(shown("cockpit-battery"))

        // Charging again and the light off: both tiles go once that has held, and the four are back.
        bikeFrame(speed = 40)
        statusFrame(batteryV = 14, mil = false)
        ride(2_000)
        assertTrue(shown("cockpit-engine")); assertTrue(shown("cockpit-battery"))
        ride(5_000)
        assertFalse(shown("cockpit-engine")); assertFalse(shown("cockpit-battery"))
        rule.onNodeWithText("FUEL").assertExists()
        rule.mainClock.autoAdvance = true
    }
}

private fun AndroidComposeTestRule<*, *>.onAllNodesWithTagExists(tag: String) =
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
