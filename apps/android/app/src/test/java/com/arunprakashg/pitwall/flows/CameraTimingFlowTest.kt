package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.cameras.ActionCamera
import com.arunprakashg.pitwall.cameras.CameraActions
import com.arunprakashg.pitwall.cameras.CameraKind
import com.arunprakashg.pitwall.cameras.CameraNotices
import com.arunprakashg.pitwall.cameras.CameraPlan
import com.arunprakashg.pitwall.cameras.CameraRide
import com.arunprakashg.pitwall.cameras.CameraSettings
import com.arunprakashg.pitwall.cameras.CameraState
import com.arunprakashg.pitwall.cameras.CameraStatus
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * When the action camera starts and stops by itself: the waits around a ride, the cooldown, low battery, heat, and what
 * the rider is told. The camera's reports and the time are stood in for; everything after them is the app's own.
 */
@RunWith(AndroidJUnit4::class)
class CameraTimingFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val settings get() = CameraSettings(context)
    private val nm get() = context.getSystemService(NotificationManager::class.java)
    private var now = 10_000_000L

    @Before fun pair() {
        nm.cancelAll()
        CameraRide.clock = { now }
        ActionCamera.lastRecord = null
        settings.apply { address = "02:00:00:C4:4E:01"; kind = CameraKind.DJI; name = "Osmo Action 4" }
    }

    @After fun letGo() {
        rule.runOnUiThread { settings.forget(); CameraRide.onRecording(context, null) }
        ActionCamera.disconnect()
        rule.waitForIdle()
        CameraRide.clock = SystemClock::elapsedRealtime
        nm.cancelAll()
    }

    /** One report from the camera, [afterMs] after the last. */
    private fun report(recording: Boolean, afterMs: Long = 500, battery: Int = 72, hot: Boolean = false) {
        now += afterMs
        rule.runOnUiThread {
            ActionCamera.showForTest(
                CameraState.Ready(CameraStatus(recording = recording, batteryPct = battery, freeMb = 42_000, freeMinutes = 112, model = "Osmo Action 4", tooHot = hot)),
            )
        }
        rule.waitForIdle()
    }

    private fun dropOut() {
        now += 500
        rule.runOnUiThread { ActionCamera.showForTest(CameraState.Failed("The camera went out of reach.")) }
        rule.waitForIdle()
    }

    private fun ride(on: Boolean) {
        rule.runOnUiThread { CameraRide.onRecording(context, if (on) Source.Bike else null) }
        rule.waitForIdle()
    }

    /** What the camera was told since the last look: true to record, false to stop, null for nothing. */
    private fun told(): Boolean? = ActionCamera.lastRecord.also { ActionCamera.lastRecord = null }

    private fun notice(title: String): String? = nm.activeNotifications.map { it.notification }
        .firstOrNull { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == title }
        ?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()

    private fun state(s: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, s)

    private fun openCamera() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("open-camera").scrollTap()
        rule.onNodeWithTag("action-camera").assertExists()
        rule.waitForIdle()
    }

    /** A ride under way with the camera recording. */
    private fun recordingRide(battery: Int = 72) {
        report(recording = false, battery = battery)
        ride(true)
        assertEquals(true, told())
        report(recording = true, battery = battery)
    }

    @Test fun the_waits_step_round_and_are_kept() {
        openCamera()
        rule.onNodeWithTag("camera-start-after").assertTextContains("At once")
        rule.onNodeWithTag("camera-start-after").scrollTap()
        rule.onNodeWithTag("camera-start-after").assertTextContains("1 min")
        rule.onNodeWithTag("camera-start-with-ride").assertIsOn().assert(hasText("Begins 1 min after you set off"))
        assertEquals(1, settings.startAfterMin)

        repeat(3) { rule.onNodeWithTag("camera-stop-after").scrollTap() }
        rule.onNodeWithTag("camera-stop-with-ride").assertIsOn()
            .assert(hasText("Keeps going for 5 min, and carries on if you ride again"))
        assertEquals(5, settings.stopAfterMin)

        repeat(2) { rule.onNodeWithTag("camera-cooldown").scrollTap() }
        rule.onNodeWithTag("camera-cooldown").assertTextContains("2 min")
        assertEquals(2, settings.cooldownMin)
        repeat(4) { rule.onNodeWithTag("camera-cooldown").scrollTap() }   // round to off
        rule.onNodeWithTag("camera-cooldown").assertTextContains("Off")
        assertEquals(0, settings.cooldownMin)

        repeat(2) { rule.onNodeWithTag("camera-low-battery").scrollTap() }
        assertEquals(10, settings.lowBatteryPct)
        rule.onNodeWithTag("camera-restart-when-cool").assertIsOff().scrollTap()
        assertTrue(settings.restartWhenCool)
        rule.onNodeWithTag("camera-tell").assertIsOn().scrollTap()
        assertFalse(settings.tellIfStops)

        // With the switch off there is nothing to wait for, so its value goes.
        rule.onNodeWithTag("camera-start-with-ride").scrollTap()
        rule.onNodeWithTag("camera-start-after").assertDoesNotExist()

        // Still there on the way back in.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("open-camera").scrollTap()
        rule.onNodeWithTag("camera-stop-after").assertTextContains("5 min")
        rule.onNodeWithTag("camera-low-battery").assertTextContains("10%")
    }

    @Test fun a_gopro_is_not_offered_the_heat_restart() {
        settings.kind = CameraKind.GOPRO
        openCamera()
        rule.onNodeWithTag("camera-tell").assertExists()
        rule.onNodeWithTag("camera-restart-when-cool").assertDoesNotExist()
    }

    @Test fun as_it_comes_the_camera_starts_and_stops_with_the_ride() {
        recordingRide()
        ride(false)
        assertEquals(false, told())
        assertNull(CameraRide.plan.value)
    }

    @Test fun recording_begins_a_minute_into_the_ride_and_the_page_counts_down() {
        settings.startAfterMin = 1
        openCamera()
        report(recording = false)
        ride(true)
        assertNull(told())
        rule.onNodeWithTag("camera-state").assert(hasText("WAITING"))
        rule.onNodeWithTag("camera-plan").assert(hasText("1:00")).assert(hasText("The ride has just started."))

        report(recording = false, afterMs = 59_000)
        assertNull(told())
        report(recording = false, afterMs = 1_000)
        assertEquals(true, told())
        report(recording = true)
        rule.onNodeWithTag("camera-plan").assertDoesNotExist()
        rule.onNodeWithTag("camera-state").assert(hasText("RECORDING"))
    }

    @Test fun a_ride_that_ends_first_never_starts_the_camera() {
        settings.startAfterMin = 2
        report(recording = false)
        ride(true)
        report(recording = false, afterMs = 60_000)
        ride(false)
        assertNull(CameraRide.plan.value)
        report(recording = false, afterMs = 120_000)
        assertNull(told())
    }

    @Test fun start_now_does_not_wait() {
        settings.startAfterMin = 5
        openCamera()
        report(recording = false)
        ride(true)
        rule.onNodeWithTag("camera-start-now").scrollTap()
        assertEquals(true, told())
        assertNull(CameraRide.plan.value)
    }

    @Test fun the_camera_keeps_going_after_the_ride_then_stops() {
        settings.stopAfterMin = 5
        openCamera()
        recordingRide()
        ride(false)
        assertNull(told())
        assertTrue(CameraRide.busy)   // the bike's service and the camera's link stay for it
        rule.onNodeWithTag("camera-state").assert(hasText("RECORDING"))
        rule.onNodeWithTag("camera-plan").assert(hasText("5:00")).assert(hasText("STOPS IN"))
        assertEquals("Your ride is over. It carries on if you ride again.", notice("Camera stops in 5 min"))

        report(recording = true, afterMs = 60_000)
        assertEquals("Your ride is over. It carries on if you ride again.", notice("Camera stops in 4 min"))
        report(recording = true, afterMs = 239_000)
        assertNull(told())
        report(recording = true, afterMs = 1_000)
        assertEquals(false, told())
        assertNull(notice("Camera stops in 1 min"))

        report(recording = false)
        report(recording = false, afterMs = 5_000)
        assertFalse(CameraRide.busy)
        assertNull(notice("Your camera stopped recording"))   // asked to, so there's nothing to tell
    }

    @Test fun riding_again_before_then_just_carries_on() {
        settings.stopAfterMin = 5
        recordingRide()
        ride(false)
        report(recording = true, afterMs = 120_000)
        ride(true)
        assertNull(CameraRide.plan.value)
        assertNull(notice("Camera stops in 3 min"))
        report(recording = true, afterMs = 600_000)
        assertNull(told())
    }

    @Test fun stop_now_and_keep_recording_end_the_wait() {
        settings.stopAfterMin = 5
        openCamera()
        recordingRide()
        ride(false)
        rule.onNodeWithTag("camera-keep").scrollTap()
        assertNull(CameraRide.plan.value)
        report(recording = true, afterMs = 600_000)
        assertNull(told())
        assertFalse(CameraRide.busy)

        ride(true)   // already recording: left as it is
        assertNull(told())
        ride(false)
        rule.onNodeWithTag("camera-stop-now").scrollTap()
        assertEquals(false, told())
    }

    @Test fun the_notification_can_stop_it_or_let_it_run() {
        settings.stopAfterMin = 2
        fun tap(button: String) {
            val n = nm.activeNotifications.map { it.notification }.first { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == "Camera stops in 2 min" }
            n.actions.first { it.title == button }.actionIntent.send()
            rule.waitUntil(5_000) { rule.waitForIdle(); CameraRide.plan.value == null }
        }
        recordingRide()
        ride(false)
        tap("Keep recording")
        assertNull(told())
        assertNull(notice("Camera stops in 2 min"))
        ride(true)
        ride(false)
        tap("Stop now")
        assertEquals(false, told())
    }

    /** The camera says nothing while it waits, and the phone sleeps: the alarm does it. */
    @Test fun a_quiet_camera_is_still_stopped_on_time() {
        settings.stopAfterMin = 2
        recordingRide()
        ride(false)
        now += 120_000
        rule.runOnUiThread { CameraRide.onAlarm() }
        assertEquals(false, told())
    }

    @Test @Config(sdk = [31]) fun on_android_12_the_wait_after_a_ride_works_too() {
        assumeTrue(Build.VERSION.SDK_INT < 33)
        settings.stopAfterMin = 2
        recordingRide()
        ride(false)
        assertEquals("Your ride is over. It carries on if you ride again.", notice("Camera stops in 2 min"))
        now += 120_000
        context.sendBroadcast(Intent(context, CameraActions::class.java).setAction(CameraNotices.ACTION_DUE))   // what its alarm sends
        rule.waitUntil(5_000) { rule.waitForIdle(); CameraRide.plan.value == null }
        assertEquals(false, told())
    }

    @Test fun walking_off_with_the_phone_stops_it_early() {
        settings.stopAfterMin = 15
        recordingRide()
        ride(false)
        fun signal(dbm: Int) { now += 2_000; rule.runOnUiThread { CameraRide.onSignal(dbm) } }
        repeat(10) { signal(-60) }
        assertNull(told())
        repeat(20) { signal(-95) }
        assertEquals(false, told())
    }

    @Test fun the_cooldown_holds_the_next_start() {
        settings.cooldownMin = 2
        openCamera()
        recordingRide()
        ride(false)
        assertEquals(false, told())
        report(recording = false)
        report(recording = false, afterMs = 20_000)

        ride(true)
        assertNull(told())
        assertEquals(CameraPlan.Why.Cooldown, (CameraRide.plan.value as CameraPlan.Start).why)
        rule.onNodeWithTag("camera-plan").assert(hasText("It stopped less than 2 min ago.")).assert(hasText("1:40"))
        report(recording = false, afterMs = 101_000)
        assertEquals(true, told())
    }

    @Test fun low_battery_stops_it_once_and_says_so() {
        settings.lowBatteryPct = 10
        recordingRide(battery = 12)
        report(recording = true, battery = 11, afterMs = 38 * 60_000L)
        assertNull(told())
        report(recording = true, battery = 10)
        assertEquals(false, told())
        assertEquals("Osmo Action 4 is down to 10%, 38 min into the ride. 41 GB free.", notice("Your camera stopped recording"))
        report(recording = false, battery = 10)

        // The rider wants it anyway: started by hand below the level, it's left alone.
        rule.runOnUiThread { CameraRide.byRider(true) }
        assertEquals(true, told())
        report(recording = true, battery = 9)
        report(recording = true, battery = 8, afterMs = 60_000)
        assertNull(told())
    }

    @Test fun a_camera_below_the_level_does_not_start() {
        settings.lowBatteryPct = 20
        report(recording = false, battery = 15)
        ride(true)
        assertNull(told())
        assertEquals("Osmo Action 4 is at 15%, and you set it to stop at 20%.", notice("Your camera isn't recording"))
    }

    @Test fun after_overheating_it_starts_again_once_it_is_cool() {
        settings.restartWhenCool = true
        recordingRide()
        report(recording = true, hot = true, afterMs = 60_000)
        report(recording = false, hot = true)
        assertEquals("Osmo Action 4 got too hot, 1 min into the ride. It starts again once it cools down.", notice("Your camera stopped recording"))
        report(recording = false, hot = true, afterMs = 300_000)
        assertNull(CameraRide.plan.value)   // still hot

        report(recording = false)
        assertEquals(CameraPlan.Why.Heat, (CameraRide.plan.value as CameraPlan.Start).why)
        assertNull(told())
        report(recording = false, afterMs = 60_000)
        assertEquals(true, told())
    }

    @Test fun overheating_leaves_it_off_unless_asked() {
        recordingRide()
        report(recording = true, hot = true)
        report(recording = false, hot = true)
        report(recording = false, afterMs = 600_000)
        assertNull(CameraRide.plan.value)
        assertNull(told())
    }

    @Test fun a_camera_that_stops_by_itself_is_told_about() {
        recordingRide()
        report(recording = false, battery = 6, afterMs = 38 * 60_000L)
        assertEquals("Osmo Action 4, 38 min into the ride. Battery 6%, 41 GB free.", notice("Your camera stopped recording"))
    }

    @Test fun nothing_is_said_with_the_alert_off() {
        settings.tellIfStops = false
        recordingRide()
        report(recording = false)
        dropOut()
        assertEquals(0, nm.activeNotifications.count { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString().contains("camera") })
    }

    @Test fun a_camera_that_drops_out_on_a_ride_is_told_about() {
        recordingRide()
        now += 5 * 60_000L
        dropOut()
        assertEquals("Osmo Action 4, 5 min into the ride. It may still be recording.", notice("Your camera dropped out"))
    }

    @Test fun out_of_reach_before_the_stop_says_it_may_still_be_recording() {
        settings.stopAfterMin = 5
        recordingRide()
        ride(false)
        dropOut()   // one more try, to stop it straight away
        assertEquals(false, told())
        assertNull(notice("Your camera may still be recording"))
        dropOut()
        assertEquals("It went out of reach before Twistgrip could stop it. Check it when you're back at the bike.", notice("Your camera may still be recording"))
        assertFalse(CameraRide.busy)
    }

    @Test fun what_the_rider_does_wins_over_the_waits() {
        settings.startAfterMin = 1
        openCamera()
        report(recording = false)
        ride(true)
        rule.onNodeWithTag("camera-record-now").scrollTap()
        assertEquals(true, told())
        report(recording = true)
        rule.onNodeWithTag("camera-record-now").scrollTap()
        assertEquals(false, told())
        report(recording = false)
        report(recording = false, afterMs = 600_000)
        assertNull(told())   // stopped by hand: not started again on this ride
        assertNull(notice("Your camera stopped recording"))
    }

    @Test fun the_cockpit_says_what_the_camera_does_next() {
        settings.startAfterMin = 2
        settings.stopAfterMin = 5
        report(recording = false)
        rule.tab("Cockpit").performClick()
        ride(true)
        rule.onNodeWithTag("cockpit-camera").assert(state("Camera waiting to start")).assert(hasText("CAM IN"))
        report(recording = false, afterMs = 120_000)
        report(recording = true)
        rule.onNodeWithTag("cockpit-camera").assert(state("Camera recording")).assert(hasText("CAM"))
        ride(false)
        rule.onNodeWithTag("cockpit-camera").assert(state("Camera recording, about to stop")).assert(hasText("CAM STOPS"))
    }
}
