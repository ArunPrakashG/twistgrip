package com.arunprakashg.pitwall.flows

import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.BatteryLog
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.EngineHours
import com.arunprakashg.pitwall.data.Lube
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.bikes.Bike
import com.arunprakashg.pitwall.data.garage.AlertEvent
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.garage.AlertSource
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Learn
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.surfaces.Snapshots
import com.arunprakashg.pitwall.ui.MainActivity
import com.arunprakashg.pitwall.ui.records.Kind
import com.arunprakashg.pitwall.ui.records.RecordMoments
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * A rider with two bikes: where each was parked, its alerts, its service and chain, engine hours, battery, last
 * readings, records and what was checked on it stay with that bike, and the screens switch with the bike in use.
 */
@RunWith(AndroidJUnit4::class)
class PerBikeFlowTest {
    private val now = System.currentTimeMillis()
    private fun hoursAgo(h: Int) = now - h * 3_600_000L

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking {
            Bikes.add(ctx, "AA:BB:CC:00:0A:1B", "RTR310_0A1B", "My RTR 310", Models.RTR_310.id)
            Bikes.add(ctx, "AA:BB:CC:00:0C:3D", "RR310_0C3D", "My RR 310", Models.RR_310.id)   // the one in use
        }
    })
    @get:Rule(order = 2) val rule = createEmptyComposeRule()

    private val ctx: Context get() = freshApp.context
    private val db get() = PitwallDb.get(ctx)
    private val garage get() = db.garage()
    private val settings get() = Settings(ctx)
    private fun bike(name: String): Bike = runBlocking { db.bikes().list() }.first { it.name == name }
    private val rtr get() = bike("My RTR 310")
    private val rr get() = bike("My RR 310")
    private fun use(b: Bike) = runBlocking { Bikes.choose(ctx, b) }

    private fun open(block: () -> Unit) =
        ActivityScenario.launch<MainActivity>(Intent(ctx, MainActivity::class.java)).use { block() }

    private fun shows(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.waitUntil(10_000) { shows(text) }
    private fun back() = rule.onNodeWithContentDescription("Back").tap()

    /** Settings, Your bike, and the other bike's row, as a rider switches. */
    private fun switchTo(b: Bike) {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-your-bike").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("bike-row").fetchSemanticsNodes().size == 2 }
        rule.onNode(hasTestTag("bike-row") and hasContentDescription(b.name, substring = true)).scrollTap()
        rule.waitUntil(5_000) { settings.bikeId == b.id }
        back()
        rule.tab("Garage").performClick()
    }

    /** The bike in use is on and standing, with [odoDeciKm] on its clock, until [gone]. */
    private fun hear(odoDeciKm: Int) = rule.runOnUiThread {
        val telemetry = Telemetry()
        val frame = ByteArray(Frame.SIZE)
        Live.switchTo(Source.Bike)
        FrameBuilder.live(frame, 0, odoDeciKm, fuelPct = 50, topSpeedKmh = 120, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 1_600)
        FrameDecoder.decode(frame, telemetry, System.currentTimeMillis())
        Live.countFrame(Source.Bike)
        Live.publish(telemetry, Source.Bike)
    }
    private fun gone() = rule.runOnUiThread { Live.bikeGone() }

    private fun ride(b: Bike, startMs: Long, km: Double) = Ride(
        origin = RideOrigin.BIKE, startMs = startMs, endMs = startMs + 1_800_000, durationS = 1800, distanceKm = km, maxSpeedKmh = 80, bikeId = b.id,
    )

    @Test fun theScreensShowTheBikeInUse() {
        // The RTR 310 was parked yesterday and had a low battery; its service and chain are logged.
        use(rtr)
        LastKnown.offer(123_450, 60, 200, 12, 0)
        settings.serviceLastKm = 12_000f
        settings.chainLubes = listOf(Lube(0, 12_100.0))
        runBlocking {
            garage.insert(ParkingSpot(atMs = hoursAgo(20), lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, bikeId = rtr.id))
            garage.insert(AlertEvent(atMs = hoursAgo(20), kind = AlertKind.BATTERY_LOW, source = AlertSource.PITWALL, origin = RideOrigin.BIKE, title = "Battery low", detail = "11 V", bikeId = rtr.id))
        }
        // The RR 310 has only been read once, and nothing about it is logged.
        use(rr)
        LastKnown.offer(20_000, 30, 90, 13, 0)

        open {
            // Garage and Health: the RR 310's odometer, no parking spot, no alerts, no service.
            waitFor("2,000")
            rule.onNodeWithContentDescription("Alerts").assertExists()
            rule.onNodeWithTag("tool-find-bike").scrollTap()
            waitFor("No parking spot yet")
            back()
            rule.onNodeWithTag("garage-alerts").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("loading").fetchSemanticsNodes().isEmpty() }
            rule.onNodeWithTag("alert").assertDoesNotExist()
            back()
            rule.onNodeWithTag("chip-battery").scrollTap()
            hear(20_000)
            waitFor("Log your last service")
            rule.onNodeWithText("Log your last service and Twistgrip counts down to the next one.").performScrollTo().assertExists()
            rule.onNodeWithText("NOT SET").performScrollTo().assertExists()
            gone()
            back()

            // The other bike: everything above is its own.
            switchTo(rtr)
            waitFor("12,345")
            rule.awaitNode(hasContentDescription("Alerts, 1 new")).assertExists()
            rule.onNodeWithTag("tool-find-bike").scrollTap()
            rule.waitUntil(5_000) { rule.onAllNodesWithTag("spot-headline").fetchSemanticsNodes().isNotEmpty() }
            back()
            rule.onNodeWithTag("garage-alerts").scrollTap()
            waitFor("Battery low")
            back()
            rule.onNodeWithTag("chip-battery").scrollTap()
            hear(123_450)
            waitFor("km to go")
            // 12,000 + 5,000 between services, 12,345 on the clock; 245 since the chain was lubed at 12,100.
            rule.onNode(hasTestTag("service-to-go") and hasText("4,655 km to go")).performScrollTo().assertExists()
            rule.onNode(hasContentDescription("255 kilometres to the next lube")).performScrollTo().assertExists()
            rule.onNodeWithText("245\u00A0km since the last one").assertExists()
            back()
        }
    }

    /** What the app writes itself carries the bike in use, with no ride recording: a key-off spot and an alert. */
    @Test fun aSpotAndAnAlertBelongToTheBikeInUse() {
        open {
            Recorder.onPark(now, Recorder.Fix(now, 12.9352, 77.6245, null, 6f))
            rule.waitUntil(10_000) { runBlocking { garage.latestSpot() } != null }
            assertEquals(rr.id, runBlocking { garage.latestSpot() }!!.bikeId)
            assertEquals(1, runBlocking { garage.spots(rr.id).first() }.size)
            assertEquals(0, runBlocking { garage.spots(rtr.id).first() }.size)
        }
    }

    @Test fun engineHoursBatteryAndReadingsAreCountedApart() {
        use(rtr)
        LastKnown.offer(123_450, 60, 200, 12, 0)
        for (i in 0..3_600) EngineHours.onFrame(now + i * 1_000L, 3_000)   // an hour
        BatteryLog.onFrame(now, 14, 3_000, 40)
        val hour = EngineHours.totalMs.longValue
        assertEquals(3_600_000.0, hour.toDouble(), 5_000.0)
        assertEquals(1, BatteryLog.all().size)

        use(rr)
        assertEquals(0L, EngineHours.totalMs.longValue)
        assertEquals(0, BatteryLog.all().size)
        assertEquals(Telemetry.UNKNOWN, LastKnown.odoDeciKm.intValue)
        EngineHours.onFrame(now, 3_000)
        EngineHours.onFrame(now + 1_000L, 3_000)

        // Back on the first: not a second of its hour lost, and the other's second isn't in it.
        use(rtr)
        assertEquals(hour, EngineHours.totalMs.longValue)
        assertEquals(1, BatteryLog.all().size)
        assertEquals(123_450, LastKnown.odoDeciKm.intValue)
        // Forgetting it drops its readings and leaves the other's hours alone.
        use(rr)
        assertEquals(1_000L, EngineHours.totalMs.longValue)
    }

    /** A record is one bike's: a long ride on the other doesn't hide it. */
    @Test fun aNewRecordIsAgainstTheSameBikesRides() {
        val dao = db.rides()
        val id = runBlocking {
            dao.insert(ride(rtr, hoursAgo(200), 300.0))
            dao.insert(ride(rr, hoursAgo(100), 20.0))
            dao.insert(ride(rr, hoursAgo(2), 35.0))
        }
        val rec = runBlocking { RecordMoments.firstTime(ctx, id) }!!
        assertEquals(Kind.Longest, rec.kind)
        assertEquals(20.0, rec.old.value, 0.01)
        // The first ride of a bike beats nothing, however many the other has.
        val first = runBlocking { dao.insert(ride(rtr, hoursAgo(1), 40.0)) }
        assertNull(runBlocking { RecordMoments.firstTime(ctx, first) })
    }

    /** Two bikes of one model are taught apart. */
    @Test fun whatWasCheckedStaysWithItsBike() {
        val second = runBlocking { Bikes.add(ctx, "AA:BB:CC:00:0E:5F", "RR310_0E5F", "Track RR 310", Models.RR_310.id) }
        val step = Learn.steps.first().id
        settings.setLearn(settings.learn().with(step, Learn.Outcome.SEEN))
        assertEquals(1, settings.learn().done)
        use(rr)
        assertEquals(0, settings.learn().done)
        use(second)
        assertEquals(1, settings.learn().done)
    }

    /** The home screen widget: fuel, parking spot and the last ride's cost. */
    @Test fun theWidgetFollowsTheBikeInUse() {
        runBlocking {
            db.rides().insert(ride(rtr, hoursAgo(5), 60.0))
            garage.insert(ParkingSpot(atMs = hoursAgo(4), lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, bikeId = rtr.id))
            assertNull(Snapshots.read(ctx).spot)
            assertNull(Snapshots.read(ctx).lastRideRs)
            use(rtr)
            assertEquals(12.9716, Snapshots.read(ctx).spot!!.lat, 1e-6)
            use(rr)
            assertNull(Snapshots.read(ctx).spot)
        }
    }

    /** From a version that kept one of each: it all goes to the bike in use, and the other starts with nothing logged. */
    @Test fun anUpdateGivesWhatWasSharedToTheBikeInUse() {
        fun prefs(name: String) = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
        val step = Learn.steps.first().id
        LastKnown.clear(ctx); EngineHours.clear(ctx); BatteryLog.clear(ctx)
        prefs("rtr310").edit().remove("split_by_bike").putFloat("service_last_km", 1_500f).putFloat("chain_lube_km", 1_900f)
            .putLong("launch_best_0-60", 3_200L).putString("learn_${Models.RR_310.id}", settings.learn().with(step, Learn.Outcome.SEEN).serialise()).commit()
        prefs("engine_hours").edit().putLong("total", 7_200_000L).commit()
        prefs("last_known").edit().putInt("odo", 20_000).putInt("fuel", 40).putLong("at", hoursAgo(3)).commit()
        prefs("battery_log").edit().putString("days", """[{"d":"${LocalDate.now()}","rest":12,"run":null,"n":0}]""").commit()
        val kept = runBlocking {
            db.rides().insert(ride(rtr, hoursAgo(30), 25.0)).also {
                garage.insert(ParkingSpot(atMs = hoursAgo(29), lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE, rideId = it))
            }
        }

        open {
            waitFor("2,000")
            runBlocking { Bikes.ensure(ctx) }   // at each app start, once a process, so not again for this flow
            assertEquals(rtr.id, runBlocking { garage.latestSpot() }!!.bikeId)   // it follows its ride
            assertEquals(kept, runBlocking { garage.latestSpot() }!!.rideId)
            assertEquals(1_500f, settings.serviceLastKm)
            assertEquals(1_900f, settings.chainLubeKm)
            assertEquals(3_200L, settings.launchBestMs("0-60"))
            assertEquals(1, settings.learn().done)
            assertEquals(7_200_000L, EngineHours.totalMs.longValue)
            assertEquals(12, BatteryLog.all().single().restMin)
            switchTo(rtr)
            assertNull(settings.serviceLastKm)
            assertNull(settings.chainLubeKm)
            assertEquals(0L, settings.launchBestMs("0-60"))
            assertEquals(0L, EngineHours.totalMs.longValue)
            assertEquals(0, BatteryLog.all().size)
            assertEquals(Telemetry.UNKNOWN, LastKnown.odoDeciKm.intValue)
        }
    }
}
