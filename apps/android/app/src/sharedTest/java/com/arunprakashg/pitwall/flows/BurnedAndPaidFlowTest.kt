package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.FuelJump
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** Money the rider paid is kept apart from money worked out for them, and an estimate says so and says from what. */
@RunWith(AndroidJUnit4::class)
class BurnedAndPaidFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val ctx get() = freshApp.context
    private val garage get() = PitwallDb.get(ctx).garage()
    private fun fills() = runBlocking { garage.fillUps().first() }

    private fun thisMonth(minutes: Int) = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis + minutes * 60_000L

    private fun ride(minutes: Int, km: Double, pct: Int): Long = runBlocking {
        val at = thisMonth(minutes)
        PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = at, endMs = at + 600_000, durationS = 600, distanceKm = km, avgSpeedKmh = 30, fuelUsedPct = pct), emptyList(),
        )
    }

    private fun open(what: String, check: () -> Unit) = ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, what)).use { check() }

    private fun spend(text: String) {
        rule.waitUntil(15_000) {
            runCatching { rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("fuel-spend"))).performScrollTo().assertIsDisplayed() }.isSuccess
        }
    }

    @Test fun aFillUpOffTheGaugeCountsAsPaidOnceItHasThePumpsLitres() {
        runBlocking { garage.insert(FillUp(atMs = thisMonth(1), odoKm = 12_000.0, litres = 6.0, pricePerLitre = 118.0, full = false, auto = true, fromPct = 29, toPct = 83)) }
        ride(2, 100.0, 50)   // 5.5 L at ₹ 118
        open("Fuel") {
            spend("≈\u00A0₹\u00A0649")
            spend("--")   // paid at the pump
            rule.onNodeWithTag("paid-note").assert(hasText("One this month was read off the gauge", substring = true))
            rule.onNodeWithTag("fill-up").performScrollTo()
            rule.onNodeWithText("≈ 6.0 L", useUnmergedTree = true).assertExists()

            // The pump said six litres too. Typing it is what makes it a figure the rider gave.
            rule.onNodeWithTag("fill-up").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("fill-sheet").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("fill-sheet-paid").assert(hasText("≈\u00A0₹\u00A0708"))
            rule.onNodeWithTag("fill-sheet-litres").performTextClearance()
            rule.onNodeWithTag("fill-sheet-litres").performTextInput("6.0")
            rule.onNodeWithTag("fill-sheet-paid").assert(hasText("₹\u00A0708"))
            rule.onNodeWithTag("fill-sheet-save").scrollTap()
            rule.waitUntil(5_000) { !fills().single().auto }

            spend("₹\u00A0708")
            rule.onNodeWithTag("paid-note").assert(hasText("₹\u00A0708 paid at the pump in all."))
        }
    }

    @Test fun aShortRideCostsTheSameWithTheBikeConnectedAndSaysHow() {
        ride(1, 100.0, 50)
        val short = ride(20, 5.0, 1)
        fun check() = open(DeepLink.ride(short)) {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("ride-fuel").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("ride-fuel").performScrollTo()
            // 105 km on 51% of 11 L is 18.7 km/l, so 5 km is 0.27 L.
            rule.onNodeWithText("≈ 0.27 L burned · ≈\u00A0₹\u00A030").assertExists()
            rule.onNodeWithText("The gauge barely moved, so the litres are the distance at 18.7 km/l.").assertExists()
        }
        check()
        // The cluster's own average is 34 km/l, and it is there only while the bike is.
        bike(System.currentTimeMillis(), fuelPct = 60)
        assertEquals(34, Live.avgKmpl.intValue)
        check()
    }

    @Test fun aSpottedFillUpNeverTurnsTheDefaultPriceIntoTheRiders() {
        val r = ride(1, 100.0, 50)
        FuelJump.reset()
        feed(System.currentTimeMillis()) { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 12, sideStandDown = true) }
        var at = hold(20, System.currentTimeMillis() - 30 * 60_000L)
        at = hold(80, at + 60_000)
        rule.waitUntil(5_000) { fills().isNotEmpty() }
        assertTrue(fills().single().auto)
        assertNull(fills().single().pricePerLitre)
        // One that an earlier version logged at Bengaluru's price is no price of the rider's either.
        runBlocking { garage.insert(FillUp(atMs = at, odoKm = null, litres = 6.0, pricePerLitre = FuelPrice.DEFAULT_PER_LITRE, auto = true)) }
        open(DeepLink.ride(r)) {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("ride-fuel").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("ride-fuel").performScrollTo()
            rule.onNodeWithText("Litres from the fuel gauge.").assertExists()
            rule.onNodeWithText("At ₹\u00A0111.68 a litre, Bengaluru's", substring = true).assertExists()
        }
    }

    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    /** The bike parked with its gauge at [fuelPct]. */
    private fun bike(now: Long, fuelPct: Int) = feed(now) {
        FrameBuilder.live(it, 0, 120_000, fuelPct = fuelPct, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0)
    }

    /** One frame from the real bike, as the link thread hands it on. */
    private fun feed(now: Long, build: (ByteArray) -> Unit) = rule.runOnUiThread {
        build(frame)
        if (FrameDecoder.decode(frame, telemetry, now) && telemetry.changed != 0L) {
            if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
            Live.publish(telemetry, Source.Bike)
        }
        Watch.onFrame(Source.Bike, telemetry, now)
    }

    /** The gauge at [fuelPct] for 25 s from [fromMs]; returns the time after. */
    private fun hold(fuelPct: Int, fromMs: Long): Long {
        for (s in 0..25) bike(fromMs + s * 1_000L, fuelPct)
        return fromMs + 26_000
    }
}
