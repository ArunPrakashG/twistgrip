package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** One switch in Settings, and every page speaks miles: what it shows, what it says aloud and what the rider types. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class MilesFlowTest {

    private val rideStart = System.currentTimeMillis() - 3 * 3_600_000L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> seed(ctx) }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    /** The bike was last seen at 12,345 km with 150 km of range; a fill-up at 12,045 km; a 16.1 km ride that held 80 km/h. */
    private fun seed(ctx: Context) = runBlocking {
        LastKnown.follow(ctx)
        LastKnown.offer(123_450, 50, 150, 12, 0)
        val db = PitwallDb.get(ctx)
        db.garage().insert(FillUp(atMs = System.currentTimeMillis() - 86_400_000L * 9, odoKm = 12_045.0, litres = 10.5, full = true))
        db.rides().insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = rideStart, endMs = rideStart + 724_000, durationS = 724, distanceKm = 16.1,
                maxSpeedKmh = 80, avgSpeedKmh = 80, maxRpm = 5_000, brakeCount = 0, hasRoute = false),
            (0..724).map { i ->
                Sample(0, rideStart + i * 1_000L, speedKmh = 80, rpm = 5_000, throttlePct = 30, gear = 5, brake = false, fuelPct = 60, odoKm = 12_300.0 + i * 0.0222)
            },
        )
        Unit
    }

    private val telemetry = Telemetry()
    private val bytes = ByteArray(Frame.SIZE)

    private fun frame(speed: Int, at: Long) {
        FrameBuilder.live(bytes, speed, 123_450, fuelPct = 50, topSpeedKmh = 120, throttlePct = 30, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 5_000)
        FrameDecoder.decode(bytes, telemetry, at)
    }

    private fun ride(speed: Int) = rule.runOnUiThread {
        if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
        frame(speed, System.currentTimeMillis())
        Live.publish(telemetry, Source.Bike)
    }

    private fun flipUnits() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("units-miles").scrollTap()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun onPage(tag: String, text: String) = rule.onNode(hasText(text, substring = true).and(hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true)

    @Test fun everyPageFollowsTheUnits() {
        onPage("garage-range", "150").assertExists()
        flipUnits()

        // Settings names the speed alert in mph. Its steps are round miles an hour, kept in km/h.
        rule.onNodeWithText("Speed alert at 62 mph · indicator, fuel, battery and more").performScrollTo().assertExists()
        rule.onNodeWithTag("open-alerts").scrollTap()
        rule.onNodeWithContentDescription("Alert settings").tap()
        rule.onNodeWithTag("speed-alert").performScrollTo()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("62")
        rule.onNodeWithTag("speed-alert-raise").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("65")
        rule.onNodeWithTag("speed-alert-lower").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("60")
        rule.onNodeWithTag("speed-alert-preset-50").tap()
        rule.onNodeWithTag("speed-alert-value").assertTextEquals("50")
        rule.onNodeWithText("Chime and flash at 50 mph").assertExists()
        assertEquals(80, settings.speedAlertKmh)
        back(); back()

        // Garage and Fuel: 150 km of range is 93 miles, and the fill-up was at 7,484.
        rule.tab("Garage").performClick()
        onPage("garage-range", "93").assertExists()
        onPage("garage-range", "mi").assertExists()
        rule.onNodeWithTag("garage-tank").scrollTap()
        rule.onNodeWithText("At 7,484 mi", substring = true).performScrollTo().assertExists()
        rule.onNodeWithTag("fill-log").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("log-fill-sheet")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("fill-odo").and(hasText("this goes in at 7,671 mi", substring = true))).assertExists()
        back()   // leaves Fuel, and its sheet goes with it
        rule.onNodeWithTag("garage-range").assertExists()

        // The bike connects. Health: the service is typed in miles and kept in km.
        ride(0)
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithTag("health").assertExists()
        rule.onNodeWithTag("service-log").scrollTap()
        rule.onNodeWithText("ODOMETER AT THE SERVICE, MI").performScrollTo().assertExists()
        rule.onNodeWithTag("service-odo").performScrollTo().performTextReplacement("7000")
        rule.onNodeWithTag("service-interval").performScrollTo().performTextReplacement("3000")
        rule.onNodeWithTag("service-save").scrollTap()
        rule.onNode(hasTestTag("service-to-go").and(hasText("2,329 mi to go"))).performScrollTo().assertExists()
        assertEquals(11_265.4f, settings.serviceLastKm!!, 0.1f)
        assertEquals(4_828, settings.serviceIntervalKm)
        back()

        // The ride page, its replay and the screen reader's words.
        rule.tab("Logbook").performClick()
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
        rule.onNodeWithTag("ride-row").tap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("10.0 miles ridden", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("Replay 50 miles per hour")).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(hasText("km/h", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals("km/h left on the ride page", 0, it.size) }
        back()

        // The cockpit's dial, and an alert written while in miles.
        ride(80)
        rule.tab("Cockpit").performClick()
        rule.onNodeWithContentDescription("50 miles per hour").assertExists()
        onPage("cockpit", "MPH").assertExists()
        rule.onAllNodes(hasText("KM/H").and(hasAnyAncestor(hasTestTag("cockpit"))), useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals("KM/H left on the cockpit", 0, it.size) }
        rule.runOnUiThread {
            val t0 = System.currentTimeMillis()
            FrameBuilder.trip(bytes, rangeKm = 150, tripDeciKm = 0, tripHours = 0, tripMinutes = 0, tripKmpl = 34, overspeedLimit = 110, overspeedOn = true)
            FrameDecoder.decode(bytes, telemetry, t0)
            for (s in 0..40) {
                frame(if (s <= 30) 120 else 60, t0 + s * 1_000L)
                Watch.onFrame(Source.Bike, telemetry, t0 + s * 1_000L)
            }
        }
        val dao = PitwallDb.get(freshApp.context).garage()
        fun over() = runBlocking { dao.alerts().first() }.filter { it.kind == AlertKind.OVERSPEED }
        rule.waitUntil(5_000) { over().isNotEmpty() }
        assertEquals("Over 68 mph for 30 s", over().single().title)
        assertEquals("Peak 75 mph. The limit is the one set on the cluster.", over().single().detail)
        back()

        // And back again: nothing kept was changed by looking at it in miles.
        flipUnits()
        rule.onNodeWithText("Speed alert at 80 km/h · indicator, fuel, battery and more").performScrollTo().assertExists()
        assertEquals(80, settings.speedAlertKmh)
    }
}
