package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.launch.Launch
import com.arunprakashg.pitwall.launch.LaunchState
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RideJoin
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bike sends its speed ten times a second and a ride keeps one sample of each second. What happens between two
 * samples still counts: the top speed and revs, a tap on the brake, and the revs a gear was changed at.
 */
@RunWith(AndroidJUnit4::class)
class RidePeaksFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context
    private val dao get() = PitwallDb.get(context).rides()
    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)
    private val start = System.currentTimeMillis() - 600_000L
    private var now = start

    @After fun restore() {
        Recorder.clock = System::currentTimeMillis
        Launch.cancel()
    }

    private fun live(kmh: Int, rpm: Int, odoDeciKm: Int = 120_000) {
        FrameBuilder.live(frame, kmh, odoDeciKm, fuelPct = 60, topSpeedKmh = 120, throttlePct = 40, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm)
        FrameDecoder.decode(frame, telemetry, now)
    }

    private fun status(gear: Int, brake: Boolean) {
        FrameBuilder.status(frame, gear, engineTempC = 90, batteryV = 14, brake = brake)
        FrameDecoder.decode(frame, telemetry, now)
    }

    /**
     * Three minutes at 60 km/h and 5,000 rpm in third. All of it falls between two samples: 98 km/h and 9,400 rpm for
     * 0.3 s after a minute, a wrong reading at 90 s, one brake tap at 100 s and two within a second at 110 s, and the
     * change into fourth at 120 s from 8,200 rpm.
     */
    private fun ride(): Ride {
        Recorder.clock = { now }
        for (i in 0 until 1_800) {
            now = start + i * 100L
            val (kmh, rpm) = when (i) {
                in 603..605 -> 98 to 9_400
                903 -> 255 to 14_000
                in 1_203..1_205 -> 64 to 8_200
                else -> 60 to 5_000
            }
            live(kmh, rpm, 120_000 + i / 60)
            Recorder.onFrame(Source.Bike, frame, telemetry, now)
            now += 50
            status(gear = if (i < 1_206) 3 else 4, brake = i in 1_003..1_004 || i == 1_102 || i == 1_106)
            Recorder.onFrame(Source.Bike, frame, telemetry, now)
            // The recorder takes them up on its own thread, and its queue is not endless.
            if (i % 600 == 599) Thread.sleep(300)
        }
        rule.waitUntil(10_000) { Recorder.recording.value == Source.Bike }
        Recorder.onSourceEnded(Source.Bike)
        rule.waitUntil(10_000) { Recorder.recording.value == null && runBlocking { dao.allFinished() }.isNotEmpty() }
        return runBlocking { dao.allFinished() }.single()
    }

    private fun Ride.figures() = listOf(maxSpeedKmh, maxRpm, brakeCount, upshifts, clutchlessUpshifts)

    @Test fun whatHappensBetweenTwoSamplesCounts() {
        val r = ride()
        assertEquals(listOf(98, 9_400, 3, 1, 1), r.figures())
        val samples = runBlocking { dao.samples(r.id) }
        assertEquals("the samples alone never saw the peak", 60, RideMath.summarise(r, samples).maxSpeedKmh)
        assertEquals("a tap shows in the second it was made in", 2, samples.count { it.brake == true })

        rule.tab("Insights").performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("insight-score").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Typical upshift at 8,200 rpm", substring = true)).performScrollTo().assertExists()

        rule.tab("Logbook").performClick()
        rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row"))
        rule.onNodeWithTag("ride-row").tap()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Top speed, 98", substring = true)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun splittingARideLeavesEachPeakWhereItWas() = runBlocking {
        val r = ride()
        val rest = RideJoin.split(context, r, start + 95_000)!!
        val first = dao.get(r.id)!!
        assertEquals(listOf(98, 9_400, 0, 0, 0), first.figures())
        assertEquals(listOf(64, 8_200, 3, 1, 1), rest.figures())
        assertEquals(r.figures(), RideJoin.join(context, first, rest).figures())
    }

    @Test fun aLaunchIsTimedOnTheSpeedFrames() {
        rule.onNodeWithTag("tool-launch").scrollTap()
        rule.onNodeWithText("Arm the timer").scrollTap()
        fun frame(atMs: Long, build: () -> Unit) = rule.runOnUiThread {
            now = start + atMs
            build()
            Launch.onFrame(Source.Bike, frame, telemetry, now)
        }
        // 20 km/h a second from the reading at 0.5 s, with a frame that says nothing about the speed right before each one that does.
        for (i in 0..36) {
            frame(i * 100L - 10) { status(gear = 1, brake = false) }
            frame(i * 100L) { live(((i - 5) * 2).coerceIn(0, 62), 6_000) }
        }
        rule.waitForIdle()
        val done = Launch.state.value as LaunchState.Done
        assertEquals(3_000, done.ms)
        assertTrue(done.newBest)
        rule.onNode(hasContentDescription("Run took 3.0 seconds")).assertExists()
        rule.onNodeWithText("Best 3.0 s", ignoreCase = true).assertExists()
        listOf("1.0 s", "2.0 s", "3.0 s").forEachIndexed { i, s -> rule.onAllNodesWithTag("launch-split")[i].performScrollTo().assert(hasText(s)) }
    }

    /** A second without speed ends a run, and one that hasn't started waits for the bike to be seen at rest again (#343). */
    @Test fun aLaunchEndsWhenTheBikeGoesQuiet() {
        rule.onNodeWithTag("tool-launch").scrollTap()
        rule.onNodeWithText("Arm the timer").scrollTap()
        fun speed(atMs: Long, kmh: Int) = rule.runOnUiThread {
            now = start + atMs
            live(kmh, 6_000)
            Launch.onFrame(Source.Bike, frame, telemetry, now)
        }
        speed(0, 0)
        assertTrue(Launch.state.value is LaunchState.Ready)
        speed(5_000, 20)
        assertTrue("the start fell in the silence", Launch.state.value is LaunchState.Armed)
        speed(5_100, 0)
        speed(5_200, 2)
        assertTrue(Launch.state.value is LaunchState.Running)
        // Nothing more comes, so no frame can end the run.
        rule.waitUntil(5_000) { Launch.state.value is LaunchState.Cancelled }
        rule.onNodeWithText("The bike went quiet, so the run was cancelled", ignoreCase = true).assertExists()
    }
}
