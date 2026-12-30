package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.analytics.Braking
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/**
 * The bike's readings are kept about 1.23 s apart, not one a second, so times on screen come from the clock.
 * One ride of 3,000 readings, 61 minutes: 50 if each were counted as a second.
 */
@RunWith(AndroidJUnit4::class)
class ReadingTimesFlowTest {
    private val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** 60 km/h in 4th, with one stop from 75 to 15 over four readings, 4.92 s. */
    private val samples = (0 until 3_000).map { i ->
        val v = when (i) { in 1_496..1_500 -> 75; 1_501 -> 60; 1_502 -> 45; 1_503 -> 30; 1_504, 1_505 -> 15; else -> 60 }
        Sample(0, start + i * 1_230L, speedKmh = v, rpm = 5_000, throttlePct = if (i in 1_500..1_505) 0 else 20, gear = 4, brake = i in 1_501..1_505,
            fuelPct = 60, odoKm = 12_000.0 + i * 0.0205)
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking { PitwallDb.get(ctx).rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = start), samples), samples) }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun anHourOfRidingReadsAsAnHour() {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-shifts").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("insight-shifts").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("rev-band").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasTestTag("rev-band") and hasText("4,000 – 6,000 rpm", substring = true)).performScrollTo()
            .assert(hasText("1 h 1 min") and hasText("100%"))

        // Shifting is a page of its own, without the tabs.
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("rev-band").fetchSemanticsNodes().isEmpty() }
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
        rule.onNodeWithTag("ride-row").tap()
        rule.waitUntil(15_000) { rule.onAllNodes(hasText("Moving for", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("Moving for 61 min, most of it in 4th.")).assertExists()
    }

    @Test fun aStopTakesAsLongAsTheClockSays() {
        val stop = Braking.detect(samples).single()
        assertEquals(75, stop.fromKmh); assertEquals(15, stop.toKmh)
        assertEquals(5, stop.seconds)
    }
}
