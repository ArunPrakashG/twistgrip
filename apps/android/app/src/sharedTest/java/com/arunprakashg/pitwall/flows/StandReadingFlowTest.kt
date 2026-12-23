package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The gauge reads high on the side stand, so every page keeps the upright reading, as Fuel and the widget do. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StandReadingFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    private fun bike(build: (ByteArray) -> Unit) = rule.runOnUiThread {
        build(frame)
        if (FrameDecoder.decode(frame, telemetry, System.currentTimeMillis()) && telemetry.changed != 0L) {
            if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
            Live.publish(telemetry, Source.Bike)
        }
    }

    private fun stand(down: Boolean) = bike { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 12, sideStandDown = down) }

    private fun gauge(fuelPct: Int, rangeKm: Int) {
        bike { FrameBuilder.live(it, 0, 120_000, fuelPct = fuelPct, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0) }
        bike { FrameBuilder.trip(it, rangeKm = rangeKm, tripDeciKm = 0, tripHours = 0, tripMinutes = 0, tripKmpl = 34) }
    }

    private fun onPage(tag: String, text: String) = rule.onNode(hasText(text).and(hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true)

    private fun cockpitShows(fuel: String, range: String) {
        rule.tab("Cockpit").performClick()
        onPage("cockpit", fuel).assertExists()
        onPage("cockpit", range).assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test fun everyPageKeepsTheUprightReading() {
        // Last night, upright: 36% and 122 km. This morning the bike wakes on its stand and says 44% and 156 km,
        // before it has said that its stand is down.
        LastKnown.offer(odo = 120_000, fuel = 36, range = 122, battery = 12, service = 0, now = System.currentTimeMillis() - 10 * 3_600_000L)
        gauge(fuelPct = 44, rangeKm = 156)
        stand(down = true)
        gauge(fuelPct = 45, rangeKm = 157)

        // Garage keeps last night's reading, says why, and the high one never becomes the remembered one.
        onPage("garage-range", "122").assertExists()
        rule.onNodeWithText("On the side stand. Last upright reading", useUnmergedTree = true).assertExists()
        rule.onNode(hasContentDescription("Fuel 36 percent, 122 km range, last read upright")).assertExists()
        assertEquals(36, LastKnown.fuelPct.intValue)
        assertEquals(122, LastKnown.rangeKm.intValue)

        // Fuel asks for the bike to be lifted.
        rule.onNodeWithTag("garage-tank").scrollTap()
        rule.onNodeWithText("Lift the bike off its stand to read the fuel").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

        // Off the stand: the real level, on every page.
        stand(down = false)
        gauge(fuelPct = 35, rangeKm = 120)
        onPage("garage-range", "120").assertExists()
        rule.onNodeWithTag("garage-last-read", useUnmergedTree = true).assertDoesNotExist()
        cockpitShows("35", "120")

        // Back on the stand at a stop: nothing jumps up.
        stand(down = true)
        gauge(fuelPct = 43, rangeKm = 155)
        onPage("garage-range", "120").assertExists()
        rule.onNode(hasContentDescription("Fuel 35 percent, 120 km range")).assertExists()
        cockpitShows("35", "120")
    }
}
