package com.arunprakashg.pitwall.flows

import android.os.Build
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.designsystem.Accent
import com.arunprakashg.pitwall.live.DemoBike
import com.arunprakashg.pitwall.ui.Appearance
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A fresh install: welcome, permissions, pairing, a first look at the bike, then accent and name. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FirstRunFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(onboarded = false)
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    private fun waitForTag(tag: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun demoBikeSkipsStraightToTheGarage() {
        rule.onNodeWithTag("firstrun-welcome").assertExists()
        rule.onNodeWithTag("bottom-bar").assertDoesNotExist()

        rule.onNodeWithTag("firstrun-demo").performClick()
        waitForTag("garage")
        rule.onNodeWithText("Stop the demo bike").performScrollTo().assertExists()
        assertTrue(settings.onboarded)
        assertTrue(settings.demoBike)
    }

    /** Android 12 has no notification permission, so the step shows two cards. */
    @Config(sdk = [31])
    @Test fun androidTwelveAsksForTwoPermissions() {
        assumeTrue(Build.VERSION.SDK_INT < 33)   // a real device on 13 or later runs the three-card test instead
        rule.onNodeWithTag("firstrun-pair").performClick()
        waitForTag("firstrun-permissions")
        rule.onNodeWithText("Two permissions, each with a job").assertExists()
        rule.onAllNodesWithText("Allowed", useUnmergedTree = true).assertCountEquals(2)
        rule.onNodeWithText("Notifications").assertDoesNotExist()
        rule.onNodeWithTag("firstrun-continue").performClick()
        waitForTag("firstrun-model")
    }

    @Test fun riderPairsMeetsTheBikeAndMakesItTheirs() {
        rule.onNodeWithTag("firstrun-pair").performClick()

        // Permissions are already granted here, so every card reads Allowed and Continue is live.
        waitForTag("firstrun-permissions")
        rule.onNodeWithText("Three permissions, each with a job").assertExists()
        rule.onAllNodesWithText("Allowed", useUnmergedTree = true).assertCountEquals(3)
        rule.onNodeWithTag("firstrun-continue").performClick()

        // Which bike: an untested model can be picked and says so.
        waitForTag("firstrun-model")
        rule.onNodeWithTag("model-rtr160-180").scrollTap()
        rule.onNodeWithTag("model-untested-note").assertExists()
        assertEquals("rtr160-180", settings.modelId)
        rule.onNodeWithTag("model-rr310").scrollTap()
        rule.onNodeWithTag("model-untested-note").assertExists()
        assertEquals("rr310", settings.modelId)
        rule.onNodeWithText("Continue with RR 310").assertExists()
        rule.onNodeWithTag("firstrun-model-continue").performClick()

        // Pairing: the system picker can't be driven from a test, so the bike links the way the
        // service would report it, with the demo bike supplying the frames. Demo MAC only.
        waitForTag("firstrun-pairing")
        rule.onNodeWithText("Find your bike").assertExists()
        rule.onNodeWithTag("pair-connect").assertExists()
        settings.bikeAddress = DEMO_MAC
        settings.bikeName = "RTR 310"
        BikeRepository.linkFlow.value = LinkState.CONNECTING
        rule.waitUntil(5_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Connecting")).fetchSemanticsNodes().isNotEmpty() }
        DemoBike.start()
        BikeRepository.linkFlow.value = LinkState.STREAMING
        rule.waitUntil(10_000) { rule.onAllNodes(androidx.compose.ui.test.hasText("Connected")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("00:01", useUnmergedTree = true).assertExists()   // the cluster, by the end of its MAC
        rule.onNodeWithTag("pair-next").performClick()

        // First contact: the bike's own numbers.
        waitForTag("firstrun-firstcontact")
        rule.onNodeWithTag("firstcontact-facts").performScrollTo().assertExists()
        rule.onNodeWithTag("firstcontact-next").performClick()

        // Personalize: accent, name, theme.
        waitForTag("personalize")
        rule.onNodeWithTag("accent-Ice").scrollTap()
        rule.onNodeWithTag("personalize-name").performScrollTo().performTextReplacement("Demo Rider!")
        rule.onNodeWithText("Shows “Demo Rider” on the cluster at switch-on").assertExists()
        rule.onNodeWithTag("theme-Sunlight").scrollTap()
        rule.onNodeWithTag("personalize-done").performClick()

        waitForTag("garage")
        assertTrue(settings.onboarded)
        assertEquals("Ice", settings.accent)
        assertEquals(Accent.Ice, Appearance.accent)
        assertEquals("Demo Rider!", settings.riderName)   // the one name keeps it; the cluster gets plain letters
        assertEquals("Sunlight", settings.cockpitTheme)
        assertEquals(DEMO_MAC, settings.bikeAddress)
        assertEquals("rr310", settings.modelId)
    }

    @Test fun pairingCanWaitUntilLater() {
        rule.onNodeWithTag("firstrun-pair").performClick()
        waitForTag("firstrun-continue")
        rule.onNodeWithTag("firstrun-continue").performClick()
        waitForTag("firstrun-model-continue")
        rule.onNodeWithTag("firstrun-model-continue").performClick()
        waitForTag("pair-skip")
        rule.onNodeWithTag("pair-skip").performClick()

        // Straight to Personalize; Back returns to pairing, not to a bike that was never met.
        waitForTag("personalize")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForTag("firstrun-pairing")
        rule.onNodeWithTag("pair-skip").performClick()
        waitForTag("personalize-done")
        rule.onNodeWithTag("personalize-done").performClick()

        waitForTag("garage")
        rule.onNodeWithText("No bike paired yet").assertExists()
        assertTrue(settings.onboarded)
        assertFalse(settings.demoBike)
        assertNull(settings.bikeAddress)
    }

    @Test fun firstContactOpensDiagnosticsAndComesBack() {
        rule.onNodeWithTag("firstrun-pair").performClick()
        waitForTag("firstrun-continue")
        rule.onNodeWithTag("firstrun-continue").performClick()
        waitForTag("firstrun-model-continue")
        rule.onNodeWithTag("firstrun-model-continue").performClick()
        waitForTag("firstrun-pairing")
        settings.bikeAddress = DEMO_MAC
        DemoBike.start()
        BikeRepository.linkFlow.value = LinkState.STREAMING
        waitForTag("pair-next")
        rule.onNodeWithTag("pair-next").performClick()

        waitForTag("firstcontact-diagnostics")
        rule.onNodeWithTag("firstcontact-diagnostics").performClick()
        waitForTag("diagnostics")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForTag("firstrun-firstcontact")
    }

    private companion object {
        const val DEMO_MAC = "02:00:00:31:00:01"
    }
}
