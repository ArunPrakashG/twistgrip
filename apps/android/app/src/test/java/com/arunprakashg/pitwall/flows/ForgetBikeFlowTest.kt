package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A rider forgets their only bike. Its rides, alerts and parking spot stay on the phone but show nowhere: not
 * in the Garage, the Logbook, Alerts or Your bike. Pairing the same bike again brings all of it back.
 * Made-up MAC and places.
 */
@RunWith(AndroidJUnit4::class)
class ForgetBikeFlowTest {
    private val mac = "02:00:00:31:00:01"
    private val now = System.currentTimeMillis()

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking {
            val bike = Bikes.add(ctx, mac, "RTR310_0001", "Daily", Models.RTR_310.id)
            val db = PitwallDb.get(ctx)
            val start = now - 3 * 3_600_000L
            val ride = db.rides().insert(Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 1_800_000, durationS = 1800, distanceKm = 14.0, bikeId = bike.id))
            db.garage().insert(AlertEvent(atMs = start + 600_000, kind = AlertKind.OVERSPEED, source = AlertSource.CLUSTER,
                origin = RideOrigin.BIKE, title = "Over 110 km/h for 1 min", detail = "Peak 118 km/h.", rideId = ride))
            db.garage().insert(ParkingSpot(atMs = start + 1_800_000, lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, odoKm = 12_006.0, rideId = ride))
            db.garage().insert(ParkingSpot(atMs = now - 60_000, lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, odoKm = 12_020.0))
        }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val db get() = PitwallDb.get(freshApp.context)
    private fun count(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    // A tall screen, so the Logbook draws every ride row and an empty one means none.
    @Test @Config(qualifiers = "w411dp-h3000dp")
    fun forgottenBikeShowsNowhereUntilPairedAgain() {
        // Paired: the Garage carries the bike's name, its last ride and an alert.
        rule.waitUntil(5_000) { count("garage-last-ride") == 1 }
        rule.onNodeWithTag("garage-bike-name", useUnmergedTree = true).assertTextEquals("Daily")
        rule.onNodeWithContentDescription("Alerts, 1 new").assertExists()

        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithTag("forget-bike").scrollTap()
        rule.onNodeWithTag("forget-confirm").scrollTap()
        rule.waitUntil(5_000) { Settings(freshApp.context).bikeAddress == null }

        // Your bike no longer names it.
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("bike-name").assertTextEquals(Models.RTR_310.name) }.isSuccess }
        rule.onNodeWithContentDescription("Back").scrollTap()

        // The Garage: no name, no last ride, no alert, no parking time.
        rule.tab("Garage").performClick()
        rule.waitUntil(5_000) { count("garage-no-rides") == 1 }
        rule.onNodeWithTag("garage-last-ride").assertDoesNotExist()
        rule.onNodeWithTag("garage-bike-name", useUnmergedTree = true).assertTextEquals(Models.RTR_310.name)
        rule.onNodeWithContentDescription("Alerts").assertExists()

        // Alerts and the Logbook are empty.
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts").assertExists()
        rule.onNodeWithTag("alert").assertDoesNotExist()
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("ride-row").assertDoesNotExist()

        // Nothing was deleted.
        assertEquals(1, runBlocking { db.rides().allFinished() }.size)
        assertEquals(1, runBlocking { db.garage().alerts().first() }.size)

        // The same bike paired again: its rides, alerts and name are back.
        runBlocking { Bikes.add(freshApp.context, mac, "RTR310_0001", "Daily", Models.RTR_310.id) }
        rule.waitUntil(5_000) { count("ride-row") == 1 }
        rule.tab("Garage").performClick()
        rule.waitUntil(5_000) { count("garage-last-ride") == 1 }
        rule.onNodeWithTag("garage-bike-name", useUnmergedTree = true).assertTextEquals("Daily")
        rule.onNodeWithContentDescription("Alerts, 1 new").assertExists()
    }
}
