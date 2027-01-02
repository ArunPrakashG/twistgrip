package com.arunprakashg.pitwall.flows

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.Clock
import com.arunprakashg.pitwall.data.Lube
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.ParkingSpot
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.data.rides.Sample
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.SensorFaults
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import java.util.Calendar
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Nothing reads OK, neutral or charging until the bike has said so, and Garage and Health give the same verdict on the battery. */
@RunWith(AndroidJUnit4::class)
class UnknownValuesFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> seed(ctx) }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    /** The last ride began with the engine already at 80 °C, and nobody touched the brakes. */
    private fun seed(ctx: Context) = runBlocking {
        val t0 = System.currentTimeMillis() - 7_200_000L
        PitwallDb.get(ctx).rides().insertWithSamples(
            Ride(origin = RideOrigin.BIKE, startMs = t0, endMs = t0 + 300_000, durationS = 300, distanceKm = 3.3,
                maxSpeedKmh = 40, avgSpeedKmh = 40, maxRpm = 4_000, brakeCount = 0, hasRoute = false),
            (0..300).map { i ->
                Sample(0, t0 + i * 1_000L, speedKmh = 40, rpm = 4_000, throttlePct = 20, gear = 3, brake = false, fuelPct = 60,
                    odoKm = 12_300.0 + i * 0.011, batteryV = 14, engineTempRaw = 105)
            },
        )
        Unit
    }

    private val telemetry = Telemetry()
    private val bytes = ByteArray(Frame.SIZE)
    private var clock = 1_000_000L

    private fun connect() {
        if (Live.source != Source.Bike) { Live.clock = { clock }; Live.switchTo(Source.Bike) }
    }

    private fun publish() {
        FrameDecoder.decode(bytes, telemetry, System.currentTimeMillis())
        Live.countFrame(Source.Bike)
        Live.publish(telemetry, Source.Bike)
    }

    /** What the engine is doing, [afterMs] later. */
    private fun live(rpm: Int, afterMs: Long = 0) = rule.runOnUiThread {
        connect()
        clock += afterMs
        FrameBuilder.live(bytes, 0, 123_450, fuelPct = 50, topSpeedKmh = 120, throttlePct = 5, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm)
        publish()
    }

    private fun status(volts: Int, gear: Int = 0, faults: Int = 0, brake: Boolean = false) = rule.runOnUiThread {
        connect()
        FrameBuilder.status(bytes, gear = gear, engineTempC = 80, batteryV = volts, brake = brake, sensorFaults = faults)
        publish()
    }

    private fun tyre(rear: Boolean, psi: Int, id: ByteArray = ByteArray(6)) = rule.runOnUiThread {
        connect()
        FrameBuilder.tpms(bytes, id, rear = rear, psi = psi, tempC = 30, battDeciV = 30)
        publish()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun garageSays(battery: String) {
        rule.waitForIdle()
        rule.onNode(hasTestTag("chip-battery").and(hasContentDescription(battery, substring = true))).assertExists()
    }

    private fun healthSays(battery: String) {
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNode(hasContentDescription(battery)).performScrollTo().assertExists()
        back()
    }

    @Test fun theBatteryIsJudgedTheSameWayEverywhere() {
        // Cranking: 10 V at 300 rpm is what every start looks like.
        live(rpm = 300)
        status(volts = 10)
        garageSays("Battery 10 volts, engine running")
        // Idling at 12 V says nothing yet either way.
        live(rpm = 1_450)
        status(volts = 12)
        garageSays("Battery 12 volts, engine running")
        healthSays("Battery 12 volts, running")
        // Half a minute at riding revs and still 12 V: not charging, here and on Health.
        live(rpm = 4_000)
        live(rpm = 4_010, afterMs = 20_000)
        garageSays("Battery 12 volts, engine running")
        live(rpm = 4_020, afterMs = 11_000)
        garageSays("Battery 12 volts, not charging")
        healthSays("Battery 12 volts, not charging")
        // Back at idle it is still not charging, until it charges again for a few seconds.
        live(rpm = 1_450, afterMs = 60_000)
        garageSays("Battery 12 volts, not charging")
        status(volts = 14)
        live(rpm = 1_460, afterMs = 6_000)
        garageSays("Battery 14 volts, charging")
        healthSays("Battery 14 volts, charging")
        // Engine off and 11 V: weak once it has lasted.
        live(rpm = 0)
        status(volts = 11)
        garageSays("Battery 11 volts, at key-off")
        live(rpm = 0, afterMs = 16_000)
        garageSays("Battery 11 volts, low")
        healthSays("Battery 11 volts, low")
    }

    @Test fun healthAndTheGearWaitForTheBike() {
        // Speed and revs have come, the bike's state hasn't: no gear, no engine light, no switches.
        live(rpm = 1_450)
        rule.tab("Cockpit").performClick()
        rule.onNode(hasContentDescription("Gear unknown")).assertExists()
        rule.onNode(hasContentDescription("Neutral")).assertDoesNotExist()
        back()
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithTag("sensors-ok").assertDoesNotExist()
        rule.onNodeWithText("The cluster is reporting a fault").assertDoesNotExist()
        rule.onNodeWithText("Not pressed yet").performScrollTo().assertExists()
        // The last ride started warm, so there is no warm-up to time.
        rule.onNodeWithText("Warmed up in", substring = true).assertDoesNotExist()

        // Bit 5 is the side-stand sensor. It shows on its own row, not as a code beside an OK.
        status(volts = 14, gear = 2, faults = SensorFaults.SIDE_STAND)
        rule.waitForIdle()
        rule.onNodeWithText("The cluster is reporting a fault").performScrollTo().assertExists()
        rule.onNodeWithText("Fault").performScrollTo().assertExists()
        rule.onNodeWithText("Code 32").assertDoesNotExist()
        // The engine light and the codes are fine. A press proves the brake switch.
        rule.onNodeWithText("2 sensors OK").performScrollTo().assertExists()
        status(volts = 14, gear = 2, faults = 4, brake = true)
        rule.waitForIdle()
        rule.onNodeWithText("Code 4").performScrollTo().assertExists()
        rule.onNodeWithText("3 sensors OK").performScrollTo().assertExists()
        rule.onNodeWithText("Not pressed yet").assertDoesNotExist()
        back()

        // A gear the bike has shows; one it doesn't have is no reading.
        rule.tab("Cockpit").performClick()
        rule.onNode(hasContentDescription("Gear 2")).assertExists()
        status(volts = 14, gear = 9)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Gear unknown")).assertExists()
        status(volts = 14, gear = 0)
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Neutral")).assertExists()
    }

    @Test fun tyrePressureShowsWithOrWithoutASensorId() {
        live(rpm = 1_450)
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithText("No reading yet").performScrollTo().assertExists()
        // Both wheels empty: the bike has said it has nothing to give.
        tyre(rear = false, psi = 0)
        tyre(rear = true, psi = 0)
        rule.waitForIdle()
        rule.onNodeWithText("NOT SENT").performScrollTo().assertExists()
        // A pressure counts without a sensor id.
        tyre(rear = false, psi = 18)
        rule.waitForIdle()
        rule.onNodeWithText("Front tyre is low").performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Front tyre, 18 psi, low, 30\u00A0°C · under\u00A025")).assertExists()
        rule.onNode(hasContentDescription("Rear tyre, no reading")).assertExists()
        tyre(rear = true, psi = 33, id = byteArrayOf(1, 2, 3, 4, 5, 6))
        tyre(rear = false, psi = 30)
        rule.waitForIdle()
        rule.onNodeWithText("Both tyres fine").performScrollTo().assertExists()
        rule.onNode(hasContentDescription("Front tyre, 30 psi, 30\u00A0°C")).assertExists()
        rule.onNode(hasContentDescription("Rear tyre, 33 psi, 30\u00A0°C")).assertExists()
    }

    @Test fun nothingToCountFromIsNotOnTrack() {
        // Both were logged, but the bike hasn't sent its odometer, so there is no saying how far along they are.
        val settings = Settings(freshApp.context)
        settings.serviceLastKm = 12_000f
        settings.chainLubes = listOf(Lube(0, 12_300.0))
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit-throttle", useUnmergedTree = true).assertTextEquals("--")
        back()
        status(volts = 14)
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithTag("health").assertExists()
        rule.onAllNodesWithText("ON TRACK").assertCountEquals(0)
        rule.onAllNodesWithText("WAITING").assertCountEquals(2)
        // 12,345 km: 345 since the service, 45 since the lube.
        live(rpm = 1_450)
        rule.waitForIdle()
        rule.onAllNodesWithText("ON TRACK").assertCountEquals(2)
    }

    @Test fun aSpotFromAnotherDaySaysWhich() {
        val then = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -2); set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 49) }
        val at = then.timeInMillis
        // On the first two days of a year this is last year, which the app says too.
        val day = Clock.format(if (then.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)) "d MMM" else "d MMM yyyy", at)
        runBlocking { PitwallDb.get(freshApp.context).garage().insert(ParkingSpot(atMs = at, lat = 12.9716, lon = 77.5946, origin = RideOrigin.BIKE)) }
        rule.awaitNode(hasContentDescription("Find bike, parked $day at 7:49 AM"))
        rule.onNode(hasText(day).and(hasAnyAncestor(hasTestTag("tool-find-bike"))), useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("tool-find-bike").performScrollTo().tap()
        rule.awaitNode(hasText("Parked $day"))
        rule.onNodeWithText("LAST SEEN ${day.uppercase()}").assertExists()
        rule.onNodeWithText("Saved $day at 7:49 AM at key-off", substring = true).assertExists()
        rule.onNodeWithContentDescription("Map with the bike parked $day at 7:49 AM").assertExists()
    }
}
