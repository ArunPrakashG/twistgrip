package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import kotlin.math.floor

/** Economy out of a gauge that reads in whole percent of the tank: what it says must not lean low. */
@RunWith(AndroidJUnit4::class)
class GaugeEconomyFlowTest {
    private var bike = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> bikeOf(ctx, Models.RTR_310.id) }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val ctx get() = freshApp.context
    private val rides get() = PitwallDb.get(ctx).rides()

    private fun bikeOf(ctx: Context, model: String) = runBlocking {
        bike = PitwallDb.get(ctx).bikes().insert(Bike(name = "Mine", modelId = model, addedMs = 1))
        Settings(ctx).bikeId = bike
        Settings(ctx).modelId = model
    }

    /** Minutes into this month, so every ride is in the month Insights shows. */
    private fun thisMonth(minutes: Int) = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis + minutes * 60_000L

    private fun ride(n: Int, km: Double, pct: Int, model: String = Models.RTR_310.id) = runBlocking {
        val at = thisMonth(n * 12)
        rides.insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = at, endMs = at + 600_000, durationS = 600, distanceKm = km, avgSpeedKmh = 40, fuelUsedPct = pct, modelId = model, bikeId = bike), emptyList(),
        )
    }

    /** Readings a second apart: 20 m each while moving at 72 km/h, with the gauge at each one from [fuel]. */
    private fun readings(fromMs: Long, count: Int, fromKm: Double, speed: Int = 72, fuel: (Int) -> Int) = (0 until count).map { i ->
        Sample(0, fromMs + i * 1_000L, speedKmh = speed, rpm = if (speed > 0) 4_000 else 1_500, throttlePct = 20, gear = 4, brake = false,
            fuelPct = fuel(i), odoKm = fromKm + if (speed > 0) i * 0.02 else 0.0)
    }

    private fun onInsights(check: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-economy").fetchSemanticsNodes().isNotEmpty() }
        check()
    }

    @Test fun shortCommutesAddUpToTheBikesOwnFigure() {
        // Twenty 9 km commutes at 33 km/l burn 2.48% each, which the gauge shows as 2 on some and 3 on others.
        fun level(n: Int) = floor(100 - n * 9.0 / 33.0 / 11.0 * 100).toInt()
        repeat(20) { ride(it, 9.0, level(it) - level(it + 1)) }
        onInsights {
            // 180 km on half a tank. The rides that showed 3% alone would say 27.3.
            rule.onNode(hasTestTag("insight-economy") and hasText("32.7")).performScrollTo().assertIsDisplayed()
            assertTrue(rule.onAllNodesWithText("27.3", substring = true).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test fun ridesTooShortForAFigureEachStillGiveTheMonthOne() {
        repeat(4) { ride(it, 7.0, 2) }
        // 28 km on 0.88 L.
        onInsights { rule.onNode(hasTestTag("insight-economy") and hasText("31.8")).performScrollTo().assertIsDisplayed() }
    }

    @Test fun aFillUpWithTheKeyOnIsNotFuelComingBack() {
        val t = thisMonth(60)
        val before = readings(t, 600, 100.0) { 50 - it / 100 }                                             // 50 down to 45
        fun pump(seconds: Int) = readings(t + 600_000, seconds, 112.0, speed = 0) { 55 }                   // on the stand
        val after = readings(t + 780_000, 600, 112.0) { 48 - it / 120 }                                    // 48 down to 44
        assertEquals(5 + 4, RideMath.fuelUsedPct(before + pump(180) + after))

        // A long red light the gauge comes out of a point higher is the fuel settling, not a pump.
        val settled = readings(t + 780_000, 600, 112.0) { 46 - it / 120 }
        assertEquals(50 - 42, RideMath.fuelUsedPct(before + pump(180) + settled))

        // A gauge that jumps about on the move is not a pump either.
        val wobble = readings(t + 600_000, 600, 112.0) { if (it % 50 == 0) 49 else 44 }
        assertEquals(50 - 44, RideMath.fuelUsedPct(before + wobble))
    }

    @Test fun economyBySpeedStartsAtAStepOfTheGauge() = runBlocking {
        // 3.64 km a step, but each ride starts halfway down one: 33.1 km/l from the first step on.
        // Charging the half step as a whole one would claim 24.8.
        repeat(3) { n ->
            val s = readings(thisMonth(60 + n * 60), 91 + 182 * 2 + 60, 1_000.0 * (n + 1)) { 49 - (it + 91) / 182 }
            rides.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = s.first().tMs, modelId = Models.RTR_310.id, bikeId = bike), s), s)
        }
        onInsights {
            rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("insight-sweet") and hasContentDescription("Best economy between 70 and 80", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("insight-sweet").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("economy-speed").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasContentDescription("Economy by speed: 70, 33.1", substring = true)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun speedsThatComeOutTheSameHaveNoCheapestOne() = runBlocking {
        for ((k, speed) in listOf(45, 72).withIndex()) repeat(3) { n ->
            val s = readings(thisMonth(60 + (k * 3 + n) * 60), 91 + 182 * 2 + 60, 1_000.0 * (k * 3 + n + 1), speed) { 49 - (it + 91) / 182 }
            rides.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = s.first().tMs, modelId = Models.RTR_310.id, bikeId = bike), s), s)
        }
        onInsights {
            rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("insight-sweet") and hasContentDescription("Much the same at any speed", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("insight-sweet").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("economy-speed").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasContentDescription("Economy by speed: 40, 33.1, 70, 33.1", substring = true)).performScrollTo().assertIsDisplayed()
            assertTrue(rule.onAllNodesWithTag("economy-cost").fetchSemanticsNodes().isEmpty())
        }
    }

    @Test fun thePumpsLitresAreTrustedOverTheGauge() {
        ride(0, 100.0, 50)   // the gauge would say 18.2 km/l
        val garage = PitwallDb.get(ctx).garage()
        fun fill(day: Int, odo: Double, auto: Boolean = false) = runBlocking {
            garage.insert(FillUp(atMs = thisMonth(day), odoKm = odo, litres = 10.0, pricePerLitre = 120.0, fuel = FillUp.E20, bikeId = bike, auto = auto))
        }
        fun perKm(text: String) = ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, "Fuel")).use {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("fuel-spend").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("fuel-spend"))).performScrollTo().assertIsDisplayed()
        }
        fill(1, 1_000.0)
        // Litres Twistgrip read off the gauge are no better than the gauge.
        fill(2, 1_400.0, auto = true)
        perKm("≈\u00A0₹\u00A06.6/km")
        fill(3, 1_700.0)
        perKm("≈\u00A0₹\u00A04.0/km")
    }

    @Test fun eachModelHasItsOwnTank() {
        bikeOf(ctx, Models.RTR_160_180.id)
        ride(0, 36.0, 10, Models.RTR_160_180.id)
        // 10% of 12 L, where the RTR 310's 11 L would make it 32.7.
        onInsights { rule.onNode(hasTestTag("insight-economy") and hasText("30.0")).performScrollTo().assertIsDisplayed() }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, "Fuel")).use { rule.onNodeWithText("TANK 12 L").assertExists() }
    }
}
