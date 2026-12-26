package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.LongTrip
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Several days' rides put together: made from its days, read as one, costed, and deleted without losing a ride. */
@RunWith(AndroidJUnit4::class)
class LongTripFlowTest {

    /** The trip ended yesterday. Its rides set off in the morning and the evening. */
    private val yesterday: LocalDate = LocalDate.now().minusDays(1)
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** [minutes] at 60 km/h, going north, with a reading a minute and [restMin] minutes of standing still in the middle. */
    private fun ride(day: LocalDate, hour: Int, minutes: Int, bike: Long, restMin: Int = 0, route: Boolean = true): Pair<Ride, List<Sample>> {
        val start = at(day, hour)
        val total = minutes + restMin
        val samples = (0..total).map { m ->
            val moving = m <= minutes / 2 || m > minutes / 2 + restMin
            val ridden = if (m <= minutes / 2) m else maxOf(minutes / 2, m - restMin)
            Sample(
                0, start + m * 60_000L, speedKmh = if (moving) 60 else 0, rpm = 4_000, throttlePct = 20, gear = 5, brake = false, fuelPct = 60, odoKm = 5_000.0 + ridden,
                lat = if (route) 12.0 + day.dayOfYear % 10 * 0.1 + ridden * 0.009 else null, lon = if (route) 77.0 + hour * 0.01 else null,
            )
        }
        return Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + total * 60_000L, durationS = minutes * 60L, distanceKm = minutes.toDouble(), fuelUsedPct = 10, bikeId = bike, hasRoute = route) to samples
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx ->
        runBlocking {
            val db = PitwallDb.get(ctx)
            val id = Bikes.add(ctx, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id).id
            listOf(
                ride(yesterday.minusDays(1), 8, 100, id), ride(yesterday.minusDays(1), 17, 40, id),
                // A 20 minute rest splits this one's 120 minutes in two; the evening one has no route.
                ride(yesterday, 8, 120, id, restMin = 20), ride(yesterday, 18, 30, id, route = false),
            ).forEach { (r, s) -> db.rides().insertWithSamples(r, s) }
            db.garage().insert(FillUp(atMs = at(yesterday, 7), odoKm = 5_140.0, litres = 8.0, pricePerLitre = 100.0, full = false, bikeId = id))
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val trips get() = runBlocking { PitwallDb.get(freshApp.context).longTrips().all().first() }
    private val rides get() = runBlocking { PitwallDb.get(freshApp.context).rides().allFinished() }

    @Test fun aWeekendAwayIsOneTripAndDeletingItKeepsItsRides() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.awaitNode(hasTestTag("logbook"))
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("long-trip-make")) }.isSuccess }
            rule.onNodeWithTag("long-trip-make").scrollTap()

            // It opens on the last two days, which are the ones with the rides.
            rule.awaitNode(hasTestTag("long-trip-use-1")).assertTextContains("2 rides · 150\u00A0km", substring = true)
            rule.onNodeWithTag("long-trip-name").performScrollTo().performTextInput("Hill weekend")
            rule.onNodeWithTag("long-trip-use-0").scrollTap()
            rule.onNodeWithTag("long-trip-use-1").scrollTap()
            rule.onNodeWithTag("long-trip-save").performScrollTo().assertIsNotEnabled()   // nothing left in it
            rule.onNodeWithTag("long-trip-use-0").scrollTap()
            rule.onNodeWithTag("long-trip-use-1").scrollTap()
            rule.onNodeWithTag("long-trip-save").scrollTap()

            rule.awaitNode(hasTestTag("long-trip-distance")).assertTextContains("290")
            rule.onNodeWithText("Hill weekend").assertExists()
            rule.onNodeWithTag("long-trip-time").assertTextContains("4:50")
            rule.awaitNode(hasTestTag("long-trip-map"))
            rule.onNodeWithTag("long-trip-no-route").assertTextContains("1 ride has no route", substring = true)
            // Yesterday's two hours had a 20 minute rest in them, so the longest stretch is half of it.
            rule.onNodeWithTag("long-trip-day-0").performScrollTo().assertTextContains("Longest without a break 1:40")
            rule.onNodeWithTag("long-trip-day-1").performScrollTo().assertTextContains("Longest without a break 1:00")
            rule.onNodeWithTag("long-trip-day-1").scrollTap()
            assertEquals(2, rule.onAllNodesWithTag("long-trip-ride").fetchSemanticsNodes().size)

            // Stay is added to the trip. It isn't an expense of the bike's.
            rule.onNodeWithTag("trip-cost-fuel").performScrollTo().assertTextContains("From 1 fill-up on the way and the gauge")
            rule.onNodeWithTag("trip-cost-add").scrollTap()
            rule.awaitNode(hasTestTag("trip-cost-amount")).performTextInput("3200")
            rule.onNodeWithTag("trip-cost-note").performScrollTo().performTextInput("2 nights")
            rule.onNodeWithTag("trip-cost-save").scrollTap()
            rule.awaitNode(hasTestTag("trip-cost") and hasText("₹\u00A03,200")).performScrollTo().assertTextContains("2 nights")
            assertTrue(runBlocking { PitwallDb.get(freshApp.context).expenses().all().first() }.isEmpty())

            rule.onNodeWithTag("long-trip-delete").performScrollTo()
            rule.hold(rule.onNodeWithTag("long-trip-delete"))
            rule.waitUntil(10_000) { trips.isEmpty() }
            assertEquals(4, rides.size)
        }
    }

    @Test fun aDayLeftOutStaysOutAndADeletedRideJustGoes() {
        val id = runBlocking {
            PitwallDb.get(freshApp.context).longTrips().insert(LongTrip(name = "", firstDay = yesterday.toEpochDay() - 1, lastDay = yesterday.toEpochDay(), leftOut = "${yesterday.toEpochDay() - 1}"))
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "LongTrip:$id")).use {
            rule.awaitNode(hasTestTag("long-trip-distance")).assertTextContains("150")
            rule.onNodeWithTag("long-trip-day-1").assertDoesNotExist()
            runBlocking { rides.filter { it.startMs >= at(yesterday, 0) }.forEach { PitwallDb.get(freshApp.context).rides().delete(it.id) } }
            rule.awaitNode(hasTestTag("long-trip-empty"))
            // Asked back in, the first day is still there with its rides.
            rule.onNodeWithTag("long-trip-edit").scrollTap()
            rule.awaitNode(hasTestTag("long-trip-use-0")).scrollTap()
            rule.onNodeWithTag("long-trip-save").scrollTap()
            rule.awaitNode(hasTestTag("long-trip-distance")).assertTextContains("140")
        }
    }
}
