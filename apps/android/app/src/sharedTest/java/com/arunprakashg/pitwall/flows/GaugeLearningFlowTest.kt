package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.FuelJump
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.surfaces.DeepLink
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

/** The rider's own fill-ups say how much fuel 1% of the gauge holds, and every ride is worked out with it. */
@RunWith(AndroidJUnit4::class)
class GaugeLearningFlowTest {
    private var bike = 0L
    private val now = System.currentTimeMillis()

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> bike = newBike(ctx, "Mine"); ride(ctx, bike) }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val ctx get() = freshApp.context
    private val garage get() = PitwallDb.get(ctx).garage()

    /** Made, and now the active one. */
    private fun newBike(ctx: Context, name: String) = runBlocking {
        PitwallDb.get(ctx).bikes().insert(Bike(name = name, modelId = Models.RTR_310.id, addedMs = 1)).also {
            Settings(ctx).bikeId = it
            Settings(ctx).modelId = Models.RTR_310.id
        }
    }

    /** This month, 64 km on 20 points: 29.1 km/l by the 11 L tank, 33.3 when a point holds 0.096 L. */
    private fun ride(ctx: Context, bike: Long) = runBlocking {
        val at = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis + 60_000
        PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = at, endMs = at + 5_400_000, durationS = 5_400, distanceKm = 64.0, avgSpeedKmh = 43, fuelUsedPct = 20, modelId = Models.RTR_310.id, bikeId = bike), emptyList(),
        )
    }

    private fun fill(daysAgo: Int, litres: Double, from: Int?, to: Int?, auto: Boolean = false, onBike: Long = bike) = runBlocking {
        garage.insert(FillUp(atMs = now - daysAgo * 86_400_000L, odoKm = null, litres = litres, pricePerLitre = 120.0, full = false, auto = auto, fromPct = from, toPct = to, bikeId = onBike))
    }

    private fun fourThatAgree() { fill(2, 6.72, 22, 92); fill(9, 5.58, 20, 80); fill(16, 4.95, 35, 85); fill(24, 3.84, 40, 80) }

    private fun day(daysAgo: Int) = SimpleDateFormat("d MMM", Locale.UK).format(Date(now - daysAgo * 86_400_000L))

    private fun waitFor(text: String) = rule.waitUntil(15_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun words(text: String) {
        waitFor(text)
        rule.onNodeWithTag("gauge-words").performScrollTo().assertTextContains(text, substring = true)
    }

    private fun onFuel(check: () -> Unit) = ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, "Fuel")).use {
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("gauge-card").fetchSemanticsNodes().isNotEmpty() }
        check()
    }

    private fun insightsSay(kmpl: String) = ActivityScenario.launch(MainActivity::class.java).use {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodes(hasText(kmpl, substring = true) and hasAnyAncestor(hasTestTag("insight-economy"))).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun untilItKnowsItSaysHowManyMoreFillUpsItNeeds() {
        onFuel {
            words("1% as 0.11 L, from the tank's size. Log what the pump says for three fill-ups")
            rule.onNodeWithText("0 OF 3 FILL-UPS").assertExists()
            fill(2, 6.72, 22, 92)
            words("two more fill-ups")
            rule.onNodeWithText("1 OF 3 FILL-UPS").assertExists()
            // The litres of this one are Twistgrip's own guess, so it teaches nothing.
            fill(5, 5.5, 20, 70, auto = true)
            fill(9, 5.58, 20, 80)
            words("one more fill-up and it can measure it")
        }
        insightsSay("29.1")
    }

    @Test fun onceMeasuredEveryRideIsWorkedOutWithIt() {
        fourThatAgree()
        onFuel {
            val month = SimpleDateFormat("MMMM", Locale.UK).format(Date())
            words("The tank's size says 0.11 L. With your gauge, $month reads 33.3 km/l, not 29.1.")
            rule.onNodeWithText("MEASURED").assertExists()
            rule.onNodeWithText("0.096 L").assertExists()
            rule.onNodeWithText("4 fill-ups, 0.093 to 0.099 L", useUnmergedTree = true).assertExists()
        }
        insightsSay("33.3")
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.tab("Logbook").performClick()
            rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
            rule.onAllNodesWithTag("ride-row")[0].tap()
            waitFor("1.92 L burned")
            rule.onNodeWithTag("ride-fuel").assertTextContains("Litres from your gauge, measured from 4 fill-ups.")
        }
    }

    @Test fun thePageShowsWhatCountsWhatDoesNotAndTheSwitch() {
        fourThatAgree()
        fill(30, 8.9, 14, 100)
        fill(33, 1.2, 60, 71)
        fill(36, 5.0, null, null)
        onFuel {
            waitFor("How it was worked out")
            rule.onNodeWithTag("gauge-open").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("gauge-used").fetchSemanticsNodes().size == 4 }
            rule.onNodeWithText(day(2)).assertExists()
            rule.onNodeWithText("6.72 L · 22% to 92%").assertExists()
            rule.onNodeWithText("Filled to the brim, so the gauge can't show it all").assertExists()
            rule.onNodeWithText("The gauge rose by less than 20 points").assertExists()
            rule.onNodeWithText("The gauge wasn't read before and after it").assertExists()

            // Off goes back to the tank's size, for this bike.
            rule.onNodeWithTag("gauge-use").scrollTap()
            rule.onNodeWithContentDescription("Back").performClick()
            words("Switched off, so 1% is 0.11 L, from the tank's size.")
            rule.onNodeWithText("OFF").assertExists()
        }
        insightsSay("29.1")
        onFuel {
            waitFor("How it was worked out")
            rule.onNodeWithTag("gauge-open").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("gauge-use").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("gauge-use").scrollTap()
        }
        insightsSay("33.3")
    }

    @Test fun fillUpsThatDisagreeAreNotUsedUntilTheyArePutRight() {
        fill(2, 4.9, 20, 90)     // 0.07
        fill(9, 7.0, 25, 75)     // 0.14
        fill(16, 4.95, 35, 85)   // 0.099
        onFuel {
            words("Your last 3 fill-ups give 0.07 to 0.14 L for 1%, too far apart to trust.")
            rule.onNodeWithText("NOT USED YET").assertExists()
            rule.onNodeWithTag("gauge-open").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("gauge-used").fetchSemanticsNodes().size == 3 }
            assertEquals(0, rule.onAllNodesWithTag("gauge-use").fetchSemanticsNodes().size)
            // The newest had a digit wrong: the pump said 6.93.
            rule.onAllNodesWithTag("gauge-used")[0].scrollTap()
            rule.onNodeWithTag("fill-sheet-litres").performTextReplacement("6.93")
            rule.onNodeWithTag("fill-sheet-save").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("gauge-use").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("Back").performClick()
            words("The tank's size says 0.11 L.")
            rule.onNodeWithText("0.099 L").assertExists()
        }
    }

    @Test fun openingAFillUpAndSavingItKeepsThePumpsLitres() {
        fourThatAgree()
        onFuel {
            waitFor("How it was worked out")
            rule.onNodeWithTag("gauge-open").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("gauge-used").fetchSemanticsNodes().size == 4 }
            rule.onAllNodesWithTag("gauge-used")[0].scrollTap()
            rule.onNodeWithText("6.72 L went in").assertExists()
            rule.onNodeWithTag("fill-sheet-save").scrollTap()
            rule.waitForIdle()
        }
        assertEquals(6.72, runBlocking { garage.fillUps().first() }.maxBy { it.atMs }.litres, 0.0)
    }

    @Test fun eachBikeHasItsOwn() {
        fourThatAgree()
        val other = newBike(ctx, "Other")
        ride(ctx, other)
        onFuel { words("three fill-ups") }
        insightsSay("29.1")
    }

    @Test fun aFillUpTypedAfterTheGaugeJumpedKeepsWhatTheGaugeRead() {
        runBlocking { garage.insert(FillUp(atMs = System.currentTimeMillis() - 600_000, odoKm = null, litres = 7.5, pricePerLitre = null, full = false, auto = true, fromPct = 22, toPct = 92, bikeId = bike)) }
        onFuel {
            rule.onNodeWithTag("fill-log").scrollTap()
            rule.onNodeWithTag("fill-price").performTextReplacement("100")
            rule.onNodeWithTag("fill-amount").performTextInput("672")
            rule.onNodeWithTag("fill-save").scrollTap()
            words("two more fill-ups")
        }
        val f = runBlocking { garage.fillUps().first() }.single()
        assertEquals(listOf(6.72, 22, 92, false), listOf(f.litres, f.fromPct, f.toPct, f.auto))
    }

    @Test fun aFillUpTypedBeforeTheBikeIsOnTakesTheReadingsWhenTheyCome() {
        FuelJump.reset()
        // Read at 22% on the stand, then filled with the key off and typed in at the pump, before the gauge is seen again.
        val t0 = now - 30 * 60_000L
        fun hold(pct: Int, fromMs: Long) = (0..25).forEach { frame(fromMs + it * 1_000L, pct) }
        onFuel {
            hold(22, t0)
            runBlocking { garage.insert(FillUp(atMs = t0 + 300_000, odoKm = null, litres = 6.72, pricePerLitre = 120.0, full = false, bikeId = bike)) }
            words("three fill-ups")
            hold(92, t0 + 420_000)
            words("two more fill-ups")
        }
        val f = runBlocking { garage.fillUps().first() }.single()
        assertEquals(listOf(6.72, 22, 92, false), listOf(f.litres, f.fromPct, f.toPct, f.auto))
    }

    private val telemetry = Telemetry()
    private val bytes = ByteArray(Frame.SIZE)

    /** Parked upright, one frame from the real bike as the link hands it over. */
    private fun frame(at: Long, pct: Int) = rule.runOnUiThread {
        fun send() {
            if (FrameDecoder.decode(bytes, telemetry, at) && telemetry.changed != 0L) {
                if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
                Live.publish(telemetry, Source.Bike)
            }
            Watch.onFrame(Source.Bike, telemetry, at)
        }
        FrameBuilder.status(bytes, gear = 0, engineTempC = 30, batteryV = 12, sideStandDown = false); send()
        FrameBuilder.live(bytes, 0, 120_000, fuelPct = pct, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0); send()
    }
}
