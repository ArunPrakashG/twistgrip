package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.rides.RideJoin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A ride's economy is only shown when the fuel gauge moved enough to measure it. */
@RunWith(AndroidJUnit4::class)
class RideEconomyFlowTest {

    private var coarse = 0L
    private var lagging = 0L
    private var measured = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx) } }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun ride(ctx: Context, km: Double, pct: Int): Long {
        val now = System.currentTimeMillis()
        return PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = now - 3_600_000, endMs = now - 1_800_000, durationS = 1_800, distanceKm = km, avgSpeedKmh = 40, fuelUsedPct = pct),
            emptyList(),
        )
    }

    private suspend fun seed(ctx: Context) {
        coarse = ride(ctx, 15.2, 1)     // one gauge step: would read 138.2 km/l
        lagging = ride(ctx, 40.0, 3)    // the gauge hasn't caught up: would read 121.2 km/l
        measured = ride(ctx, 33.0, 10)  // 1.1 L: 30.0 km/l
    }

    private fun open(id: Long, check: () -> Unit) =
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, DeepLink.ride(id))).use {
            rule.onNodeWithTag("ride-detail").assertExists()
            check()
        }

    private fun assertNotShown(text: String) =
        assertTrue("$text is on screen", rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty())

    /** A stretch of [seconds] with the gauge going from [from] to [to], starting at [start]. */
    private fun stretch(start: Long, seconds: Int, from: Int, to: Int, speed: Int = 60) = (0 until seconds).map { i ->
        Sample(rideId = 0, tMs = start + i * 1_000L, speedKmh = speed, rpm = 5_000, throttlePct = null, gear = 3, brake = false,
            fuelPct = from + (to - from) * i / maxOf(seconds - 1, 1), odoKm = 100.0 + i * 0.02, lat = null, lon = null, altM = null, batteryV = null, engineTempRaw = null)
    }

    @Test fun theSideStandsLeanIsNotFuel() {
        val t = 1_700_000_000_000L
        // Pulls away from the stand at 44%, rides 36% down to 32%, and parks back on the stand at 40%.
        val parkedBothEnds = stretch(t, 20, 44, 44, speed = 0) + stretch(t + 20_000, 600, 36, 32) + stretch(t + 620_000, 20, 40, 40, speed = 0)
        assertEquals(4, RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t), parkedBothEnds).fuelUsedPct)
        // Never moved: nothing was measured.
        assertNull(RideMath.fuelUsedPct(stretch(t, 60, 44, 40, speed = 0)))
    }

    @Test fun aFuelStopInsideARideDoesNotHideWhatItBurned() {
        val t = 1_700_000_000_000L
        val fuelStop = stretch(t, 600, 40, 30) + stretch(t + 600_000 + 5 * 60_000, 600, 90, 85)
        assertEquals(15, RideMath.fuelUsedPct(fuelStop))
    }

    @Test fun ridesAlreadySavedAreRecountedOnce() = runBlocking {
        val ctx = freshApp.context
        val dao = PitwallDb.get(ctx).rides()
        val t = 1_700_000_000_000L
        val samples = stretch(t, 20, 44, 44, speed = 0) + stretch(t + 20_000, 900, 36, 26) + stretch(t + 920_000, 20, 35, 35, speed = 0)
        val old = dao.insertWithSamples(Ride(origin = RideOrigin.BIKE, startMs = t, endMs = t + 940_000, distanceKm = 15.2, fuelUsedPct = 9), samples)
        Settings(ctx).fuelRecounted = false

        RideJoin.recountFuel(ctx, dao)
        assertEquals(10, dao.get(old)?.fuelUsedPct)
        assertEquals("a ride without samples keeps its figure", 10, dao.get(measured)?.fuelUsedPct)

        dao.update(dao.get(old)!!.copy(fuelUsedPct = 9))
        RideJoin.recountFuel(ctx, dao)
        assertEquals("only once", 9, dao.get(old)?.fuelUsedPct)
    }

    @Test fun aRideTheGaugeCanTMeasureShowsNoEconomy() {
        open(coarse) { assertNotShown("138.2") }
        open(lagging) { assertNotShown("121.2") }
        open(measured) { rule.onNodeWithText("30.0").assertExists() }
    }
}
