package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Health and fuel, read from the demo bike, and a fill-up logged by hand. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class BikeCareFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    // A full tank logged 300 km before the rider's bike was last seen, so the next fill-up has a leg to measure.
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        LastKnown.follow(ctx)
        LastKnown.offer(123_450, 50, 150, 12, 0)
        runBlocking { PitwallDb.get(ctx).garage().insert(FillUp(atMs = System.currentTimeMillis() - 86_400_000L * 9, odoKm = 12_045.0, litres = 10.5, full = true)) }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun riderChecksHealthThenLogsAFillUp() {
        rule.onNodeWithTag("demo-toggle").scrollTap()

        // Health: battery charging with the engine running, and the sensors fine, so one line that opens to the rows.
        // The brake switch waits for a press.
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithTag("health").assertExists()
        rule.waitUntil(15_000) { rule.onAllNodes(hasContentDescription("Battery 14 volts, charging")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(15_000) { rule.onAllNodesWithTextCompat("3 sensors OK").isNotEmpty() }
        rule.onNodeWithText("Side-stand sensor").assertDoesNotExist()
        rule.onNodeWithTag("sensors-ok").scrollTap()
        rule.onNodeWithText("Side-stand sensor").performScrollTo().assertExists()
        // The tyres have a card of their own.
        rule.onNodeWithTag("tyres-title").performScrollTo().assertTextEquals("Both tyres fine")
        // No trend before a few days of riding, and the bike's details are on Your bike now.
        rule.onNodeWithTag("battery-trend").assertDoesNotExist()
        rule.onNodeWithText("About this bike").assertDoesNotExist()
        rule.onNodeWithText("Demo bike: every value here is invented.").performScrollTo().assertExists()
        rule.onNodeWithContentDescription("Back").scrollTap()

        // Fuel: the upright reading. Why the stand reads high sits behind the ⓘ by the stand switch.
        rule.onNodeWithTag("garage-tank").scrollTap()
        rule.onNodeWithTag("fuel").assertExists()
        // The demo bike starts on its stand, so the upright reading comes a few seconds in.
        rule.waitUntil(15_000) { rule.onAllNodes(hasContentDescription("Fuel 64 percent", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("why-stand").assertDoesNotExist()
        rule.onNodeWithContentDescription("About the side-stand reading").scrollTap()
        rule.onNodeWithText("Why the stand reads high").performScrollTo().assertExists()
        // Economy lives on Insights, and the burn calibration on Diagnostics.
        rule.onNodeWithTag("economy-chart").assertDoesNotExist()
        rule.onNodeWithTag("fuel-calibration").assertDoesNotExist()

        // Log 10 litres at ₹ 105 in the fill-up sheet; the odometer is where the rider's bike last stood. 300 km on 10 litres is 30 km/l.
        rule.onNodeWithTag("fill-log").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("log-fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("fill-amount").performScrollTo().performTextInput("1050")
        // The price arrives filled in with today's Bengaluru price; the rider types what they paid.
        rule.onNodeWithTag("fill-price").assert(hasText("111.68"))
        rule.onNodeWithTag("fill-price").performTextReplacement("105")
        rule.onNodeWithTag("fill-litres").assertTextEquals("10.00 L")
        rule.onNodeWithText("Save fill-up").scrollTap()
        // Saving closes the sheet, and the fill-up is in the list.
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("log-fill-sheet")).fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCompat("300 km since the last fill").isNotEmpty() }
        rule.onNodeWithText("₹\u00A01,050 · 30.0 km/l").performScrollTo().assertExists()
        rule.onNodeWithContentDescription("Back").scrollTap()

        // Your bike: the demo's VIN and Bluetooth address masked, and marked as demo.
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithTag("about-bike").performScrollTo()
        rule.onNodeWithText("•••••••••••• 001").performScrollTo().assertExists()
        // The toggle shows them in full and masks them again.
        rule.onNodeWithTag("about-reveal").performScrollTo().performClick()
        rule.onNodeWithText(com.arunprakashg.pitwall.protocol.DemoRide.VIN).performScrollTo().assertExists()
        rule.onNodeWithText("•••••••••••• 001").assertDoesNotExist()
        rule.onNodeWithTag("about-reveal").performScrollTo().performClick()
        rule.onNodeWithText("•••••••••••• 001").performScrollTo().assertExists()
        rule.onNodeWithText("Demo bike: every value here is invented.").performScrollTo().assertExists()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTextCompat(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes()
}
