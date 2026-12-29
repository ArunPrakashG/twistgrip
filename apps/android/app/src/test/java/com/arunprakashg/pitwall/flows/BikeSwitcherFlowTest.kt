package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Two bikes: the Garage's name switches between them by hand, and the app moves by itself to the one that turns on. */
@RunWith(AndroidJUnit4::class)
class BikeSwitcherFlowTest {
    private val rtr = "AA:BB:CC:00:0A:1B"
    private val rr = "AA:BB:CC:00:0C:3D"

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking {
            Bikes.add(ctx, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id)
            Bikes.add(ctx, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "Weekend RR", Models.RR_310.id)
        }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun open() {
        rule.waitUntil(20_000) { count("garage-bike-more") == 1 }
        rule.onNodeWithTag("garage-bike").tap()
        rule.waitUntil(5_000) { count("switch-bike") == 2 }
    }

    @After fun putBack() { BikeRepository.linkFlow.value = LinkState.DISCONNECTED; Bikes.switched.value = null }

    @Test fun theNameInTheGarageSwitchesBikes() {
        open()
        rule.onNodeWithText("You don't have to switch by hand. When a bike you've paired turns on, Twistgrip moves to it.").assertExists()
        rule.onNode(hasContentDescription("My RTR 310", substring = true).and(hasTestTag("switch-bike"))).tap()
        rule.waitUntil(5_000) { settings.modelId == Models.RTR_310.id && count("bike-switcher") == 0 }
        rule.onNodeWithTag("garage-bike-name", useUnmergedTree = true).assertTextEquals("My RTR 310")
        assertTrue(rtr.equals(settings.bikeAddress, ignoreCase = true))
        // Switched by hand, there is nothing to announce.
        rule.onNodeWithTag("switched-strip").assertDoesNotExist()
    }

    @Test fun theBikeThatTurnsOnBecomesTheOneShownAndSaysSo() {
        rule.waitUntil(20_000) { count("garage-bike-more") == 1 }
        assertTrue(runBlocking { Bikes.heard(freshApp.context, rtr) })
        rule.waitUntil(5_000) { count("switched-strip") == 1 }
        rule.onNodeWithText("Switched to My RTR 310", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("garage-bike-name", useUnmergedTree = true).assertTextEquals("My RTR 310")
        // It goes away by itself.
        rule.waitUntil(15_000) { rule.mainClock.advanceTimeBy(1_000); count("switched-strip") == 0 }

        // Connected to it, the other one turning on changes nothing, and it can't be picked by hand either.
        rule.runOnUiThread { BikeRepository.linkFlow.value = LinkState.STREAMING }
        assertFalse(runBlocking { Bikes.heard(freshApp.context, rr) })
        assertEquals(Models.RTR_310.id, settings.modelId)
        open()
        rule.onNode(hasContentDescription("My RTR 310, Connected")).assertExists()
        rule.onNode(hasContentDescription("Weekend RR", substring = true).and(hasTestTag("switch-bike"))).assertIsNotEnabled()
        rule.onNodeWithText("You can switch once My RTR 310 is off, so a ride never lands on the wrong bike.").assertExists()
    }

    /** With one bike there is nothing to switch to: the name opens Your bike. */
    @Test fun withOneBikeTheNameOpensItsPage() {
        runBlocking { Bikes.active(freshApp.context)?.let { Bikes.forgotten(freshApp.context, it) } }
        rule.waitUntil(5_000) { count("garage-bike-more") == 0 }
        rule.onNodeWithTag("garage-bike").tap()
        rule.awaitNode(hasTestTag("your-bike"))
        rule.onAllNodesWithTag("bike-switcher").assertCountEquals(0)
    }

    @Test @Config(qualifiers = "w360dp-h740dp") fun theListFitsANarrowPhoneWithLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        open()
        rule.assertTextFits("bike-switcher", atLeast = 5)
    }
}
