package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** The shift light share counts the whole month: 400 upshifts at 4,000 rpm, then 400 at 9,000. */
@RunWith(AndroidJUnit4::class)
class ShiftLightFlowTest {
    private val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private val samples = (0 until 1_600).map { i ->
        val shift = i % 2
        Sample(0, start + i * 1_200L, speedKmh = 40 + shift, rpm = (if (i < 800) 4_000 else 9_000) - shift * 1_000, throttlePct = 20, gear = 2 + shift,
            brake = false, fuelPct = 60, odoKm = 12_000.0 + i * 0.0133)
    }

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        Settings(ctx).shiftRpm = 8_000
        runBlocking { PitwallDb.get(ctx).rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = start), samples), samples) }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun theShareBeforeTheShiftLightCountsEveryUpshift() {
        rule.tab("Insights").performClick()
        rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-shifts").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("insight-shifts").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("From 800 upshifts")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasText("BEFORE THE LIGHT") and hasText("50")).assertExists()
    }
}
