package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Trip
import com.arunprakashg.pitwall.data.Trips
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

/** A trip meter's distance is how far the bike's odometer moved, with or without the phone there to see it. */
@RunWith(AndroidJUnit4::class)
class TripMetersFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        // The bike was last heard at 10,000 km.
        ctx.getSharedPreferences("last_known", Context.MODE_PRIVATE).edit().putInt("odo", 100_000).putLong("at", System.currentTimeMillis() - 3_600_000L).commit()
        LastKnown.follow(ctx)
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private var telemetry = Telemetry()
    private val bytes = ByteArray(Frame.SIZE)

    private fun ride(odoDeciKm: Int, kmh: Int = 60) = rule.runOnUiThread {
        if (Live.source != Source.Bike) { telemetry = Telemetry(); Live.switchTo(Source.Bike) }
        FrameBuilder.live(bytes, kmh, odoDeciKm, fuelPct = 50, topSpeedKmh = 120, throttlePct = 10, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 5_000)
        FrameDecoder.decode(bytes, telemetry, System.currentTimeMillis())
        Live.countFrame(Source.Bike)
        Live.publish(telemetry, Source.Bike)
    }

    private fun gone() = rule.runOnUiThread { Live.bikeGone() }

    private fun trip(): Trip = Trips.list.single()

    private fun shows(text: String) {
        rule.waitForIdle()
        rule.onNodeWithText(text, substring = true).performScrollTo().assertExists()
    }

    @Test fun theOdometerCountsWithThePhoneAwayToo() {
        rule.onNodeWithTag("tool-trips").scrollTap()
        rule.awaitNode(hasTestTag("trips-new")).tap()
        rule.onNodeWithTag("trip-name").performTextInput("Goa")
        rule.onNodeWithTag("trip-start").tap()
        val id = trip().id

        ride(100_000); ride(100_010)
        shows("1.0 km")
        rule.onNodeWithTag("trip-unheard-$id").assertDoesNotExist()

        // Paused for 2 km, then on again.
        rule.onNodeWithTag("trip-toggle-$id").scrollTap()
        ride(100_030)
        rule.onNodeWithTag("trip-toggle-$id").scrollTap()
        ride(100_040)
        shows("2.0 km")

        // The link drops, and 5 km later it is back.
        gone()
        ride(100_090)
        shows("7.0 km")
        shows("5.0 km of this was ridden while the phone wasn't connected")

        // The app is closed, the bike goes 50 km without the phone, and the trip has it once they meet again.
        gone()
        rule.runOnUiThread { Trips.close(); Trips.init(freshApp.context) }
        ride(100_590)
        shows("57.0 km")
        shows("55.0 km of this")

        // Reset counts from here.
        rule.onNodeWithTag("trip-reset-$id").scrollTap()
        ride(100_600)
        assertEquals(1.0, trip().km, 0.01)
        assertEquals(0.0, trip().unheardKm, 0.01)

        // Back on the Trips page, a trip that is counting shows at the top.
        rule.onNodeWithContentDescription("Back").tap()
        rule.awaitNode(hasTestTag("trip-meters") and hasText("Goa · 1.0 km so far", substring = true)).assertIsDisplayed()
    }

    @Test fun anotherBikesOdometerIsNotAJump() {
        val settings = Settings(freshApp.context)
        settings.bikeId = 1
        rule.runOnUiThread { Trips.create("Both bikes") }
        ride(100_000); ride(100_010)
        gone()
        settings.bikeId = 2
        ride(312_000); ride(312_020)
        gone()
        settings.bikeId = 1
        ride(100_010); ride(100_015)
        assertEquals(3.5, trip().km, 0.01)
    }

    @Test fun aDropoutLeavesTheAverageAndTheEconomyAlone() {
        rule.runOnUiThread { Trips.create("Tank") }
        var t = 1_800_000_000_000L
        var litres = 0.0
        // Ten minutes at 60 km/h and 30 km/l, heard twice a second. The 0.1 km turns over every six seconds.
        fun tenMinutes(from: Int) = repeat(1_201) { i ->
            Trips.onFrame(t, from + i / 12, 60, litres)
            t += 500
            litres += 1 / 3_600.0
        }
        tenMinutes(100_000)
        t += 60_000                  // a minute with nothing heard, and one more kilometre
        tenMinutes(100_110)
        assertEquals(21.0, trip().km, 0.01)
        assertEquals(60.0, trip().avgKmh, 0.5)
        assertEquals(30.0, trip().kmpl!!, 0.5)
    }
}
