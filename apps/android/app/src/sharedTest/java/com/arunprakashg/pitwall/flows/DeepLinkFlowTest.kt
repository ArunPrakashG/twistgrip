package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.RideNotification
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** Notifications and widgets open the app on the right screen, with the garage underneath. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DeepLinkFlowTest {

    // Invented: a demo ride at 18:00 today, and where it was parked.
    private val rideStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private var rideId = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        val samples = (0 until 120).map { i ->
            Sample(0, rideStart + i * 1_000L, speedKmh = 40, rpm = 4_000, throttlePct = 30, gear = 3, brake = false, fuelPct = 50, odoKm = 12_000.0 + i * 0.011)
        }
        rideId = db.rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = rideStart, endMs = rideStart + 46 * 60_000L, durationS = 46 * 60L, distanceKm = 31.6,
                maxSpeedKmh = 72, avgSpeedKmh = 41, maxRpm = 6_500, brakeCount = 9, hasRoute = false),
            samples,
        )
        db.garage().insert(ParkingSpot(atMs = rideStart + 46 * 60_000L, lat = 12.9716, lon = 77.5946, origin = RideOrigin.DEMO, odoKm = 12_031.6, rideId = rideId))
    }

    @Test fun rideSavedNotificationOpensTheRide() {
        val context = freshApp.context
        runBlocking { RideNotification.saved(context, rideId) }
        val n = context.getSystemService(NotificationManager::class.java).activeNotifications
            .first { it.id == RideNotification.SAVED_ID }.notification
        assertEquals("Ride saved · Demo ride", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("31.6 km in 46 min · average 41 km/h", n.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals(listOf("View ride", "Share"), n.actions.map { it.title.toString() })

        // View ride: the ride, with the garage one Back away.
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, DeepLink.ride(rideId))).use {
            rule.onNodeWithTag("ride-detail").assertExists()
            rule.onNodeWithText("31.6").assertExists()
            rule.onNodeWithContentDescription("Back").performClick()
            rule.onNodeWithTag("garage").assertExists()
        }
    }

    @Test fun widgetsOpenFuelAndFindMyBike() {
        val context = freshApp.context
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, DeepLink.FIND_BIKE)).use {
            rule.onNodeWithTag("find-bike").assertExists()
            rule.onNodeWithContentDescription("Back").performClick()
            rule.onNodeWithTag("garage").assertExists()
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, DeepLink.FUEL)).use {
            rule.onNodeWithTag("fuel").assertExists()
            rule.onNodeWithContentDescription("Back").scrollTap()
            rule.onNodeWithTag("garage").assertExists()
        }
    }

    @Test fun turningThePhoneKeepsThePageAndDoesNotOpenTheLinkAgain() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.FIND_BIKE)).use { app ->
            rule.onNodeWithTag("find-bike").assertExists()
            rule.onNodeWithContentDescription("Back").performClick()
            rule.onNodeWithTag("garage").assertExists()
            app.recreate()
            rule.onNodeWithTag("garage").assertExists()
            rule.onNodeWithTag("find-bike").assertDoesNotExist()
        }
    }
}
