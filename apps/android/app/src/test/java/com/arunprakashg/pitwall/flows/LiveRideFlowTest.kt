package com.arunprakashg.pitwall.flows

import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ble.BikeLink
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.Frames
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.rides.ThisRide
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowBluetoothDevice
import java.time.Duration

/**
 * The cockpit shows the ride under way and what the bike says now: nothing from this morning's ride, and
 * nothing from before the link dropped. The real link is driven here, with the app left open all day.
 */
@RunWith(AndroidJUnit4::class)
class LiveRideFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp { ctx: Context -> Settings(ctx).joinStopMin = 0 }
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var link: BikeLink
    private val bike = ShadowBluetoothDevice.newInstance("02:00:00:00:00:01")
    private lateinit var gatt: BluetoothGatt
    private lateinit var fromBike: BluetoothGattCallback
    private val rx = BluetoothGattCharacteristic(Frames.RX, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0)

    @Before fun connect() {
        link = BikeLink(freshApp.context, onDown = { Recorder.onSourceEnded(Source.Bike) }, onKeyOff = {}, onFrame = {})
        rule.runOnUiThread { link.connect(bike) }
        dialled()
    }

    @After fun disconnect() = rule.runOnUiThread { link.close() }

    /** The link dials after a pause; what it dials last is the live connection. */
    private fun dialled() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        gatt = shadowOf(bike).bluetoothGatts.last()
        fromBike = shadowOf(gatt).gattCallback
    }

    private fun send(build: (ByteArray) -> Unit) {
        val f = ByteArray(Frame.SIZE)
        build(f)
        Frame.xorInPlace(f)
        fromBike.onCharacteristicChanged(gatt, rx, f)
        rule.waitForIdle()
    }

    private fun live(kmh: Int, odoDeciKm: Int) = send {
        FrameBuilder.live(it, kmh, odoDeciKm, fuelPct = 60, topSpeedKmh = 140, throttlePct = 10, zeroTo60DeciS = -1, avgKmpl = 30, rpm = if (kmh == 0) 1_450 else 5_000)
    }

    private fun status(gear: Int) = send { FrameBuilder.status(it, gear = gear, engineTempC = 80, batteryV = 14) }

    private fun outOfRange() {
        fromBike.onConnectionStateChange(gatt, 8, BluetoothProfile.STATE_DISCONNECTED)
        shadowOf(Looper.getMainLooper()).idle()
        rule.waitUntil(10_000) { Recorder.recording.value == null }
        rule.waitForIdle()
    }

    private fun recording() = rule.waitUntil(10_000) { Recorder.currentRideId != null }

    private fun shows(text: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun theEveningRideStartsFromNothing() {
        rule.tab("Cockpit").performClick()
        live(0, 100_000)
        status(gear = 3)
        live(60, 100_000)
        recording()
        live(95, 100_100); live(95, 100_100)   // one reading alone could be a bad frame
        live(50, 100_184)
        shows("18.4")
        rule.waitUntil(10_000) { ThisRide.topKmh() == 95 }
        shows("95")
        rule.onNode(hasContentDescription("Gear 3")).assertExists()

        // Out of range at 50 km/h: nothing on show claims to be live.
        outOfRange()
        assertEquals(Source.None, Live.source)
        rule.onNode(hasContentDescription("Speed unknown")).assertExists()
        rule.onNode(hasContentDescription("Gear unknown")).assertExists()
        rule.onNodeWithText("18.4").assertDoesNotExist()
        assertTrue("a lost link is not a parked bike", Live.lostWhileMoving())
        // A last frame still on its way from the old link brings nothing back.
        val (oldGatt, old) = gatt to fromBike
        old.onCharacteristicChanged(oldGatt, rx, ByteArray(Frame.SIZE))
        assertEquals(Source.None, Live.source)

        // The evening: connected again, not moving yet.
        dialled()
        live(0, 100_184)
        status(gear = 3)   // as it was this morning, and it still has to show
        rule.onNode(hasContentDescription("Gear 3")).assertExists()
        assertFalse(Live.lostWhileMoving())
        assertEquals(0, ThisRide.deciKm())
        assertEquals(0, ThisRide.topKmh())
        assertEquals(0L, ThisRide.seconds())
        live(40, 100_184)
        recording()
        live(42, 100_214); live(42, 100_214)
        shows("3.0")
        rule.waitUntil(10_000) { ThisRide.topKmh() == 42 }
        assertTrue("the clock is this ride's", ThisRide.seconds() < 60)
        rule.onNode(hasText("21.4")).assertDoesNotExist()
    }

    @Test fun withRideLoggingOffItCountsFromConnecting() {
        Settings(freshApp.context).rideLogging = false
        rule.tab("Cockpit").performClick()
        live(0, 100_000)
        live(70, 100_052)
        shows("5.2")
        assertEquals(70, ThisRide.topKmh())
        outOfRange()
        dialled()
        live(30, 100_060)
        live(30, 100_071)
        shows("1.1")
        assertEquals(30, ThisRide.topKmh())
    }

    @Test fun aQuietBikeIsNotLive() {
        live(60, 100_000)
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-diagnostics").scrollTap()
        shows("Live from the bike")
        assertTrue(Live.isFresh())
        rule.waitUntil(10_000) { !Live.isFresh() }
        shows("The bike has gone quiet")
        assertTrue(Live.lostWhileMoving())
        // Standing still when it went quiet is most likely the key: an engine that is off, not a lost rider.
        live(0, 100_001)
        shows("Live from the bike")
        rule.waitUntil(10_000) { !Live.isFresh() }
        assertFalse(Live.lostWhileMoving())
    }
}
