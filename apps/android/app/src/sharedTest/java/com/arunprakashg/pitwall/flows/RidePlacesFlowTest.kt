package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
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
 * Rides named by where they went, from the town list on the phone. Three rides with a route:
 * Thrissur to Palakkad, Thrissur out to Palakkad and back, and one that stays in Thrissur.
 * One with no route keeps its time-of-day name. Three reach a spot in the hills with no town near.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class RidePlacesFlowTest {

    private val thrissur = 10.51667 to 76.21667
    private val palakkad = 10.77319 to 76.65366
    private val munnar = 10.08818 to 77.06239
    private val hills = 10.2 to 77.05

    private fun daysAgo(n: Int, hour: Int) = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_MONTH, -n); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun ride(start: Long, km: Double, route: Boolean) = Ride(
        origin = RideOrigin.BIKE, startMs = start, endMs = start + 3_600_000L, durationS = 3_600, distanceKm = km,
        maxSpeedKmh = 90, avgSpeedKmh = km.toInt(), maxRpm = 8_000, brakeCount = 4, hasRoute = route,
    )

    /** Samples a minute apart along straight lines through [points]. */
    private fun track(start: Long, vararg points: Pair<Double, Double>): List<Sample> {
        val out = ArrayList<Sample>()
        var t = start
        for (i in 0 until points.size - 1) {
            val (a, b) = points[i] to points[i + 1]
            for (s in 0 until 20) {
                val f = s / 20.0
                out += Sample(0, t, 40, 4_000, 20, 3, false, 60, null, a.first + (b.first - a.first) * f, a.second + (b.second - a.second) * f)
                t += 60_000
            }
        }
        val last = points.last()
        out += Sample(0, t, 0, 1_200, 0, 0, false, 60, null, last.first, last.second)
        return out
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val dao = PitwallDb.get(ctx).rides()
            val a = daysAgo(4, 8)
            dao.insertWithSamples(ride(a, 120.0, true), track(a, thrissur, palakkad))
            val b = daysAgo(3, 8)
            dao.insertWithSamples(ride(b, 240.0, true), track(b, thrissur, palakkad, thrissur))
            val c = daysAgo(2, 8)
            dao.insertWithSamples(ride(c, 3.0, true), track(c, thrissur, thrissur.first - 0.01 to thrissur.second))
            dao.insertWithSamples(ride(daysAgo(1, 18), 12.0, false), emptyList())
            val e = daysAgo(6, 8)
            val far = dao.insertWithSamples(ride(e, 100.0, true), track(e, thrissur, hills, thrissur))
            val f = daysAgo(7, 8)
            dao.insertWithSamples(ride(f, 50.0, true), track(f, thrissur, hills))
            val g = daysAgo(8, 8)
            dao.insertWithSamples(ride(g, 30.0, true), track(g, munnar, hills, munnar))
            // Named by an older version, which had no name for places like that: worked out again.
            ctx.getSharedPreferences("ride_places", Context.MODE_PRIVATE).edit().putString("$far", dao.get(far)!!.run { "$endMs:$samplesRev=Around Thrissur" }).commit()
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private fun find(text: String, whole: Boolean = false) {
        // Names arrive once the routes are read, so keep looking until the row is there.
        rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row") and hasText(text, substring = !whole)) }.isSuccess }
    }

    @Test fun ridesAreNamedByWhereTheyWent() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            find("Thrissur → Palakkad")
            find("Thrissur to Palakkad and back")
            find("Around Thrissur")
            find("Evening ride")
            find("Thrissur to 13 km north of Munnar and back")
            find("Thrissur → 13 km north of Munnar")
            find("13 km north of Munnar and back", whole = true)

            // In miles, the distance in a name follows.
            rule.tab("Settings").performClick()
            rule.onNodeWithTag("units-miles").scrollTap()
            rule.tab("Logbook").performClick()
            find("8 mi north of Munnar and back", whole = true)

            // The ride page carries the same name.
            find("Thrissur → Palakkad")
            rule.onNode(hasTestTag("ride-row") and hasText("Thrissur → Palakkad", substring = true)).performClick()
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("ride-hero").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Thrissur → Palakkad").assertExists()
        }
    }
}
