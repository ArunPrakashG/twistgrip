package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * The rider score against last month. Both rides are the same five stops from 60 km/h; last month the
 * throttle was shut before every stop, this month it was still open, so anticipation falls from 100 to 0.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class InsightsMonthFlowTest {

    private val today = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    private val thisMonthStart = today.timeInMillis
    private val lastMonth = (today.clone() as Calendar).apply { add(Calendar.MONTH, -1); set(Calendar.DAY_OF_MONTH, 10) }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> runBlocking { seed(ctx, lastMonth.timeInMillis, shutFirst = true); seed(ctx, thisMonthStart, shutFirst = false) } }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private suspend fun seed(ctx: Context, start: Long, shutFirst: Boolean) {
        val samples = (0 until 300).map { i ->
            val k = i % 60
            val (speed, throttle, gear, brake) = when {
                k < 38 -> Quad(60, 15, 4, false)
                k < 41 -> Quad(60, if (shutFirst) 0 else 15, 4, false)
                k == 41 -> Quad(60, 0, 4, true)
                k == 42 -> Quad(30, 0, 3, true)
                k == 43 -> Quad(0, 0, 0, true)
                k < 48 -> Quad(0, 0, 0, false)
                else -> { val n = k - 47; Quad(n * 5, 50, 1 + n / 4, false) }
            }
            Sample(0, start + i * 1_000L, speedKmh = speed, rpm = if (speed == 0) 1_400 else 4_500, throttlePct = throttle, gear = gear,
                brake = brake, fuelPct = 60, odoKm = 12_000.0 + i * 0.012)
        }
        PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.DEMO, startMs = start, endMs = start + 299_000, durationS = 299, distanceKm = 3.6,
                maxSpeedKmh = 60, avgSpeedKmh = 43, maxRpm = 4_500, brakeCount = 5, hasRoute = false),
            samples,
        )
    }

    private data class Quad(val speed: Int, val throttle: Int, val gear: Int, val brake: Boolean)

    @Test fun theScoreSaysWhatChangedSinceLastMonth() {
        rule.tab("Insights").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("score-delta").fetchSemanticsNodes().isNotEmpty() }
        val month = SimpleDateFormat("MMMM", Locale.UK).format(lastMonth.time)
        rule.onNode(hasTestTag("score-delta") and hasAnyDescendant(hasText("↓", substring = true) and hasText("since $month", substring = true))).performScrollTo().assertExists()
        // Anticipation fell the furthest, so it leads what moved it, folded with every score under one line.
        rule.onNodeWithTag("score-all").performScrollTo().performClick()
        val moved = rule.onAllNodesWithTag("score-moved").fetchSemanticsNodes()
        assert(moved.isNotEmpty())
        rule.onNode(hasTestTag("score-moved") and hasText("−100") and hasText("Anticipation")).performScrollTo().assertExists()
        // It is also the one thing to work on.
        rule.onNode(hasTestTag("score-work-on") and hasAnyDescendant(hasText("ANTICIPATION", substring = true))).performScrollTo().assertExists()
        assertEquals(1, rule.onAllNodes(hasTestTag("score-work-on")).fetchSemanticsNodes().size)
    }
}
