package com.arunprakashg.pitwall.flows

import android.accessibilityservice.AccessibilityService
import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.designsystem.Accent
import com.arunprakashg.pitwall.ui.Appearance
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/** Settings: the profile, the bike, riding, display and your data, as a rider uses them. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = ::seedRide)
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context get() = freshApp.context
    private val settings get() = Settings(context)

    private fun open() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("settings").assertExists()
    }

    private fun waitForText(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun shiftLightMovesWhereTheLightsFlash() {
        open()
        assertEquals(Settings.DEFAULT_SHIFT_RPM, settings.shiftRpm)
        rule.onNodeWithTag("shift-rpm").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(8_000f) }
        rule.onNodeWithTag("shift-rpm-value").assertExists()
        rule.onNodeWithText("8,000").assertExists()
        rule.onNodeWithText("Flashes here; fills from 5,340").assertExists()
        assertEquals(8_000, settings.shiftRpm)
    }

    @Test fun displayChoicesStick() {
        open()
        // Theme and accent have one home, Personalize; Settings links there and says which are on.
        rule.onNodeWithTag("open-personalize").performScrollTo().assert(hasText("NIGHT · VOLT"))
        rule.onNodeWithTag("open-personalize").scrollTap()
        rule.onNodeWithTag("accent-Ignition").scrollTap()
        assertEquals("Ignition", settings.accent)
        assertEquals(Accent.Ignition, Appearance.accent)

        rule.onNodeWithTag("theme-Sunlight").scrollTap()
        assertEquals("Sunlight", settings.cockpitTheme)
        rule.onNodeWithTag("personalize-done").performClick()
        rule.onNodeWithTag("open-personalize").performScrollTo().assert(hasText("SUNLIGHT · IGNITION"))

        assertTrue(settings.keepScreenOn)
        rule.onNodeWithTag("keep-screen-on").scrollTap()
        assertFalse(settings.keepScreenOn)
    }

    /** With no bike paired, Pair opens the same live connect screen as first run, and Not now comes back. */
    @Test fun pairRowOpensTheConnectScreenAndBackComesBack() {
        open()
        rule.onNodeWithText("Pair your bike").assertExists()
        rule.onNodeWithTag("pair-bike").performClick()
        rule.onNodeWithTag("firstrun-pairing").assertExists()
        rule.onNodeWithTag("pair-connect").assertExists()
        rule.onNodeWithTag("pair-skip").performClick()
        rule.onNodeWithTag("settings").assertExists()
    }

    @Test fun forgetBikeAsksInlineFirst() {
        settings.bikeAddress = DEMO_MAC
        settings.bikeName = "RTR 310"
        kotlinx.coroutines.runBlocking { com.arunprakashg.pitwall.data.Bikes.ensure(context) }
        rule.activityRule.scenario.recreate()
        open()
        rule.onNodeWithTag("bike-card").assertExists()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithText("RTR 310 · ••:00:01").performScrollTo().assertExists()
        rule.onNodeWithTag("forget-bike").scrollTap()
        rule.onNodeWithTag("forget-confirm").scrollTap()
        assertNull(settings.bikeAddress)
        // The bike stays, with its rides, until it is paired again from Add a bike.
        rule.waitUntil(5_000) { rule.onAllNodesWithText("NOT PAIRED").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("forget-bike").assertDoesNotExist()
        rule.onNodeWithTag("add-bike").performScrollTo().assertExists()
    }

    private fun openOneBike() {
        settings.bikeAddress = DEMO_MAC
        settings.bikeName = "RTR 310"
        kotlinx.coroutines.runBlocking { com.arunprakashg.pitwall.data.Bikes.ensure(context) }
        rule.activityRule.scenario.recreate()
        open()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.awaitNode(hasTestTag("bike-name")).assertExists()
    }

    /** One bike is shown once: no list of bikes, Add a bike in the profile, and "Wrong model?" behind an ⓘ on Model. */
    @Test fun oneBikeIsShownOnce() {
        openOneBike()
        rule.onNodeWithTag("your-bikes").assertDoesNotExist()
        rule.onNodeWithText("YOUR BIKES").assertDoesNotExist()
        rule.onNodeWithTag("bike-row").assertDoesNotExist()
        rule.onNodeWithText("Wrong model? Forget the bike and pair it again, then pick the right one.").assertDoesNotExist()

        rule.onNodeWithContentDescription("About the model").scrollTap()
        rule.onNodeWithTag("model-about").performScrollTo().assertExists()
        rule.onNodeWithText("Wrong model? Forget the bike and pair it again, then pick the right one.").assertExists()
        rule.onNodeWithTag("model-info").scrollTap()
        rule.onNodeWithTag("model-about").assertDoesNotExist()

        rule.onNodeWithText("Add a bike").assertExists()
        rule.onNodeWithTag("add-bike").scrollTap()
        rule.onNodeWithTag("add-bike-screen").assertExists()
    }

    /** On a 360 dp screen with large text, the Model row's ⓘ and the Add a bike row stay inside the profile card. */
    @Test @org.robolectric.annotation.Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun oneBikeProfileFitsANarrowLargeTextScreen() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        openOneBike()
        val card = rule.onNodeWithTag("bike-profile").performScrollTo().fetchSemanticsNode().boundsInRoot
        listOf("model-info", "add-bike").forEach { tag ->
            val b = rule.onNodeWithTag(tag).performScrollTo().fetchSemanticsNode().boundsInRoot
            assertTrue("$tag $b spills out of the profile card $card", b.left >= card.left - 1f && b.right <= card.right + 1f)
        }
        // The model chip keeps its place left of the ⓘ, inside the card.
        val info = rule.onNodeWithTag("model-info").fetchSemanticsNode().boundsInRoot
        val chip = rule.onNode(hasText("RTR 310").and(androidx.compose.ui.test.hasAnyAncestor(hasTestTag("bike-profile"))), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("model chip $chip runs into the ⓘ $info", chip.left >= card.left - 1f && chip.right <= info.left + 1f && chip.width > 0f)
        rule.onNodeWithTag("model-info").scrollTap()
        val note = rule.onNodeWithTag("model-about").performScrollTo().fetchSemanticsNode().boundsInRoot
        assertTrue("model note $note spills out of the profile card $card", note.left >= card.left - 1f && note.right <= card.right + 1f)
    }

    @Test fun exportPacksEveryRideIntoOneZip() {
        val zip = File(context.cacheDir, "exports/twistgrip-rides.zip").apply { delete() }
        open()
        rule.onNodeWithTag("open-your-data").scrollTap()
        rule.onNodeWithText("Export 1 ride").performScrollTo().assertExists()
        rule.onNodeWithTag("export-rides").scrollTap()
        // The file appears before the writer closes it, so wait for a zip that opens.
        rule.waitUntil(10_000) { runCatching { ZipFile(zip).use { true } }.getOrDefault(false) }
        val names = ZipFile(zip).use { z -> z.entries().toList().map { it.name } }
        assertEquals(2, names.size)
        assertTrue(names.any { it.endsWith(".csv") })
        assertTrue(names.any { it.endsWith(".gpx") })
        // Close the share sheet the export opened.
        runCatching { InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
    }

    @Test fun deletingHistoryCanBeUndoneThenGoesForGood() {
        open()
        rule.onNodeWithTag("open-your-data").scrollTap()
        rule.onNodeWithTag("delete-history").scrollTap()
        rule.onNodeWithTag("delete-confirm").scrollTap()
        rule.onNodeWithTag("undo-toast").assertExists()
        waitForText("No rides to export")
        rule.onNodeWithTag("undo-delete").tap()
        waitForText("Export 1 ride")
        assertEquals(1, rides())

        rule.onNodeWithTag("delete-history").scrollTap()
        rule.onNodeWithTag("delete-confirm").scrollTap()
        rule.waitUntil(15_000) { rides() == 0 }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("undo-toast")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("No rides to export").performScrollTo().assertExists()
    }

    private fun rides() = runBlocking(Dispatchers.IO) { PitwallDb.get(context).rides().finished().first().size }

    private companion object {
        const val DEMO_MAC = "02:00:00:31:00:01"

        fun seedRide(context: Context) = runBlocking(Dispatchers.IO) {
            val start = 1_760_000_000_000L
            val samples = (0 until 3).map { i ->
                Sample(0, start + i * 1_000L, 40 + i, 6_000, 30, 3, false, 80, 12_000.0 + i * 0.01, 12.97 + i * 0.0001, 77.59, 900.0)
            }
            PitwallDb.get(context).rides().insertWithSamples(
                Ride(origin = RideOrigin.DEMO, startMs = start, endMs = start + 600_000, durationS = 600, distanceKm = 5.2, hasRoute = true),
                samples,
            )
        }
    }
}
