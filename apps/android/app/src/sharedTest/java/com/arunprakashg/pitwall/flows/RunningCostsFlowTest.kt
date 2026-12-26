package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.RideExport
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What the bike costs a kilometre: fuel from the fill-ups, and what the rider adds for everything else. */
@RunWith(AndroidJUnit4::class)
class RunningCostsFlowTest {

    private val today: LocalDate = LocalDate.now()
    private fun daysAgo(days: Long) = System.currentTimeMillis() - days * 86_400_000L
    private fun fill(days: Long, odoKm: Double) = FillUp(atMs = daysAgo(days), odoKm = odoKm, litres = 10.0, pricePerLitre = 100.0, full = true)

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val db get() = PitwallDb.get(freshApp.context)
    private fun expenses() = runBlocking { db.expenses().all().first() }
    private fun seed(vararg fills: FillUp) = runBlocking { fills.forEach { db.garage().insert(it) } }
    private fun awaitText(tag: String, text: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag(tag) and hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun servicesAndInsuranceJoinTheFuelInOneFigure() {
        // Three full tanks 300 km apart, 30 km/l at ₹ 100, and 40 km since the last: 20 L burned from the pump, 1.33 L since.
        seed(fill(80, 10_000.0), fill(50, 10_300.0), fill(20, 10_600.0))
        runBlocking { db.expenses().insert(Expense(kind = "tyres", amountRs = 9_000.0, paidDay = today.minusDays(200).toEpochDay())) }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Fuel")).use {
            it.onActivity { LastKnown.odoDeciKm.intValue = 106_400 }
            // The tyres were paid for before the first fill-up, so only fuel counts: 2,133 over 640 km.
            rule.awaitNode(hasTestTag("running-costs-link") and hasText("₹\u00A03.33")).scrollTap()
            awaitText("cost-per-km", "₹\u00A03.33")
            rule.onNodeWithText("not counted, before", substring = true, useUnmergedTree = true).assertExists()
            awaitText("cost-ridden", "640")

            rule.onNodeWithTag("expense-add").scrollTap()
            rule.awaitNode(hasTestTag("expense-save")).assertIsNotEnabled()
            rule.onNodeWithTag("expense-amount").performTextInput("1200")
            rule.onNodeWithTag("expense-note").performScrollTo().performTextInput("Second service")
            rule.onNodeWithTag("expense-save").scrollTap()
            awaitText("cost-per-km", "₹\u00A05.21")
            awaitText("cost-spent", "₹\u00A03,333")
            awaitText("cost-other", "₹\u00A01.88")

            // A year's insurance from today is one day used so far, not the whole year.
            val year = ChronoUnit.DAYS.between(today, today.plusMonths(12))
            rule.onNodeWithTag("expense-add").scrollTap()
            rule.awaitNode(hasTestTag("expense-kind-insurance")).scrollTap()
            rule.onNodeWithTag("expense-amount").performScrollTo().performTextInput("${year * 64}")
            rule.onNodeWithTag("expense-spread").performScrollTo().assert(hasText("1 of $year days, ₹\u00A064.", substring = true))
            rule.onNodeWithTag("expense-save").scrollTap()
            awaitText("cost-spent", "₹\u00A03,397")
            awaitText("cost-per-km", "₹\u00A05.31")
            val policy = expenses().single { e -> e.kind == "insurance" }
            assertEquals(today.toEpochDay(), policy.startDay)
            assertEquals(12, policy.months)

            // Changed, then deleted.
            rule.onNode(hasTestTag("expense-row") and hasText("Service")).scrollTap()
            rule.awaitNode(hasTestTag("expense-amount")).performTextReplacement("1840")
            rule.onNodeWithTag("expense-save").scrollTap()
            awaitText("cost-per-km", "₹\u00A06.31")

            // Everything is in the rider's own file.
            val csv = RideExport.spending(freshApp.context).readText().trim().lines()
            assertEquals(1 + 3 + 3, csv.size)
            assertTrue(csv.any { l -> l.contains(",Service,1840.00,") && l.contains("Second service") })
            assertTrue(csv.any { l -> l.contains(",Fuel,1000.00,E20,10.00,100.00,10300.0") })
            assertTrue(csv.any { l -> l.endsWith("$today,12") })
        }
    }

    @Test fun theFigureWaitsForEnoughDistance() {
        seed(fill(6, 12_000.0))
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Fuel")).use {
            it.onActivity { LastKnown.odoDeciKm.intValue = 121_200 }
            rule.onNodeWithTag("running-costs-link").scrollTap()
            awaitText("cost-waits", "Shows after 500\u00A0km. You've ridden 120\u00A0km since the first fill-up you logged.")
            awaitText("cost-per-km", "--")
            rule.onNodeWithText("Nothing yet").assertExists()
        }
    }

    @Test fun aServiceJustLoggedCanTakeItsCost() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Health")).use {
            // The page fills in once the bike is connected.
            it.onActivity {
                val t = Telemetry()
                val bytes = ByteArray(Frame.SIZE)
                FrameBuilder.live(bytes, 0, 70_000, fuelPct = 50, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 1_400)
                FrameDecoder.decode(bytes, t, System.currentTimeMillis())
                Live.switchTo(Source.Bike)
                Live.publish(t, Source.Bike)
            }
            rule.awaitNode(hasTestTag("service-log")).scrollTap()
            rule.onNodeWithTag("service-odo").performScrollTo().performTextReplacement("7000")
            rule.onNodeWithTag("service-save").scrollTap()
            rule.awaitNode(hasTestTag("service-cost")).scrollTap()
            rule.awaitNode(hasTestTag("expense-amount") and hasAnyAncestor(hasTestTag("expense-sheet"))).performTextInput("2150")
            rule.onNodeWithTag("expense-save").scrollTap()
            rule.waitUntil(10_000) { expenses().isNotEmpty() }
            val e = expenses().single()
            assertEquals("service", e.kind)
            assertEquals(2150.0, e.amountRs, 0.0)
            rule.onNodeWithTag("service-cost").assertDoesNotExist()
        }
    }
}
