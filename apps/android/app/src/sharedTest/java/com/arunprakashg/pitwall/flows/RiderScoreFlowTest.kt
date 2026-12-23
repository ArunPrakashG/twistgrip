package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.analytics.Braking
import com.arunprakashg.pitwall.analytics.RiderMetrics
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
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
import kotlin.math.abs

/**
 * The rider score takes points off for hard stops and nothing for firm ones, and is the same figure on the ride's
 * page, in the record book and in the week it was ridden in, where a long ride counts for more than a short one.
 */
@RunWith(AndroidJUnit4::class)
class RiderScoreFlowTest {

    private val now = System.currentTimeMillis()
    private var calmId = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        Settings(ctx).sweetKmh = 85   // the rider's own economy speed, not the one the app starts from
        runBlocking {
            save(ctx, ragged(now - 22 * DAY, 600))
            calmId = save(ctx, calm(now - 2 * DAY, 3_600, lostPerS = 12))
            save(ctx, ragged(now - DAY, 240))
        }
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private suspend fun save(ctx: Context, samples: List<Sample>): Long =
        PitwallDb.get(ctx).rides().insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = samples.first().tMs), samples), samples)

    /** Cruising at 60 km/h, with a stop every two minutes that loses [lostPerS] km/h a second: 12 is 0.34 g, 18 is 0.51 g. */
    private fun calm(start: Long, seconds: Int, lostPerS: Int): List<Sample> {
        var kmh = 60; var odo = 12_000.0
        return (0 until seconds).map { s ->
            val k = s % 120
            kmh = when { k < 60 -> minOf(60, kmh + 4); k < 63 -> 60; else -> maxOf(0, kmh - lostPerS) }
            if (k > 70) kmh = minOf(60, (k - 70) * 4)
            val braking = k in 63..69
            odo += kmh / 3_600.0
            Sample(0, start + s * 1_000L, kmh, if (kmh == 0) 1_450 else 4_500, if (k in 60..70) 6 else 25, if (kmh == 0) 0 else 4, braking, 60, odo, null, null, null, 14, null)
        }
    }

    /** The throttle snapped open and shut all the way. */
    private fun ragged(start: Long, seconds: Int): List<Sample> {
        var odo = 20_000.0
        return (0 until seconds).map { s ->
            val kmh = if (s % 4 < 2) 50 else 38
            odo += kmh / 3_600.0
            Sample(0, start + s * 1_000L, kmh, 8_500, if (s % 4 < 2) 80 else 6, 2, false, 60, odo, null, null, null, 14, null)
        }
    }

    private fun SemanticsNode.number() = config.getOrNull(SemanticsProperties.Text).orEmpty().firstNotNullOfOrNull { it.text.toIntOrNull() }

    @Test fun firmStopsCostNothingAndHardOnesDo() {
        val firm = calm(now - DAY, 3_600, lostPerS = 12)
        val hard = calm(now - DAY, 3_600, lostPerS = 18)
        assertEquals("the firm ones are still seen", 30, Braking.detect(firm).size)
        val a = RiderMetrics.of(firm, 50.0); val b = RiderMetrics.of(hard, 50.0)
        assertEquals(0, a.hardBrakes)
        assertEquals(30, b.hardBrakes)
        val parts = listOf(a.smooth to 25, a.throttle to 10, a.anticipation to 15, a.steady to 15, a.gearFit to 15, a.eco to 20, a.stopSmooth to 10)
        assertEquals("the overall is what the card lists", Math.round(parts.sumOf { it.first!! * it.second } / 110.0).toInt(), a.overall)
        assertTrue("${b.overall} after thirty hard stops, ${a.overall} after thirty firm ones", b.overall!! <= a.overall!! - 10)
    }

    @Test fun theSameScoreEverywhereAndALongRideCountsForMore() {
        val context = freshApp.context
        val samples = runBlocking { PitwallDb.get(context).rides().samples(calmId) }
        val km = runBlocking { PitwallDb.get(context).rides().get(calmId)!!.distanceKm }
        val calm = RiderMetrics.of(samples, km, 85).overall!!
        val ragged = RiderMetrics.of(ragged(now, 240), 3.0, 85).overall!!
        assertTrue("$calm and $ragged", calm - ragged > 20)
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Logbook")).use {
            rule.waitUntil(10_000) { rule.onAllNodesWithTag("record-smoothest").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("record-smoothest"))
            rule.onNodeWithTag("record-smoothest").assert(hasText("$calm", substring = true))
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(context, "Records")).use {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("score-trend").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("score-trend").performScrollTo().assert(hasText("on 3 weeks before.", substring = true) and hasText("Up", substring = true))
            val week = rule.onAllNodesWithTag("score-week").fetchSemanticsNodes().last().children.firstNotNullOf { it.number() }
            assertTrue("this week says $week, the hour's ride $calm and four minutes $ragged", abs(week - calm) <= 4)
        }
    }

    private companion object { const val DAY = 86_400_000L }
}
