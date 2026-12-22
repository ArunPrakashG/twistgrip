package com.arunprakashg.pitwall.flows

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.Automations
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

/** Ride events for Tasker and Routines, and what a ride burned and cost. */
@RunWith(AndroidJUnit4::class)
class AutomationsFlowTest {

    private val start = System.currentTimeMillis() - 3 * 3_600_000L
    private val filledAt = start - 2 * 86_400_000L
    private var longRide = 0L
    private var shortRide = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val received = Collections.synchronizedList(mutableListOf<Intent>())
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { received += intent }
    }

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        // 5% of the 11 L tank over 20 km: the gauge moved enough to trust.
        longRide = db.rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = start, endMs = start + 1_800_000, durationS = 1_800, distanceKm = 20.0, maxSpeedKmh = 88, avgSpeedKmh = 40, fuelUsedPct = 5),
            emptyList(),
        )
        // 8 km that barely moved the gauge: litres come from the long-run 36.4 km/l instead.
        shortRide = db.rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = start + 3_600_000, endMs = start + 4_200_000, durationS = 600, distanceKm = 8.0, avgSpeedKmh = 48),
            emptyList(),
        )
        db.garage().insert(FillUp(atMs = filledAt, odoKm = 12_000.0, litres = 10.0, pricePerLitre = 105.0))
    }

    @After fun unregister() { runCatching { freshApp.context.unregisterReceiver(receiver) } }

    private fun listen() {
        val filter = IntentFilter().apply { Automations.ALL.forEach(::addAction) }
        freshApp.context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
    }

    private fun waitFor(action: String): Intent {
        // Broadcasts land on the main thread; let it run between checks.
        runCatching { rule.waitUntil(5_000) { InstrumentationRegistry.getInstrumentation().waitForIdleSync(); received.any { it.action == action } } }
            .onFailure { throw AssertionError("no $action; last sent ${Automations.last?.action}, received ${received.map { it.action }}", it) }
        return received.last { it.action == action }
    }

    @Test fun rideEventsReachAutomationAppsOnceSwitchedOn() {
        val context = freshApp.context
        listen()
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Settings")).use {
            // Off by default: nothing leaves the app.
            Automations.alert(context, demo = true, kind = "test", title = "Before", detail = "")
            rule.waitForIdle()
            assertTrue(received.isEmpty())

            rule.onNodeWithTag("open-integrations").scrollTap()
            rule.onNodeWithTag("open-automations").scrollTap()
            rule.onNodeWithTag("automation-events").scrollTap()
            assertTrue(Settings(context).automationEvents)
            rule.onNodeWithText("RIDE_ENDED").scrollTap()
            rule.onNodeWithText("Copied the full action").assertExists()

            rule.onNodeWithTag("automation-test").scrollTap()
            val test = waitFor(Automations.ALERT)
            assertEquals("Test from Twistgrip", test.getStringExtra(Automations.EXTRA_TITLE))
            assertTrue(test.getBooleanExtra(Automations.EXTRA_DEMO, false))
        }

        // A ride ends: the numbers a routine would log.
        runBlocking { Automations.rideEnded(context, longRide) }
        val ended = waitFor(Automations.RIDE_ENDED)
        assertEquals(20.0, ended.getDoubleExtra(Automations.EXTRA_DISTANCE_KM, 0.0), 0.0)
        assertEquals(30, ended.getIntExtra(Automations.EXTRA_DURATION_MIN, 0))
        assertEquals(88, ended.getIntExtra(Automations.EXTRA_TOP_SPEED_KMH, 0))
        assertEquals(0.55, ended.getDoubleExtra(Automations.EXTRA_FUEL_LITRES, 0.0), 0.0)
        assertEquals(58, ended.getIntExtra(Automations.EXTRA_FUEL_COST_RS, 0))
    }

    @Test fun aRideSaysWhatItBurnedAndCost() {
        val context = freshApp.context
        val day = SimpleDateFormat("d MMM", Locale.UK).format(Date(filledAt))
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, DeepLink.ride(longRide))).use {
            rule.onNodeWithTag("ride-fuel").performScrollTo()
            rule.onNodeWithText("≈ 0.55 L burned · ≈\u00A0₹\u00A058").assertExists()
            rule.onNodeWithText("At ₹\u00A0105.00 a litre, your fill-up on $day").assertExists()
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, DeepLink.ride(shortRide))).use {
            rule.onNodeWithTag("ride-fuel").performScrollTo()
            rule.onNodeWithText("≈ 0.22 L burned · ≈\u00A0₹\u00A023").assertExists()
        }
    }
}
