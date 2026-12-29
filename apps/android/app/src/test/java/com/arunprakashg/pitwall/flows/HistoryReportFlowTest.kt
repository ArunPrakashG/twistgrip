package com.arunprakashg.pitwall.flows

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.report.BikeHistory
import com.arunprakashg.pitwall.report.ReportChoice
import com.arunprakashg.pitwall.report.ReportPdf
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/** The PDF of the bike's history: what goes in, what never does, and that it says when there is a gap. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)   // the pages are really drawn
class HistoryReportFlowTest {

    private val now = System.currentTimeMillis()
    private fun daysAgo(days: Long) = now - days * 86_400_000L
    private val today = LocalDate.now()

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx ->
        runBlocking {
            val db = PitwallDb.get(ctx)
            val id = Bikes.add(ctx, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id).id
            // Rides at 7,794 to 7,820 km and at 8,400 km, a 31 day gap, and three full tanks.
            listOf(Triple(80L, 7_794.0, 7_820.0), Triple(49L, 8_380.0, 8_400.0)).forEach { (day, from, to) ->
                db.rides().insertWithSamples(
                    Ride(origin = RideOrigin.BIKE, startMs = daysAgo(day), endMs = daysAgo(day) + 1_200_000, durationS = 1_200, distanceKm = to - from, bikeId = id),
                    listOf(0L to from, 1_200_000L to to).map { (t, km) ->
                        Sample(0, daysAgo(day) + t, speedKmh = 60, rpm = 4_000, throttlePct = 20, gear = 4, brake = false, fuelPct = 60, odoKm = km)
                    },
                )
            }
            listOf(48L to 8_400.0, 30L to 8_700.0, 10L to 9_000.0).forEach { (day, km) ->
                db.garage().insert(FillUp(atMs = daysAgo(day), odoKm = km, litres = 10.0, pricePerLitre = 100.0, full = true, bikeId = id))
            }
            db.expenses().insert(Expense(kind = "service", amountRs = 2_350.0, paidDay = today.minusDays(10).toEpochDay(), note = "Second service", bikeId = id))
            db.expenses().insert(Expense(kind = "tyres", amountRs = 9_100.0, paidDay = today.minusDays(20).toEpochDay(), bikeId = id))
            db.expenses().insert(Expense(kind = "insurance", amountRs = 3_650.0, paidDay = today.minusDays(20).toEpochDay(), months = 12, bikeId = id))
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun history() = runBlocking { BikeHistory.read(freshApp.context, Bikes.scope(freshApp.context).first()) }

    @Test fun theReportSaysWhatTheBikeSaidAndWhatTheOwnerTyped() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "YourBike")).use {
            rule.awaitNode(hasTestTag("open-report")).scrollTap()
            rule.awaitNode(hasTestTag("report-odometer")).assertIsOn()
            rule.onNodeWithTag("report-services").assertIsOn()
            rule.onNodeWithTag("report-economy").assertIsOn()
            rule.onNodeWithText("1 logged").assertExists()
            rule.onNodeWithText("From 2 fill-ups").assertExists()
            // The amounts start off, and insurance isn't among them. There is no name to give.
            rule.onNodeWithTag("report-spending").assertIsOff().assertIsEnabled()
            rule.onNodeWithText("1 expense, with amounts").assertExists()
            rule.onNodeWithTag("report-name").assertIsOff().assertIsNotEnabled()

            rule.onNodeWithTag("report-make").scrollTap()
            rule.awaitNode(hasTestTag("report-page")).assertExists()
            rule.onNodeWithTag("report-share").performScrollTo().assertIsEnabled()
            rule.onNodeWithTag("report-save").performScrollTo().assertIsEnabled()
            // Back goes to the choices, not out of the page.
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            rule.awaitNode(hasTestTag("report-make")).assertExists()
        }

        val h = history()
        assertEquals(7_794.0, h.readings.first().km, 0.0)
        assertEquals(9_000.0, h.readings.last().km, 0.0)
        assertEquals(31L, h.longestGapDays)
        assertTrue(h.drops.isEmpty())
        assertEquals(9_000.0, h.services.single().km!!, 0.0)
        assertEquals(30.0, h.kmpl!!, 0.01)
        assertEquals(600.0, h.kmplOverKm, 0.0)
        assertEquals(listOf("tyres"), h.spending.map { e -> e.kind })
    }

    @Test fun aLongHistoryRunsOverSeveralPagesAndSharesAsAPdf() {
        runBlocking {
            val db = PitwallDb.get(freshApp.context).expenses()
            repeat(60) { i -> db.insert(Expense(kind = "repairs", amountRs = 100.0 + i, paidDay = today.minusDays(i.toLong()).toEpochDay(), note = "Repair $i with a note that is far too long to fit on its line of the page", bikeId = Settings(freshApp.context).bikeId)) }
        }
        val pdf = ReportPdf(freshApp.context, history(), ReportChoice(spending = true), today)
        assertTrue("${pdf.pageCount} pages", pdf.pageCount in 3..4)
        repeat(pdf.pageCount) { i ->
            val page = pdf.picture(i, 595)
            assertEquals(842, page.height)
            System.getenv("REPORT_SHOTS")?.let { dir -> java.io.File(dir, "report-$i.png").outputStream().use { o -> pdf.picture(i, 1190).compress(Bitmap.CompressFormat.PNG, 100, o) } }
        }
        // Robolectric has no PDF writer behind PdfDocument, so the file itself is only checked on a device.
        if (Build.FINGERPRINT == "robolectric") return
        val out = ByteArrayOutputStream()
        pdf.write(out)
        assertTrue(out.toByteArray().decodeToString().startsWith("%PDF"))
    }
}
