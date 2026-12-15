package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Garage on one screen: the bike with its see-through tank, the range, three chips, the way into the
 * cockpit, four tools and the last ride. The tank and chips open Fuel and Health, the tools their screens.
 * Invented data only: the demo bike, made-up places and a made-up MAC.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class GarageFlowTest {

    private val now = System.currentTimeMillis()
    private val parkedAt = now - 40 * 60_000L

    private fun ride(start: Long, km: Double) = Ride(
        origin = RideOrigin.BIKE, startMs = start, endMs = start + 30 * 60_000L, durationS = 1_800, distanceKm = km,
        maxSpeedKmh = 90, avgSpeedKmh = 40, maxRpm = 8_000, brakeCount = 3, hasRoute = false,
    )

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val db = PitwallDb.get(ctx)
            db.rides().insertWithSamples(ride(now - 26 * 3_600_000L, 12.0), emptyList())
            db.rides().insertWithSamples(ride(now - 3 * 3_600_000L, 3.8), emptyList())
            db.garage().insert(ParkingSpot(atMs = parkedAt, lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, odoKm = 12_006.0))
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    private fun back() {
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithTag("garage").assertExists()
    }

    private fun opens(tag: String, screen: String) {
        rule.onNodeWithTag(tag).scrollTap()
        rule.onNodeWithTag(screen).assertExists()
        back()
    }

    @Test fun tankChipsAndToolsOpenTheirScreens() {
        // No bike, no reading: the tank is empty and says so, nothing is guessed.
        rule.onNodeWithContentDescription("No bike paired yet").assertExists()
        rule.onNodeWithContentDescription("Fuel tank, no reading yet").assertExists()
        rule.onNode(hasText("—").and(hasAnyAncestor(hasTestTag("garage-range"))), useUnmergedTree = true).assertExists()
        rule.onNodeWithText("No fuel reading yet", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("garage-tank-level", useUnmergedTree = true).assertDoesNotExist()

        // What the Garage no longer carries: the greeting, the Fuel and Health cards, the week, the parked card.
        listOf("fuel-card", "health-card", "parked-card").forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
        rule.onNode(hasText("Good ", substring = true)).assertDoesNotExist()
        rule.onNodeWithText("Last 7 days").assertDoesNotExist()
        rule.onNodeWithText("Recent rides").assertDoesNotExist()

        // The demo bike fills the tank and the chips.
        rule.onNodeWithTag("demo-toggle").scrollTap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("garage-tank-level", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("64%", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("km to empty", useUnmergedTree = true).assertExists()
        rule.onNode(hasContentDescription("Fuel 64 percent", substring = true)).assertExists()
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Battery 14 volts", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Demo bike, invented data").assertExists()

        // The tank opens Fuel; battery and engine open Health; the odometer opens Your bike.
        opens("garage-tank", "fuel")
        opens("chip-battery", "health")
        rule.waitUntil(10_000) { rule.onAllNodes(hasContentDescription("Engine normal", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        opens("chip-engine", "health")
        opens("chip-odometer", "your-bike")

        // The four tools, each an icon with its name.
        mapOf("tool-launch" to "Launch", "tool-trips" to "Trips", "tool-records" to "Records", "tool-find-bike" to "Find bike").forEach { (tag, label) ->
            rule.onNode(hasText(label).and(hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true).assertExists()
        }
        opens("tool-launch", "launch")
        opens("tool-trips", "auto-trips")
        opens("tool-records", "records")
        opens("tool-find-bike", "find-bike")
    }

    /**
     * Where 3D can't start (Robolectric can't load Filament; nor can a phone without OpenGL ES 3), the Garage keeps
     * the line drawing, and the tank still says what it holds and opens Fuel. On a phone that can run it, the 3D
     * bike replaces the drawing once it has drawn, so this flow only asserts the fallback where 3D is out.
     */
    @Test fun fallsBackToTheLineDrawingWithout3d() {
        assumeTrue("3D runs here, so there is no fallback to check", android.os.Build.FINGERPRINT == "robolectric")
        rule.onNodeWithTag("demo-toggle").scrollTap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("garage-tank-level", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        rule.onNodeWithTag("garage-bike-art", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("garage-bike-3d", useUnmergedTree = true).assertDoesNotExist()
        rule.onNode(hasTestTag("garage-tank").and(hasContentDescription("Fuel 64 percent", substring = true))).assertExists()
        rule.onNodeWithText("64%", useUnmergedTree = true).assertExists()
        opens("garage-tank", "fuel")
        rule.onNodeWithTag("garage-bike-art", useUnmergedTree = true).assertExists()
    }

    @Test fun oneLastRideAndTheParkedCue() {
        settings.bikeAddress = "02:00:00:31:00:01"   // made up, like every MAC in the tests
        settings.bikeName = "RTR 310"
        runBlocking { Bikes.ensure(freshApp.context) }
        LastKnown.offer(odo = 120_060, fuel = 40, range = 120, battery = 12, service = 0, now = parkedAt)
        rule.activityRule.scenario.recreate()

        // Parked: the dot says so, the drawing keeps the key-off level, and the line under the range says when.
        rule.onNodeWithContentDescription("Parked").assertExists()
        rule.onNodeWithText("40%", useUnmergedTree = true).assertExists()
        rule.onNode(hasContentDescription("last read at key-off", substring = true)).assertExists()
        rule.onNodeWithText("Last read at key-off, ${twelveHour("h:mm a", parkedAt)}", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Waiting for the bike").assertExists()
        rule.onNodeWithText("My RTR 310").assertExists()

        // One ride, the newest; the rest are in the Logbook.
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("garage-last-ride").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasTestTag("ride-row").and(hasAnyAncestor(hasTestTag("garage"))), useUnmergedTree = true).assertCountEquals(1)
        rule.onNode(hasText("3.8").and(hasAnyAncestor(hasTestTag("garage-last-ride"))), useUnmergedTree = true).assertExists()
        rule.onNode(hasText("12.0").and(hasAnyAncestor(hasTestTag("garage"))), useUnmergedTree = true).assertDoesNotExist()

        // Find bike carries the time the bike was parked.
        rule.onNode(hasText(twelveHour("h:mm a", parkedAt)).and(hasAnyAncestor(hasTestTag("tool-find-bike"))), useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("garage-last-ride").performScrollTo()
        rule.onNodeWithTag("ride-row", useUnmergedTree = true).tap()
        rule.onNodeWithTag("garage").assertDoesNotExist()
    }

    @Test fun teachCardGoesOnceLearnIsDone() {
        settings.modelId = "rr310"
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("garage-learn").performScrollTo().assertExists()

        var all = Learn.Results()
        Learn.steps.forEach { all = all.with(it.id, Learn.Outcome.SEEN) }
        settings.setLearn(all, "rr310")
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag("garage").assertExists()
        rule.onNodeWithTag("garage-learn").assertDoesNotExist()
        // The model's own cue stays: the RR 310 isn't tested yet.
        rule.onNodeWithTag("garage-model-chip").assertExists()
    }

    /** At 1.0 on a normal phone, the last ride sits above the bottom bar with no scrolling. */
    @Test @Config(qualifiers = "w360dp-h800dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fitsOneScreenOnANormalPhone() {
        settings.bikeAddress = "02:00:00:31:00:01"
        runBlocking { Bikes.ensure(freshApp.context) }
        LastKnown.offer(odo = 120_060, fuel = 40, range = 120, battery = 12, service = 0, now = parkedAt)
        rule.activityRule.scenario.recreate()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("garage-last-ride").fetchSemanticsNodes().isNotEmpty() }
        val ride = rule.onNodeWithTag("garage-last-ride").fetchSemanticsNode().boundsInRoot
        val bar = rule.onNodeWithTag("bottom-bar").fetchSemanticsNode().boundsInRoot
        assertTrue("the last ride $ride runs under the bottom bar $bar", ride.bottom <= bar.top + 1f)
    }

    /** At 360 dp and 1.3× text, nothing is cut off, runs past the screen, or overlaps its neighbours. */
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fitsANarrowPhoneWithLargeText() {
        settings.bikeAddress = "02:00:00:31:00:01"
        settings.modelId = "rr310"   // the longest top: the model chip and the teach card
        runBlocking { Bikes.ensure(freshApp.context) }
        // A big odometer and the engine light on: the widest chips there are.
        LastKnown.offer(odo = 1_234_567, fuel = 12, range = 38, battery = 11, service = 0, now = parkedAt)
        RuntimeEnvironment.setFontScale(1.3f)
        rule.activityRule.scenario.recreate()
        Live.mil.intValue = 1
        Live.engineTempC.intValue = 90
        try { checkFits() } finally { Live.mil.intValue = 0; Live.engineTempC.intValue = Telemetry.UNKNOWN }
    }

    private fun checkFits() {
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("garage-last-ride").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Check engine", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("12% · low", useUnmergedTree = true).assertExists()

        val screen = rule.onNodeWithTag("garage").fetchSemanticsNode().boundsInRoot
        fun within(b: Rect, outer: Rect) = b.left >= outer.left - 1f && b.right <= outer.right + 1f
        fun overlap(a: Rect, b: Rect) = a.left < b.right - 1f && b.left < a.right - 1f && a.top < b.bottom - 1f && b.top < a.bottom - 1f

        // Scroll each part into view, then check every line of text in it.
        for (tag in listOf("garage-tank", "garage-range", "chip-battery", "chip-engine", "chip-odometer", "ride-status",
            "tool-launch", "tool-trips", "tool-records", "tool-find-bike", "garage-learn", "garage-last-ride")) {
            rule.onNodeWithTag(tag).performScrollTo()
            val outer = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("$tag $outer runs past the screen $screen", within(outer, screen))
            val texts = rule.onAllNodes(
                hasAnyAncestor(hasTestTag(tag)).and(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)),
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            assertTrue("$tag has no text", texts.isNotEmpty() || tag == "garage-tank")
            for (node in texts) {
                val layouts = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                val layout = layouts.single()
                val text = layout.layoutInput.text.text
                val cut = layout.didOverflowHeight || layout.multiParagraph.didExceedMaxLines ||
                    (0 until layout.lineCount).any { layout.getLineRight(it) > layout.size.width + 1f }
                assertFalse("\"$text\" in $tag is cut off: h=${layout.didOverflowHeight} lines=${layout.multiParagraph.didExceedMaxLines} right=${(0 until layout.lineCount).map { layout.getLineRight(it) }} w=${layout.size}", cut)
                val b = node.boundsInRoot
                assertTrue("\"$text\" at $b runs out of $tag $outer", within(b, outer) && b.top >= outer.top - 1f && b.bottom <= outer.bottom + 1f)
                for (line in 0 until layout.lineCount - 1) {
                    val end = layout.getLineEnd(line)
                    if (end in 1 until text.length) assertFalse("\"$text\" breaks inside a word", text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit())
                }
            }
        }

        // Chips and tools don't run into each other.
        rule.onNodeWithTag("chip-battery").performScrollTo()
        val chips = listOf("chip-battery", "chip-engine", "chip-odometer").map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        for (i in chips.indices) for (j in i + 1 until chips.size) assertFalse("chips $i and $j overlap: ${chips[i]} ${chips[j]}", overlap(chips[i], chips[j]))
        rule.onNodeWithTag("tool-launch").performScrollTo()
        val tools = listOf("tool-launch", "tool-trips", "tool-records", "tool-find-bike").map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot }
        for (i in tools.indices) for (j in i + 1 until tools.size) assertFalse("tools $i and $j overlap: ${tools[i]} ${tools[j]}", overlap(tools[i], tools[j]))
        // The percentage over the tank stays inside the drawing.
        val tank = rule.onNodeWithTag("garage-tank").performScrollTo().fetchSemanticsNode().boundsInRoot
        val level = rule.onNodeWithTag("garage-tank-level", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the level $level spills out of the tank $tank", within(level, tank) && level.top >= tank.top - 1f)
    }
}
