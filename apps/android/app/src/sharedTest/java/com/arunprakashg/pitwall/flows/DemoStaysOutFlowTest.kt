package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Lube
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.Trips
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.DemoRide
import com.arunprakashg.pitwall.protocol.Field
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.surfaces.DeepLink
import com.arunprakashg.pitwall.surfaces.Snapshots
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

/** A rider with a bike of their own turns the demo on: nothing it invents may end up in their figures. */
@RunWith(AndroidJUnit4::class)
class DemoStaysOutFlowTest {
    private var bike = 0L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context ->
        bike = runBlocking { PitwallDb.get(ctx).bikes().insert(Bike(name = "Mine", modelId = Models.DEFAULT.id, addedMs = 1)) }
        Settings(ctx).bikeId = bike
        // The rider's bike was last seen at 26,900 km. The demo's odometer starts at 12,345.
        LastKnown.follow(ctx)
        LastKnown.offer(269_000, 50, 150, 12, Telemetry.UNKNOWN)
    }
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val ctx get() = freshApp.context
    private val settings get() = Settings(ctx)
    private val db get() = PitwallDb.get(ctx)

    private val monthStart = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** A ride of a second a reading at 72 km/h, the gauge a point down every 182. */
    private fun ride(origin: String, minutesIn: Int, readings: Int = 91 + 182 * 2 + 60) = runBlocking {
        val at = monthStart + minutesIn * 60_000L
        val s = (0 until readings).map { i ->
            Sample(0, at + i * 1_000L, speedKmh = 72, rpm = 4_000, throttlePct = 20, gear = 4, brake = false, fuelPct = 49 - (i + 91) / 182, odoKm = 1_000.0 + i * 0.02)
        }
        val summed = RideMath.summarise(Ride(origin = origin, startMs = at, bikeId = if (origin == RideOrigin.DEMO) null else bike), s)
        db.rides().insertWithSamples(summed, s)
        summed
    }

    @Test fun whatTheRiderLogsDuringTheDemoKeepsTheirOwnOdometer() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithTag("demo-toggle").scrollTap()
            rule.waitUntil(15_000) { Live.odoDeciKm.intValue in 1..200_000 }

            rule.onNodeWithTag("chip-battery").scrollTap()
            rule.onNodeWithTag("chain-log").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("lube-sheet").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("lube-save").scrollTap()
            rule.waitUntil(5_000) { settings.chainLubeKm != null }
            assertEquals(26_900f, settings.chainLubeKm!!, 0.1f)
            rule.onNodeWithContentDescription("Back").scrollTap()

            rule.onNodeWithTag("garage-tank").scrollTap()
            rule.onNodeWithTag("fill-log").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("log-fill-sheet").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("The odometer comes from the bike.", substring = true).assertDoesNotExist()
            rule.onNodeWithTag("fill-amount").performScrollTo().performTextInput("1000")
            rule.onNodeWithText("Save fill-up").scrollTap()
            rule.waitUntil(5_000) { runBlocking { db.garage().fillUps().first() }.isNotEmpty() }
            assertEquals(26_900.0, runBlocking { db.garage().fillUps().first() }.single().odoKm!!, 0.1)
        }
    }

    @Test fun theDemosRideLeavesTripMetersAndTheLaunchBestAlone() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.runOnUiThread { Trips.create("Weekend") }
            rule.onNodeWithTag("demo-toggle").scrollTap()
            rule.onNodeWithTag("tool-launch").scrollTap()
            rule.onNodeWithText("Arm the timer").scrollTap()
            // The demo idles for 8 s, then pulls away, so by the end of the run it has covered ground.
            rule.waitUntil(30_000) { rule.onAllNodesWithText("DEMO RUN · NOT SAVED").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0L, settings.launchBestMs("0-60"))
            val trip = Trips.list.first { it.name == "Weekend" }
            assertEquals(0L, trip.movingMs)
            assertEquals(0, trip.topKmh)
            rule.runOnUiThread { Trips.delete(trip.id) }
        }
    }

    @Test fun demoRidesAreListedButNotAddedUp() {
        val own = ride(RideOrigin.BIKE, 10)
        repeat(3) { ride(RideOrigin.DEMO, 60 + it * 30) }
        // A scale left over from when demo rides were fitted too.
        settings.fuelScale = 1.4f; settings.fuelScaleRides = 3

        ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, "Logbook")).use {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("month-so-far").fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText("%.1f".format(own.distanceKm)) and hasAnyAncestor(hasTestTag("month-so-far")), useUnmergedTree = true).assertExists()
            // The demo's rides are the newest, so the first row is one of them.
            rule.waitUntil(15_000) { runCatching { rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("ride-row")) }.isSuccess }
            assertTrue(rule.onAllNodesWithTag("demo-mark", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            rule.onNodeWithTag("logbook").performScrollToNode(hasTestTag("week-total"))
            rule.onNodeWithTag("week-total").assertTextEquals("%.1f km".format(own.distanceKm))
        }
        ActivityScenario.launch<MainActivity>(DeepLink.intent(ctx, DeepLink.FUEL)).use {
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("fuel-spend").fetchSemanticsNodes().isNotEmpty() }
            rule.waitUntil(15_000) { settings.fuelScaleRides == 0 }
            assertEquals(1f, settings.fuelScale, 0f)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.tab("Insights").performClick()
            rule.waitUntil(15_000) { rule.onAllNodesWithTag("insight-economy").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Worked out on your phone from 1 ride of bike data.").performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun aDemoLeftRunningKeepsTheDistanceItCovered() {
        var now = System.currentTimeMillis() - 3_600_000L
        Recorder.clock = { now }
        ActivityScenario.launch(MainActivity::class.java).use {
            val t = Telemetry()
            var lap = 0; var live = 0; var covered = 0.0
            // The demo's own frames as fast as they go, with the clock moved on by hand, into its third lap.
            runCatching {
                runBlocking {
                    DemoRide.source(speed = 0.0).run { f ->
                        if (Frame.isLive(f)) {
                            now += 100; live++
                            if (live == 3_601) { live = 0; lap++ }
                            if (live % 600 == 0) Thread.sleep(300)   // the recorder's queue is not endless
                        }
                        FrameDecoder.decode(f, t, now)
                        if (Frame.isLive(f)) covered += t[Field.SPEED_KMH] / 36_000.0
                        Recorder.onFrame(Source.Demo, f, t, now)
                        if (lap == 2 && live == 600) throw CancellationException("enough")
                    }
                }
            }
            Recorder.onSourceEnded(Source.Demo)
            rule.waitUntil(15_000) { runBlocking { db.rides().allFinished() }.isNotEmpty() }
            // The odometer reads in 0.1 km, so each lap can drop up to that much.
            assertEquals(covered, runBlocking { db.rides().allFinished() }.single().distanceKm, 0.3)
        }
        Recorder.clock = System::currentTimeMillis
    }

    @Test fun theDemoDoesNotReplaceTheBikesFuelOrWhereItIsParked() {
        LastKnown.flush()
        val parked = System.currentTimeMillis() - 86_400_000L
        runBlocking { db.garage().insert(ParkingSpot(atMs = parked, lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, bikeId = bike)) }
        // What a version up to 0.22 left behind after a demo.
        ctx.getSharedPreferences("surfaces", Context.MODE_PRIVATE).edit().putInt("fuel:$bike", 64).putInt("range:$bike", 210).putBoolean("demo:$bike", true).commit()
        fun shown() = runBlocking { Snapshots.read(ctx) }.let { listOf(it.fuelPct, it.rangeKm, it.fuelFromDemo, it.spot?.atMs) }
        val own = listOf(50, 150, false, parked)
        assertEquals(own, shown())

        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithTag("demo-toggle").scrollTap()
            rule.waitUntil(15_000) { Live.uprightFuelPct.intValue == 64 && Live.uprightSure }
            assertEquals("while it plays, marked as the demo's", listOf(64, true), shown().let { listOf(it[0], it[2]) })
            rule.awaitNode(hasTestTag("demo-banner-stop")).tap()
            rule.waitUntil(15_000) { Live.source == Source.None }
            // More demo rides than there are spots read, each ending somewhere the bike never was.
            repeat(12) { i -> runBlocking { db.garage().insert(ParkingSpot(atMs = parked + i * 60_000L + 1, lat = 13.0, lon = 77.6, origin = RideOrigin.DEMO)) } }
            assertEquals(own, shown())

            rule.onNodeWithTag("tool-find-bike").scrollTap()
            rule.awaitNode(hasTestTag("spot-headline")).assertTextEquals("Parked yesterday")
        }
    }

    @Test fun theEconomySpeedIsLearnedFromTheRidersOwnRiding() {
        // No bike yet: the demo's rides fill Insights, and say nothing about this rider's best speed.
        settings.bikeId = 0
        repeat(3) { ride(RideOrigin.DEMO, 10 + it * 30) }
        fun insights(then: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use {
            rule.tab("Insights").performClick()
            rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("insight-sweet") and hasContentDescription("Best economy between", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            then()
        }
        insights { assertEquals(0, settings.sweetKmh) }

        settings.bikeId = bike
        repeat(3) { ride(RideOrigin.BIKE, 120 + it * 30) }
        insights { rule.waitUntil(15_000) { settings.sweetKmh > 0 } }
    }

    @Test fun theDemoDoesNotUseUpTheChainAndServiceReminders() {
        settings.chainLubes = listOf(Lube(0, 10_000.0))
        settings.serviceLastKm = 5_000f
        ActivityScenario.launch(MainActivity::class.java).use {
            val t = Telemetry()
            val frame = ByteArray(Frame.SIZE)
            fun at(odoDeciKm: Int, from: Source) = InstrumentationRegistry.getInstrumentation().runOnMainSync {
                FrameBuilder.live(frame, 40, odoDeciKm, fuelPct = 60, topSpeedKmh = 120, throttlePct = 20, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 4_000)
                FrameDecoder.decode(frame, t, System.currentTimeMillis())
                Watch.onFrame(from, t, System.currentTimeMillis())
            }
            fun titles() = runBlocking { db.garage().alerts().first() }.map { it.title }

            at(123_450, Source.Demo)
            assertTrue(settings.chainAlertedFor < 0 && settings.serviceAlertedFor < 0)

            at(269_000, Source.Bike)
            rule.waitUntil(5_000) { titles().containsAll(listOf("Chain lube due", "Service due")) }
            assertEquals(1, titles().count { it == "Chain lube due" })
        }
    }
}
