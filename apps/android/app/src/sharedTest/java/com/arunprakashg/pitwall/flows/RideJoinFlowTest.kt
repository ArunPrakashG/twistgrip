package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideMath
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.RideJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Neither a stop for fuel or tea nor a dropped link splits the ride in two: the recorder carries on, and old split rides are joined. */
@RunWith(AndroidJUnit4::class)
class RideJoinFlowTest {

    @get:Rule val freshApp = FreshApp()

    private val context: Context get() = freshApp.context
    private val dao get() = PitwallDb.get(context).rides()
    private var now = 1_800_000_000_000L
    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)

    @After fun restoreClock() { Recorder.clock = System::currentTimeMillis }

    /** 90 s at 60 km/h, 1.8 km, from the odometer reading [odoDeci]; the clock ends up at the last frame. */
    private fun ride(odoDeci: Int, kmh: Int = 60) {
        for (i in 0 until 90) {
            FrameBuilder.live(frame, kmh, odoDeci + i / 5, fuelPct = 80, topSpeedKmh = 120, throttlePct = 15, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 5_000)
            FrameDecoder.decode(frame, telemetry, now)
            Recorder.onFrame(Source.Bike, frame, telemetry, now)
            now += 1_000
        }
    }

    /** Silence long enough for the recorder to end the ride, then wait until it is saved. */
    private fun waitForSaved(count: Int) = runBlocking {
        withTimeout(15_000) {
            while (Recorder.recording.value == null) delay(50)   // the frames have been taken up
            now += 31_000
            while (Recorder.recording.value != null || dao.allFinished().size != count) delay(100)
        }
    }

    private fun startRecorder() {
        Recorder.clock = { now }
        Recorder.start(context)
    }

    @Test fun aStopKeepsOneRideAndLeavesTheBreakOutOfTheTime() {
        startRecorder()
        ride(1_000); waitForSaved(1)
        val burned = Recorder.currentRideUsedMl
        assertTrue("burned $burned ml", burned > 0)
        now += 8 * 60_000           // eight minutes at the pump; the odometer has not moved
        ride(1_018, kmh = 40); waitForSaved(1)
        // The figures on show while it carried on were the whole ride's.
        assertEquals(60, Recorder.currentRideTopKmh)
        assertEquals(1_000, Recorder.currentRideStartOdo)
        assertTrue("$burned ml, then ${Recorder.currentRideUsedMl}", Recorder.currentRideUsedMl > burned * 1.5)

        val rides = runBlocking { dao.allFinished() }
        assertEquals("one ride, not two", 1, rides.size)
        val r = rides.single()
        val samples = runBlocking { dao.samples(r.id) }
        val stops = RideMath.stops(samples)
        assertEquals("n=${samples.size} span=${samples.last().tMs - samples.first().tMs} ts=${samples.map { it.tMs - samples.first().tMs }.filterIndexed { i, _ -> i % 15 == 0 }}", 1, stops.size)
        assertTrue("stop of ${stops[0].seconds} s", stops[0].seconds in 480..540)
        assertTrue("riding time ${r.durationS} s leaves the break out", r.durationS in 170..190)
        assertTrue("distance ${r.distanceKm}", r.distanceKm in 3.3..3.9)
    }

    @Test fun aLongBreakIsANewRide() {
        startRecorder()
        ride(1_000); waitForSaved(1)
        now += 45 * 60_000          // past the 30 minute window
        ride(1_018); waitForSaved(2)
        assertEquals(2, runBlocking { dao.allFinished() }.size)
    }

    @Test fun joiningCanBeTurnedOff() {
        Settings(context).joinStopMin = 0
        startRecorder()
        ride(1_000); waitForSaved(1)
        now += 5 * 60_000
        ride(1_018); waitForSaved(2)
        assertEquals(2, runBlocking { dao.allFinished() }.size)
    }

    @Test fun movingTheBikeDuringTheBreakIsANewRide() {
        startRecorder()
        ride(1_000); waitForSaved(1)
        now += 5 * 60_000
        ride(1_400); waitForSaved(2)   // the odometer says it went 40 km in between: someone else rode it
        assertEquals(2, runBlocking { dao.allFinished() }.size)
    }

    /** The phone lost the bike mid-ride and found it again further on: one ride, and the stretch it missed was riding. */
    @Test fun aLinkThatDropsWhileRidingKeepsOneRideWithoutAStop() {
        startRecorder()
        ride(1_000); waitForSaved(1)
        val burned = Recorder.currentRideUsedMl
        now += 4 * 60_000
        ride(1_062); waitForSaved(1)   // 4.5 km further on after four and a half minutes, as fast as before
        // The stretch it missed burned fuel too: 7.9 km in all, against 1.7 km before the drop.
        assertTrue("$burned ml, then ${Recorder.currentRideUsedMl}", Recorder.currentRideUsedMl > burned * 3.5)

        val r = runBlocking { dao.allFinished() }.single()
        val samples = runBlocking { dao.samples(r.id) }
        assertEquals(0, RideMath.stops(samples).size)
        assertEquals(1, RideMath.legs(samples).size)
        assertEquals(4.5, RideMath.unheard(samples).single().km, 0.05)
        assertEquals(7.9, r.distanceKm, 0.05)
        assertTrue("riding time ${r.durationS}", r.durationS in 445..455)
        assertTrue("moving ${RideMath.movingSeconds(samples)}", RideMath.movingSeconds(samples) in 445..455)
        assertTrue("average ${RideMath.averageKmh(r)}", RideMath.averageKmh(r) in 61..65)
    }

    /** The rider got where they were going with the link down, and set off again later: the same ride, with a stop. */
    @Test fun aLinkThatDropsJustBeforeAStopStillShowsTheStop() {
        startRecorder()
        ride(1_000); waitForSaved(1)
        now += 20 * 60_000
        ride(1_024); waitForSaved(1)   // 0.7 km in over twenty minutes
        val r = runBlocking { dao.allFinished() }.single()
        val samples = runBlocking { dao.samples(r.id) }
        assertEquals(1, RideMath.stops(samples).size)
        assertEquals(0, RideMath.unheard(samples).size)
        assertTrue("riding time ${r.durationS}", r.durationS in 170..190)
        assertEquals(4.1, r.distanceKm, 0.05)
    }

    /** Parked when the phone last heard it, and somewhere else when it was next heard: somebody took it there. */
    @Test fun aParkedBikeThatMovedIsANewRide() {
        startRecorder()
        ride(1_000)
        repeat(5) {
            FrameBuilder.live(frame, 0, 1_018, fuelPct = 80, topSpeedKmh = 120, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 1_400)
            FrameDecoder.decode(frame, telemetry, now)
            Recorder.onFrame(Source.Bike, frame, telemetry, now)
            now += 1_000
        }
        waitForSaved(1)
        now += 5 * 60_000
        ride(1_050); waitForSaved(2)
        assertEquals(2, runBlocking { dao.allFinished() }.size)
    }

    @Test fun theLogbookIsSweptOnceForRidesAStopSplit() = runBlocking {
        suspend fun leg(start: Long, odo0: Double, source: String = RideOrigin.BIKE): Long {
            val s = (0 until 90).map { i ->
                Sample(rideId = 0, tMs = start + i * 1_000L, speedKmh = 60, rpm = 5_000, throttlePct = null, gear = 3, brake = false,
                    fuelPct = 80, odoKm = odo0 + i * 0.02, lat = null, lon = null, altM = null, batteryV = null, engineTempRaw = null)
            }
            val ride = RideMath.summarise(Ride(origin = source, startMs = start), s)
            return dao.insertWithSamples(ride, s)
        }
        val t = 1_700_000_000_000L
        leg(t, 100.0)                                   // out
        leg(t + 90_000 + 12 * 60_000, 101.78)           // back after a 12 minute stop, odometer carried on
        leg(t + 4 * 3_600_000, 150.0)                   // a different ride, hours later
        leg(t + 5 * 3_600_000, 150.0, RideOrigin.DEMO)  // a demo ride never joins a bike ride

        RideJoin.sweep(context, dao)

        val rides = dao.allFinished()
        assertEquals(3, rides.size)
        val joined = rides.first()
        assertEquals(1, RideMath.stops(dao.samples(joined.id)).size)
        assertEquals(180, dao.samples(joined.id).size)
        assertTrue("riding time ${joined.durationS}", joined.durationS in 170..190)
        assertTrue(Settings(context).stopsMerged)
    }

    /** With two bikes, both halves of a split ride stay with the bike that was ridden. */
    @Test fun aSplitRideKeepsItsBike() = runBlocking {
        val t = 1_700_000_000_000L
        val samples = (0 until 180).map { i ->
            Sample(rideId = 0, tMs = t + i * 1_000L + if (i < 90) 0 else 12 * 60_000, speedKmh = 60, rpm = 5_000, throttlePct = null, gear = 3, brake = false, fuelPct = 80, odoKm = 100 + i * 0.02)
        }
        val id = dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = t, modelId = "rtr310", bikeId = 7), samples), samples)
        // Another bike's ride just before, which must not lend its bike.
        val other = samples.take(90).map { it.copy(tMs = it.tMs - 3_600_000, odoKm = it.odoKm!! + 900) }
        dao.insertWithSamples(RideMath.summarise(Ride(origin = RideOrigin.BIKE, startMs = other.first().tMs, modelId = "rtr310", bikeId = 8), other), other)

        val second = RideJoin.split(context, dao.get(id)!!, samples[90].tMs)!!
        assertEquals(7L, dao.get(id)!!.bikeId)
        assertEquals(7L, second.bikeId)
        assertEquals("rtr310", second.modelId)
        assertEquals(90, dao.samples(second.id).size)

        // A ride split before this was fixed has no bike. It gets the one it was cut from.
        dao.update(second.copy(bikeId = null))
        RideJoin.returnBikes(context, dao)
        assertEquals(7L, dao.get(second.id)!!.bikeId)
        // A ride whose odometer doesn't carry on from the one before stays as it is.
        dao.update(dao.get(id)!!.copy(bikeId = null))
        RideJoin.returnBikes(context, dao)
        assertEquals(null, dao.get(id)!!.bikeId)
    }
}
