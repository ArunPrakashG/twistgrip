package com.arunprakashg.pitwall.flows

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Functional flows: the whole app, launched as a rider would, fed by the demo bike.
 * No mocks; the demo ride goes through the same decoder and live store as the bike.
 * Shared source: runs on Robolectric (`testDebugUnitTest`) and on a device (`connectedDebugAndroidTest`).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DemoRideFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun speedAbove(min: Int) = SemanticsMatcher("speed above $min") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?.let { Regex("""(\d+) kilometres per hour""").matchEntire(it)?.groupValues?.get(1)?.toInt() }
            ?.let { it > min } == true
    }

    @Test fun riderExploresWithDemoBikeThenLeavesCockpit() {
        // Garage first, nothing paired.
        rule.onNodeWithTag("garage").assertExists()
        rule.onNodeWithText("No bike paired yet").assertExists()

        // Turn on the demo bike: the garage starts showing bike data, and one banner says it's the demo.
        rule.onNodeWithTag("demo-toggle").scrollTap()
        rule.onNodeWithTag("demo-banner").assertExists()
        rule.onNodeWithText("Demo bike · invented data").assertExists()
        rule.onNodeWithTag("demo-toggle").assertDoesNotExist()
        rule.onNodeWithContentDescription("Demo bike, invented data").assertExists()
        rule.onNodeWithText("Ready to ride").assertExists()
        // The banner follows the tabs.
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("demo-banner").assertExists()
        rule.tab("Garage").performClick()

        // Into the cockpit: no banner there, the cockpit's own DEMO chip says it. The demo ride pulls away after its idle and the speed climbs.
        rule.onNodeWithTag("ride-status").scrollTap()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.onNodeWithTag("demo-banner").assertDoesNotExist()
        rule.onNodeWithText("DEMO").assertExists()
        rule.waitUntil(30_000) { rule.onAllNodes(speedAbove(20)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Gear", substring = true).or(hasContentDescription("Neutral"))).assertExists()

        // Focus layout keeps speed and gear, drops the arc.
        rule.onNodeWithContentDescription("Focus layout").performClick()
        rule.onNodeWithContentDescription("Full layout").assertExists()
        rule.onNode(speedAbove(0)).assertExists()

        // A tap is not enough to leave; a full hold is.
        val leave = rule.onNodeWithText("Hold to leave cockpit")
        leave.performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.hold(leave)   // the cockpit closes while the finger is still down
        rule.onNodeWithTag("garage").assertExists()
        rule.onNodeWithTag("cockpit").assertDoesNotExist()

        // Stop ends the demo: the banner goes and the garage offers the demo again. A tap through the click
        // action, since the hold above still has its finger down.
        rule.onNodeWithTag("demo-banner").assertExists()
        rule.onNodeWithTag("demo-banner-stop").tap()
        rule.onNodeWithTag("demo-banner").assertDoesNotExist()
        rule.onNodeWithText("Explore with a demo bike").performScrollTo().assertExists()
    }

    @Test fun cockpitWithoutABikeSaysSo() {
        rule.onNodeWithTag("bottom-bar").assertExists()
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit").assertExists()
        rule.onNodeWithText("NO BIKE").assertExists()
        rule.onNodeWithContentDescription("0 kilometres per hour").assertExists()
    }

    @Test fun tabsMoveBetweenGarageLogbookAndSettings() {
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("garage").assertDoesNotExist()
        rule.tab("Settings").performClick()
        rule.onAllNodes(hasText("Pair your bike")).onFirst().assertExists()
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage").assertExists()
    }
}
