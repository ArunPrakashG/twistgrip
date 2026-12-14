package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A fill-up at one of a ride's stops is a fuel stop on the ride; one made while parked has a row in the logbook. */
@RunWith(AndroidJUnit4::class)
class FuelStopsFlowTest {

    // Invented: yesterday from 07:00, two legs with a 15 minute stop at the pump, and a top-up at 13:00 while parked.
    private val t0 = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val parkedAt = t0 + 6 * 3_600_000L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx: Context -> runBlocking { seed(ctx) } })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private fun stretch(out: MutableList<Sample>, from: Int, to: Int, kmh: Int, odo: Double, fuel: Int): Double {
        for (s in from..to) out += Sample(0, t0 + s * 1_000L, speedKmh = kmh, rpm = 5_000, throttlePct = 30, gear = 4, brake = false,
            fuelPct = fuel, odoKm = odo + (s - from) * kmh / 3600.0)
        return odo + (to - from) * kmh / 3600.0
    }

    private suspend fun seed(ctx: Context) {
        val db = PitwallDb.get(ctx)
        val samples = ArrayList<Sample>()
        var odo = 5_000.0
        odo = stretch(samples, 0, 600, 60, odo, fuel = 30)        // leg 1: 07:00 to 07:10, 10 km
        odo = stretch(samples, 1_500, 1_980, 45, odo, fuel = 70)  // leg 2: 07:25 to 07:33, 6 km
        db.rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t0), samples), samples)
        // Spotted from the gauge at the pump, and typed in after a top-up at home.
        db.garage().insert(FillUp(atMs = t0 + 900_000L, odoKm = 5_010.0, litres = 4.0, pricePerLitre = 118.0, full = false, auto = true, fromPct = 30, toPct = 70))
        db.garage().insert(FillUp(atMs = parkedAt, odoKm = odo, litres = 3.0, pricePerLitre = 130.0, full = false, fuel = "XP95"))
    }

    private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.UK).format(Date(ms))

    @Test fun aFillUpAtAStopIsAFuelStopOnTheRide() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("2 LEGS", substring = true)) }.isSuccess
        }
        // Only the top-up while parked gets a row of its own.
        assertEquals(1, rule.onAllNodesWithTag("fill-row").fetchSemanticsNodes().size)
        rule.onNode(hasText("2 LEGS", substring = true)).tap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("legs").fetchSemanticsNodes().isNotEmpty() }

        rule.onNodeWithText("2 LEGS · 1 STOP · 1 FUEL").assertExists()
        rule.onNodeWithTag("fuel-stop-1").assertExists()
        rule.onNodeWithText("Fuel stop · 15 min", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("30% to 70% · about 4.0 L · E20 petrol", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("₹ 472", useUnmergedTree = true).assertExists()
        // A fuel stop is not a place to split the ride.
        assertEquals(0, rule.onAllNodesWithTag("split-1", useUnmergedTree = true).fetchSemanticsNodes().size)

        // It opens the fill-up, headed with when the stop began; removing it leaves a plain stop.
        rule.onNodeWithTag("fuel-stop-1").scrollTap()
        rule.onNodeWithText("FUEL STOP · ${hm(t0 + 600_000L)}").assertExists()
        rule.onNodeWithTag("fill-sheet-remove").scrollTap()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2 LEGS · 1 STOP · 15 MIN").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, rule.onAllNodesWithTag("fuel-stop-1").fetchSemanticsNodes().size)
        rule.onNodeWithText("Stopped 15 min").assertExists()
        assertEquals(1, runBlocking { PitwallDb.get(rule.activity).garage().fillUps().first() }.size)
    }

    @Test fun aFillUpWhileParkedHasARowInTheLogbook() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("fill-row")) }.isSuccess
        }
        val title = "Fill-up · " + SimpleDateFormat("EEE d MMM, HH:mm", Locale.UK).format(Date(parkedAt))
        rule.onNodeWithText(title, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("3.0 L · XP95", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("₹ 390", useUnmergedTree = true).assertExists()

        rule.onNodeWithTag("fill-row").tap()
        rule.onNodeWithText("FILL-UP · " + SimpleDateFormat("d MMM, HH:mm", Locale.UK).format(Date(parkedAt)).uppercase(Locale.UK)).assertExists()
    }
}
