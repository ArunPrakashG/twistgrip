package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.sync.RideBlob
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Calendar

/**
 * The 90-day efficiency score on Insights, worked out on the phone. The rides are the shared test ride
 * the server is pinned to, ridden last month, so the card shows with nothing ridden this month and its
 * number is the server's for the same riding.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
abstract class EfficiencyScoreFlowBase(private val count: Int, private val readings: Boolean = true) {

    private fun daysAgo(n: Int) = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); add(Calendar.DAY_OF_MONTH, -n); set(Calendar.HOUR_OF_DAY, 8)
    }.timeInMillis

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        runBlocking {
            val samples = RideBlob.decode(1, File(BLOB).readBytes())
            val dao = PitwallDb.get(ctx).rides()
            for (n in 1..count) {
                val start = daysAgo(n * 2)
                dao.insertWithSamples(
                    Ride(origin = RideOrigin.BIKE, startMs = start, endMs = start + 1_800_000L, durationS = 1_800, distanceKm = 70.0,
                        maxSpeedKmh = 95, avgSpeedKmh = 45, maxRpm = 9_000, brakeCount = 30, hasRoute = false, modelId = "rtr310"),
                    if (readings) samples else emptyList(),
                )
            }
            // A demo ride never counts.
            dao.insertWithSamples(Ride(origin = RideOrigin.DEMO, startMs = daysAgo(1), endMs = daysAgo(1) + 1_800_000L, distanceKm = 500.0, modelId = "rtr310"), samples)
        }
    }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    protected fun card(vararg text: String) {
        rule.tab("Insights").performClick()
        rule.waitUntil(20_000) { rule.onAllNodesWithTag("insight-efficiency").fetchSemanticsNodes().isNotEmpty() }
        var node = hasTestTag("insight-efficiency")
        for (t in text) node = node and hasAnyDescendant(hasText(t, substring = true))
        rule.onNode(node).performScrollTo().assertExists()
    }

    protected companion object {
        const val BLOB = "../../../services/api/spec/vectors/score-1.tgs"
        const val EFFICIENCY = "../../../services/api/spec/vectors/score-1.efficiency.json"
    }
}

class EfficiencyScoreFlowTest : EfficiencyScoreFlowBase(5) {
    @Test fun fiveRidesGiveTheServersScore() {
        val want = JSONObject(File(EFFICIENCY).readText()).getInt("five_rides_350_km")
        card("From 5 rides and 350\u00A0km")
        // How it's worked out sits behind the ⓘ.
        rule.onNodeWithText("Worked out on this phone", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("efficiency-info").performScrollTo().performClick()
        card("Worked out on this phone")
        // The breakdown is folded away until asked for.
        rule.onNodeWithText("Engine braking").assertDoesNotExist()
        rule.onNodeWithTag("efficiency-breakdown").performScrollTo().performClick()
        card("Engine braking", "Shifts")
        rule.onNodeWithContentDescription("Efficiency score $want out of 100").assertExists()
        rule.onNodeWithText("EFFICIENCY SCORE · RTR 310 · 90 DAYS").assertExists()
    }
}

class EfficiencyScoreProgressFlowTest : EfficiencyScoreFlowBase(2) {
    @Test fun twoRidesSayHowFarToGo() {
        card("140 of 300 km and 2 of 5 rides so far")
    }
}

class EfficiencyScoreNoReadingsFlowTest : EfficiencyScoreFlowBase(5, readings = false) {
    @Test fun enoughRidingWithoutReadingsSaysWhatIsMissing() {
        card("There's enough riding, but too few of the readings")
        rule.onNodeWithText("rides so far", substring = true).assertDoesNotExist()
    }
}
