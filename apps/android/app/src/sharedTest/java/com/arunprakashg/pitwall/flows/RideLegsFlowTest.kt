package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameFile
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RideJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A ride that carried on after stops shows as a stack in the logbook, and as legs on its page. */
@RunWith(AndroidJUnit4::class)
class RideLegsFlowTest {

    // Invented: yesterday from 07:00, three legs and a restart that went nowhere, then a plain ride in the evening.
    private val t0 = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx: Context -> runBlocking { seed(ctx) } })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    /** Seconds [from] to [to] after [t0] at [kmh], the odometer going on from [odo]; returns where it ends. */
    private fun stretch(out: MutableList<Sample>, from: Int, to: Int, kmh: Int, odo: Double): Double {
        for (s in from..to) out += Sample(0, t0 + s * 1_000L, speedKmh = kmh, rpm = 5_000, throttlePct = 30, gear = 4, brake = false,
            fuelPct = 60, odoKm = odo + (s - from) * kmh / 3600.0)
        return odo + (to - from) * kmh / 3600.0
    }

    private suspend fun seed(ctx: Context) {
        val dao = PitwallDb.get(ctx).rides()
        val joined = ArrayList<Sample>()
        var odo = 5_000.0
        odo = stretch(joined, 0, 600, 60, odo)          // leg 1: 07:00 to 07:10, 10 km
        odo = stretch(joined, 1_320, 1_350, 20, odo)    // a 30 s restart at 07:22 that went nowhere
        odo = stretch(joined, 1_530, 2_010, 45, odo)    // leg 2: 07:25:30 to 07:33:30, 6 km
        stretch(joined, 2_310, 2_670, 80, odo)          // leg 3: 07:38:30 to 07:44:30, 8 km, top 80
        val id = dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t0), joined).copy(upshifts = 10, clutchlessUpshifts = 4), joined)
        // A frame every 10 s of riding, as the bike would have sent them.
        FrameFile.Writer(File(Recorder.ridesDir(ctx), "$id.pwf"), t0).use { w -> joined.filter { (it.tMs - t0) % 10_000 == 0L }.forEach { w.write(it.tMs, ByteArray(Frame.SIZE)) } }
        dao.update(dao.get(id)!!.copy(framesFile = "$id.pwf"))

        val plain = ArrayList<Sample>()
        val evening = 12 * 3_600
        stretch(plain, evening, evening + 600, 40, 6_000.0)
        dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t0 + evening * 1_000L), plain), plain)
    }

    /** The ride is in the morning, so in 12-hour time every one ends in AM: "7:10 AM". */
    private fun hm(s: Int) = SimpleDateFormat("h:mm", Locale.UK).format(Date(t0 + s * 1_000L)) + " AM"
    private fun hm24(s: Int) = SimpleDateFormat("HH:mm", Locale.UK).format(Date(t0 + s * 1_000L))

    @Test fun timesAreTwelveHourUntilTheRiderTurnsOn24HourTime() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)) }.isSuccess
        }
        rule.onNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)).tap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("legs").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Leg 1, 7:00 AM to ${hm(600)}, 10.0 km")).assertExists()
        rule.onNodeWithContentDescription("Back").performClick()

        rule.tab("Settings").performClick()
        rule.onNodeWithTag("clock-24h").performScrollTo().tap()
        assertTrue(com.arunprakashg.pitwall.data.Settings(rule.activity).clock24)

        // The choice is kept: after the screen is rebuilt from scratch, the ride still reads 07:00.
        rule.activityRule.scenario.recreate()
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)) }.isSuccess
        }
        rule.onNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)).tap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("legs").fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("Leg 1, 07:00 to ${hm24(600)}, 10.0 km")).assertExists()
    }

    @Test fun aJoinedRideIsAStackWithItsLegs() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)) }.isSuccess
        }
        // Stopped from 07:10 to 07:25:30 (the restart folded in) and 07:33:30 to 07:38:30: 20.5 minutes.
        rule.onNodeWithText("3 LEGS · 21 MIN STOPPED", useUnmergedTree = true).assertExists()
        // The plain ride stays a plain row.
        assertEquals(1, rule.onAllNodesWithTag("ride-legs", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(2, rule.onAllNodesWithTag("ride-row").fetchSemanticsNodes().size)


        rule.onNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)).tap()

        rule.waitUntil(10_000) { rule.onAllNodesWithTag("legs").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("legs-summary").assertExists()
        rule.onNodeWithText("3 LEGS · 2 STOPS · 21 MIN").assertExists()
        rule.onNode(hasContentDescription("Leg 1, ${hm(0)} to ${hm(600)}, 10.0 km")).assertExists()
        rule.onNode(hasContentDescription("Leg 2, ${hm(1_530)} to ${hm(2_010)}, 6.0 km")).assertExists()
        rule.onNode(hasContentDescription("Leg 3, ${hm(2_310)} to ${hm(2_670)}, 8.0 km")).assertExists()
        assertEquals(0, rule.onAllNodesWithTag("leg-4").fetchSemanticsNodes().size)
        rule.onNodeWithText("Stopped 16 min").assertExists()
        rule.onNodeWithText("Stopped 5 min").assertExists()
        rule.onNodeWithText("6 min · top 80 km/h").assertExists()
        // The stops line gives way to the legs.
        assertEquals(0, rule.onAllNodesWithTag("ride-stops").fetchSemanticsNodes().size)

        // Tapping a leg plays just that leg, then stops by itself.
        rule.onNodeWithTag("leg-2").performScrollTo().performClick()
        rule.onNode(hasContentDescription("Pause replay")).assertExists()
        rule.waitUntil(20_000) { rule.onAllNodes(hasContentDescription("Play replay")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun openJoinedRide() {
        rule.tab("Logbook").performClick()
        rule.waitUntil(10_000) {
            runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)) }.isSuccess
        }
        rule.onNode(hasText("3 LEGS · 21 MIN STOPPED", substring = true)).tap()
        rule.waitUntil(10_000) { rule.onAllNodesWithTag("legs").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun frames(ctx: Context, r: Ride) = FrameFile.read(File(Recorder.ridesDir(ctx), r.framesFile!!)).let { (start, f) -> f.map { start + it.atMs } }

    @Test fun aJoinedRideSplitsAtAStopAndJoinsBackTheSame() {
        val ctx = rule.activity.applicationContext
        val dao = PitwallDb.get(ctx).rides()
        val before = runBlocking { dao.allFinished().first { it.startMs == t0 } }
        val all = frames(ctx, before)
        assertEquals(151, all.size)
        openJoinedRide()

        // Asks first, and "Keep as one" leaves the ride as it was.
        rule.onNodeWithTag("split-2", useUnmergedTree = true).performScrollTo().performClick()
        rule.onNodeWithTag("split-ask", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Keep as one").performClick()
        assertEquals(0, rule.onAllNodesWithTag("split-ask", useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(2, runBlocking { dao.allFinished() }.size)

        rule.onNodeWithTag("split-2", useUnmergedTree = true).performScrollTo().performClick()
        rule.onNodeWithTag("split-confirm", useUnmergedTree = true).performClick()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2 LEGS · 1 STOP · 16 MIN").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, rule.onAllNodesWithTag("leg-3").fetchSemanticsNodes().size)

        val rides = runBlocking { dao.allFinished() }
        assertEquals(3, rides.size)
        val first = rides.first { it.startMs == t0 }
        val second = rides.first { it.startMs == t0 + 2_310_000L }
        assertEquals(t0 + 2_010_000L, first.endMs)
        assertEquals(t0 + 2_670_000L, second.endMs)
        assertEquals(16.17, first.distanceKm, 0.01)   // the restart's 0.17 km stays with it
        assertEquals(8.0, second.distanceKm, 0.1)
        assertEquals(before.distanceKm, first.distanceKm + second.distanceKm, 0.01)
        assertEquals(80, second.maxSpeedKmh)
        assertEquals(10, first.upshifts + second.upshifts)
        assertEquals(4, first.clutchlessUpshifts + second.clutchlessUpshifts)
        val samples = runBlocking { dao.samples(first.id).size to dao.samples(second.id).size }
        assertEquals(601 + 31 + 481, samples.first)
        assertEquals(361, samples.second)
        // Each ride keeps its own frames, at the times the bike sent them.
        val a = frames(ctx, first); val b = frames(ctx, second)
        assertTrue(a.all { it < t0 + 2_310_000L } && b.all { it >= t0 + 2_310_000L })
        assertEquals(all.size, a.size + b.size)
        assertTrue(b.isNotEmpty())

        // Joining them again gives back the ride it was.
        val back = runBlocking { RideJoin.join(ctx, first, second) }
        assertEquals(2, runBlocking { dao.allFinished() }.size)
        assertEquals(before.distanceKm, back.distanceKm, 0.01)
        assertEquals(before.durationS, back.durationS)
        assertEquals(before.endMs, back.endMs)
        assertEquals(10, back.upshifts)
        assertEquals(3, RideMath.legs(runBlocking { dao.samples(back.id) }).size)
        assertEquals(all, frames(ctx, back))
    }
}
