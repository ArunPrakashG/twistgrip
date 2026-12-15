package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A ride from start to logbook: the demo bike rides for over a minute, the rider stops it,
 * and the ride is in the logbook with its route and a replay, until they delete it.
 * Runs in real time, so it takes a little over a minute.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RideLogbookFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun demoRideIsRecordedReplayedAndDeleted() {
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("logbook").performScrollToNode(hasText("No rides yet", substring = true))

        // Ride the demo bike for a little over a minute (it pulls away after 8 s), then park it.
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("demo-toggle").scrollTap()
        val t0 = System.currentTimeMillis()
        rule.waitUntil(90_000) { System.currentTimeMillis() - t0 > 75_000 }
        rule.onNodeWithTag("demo-banner-stop").tap()

        // The ride lands in the logbook, marked as demo data.
        rule.tab("Logbook").performClick()
        rule.waitUntil(15_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess
        }
        rule.onNodeWithTag("demo-mark", useUnmergedTree = true).assertContentDescriptionEquals("Demo")
        rule.onNodeWithTag("ride-row").tap()

        // Detail: distance, the invented GPS route, and a replay that scrubs through the ride.
        rule.onNodeWithTag("ride-detail").assertExists()
        rule.onNode(hasContentDescription("kilometres ridden", substring = true)).assertExists()
        rule.onNodeWithContentDescription("Route of the ride").assertExists()
        rule.onNodeWithTag("replay-chart").performScrollTo().performTouchInput { click(centerLeft) }
        rule.onNode(hasContentDescription("Replay 0 kilometres per hour").or(hasContentDescription("Replay", substring = true))).assertExists()
        rule.onNodeWithTag("replay-chart").performTouchInput { click(center) }
        rule.onNode(speedAtLeast(20)).assertExists()

        // Hold to delete: back to an empty logbook.
        rule.hold(rule.onNodeWithText("Hold to delete ride").performScrollTo())
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("logbook")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("ride-row")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("logbook").performScrollToNode(hasText("No rides yet", substring = true))
    }

    private fun speedAtLeast(min: Int) = androidx.compose.ui.test.SemanticsMatcher("replay speed ≥ $min") { node ->
        node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription) { null }
            ?.firstOrNull()?.let { Regex("""Replay (\d+) kilometres per hour""").matchEntire(it) }
            ?.groupValues?.get(1)?.toInt()?.let { it >= min } == true
    }
}
