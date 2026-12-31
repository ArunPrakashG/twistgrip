package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * Rides between the same two places are found on the phone and compared, never ranked. Six rides from Thrissur to
 * Palakkad, one of them held up for an hour and a half, three back, and two to Chalakudy, which is one short of a route.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RegularRoutesFlowTest {

    private val thrissur = 10.51667 to 76.21667
    private val palakkad = 10.77319 to 76.65366
    private val chalakudy = 10.30000 to 76.33333

    private var held = 0L
    private var quick = 0L

    private fun at(daysAgo: Int, hour: Int, minute: Int) = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_MONTH, -daysAgo); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** A ride of [minutes], a reading every 2 s: a minute warming up, two at a light half way, and up to 100 m off at each end. */
    private suspend fun ride(ctx: Context, start: Long, minutes: Int, from: Pair<Double, Double>, to: Pair<Double, Double>, off: Int = 0): Long {
        val n = minutes * 30
        val drift = off * 0.0003
        val samples = (0..n).map { i ->
            val f = ((i - 30).coerceAtLeast(0)).toDouble() / (n - 30)
            val still = i < 30 || i in n / 2 until n / 2 + 60
            Sample(
                0, start + i * 2_000L, if (still) 0 else 50, if (still) 1_500 else 4_500, 10, 3, false, 60 - (8 * i / n), 1_000.0 + 30 * f,
                from.first + (to.first - from.first) * f + drift, from.second + (to.second - from.second) * f,
            )
        }
        val r = Ride(
            origin = RideOrigin.BIKE, startMs = start, endMs = start + minutes * 60_000L, durationS = minutes * 60L, distanceKm = 30.0,
            maxSpeedKmh = 80, avgSpeedKmh = 50, maxRpm = 7_000, brakeCount = 2, fuelUsedPct = 8, hasRoute = true,
        )
        return PitwallDb.get(ctx).rides().insertWithSamples(r, samples)
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            quick = ride(ctx, at(20, 7, 30), 28, thrissur, palakkad)
            ride(ctx, at(19, 8, 5), 33, thrissur, palakkad, off = 3)
            ride(ctx, at(18, 8, 10), 34, thrissur, palakkad, off = -3)
            ride(ctx, at(17, 8, 20), 35, thrissur, palakkad)
            held = ride(ctx, at(16, 9, 0), 90, thrissur, palakkad)
            ride(ctx, at(15, 9, 15), 36, thrissur, palakkad)
            for (d in 20 downTo 18) ride(ctx, at(d, 18, 0), 40, palakkad, thrissur)
            for (d in 14 downTo 13) ride(ctx, at(d, 10, 0), 45, thrissur, chalakudy)
            for (d in 12 downTo 10) ride(ctx, at(d, 10, 0), 3, chalakudy, thrissur)
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun waitFor(text: String) = rule.waitUntil(15_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitForTag(tag: String) = rule.waitUntil(15_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun toRoutes() = rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("regular-routes")) }.isSuccess }
    private fun route(text: String) = rule.onNode(hasTestTag("regular-route") and hasText(text, substring = true))
    private fun back() = rule.onAllNodes(hasContentDescription("Back")).onFirst().performClick()

    @Test fun ridesBetweenTheSamePlacesAreComparedAndNamed() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            toRoutes()
            // Rides get their place names one by one, so a route can be listed before it has its own.
            waitFor("Thrissur → Palakkad")
            waitFor("Palakkad → Thrissur")
            // Each direction is its own route, the most ridden first; two rides to Chalakudy are not one yet.
            waitFor("Chalakudi → Thrissur")
            assertEquals(3, rule.onAllNodesWithTag("regular-route").fetchSemanticsNodes().size)
            route("Thrissur → Palakkad").assertTextContains("6 rides · usually 35 min")
            route("Palakkad → Thrissur").assertTextContains("3 rides · usually 40 min")

            route("Thrissur → Palakkad").performClick()
            waitForTag("route-times")
            // The hour and a half and the quickest are both outside the band.
            rule.onNode(hasText("usually 31 to 38")).assertExists()
            assertEquals(
                listOf("Before 8 AM", "8 to 9 AM", "9 to 10 AM"),
                rule.onAllNodesWithTag("route-leaving").fetchSemanticsNodes().map { n -> n.config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text },
            )
            rule.onNode(hasText("Grey: only one or two rides so far.")).assertExists()
            // Two minutes at the light; the minute warming up isn't traffic.
            waitFor("Time standing still")
            rule.onNode(hasText("Time standing still") and hasText("2 min")).assertExists()
            rule.onNode(hasText("Mileage") and hasText("Usually", substring = true)).assertExists()

            rule.onNodeWithTag("route-name").performScrollTo().performTextReplacement("To work")
            rule.onNodeWithTag("route-name-save").scrollTap()
            waitFor("6 rides since")
            back()

            // Short rides whose usual times round to the same minute get words, not a range from 3 to 3 (#341).
            toRoutes()
            route("Chalakudi → Thrissur").performClick()
            waitForTag("route-times")
            rule.onNode(hasText("about the same each time")).assertExists()
            back()

            // The route and its rides take the name; the way back keeps its places.
            toRoutes()
            waitFor("To work")
            route("To work").assertExists()
            route("Palakkad → Thrissur").assertExists()
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row") and hasText("To work", substring = true))
        }
    }

    @Test fun aRideSaysHowItComparesAndNeverRanks() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "RideDetail:$held")).use {
            waitForTag("ride-route")
            rule.onNode(hasTestTag("ride-route")).assertTextContains("Your 5th time on this route")
            rule.onNode(hasTestTag("ride-route")).assertTextContains("1 h 30 min, longer than usual.", substring = true)
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "RideDetail:$quick")).use {
            waitFor("shorter than usual")
            rule.onNode(hasTestTag("ride-route")).assertTextContains("Your first time on this route")
            assertTrue(rule.onAllNodes(hasText("fast", substring = true, ignoreCase = true) and hasAnyAncestor(hasTestTag("ride-route"))).fetchSemanticsNodes().isEmpty())
        }
    }

    @Test fun aRouteLeftOutKeepsItsRidesAndComesBack() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            toRoutes()
            waitFor("Palakkad → Thrissur")
            route("Palakkad → Thrissur").performClick()
            waitForTag("route-leave-out")
            rule.onNodeWithTag("route-leave-out").scrollTap()
            toRoutes()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("regular-route").fetchSemanticsNodes().size == 2 }
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row") and hasText("Palakkad → Thrissur", substring = true))

            rule.tab("Settings").performClick()
            waitForTag("open-routes-left-out")
            rule.onNodeWithTag("open-routes-left-out").scrollTap()
            waitFor("Palakkad → Thrissur")
            rule.onNodeWithTag("route-bring-back").tap()
            waitFor("They're all back in the logbook")
            back()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("open-routes-left-out").fetchSemanticsNodes().isEmpty() }
            rule.tab("Logbook").performClick()
            toRoutes()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("regular-route").fetchSemanticsNodes().size == 3 }
        }
    }
}
