package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.semantics.SemanticsProperties
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** Seventy rides, one a day: the logbook shows a page of them, then the next as its end comes into view. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LogbookPagingFlowTest {

    private fun daysAgo(n: Int) = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_MONTH, -n); set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val dao = PitwallDb.get(ctx).rides()
            for (n in 1..70) {
                val start = daysAgo(n)
                // The oldest ride's distance marks it: no other is 77.7 km.
                val km = if (n == 70) 77.7 else 10.0 + n % 7
                dao.insertWithSamples(
                    Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 1_800_000L, durationS = 1_800, distanceKm = km, maxSpeedKmh = 80, avgSpeedKmh = 30, maxRpm = 7_000, brakeCount = 2, hasRoute = false),
                    emptyList(),
                )
            }
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    @Test fun ridesComeInAPageAtATime() {
        ActivityScenario.launch<MainActivity>(DeepLink.intent(freshApp.context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("logbook").fetchSemanticsNodes().isNotEmpty() }
            // The list holds the first page and a row saying more are coming, not all seventy.
            fun rows() = rule.onNodeWithTag("logbook").fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].rowCount
            val first = rows()
            assertTrue("first page has $first rows", first < 50)
            // Each time its end comes into view the next page arrives, until the oldest ride is there.
            rule.waitUntil(15_000) {
                runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row") and hasText("77.7", substring = true)) }.isSuccess
            }
            assertTrue(rows() > first + 30)
            rule.onNodeWithTag("logbook-more").assertDoesNotExist()
        }
    }
}
