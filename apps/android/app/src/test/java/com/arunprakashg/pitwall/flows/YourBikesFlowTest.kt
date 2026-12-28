package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.hasContentDescription
import com.arunprakashg.pitwall.rides.AutoTrips
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A rider with two bikes: Your bike lists both, switches between them, renames one, and starts adding a third. */
@RunWith(AndroidJUnit4::class)
class YourBikesFlowTest {
    private val t0 = 1_772_000_000_000L   // Wed 25 Feb 2026

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking {
            val rtr = Bikes.add(ctx, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id)
            val rides = PitwallDb.get(ctx).rides()
            rides.insert(Ride(origin = RideOrigin.BIKE, startMs = t0, endMs = t0 + 3_600_000, durationS = 3600, distanceKm = 40.0, bikeId = rtr.id))
            rides.insert(Ride(origin = RideOrigin.BIKE, startMs = t0 + 86_400_000, endMs = t0 + 88_200_000, durationS = 1800, distanceKm = 12.0, bikeId = rtr.id))
            Bikes.add(ctx, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "My RR 310", Models.RR_310.id)
        }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)

    @Test fun twoBikesSwitchRenameAndAddAThird() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()

        // The bike added last is the one shown, and both are listed.
        rule.awaitNode(hasTestTag("bike-name")).assertTextEquals("My RR 310")
        rule.onNodeWithText("RR310_0C3D · ••:0C:3D").performScrollTo().assertExists()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("bike-row").fetchSemanticsNodes().size == 2 }
        rule.onNodeWithContentDescription("My RR 310, Paired · no rides yet, showing").performScrollTo().assertExists()
        rule.onNodeWithContentDescription("My RTR 310, Last ridden Thu 26 Feb · 2 rides").performScrollTo().assertExists()

        // Switching to the RTR 310 shows its profile and sets the model the link uses.
        rule.onNodeWithContentDescription("My RTR 310, Last ridden Thu 26 Feb · 2 rides").scrollTap()
        rule.waitUntil(5_000) { settings.modelId == Models.RTR_310.id }
        rule.onNodeWithTag("bike-name").assertTextEquals("My RTR 310")
        rule.onNodeWithText("Since 25 Feb · 2 rides").performScrollTo().assertExists()

        // Renaming it.
        rule.onNodeWithTag("bike-rename").scrollTap()
        rule.onNodeWithTag("bike-name-field").performScrollTo().performTextReplacement("Daily")
        rule.onNodeWithTag("bike-name-save").scrollTap()
        rule.waitUntil(5_000) { runBlocking { PitwallDb.get(freshApp.context).bikes().list() }.any { it.name == "Daily" } }
        rule.onNodeWithTag("bike-name").assertTextEquals("Daily")

        // Adding a third: model and name first, pairing last, and nothing is added or changed until it is paired.
        rule.onNodeWithTag("add-bike").scrollTap()
        rule.onNodeWithText("Three steps. Your Daily and its rides stay as they are.").assertExists()
        rule.onNodeWithTag("model-rr310").scrollTap()
        rule.onNodeWithTag("add-name").performScrollTo().assertTextEquals("My RR 310")
        rule.onNodeWithTag("add-pair").performScrollTo().assertTextEquals("Pair My RR 310")
        rule.onNodeWithTag("add-status").assertDoesNotExist()
        assertEquals(Models.RTR_310.id, settings.modelId)
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.onNodeWithTag("your-bike").assertExists()
        assertEquals(2, runBlocking { PitwallDb.get(freshApp.context).bikes().list() }.size)
    }

    private fun rows() = rule.onAllNodesWithTag("ride-row").fetchSemanticsNodes().size

    /** The Logbook follows the bike picked in Your bike at once; a forgotten bike's rides leave it and come back when it is paired again. */
    // A tall screen, so every ride row in the Logbook is drawn at once and can be counted.
    @Test @Config(qualifiers = "w411dp-h3000dp")
    fun logbookFollowsTheActiveBike() {
        runBlocking {
            val rr = PitwallDb.get(freshApp.context).bikes().byAddress("AA:BB:CC:00:0C:3D")!!
            PitwallDb.get(freshApp.context).rides().insert(Ride(origin = RideOrigin.BIKE, startMs = t0 + 5 * 86_400_000L, endMs = t0 + 5 * 86_400_000L + 900_000, durationS = 900, distanceKm = 8.0, bikeId = rr.id))
        }
        rule.tab("Logbook").performClick()
        // The RR 310 is active: its one ride shows, the RTR 310's two are left out.
        rule.waitUntil(5_000) { rows() == 1 }

        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNode(hasContentDescription("My RTR 310, Last ridden", substring = true)).scrollTap()
        rule.waitUntil(5_000) { settings.modelId == Models.RTR_310.id }
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.tab("Logbook").performClick()
        rule.waitUntil(5_000) { rows() == 2 }

        // Forgetting the RTR 310 goes back to the RR 310, and the RTR 310's rides leave the Logbook.
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.onNodeWithTag("forget-bike").scrollTap()
        rule.onNodeWithTag("forget-confirm").scrollTap()
        rule.waitUntil(5_000) { settings.modelId == Models.RR_310.id }
        rule.onNodeWithContentDescription("Back").scrollTap()
        rule.tab("Logbook").performClick()
        rule.waitUntil(5_000) { rows() == 1 }

        // Pairing the RTR 310 again makes it the active bike, with its two rides back.
        runBlocking { Bikes.add(freshApp.context, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id) }
        rule.waitUntil(5_000) { rows() == 2 }
    }

    /** Rides minutes apart on two bikes are two trips. */
    @Test fun aRideOnAnotherBikeStartsANewTrip() {
        val a = Ride(id = 1, origin = RideOrigin.BIKE, startMs = t0, endMs = t0 + 600_000, durationS = 600, distanceKm = 5.0, bikeId = 1)
        val b = Ride(id = 2, origin = RideOrigin.BIKE, startMs = t0 + 660_000, endMs = t0 + 1_200_000, durationS = 540, distanceKm = 5.0, bikeId = 1)
        val c = Ride(id = 3, origin = RideOrigin.BIKE, startMs = t0 + 1_260_000, endMs = t0 + 1_800_000, durationS = 540, distanceKm = 5.0, bikeId = 2)
        assertEquals(listOf(1, 2), AutoTrips.build(listOf(a, b, c), emptyMap(), emptyList(), emptySet(), emptyMap()).map { it.rides.size }.sorted())
    }
}
