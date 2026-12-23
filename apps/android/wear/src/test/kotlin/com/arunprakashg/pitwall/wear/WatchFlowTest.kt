package com.arunprakashg.pitwall.wear

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.WearLink
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The watch app, fed the same Data Layer payloads the phone sends: parked, then a ride, then parked
 * again. Invented values only.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w227dp-h227dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class WatchFlowTest {

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun watchFollowsTheRideAndKeepsTheParkedState() {
        val context = rule.activity

        // The phone puts the parked state: range and fuel, and a spot to walk back to.
        val parked = WearLink.Parked(fuelPct = 36, rangeKm = 122, lat = 12.9716, lon = 77.5946, savedAtMs = System.currentTimeMillis(), demo = false, lastRideRs = 1234)
        rule.runOnUiThread { WearState.onParked(context, WearLink.encode(parked)) }
        rule.onNodeWithText("Last ride ≈ ₹ 1,234").assertExists()
        rule.onNodeWithTag("wear-parked").assertExists()
        rule.onNodeWithContentDescription("122 kilometres range").assertExists()
        rule.onNodeWithContentDescription("Fuel 36%").assertExists()

        // A ride starts: the screen switches to speed and gear, once a second.
        val ride = WearLink.Ride(speedKmh = 62, gear = 3, fuelPct = 35, rangeKm = 120, deciKm = 124, startMs = System.currentTimeMillis() - 600_000, demo = true)
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_RIDE, WearLink.encode(ride)) }
        rule.onNodeWithTag("wear-ride").assertExists()
        rule.onNodeWithContentDescription("62 kilometres an hour").assertExists()
        rule.onNodeWithContentDescription("Gear 3").assertExists()
        rule.onNodeWithContentDescription("Fuel 35%").assertExists()
        rule.onNodeWithText(" 12.4 km").assertExists()

        // The bike hasn't said its gear yet: a dash, not neutral.
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_RIDE, WearLink.encode(ride.copy(gear = null))) }
        rule.onNodeWithContentDescription("Gear unknown").assertExists()

        // The right indicator: its arrow lights and that side of the screen glows; the left stays dark.
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_RIDE, WearLink.encode(ride.copy(indicator = Indicator.RIGHT))) }
        rule.onNodeWithContentDescription("Right indicator on").assertExists()
        rule.onNodeWithContentDescription("Left indicator on").assertDoesNotExist()

        // An indicator alert taps the wrist without changing the screen.
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_ALERT, "indicator".toByteArray()) }
        rule.onNodeWithTag("wear-ride").assertExists()

        // The ride ends: back to the parked screen, which the watch kept.
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_RIDE_END, ByteArray(0)) }
        rule.onNodeWithTag("wear-parked").assertExists()
        rule.onNodeWithContentDescription("122 kilometres range").assertExists()

        // The rider turns on miles: the phone says so in both, and the watch follows. The figures travel in km.
        rule.runOnUiThread { WearState.onParked(context, WearLink.encode(parked.copy(miles = true))) }
        rule.onNodeWithContentDescription("76 miles range").assertExists()
        rule.runOnUiThread { WearState.onMessage(context, WearLink.PATH_RIDE, WearLink.encode(ride.copy(miles = true))) }
        rule.onNodeWithContentDescription("39 miles an hour").assertExists()
        rule.onNodeWithText(" 7.7 mi").assertExists()
    }
}
