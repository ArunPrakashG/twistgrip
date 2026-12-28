package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The logbook's calendar goes back through the months, and a tapped day shows its rides and what they add up to. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LogbookDayFlowTest {

    private val last: YearMonth = YearMonth.now().minusMonths(1)
    private fun at(d: LocalDate, hour: Int) = d.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun ride(d: LocalDate, hour: Int, km: Double, seconds: Long) = Ride(
        origin = RideOrigin.BIKE, startMs = at(d, hour), endMs = at(d, hour) + seconds * 1000, durationS = seconds, distanceKm = km,
        maxSpeedKmh = 80, avgSpeedKmh = 40, maxRpm = 7_000, brakeCount = 2, fuelUsedPct = 8, hasRoute = false,
    )

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val db = PitwallDb.get(ctx)
            // Two rides and a fill-up between them on the 10th of last month, and one the month before that.
            db.rides().insertWithSamples(ride(last.atDay(10), 8, 30.0, 3_600), emptyList())
            db.rides().insertWithSamples(ride(last.atDay(10), 18, 20.0, 3_600), emptyList())
            db.rides().insertWithSamples(ride(last.minusMonths(1).atDay(5), 9, 12.5, 1_800), emptyList())
            db.garage().insert(FillUp(atMs = at(last.atDay(10), 13), odoKm = null, litres = 5.0, pricePerLitre = 100.0))
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun title(d: LocalDate) = d.format(DateTimeFormatter.ofPattern("EEE d MMMM", Locale.UK))

    @Test fun aDayOnTheCalendarOpensItsRidesAndTheirTotals() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("logbook").fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("heat-map")) }.isSuccess }
            rule.onNodeWithTag("calendar-later").assertIsNotEnabled()
            rule.onNodeWithTag("calendar-earlier").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("calendar-total").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("50.0 km").assertExists()
            rule.onNodeWithContentDescription("10: 50.0 km, fill-up").performClick()

            rule.waitUntil(10_000) { rule.onAllNodesWithTag("log-day-distance").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(title(last.atDay(10))).assertExists()
            rule.onNode(hasTestTag("log-day-distance") and hasText("50.0")).assertExists()
            rule.onNode(hasTestTag("log-day-time") and hasText("2:00")).assertExists()
            rule.onNode(hasTestTag("log-day-average") and hasText("25")).assertExists()
            rule.onAllNodesWithTag("ride-row").assertCountEquals(2)
            rule.onAllNodesWithTag("fill-row").assertCountEquals(1)

            // The arrows step over empty days, and stop at the first and last with something on them.
            rule.onNodeWithTag("log-day-later").assertIsNotEnabled()
            rule.onNodeWithTag("log-day-earlier").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("ride-row").fetchSemanticsNodes().size == 1 }
            rule.onNodeWithText(title(last.minusMonths(1).atDay(5))).assertExists()
            rule.onNodeWithTag("log-day-earlier").assertIsNotEnabled()
            rule.onNodeWithTag("ride-row").performScrollTo().performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("log-day").fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test fun anEmptyDaySaysSo() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("heat-map")) }.isSuccess }
            rule.onNodeWithTag("calendar-earlier").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("calendar-total").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("11: no rides").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("log-day-empty").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test @Config(qualifiers = "w360dp-h3000dp-xhdpi") @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theDayFitsANarrowPhoneWithVeryLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("heat-map")) }.isSuccess }
            rule.onNodeWithTag("calendar-earlier").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("calendar-total").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithContentDescription("10: 50.0 km, fill-up").performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("log-day-distance").fetchSemanticsNodes().isNotEmpty() }
            rule.assertTextFits("log-day", atLeast = 15)
        }
    }
}
