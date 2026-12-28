package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Trips worked out from invented rides: Thrissur to Palakkad with a 40-minute stop and a fill-up on the
 * way, then three short rides around Thrissur on later days, each after a long stay, which fold into one row.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AutoTripsFlowTest {

    private val thrissur = 10.51667 to 76.21667
    private val palakkad = 10.77319 to 76.65366
    private val hills = 10.2 to 77.05

    private fun at(day: Int, hour: Int, minute: Int = 0) = Calendar.getInstance().apply {
        set(2026, Calendar.MARCH, day, hour, minute, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ride(start: Long, minutes: Int, km: Double) = Ride(
        origin = RideOrigin.BIKE, startMs = start, endMs = start + minutes * 60_000L, durationS = minutes * 60L, distanceKm = km,
        maxSpeedKmh = 90, avgSpeedKmh = 40, maxRpm = 8_000, brakeCount = 4, hasRoute = true,
    )

    /** Samples a minute apart along a straight line from [a] to [b]. */
    private fun track(start: Long, a: Pair<Double, Double>, b: Pair<Double, Double>): List<Sample> = (0..20).map { s ->
        val f = s / 20.0
        Sample(0, start + s * 60_000L, 40, 4_000, 20, 3, false, 60, null, a.first + (b.first - a.first) * f, a.second + (b.second - a.second) * f)
    }

    private val nearby = thrissur.first - 0.02 to thrissur.second

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val db = PitwallDb.get(ctx)
            val dao = db.rides()
            dao.insertWithSamples(ride(at(2, 6), 120, 120.0), track(at(2, 6), thrissur, palakkad))
            dao.insertWithSamples(ride(at(2, 8, 40), 20, 5.0), track(at(2, 8, 40), palakkad, palakkad.first - 0.02 to palakkad.second))
            db.garage().insert(FillUp(atMs = at(2, 7), odoKm = null, litres = 5.0, pricePerLitre = 118.0, full = true))
            // Up to the hills with no town near, and home after an hour and a half.
            dao.insertWithSamples(ride(at(8, 6), 60, 60.0), track(at(8, 6), thrissur, hills))
            dao.insertWithSamples(ride(at(8, 8, 30), 60, 60.0), track(at(8, 8, 30), hills, thrissur))
            for (start in listOf(at(4, 8), at(4, 18), at(5, 8))) dao.insertWithSamples(ride(start, 20, 6.0), track(start, thrissur, nearby))
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun find(text: String) {
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("auto-trips").performScrollToNode(hasText(text, substring = true)) }.isSuccess }
    }

    @Test fun ridesGroupIntoTripsAndShortOnesFold() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Trips")).use {
            find("Thrissur to 13 km north of Munnar and back")
            rule.onNodeWithText("2 rides · stopped 1 h 30 min, 13 km north of Munnar").assertExists()
            find("Thrissur → Palakkad")
            rule.onNodeWithText("2 rides · 40 min at Palakkad · 1 fuel stop").assertExists()
            find("3 short rides, folded together")
            rule.onNodeWithText("Around Thrissur").assertExists()
            rule.onAllNodesWithTag("trip-row").fetchSemanticsNodes().size.let { check(it in 1..2) { "at most two trip rows before opening the fold, saw $it" } }
            rule.onNodeWithTag("trip-fold").performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("trip-row").fetchSemanticsNodes().size >= 4 }

            // The trip: its rides, the stop between them and the fill-up on the way.
            rule.onNodeWithTag("auto-trips").performScrollToNode(hasText("Thrissur → Palakkad"))
            rule.onNodeWithText("Thrissur → Palakkad").performClick()
            rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("trip-counts").assertTextEquals("2 RIDES · 1 STOP · 1 FUEL") }.isSuccess }
            check(rule.onAllNodesWithText("₹\u00A0590", substring = true).fetchSemanticsNodes().size == 2) { "spent and the fill-up both show ₹\u00A0590" }
            rule.onNodeWithText("Stopped 40 min").assertExists()

            rule.onNodeWithTag("trip-detail").performScrollToNode(hasTestTag("trip-rename"))
            rule.onNodeWithTag("trip-rename").performClick()
            rule.onNodeWithTag("trip-name").performTextReplacement("Down to see family")
            rule.onNodeWithTag("trip-name-save").performClick()
            rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("trip-title").assertTextEquals("Down to see family") }.isSuccess }

            // Ending the trip at the stop leaves the first ride on its own; the second joins the short ones.
            rule.onNodeWithTag("trip-detail").performScrollToNode(hasTestTag("trip-end-here"))
            rule.onNodeWithTag("trip-end-here").performClick()
            rule.onNodeWithTag("trip-end-confirm").performClick()
            rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("trip-counts").assertTextEquals("1 RIDE · 1 FUEL") }.isSuccess }
            rule.onNodeWithTag("trip-title").assertTextEquals("Down to see family")

            rule.onNodeWithContentDescription("Back").performClick()
            find("4 short rides, folded together")

            rule.onNodeWithTag("auto-trips").performScrollToNode(hasTestTag("trip-meters"))
            rule.onNodeWithTag("trip-meters").performClick()
            rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("trips").assertExists() }.isSuccess }
        }
    }
}
