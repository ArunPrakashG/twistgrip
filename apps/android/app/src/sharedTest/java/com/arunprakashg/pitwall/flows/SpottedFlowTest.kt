package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.FuelJump
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What Pitwall works out by itself: the engine-temperature offset, a fill-up from the gauge, and walking off with the key on. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SpottedFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)
    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)
    /** Where the fuel tests start: half an hour ago, so a fill-up they log is one from today. */
    private val T0 = System.currentTimeMillis() - 30 * 60_000L

    /** One frame from the real bike, as the link thread hands it to the screens and the rules. */
    private fun bike(now: Long = System.currentTimeMillis(), build: (ByteArray) -> Unit) = rule.runOnUiThread {
        build(frame)
        if (FrameDecoder.decode(frame, telemetry, now) && telemetry.changed != 0L) {
            if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
            Live.publish(telemetry, Source.Bike)
        }
        Watch.onFrame(Source.Bike, telemetry, now)
    }

    private fun parked(fuelPct: Int, now: Long = System.currentTimeMillis(), speedKmh: Int = 0) = bike(now) {
        FrameBuilder.live(it, speedKmh, 120_000, fuelPct = fuelPct, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = if (speedKmh > 0) 4_000 else 0)
    }

    /** The gauge reading [fuelPct] once a second for [ms], from [fromMs]; returns the time after. */
    private fun hold(fuelPct: Int, fromMs: Long, ms: Long, speedKmh: Int = 0): Long {
        var at = fromMs
        while (at <= fromMs + ms) { parked(fuelPct, at, speedKmh); at += 1_000 }
        return at
    }

    private fun stand(down: Boolean) = bike { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 12, sideStandDown = down) }

    private fun texts(text: String, substring: Boolean = false) = rule.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes()

    @Test fun coldStartCheckConfirmsTheEngineTemperatureOffset() {
        // Key on, engine off: the cluster sends 0x41, which is 40 °C at +25 or 25 °C at +40.
        bike { FrameBuilder.status(it, gear = 0, engineTempC = 40, batteryV = 12) }
        parked(fuelPct = 60)

        // The raw value and the two offsets are on Diagnostics; Health keeps the band and the check.
        openDiagnostics()
        rule.onNodeWithTag("temp-offset-note").performScrollTo()
        rule.onNodeWithText("A band, not a number: the cluster sends raw 0x41 and its offset is unconfirmed (40 or 25 °C).").assertExists()
        rule.onNodeWithText("OFFSET UNSURE").assertExists()
        rule.onNodeWithContentDescription("Back").performScrollTo().performClick()

        rule.tab("Garage").performClick()
        rule.onNodeWithTag("chip-engine").performScrollTo().performClick()
        rule.onNodeWithTag("temp-offset-note").assertDoesNotExist()
        rule.onNodeWithText("Help confirm it").assertExists()
        rule.onNodeWithTag("temp-confirm").performScrollTo().performClick()
        rule.onNodeWithTag("cold-start-check").performScrollTo()
        rule.onNodeWithText("The cluster sends 0x41.").assertExists()

        // 33 °C air fits neither reading within 6 °C: the engine may still be warm.
        rule.onNodeWithTag("temp-air-raise").performScrollTo()
        repeat(8) { rule.onNodeWithTag("temp-air-raise").performClick() }
        rule.onNodeWithText("33 °C").assertExists()
        rule.onNodeWithText("Check").performScrollTo().performClick()
        rule.onNodeWithTag("temp-check-miss").performScrollTo().assertExists()
        assertNull(settings.engineTempOffset)

        // 25 °C air fits +40.
        repeat(8) { rule.onNodeWithTag("temp-air-lower").performClick() }
        rule.onNodeWithText("Check").performScrollTo().performClick()
        rule.onNodeWithTag("cold-start-check").assertDoesNotExist()
        assertEquals(40, settings.engineTempOffset)
        assertEquals(25, Live.engineTempC.intValue)
        rule.onNodeWithContentDescription("Engine temperature cold").assertExists()
        rule.onNodeWithText("Check again").assertExists()

        // Diagnostics now says how it was settled.
        rule.onNodeWithContentDescription("Back").performScrollTo().performClick()
        openDiagnostics()
        val day = SimpleDateFormat("d MMM", Locale.UK).format(Date())
        rule.onNodeWithText("The cluster sends °C + 40. Confirmed by a cold start on $day: raw 0x41 with 25 °C air.").performScrollTo().assertExists()
        rule.onNodeWithText("CONFIRMED").assertExists()
        rule.onNodeWithText("OFFSET UNSURE").assertDoesNotExist()
    }

    private fun openDiagnostics() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-diagnostics").performScrollTo().performClick()
        rule.onNodeWithTag("diagnostics").assertExists()
    }

    private fun fillUps() = runBlocking { PitwallDb.get(freshApp.context).garage().fillUps().first() }

    @Test fun fuelJumpOnTheStandIsLoggedAsAFillUpByItself() {
        FuelJump.reset()
        // This rider usually buys XP95, at the price they set for it.
        Settings(freshApp.context).apply { usualFuel = "XP95"; setFuelPrice("XP95", 132.5) }
        // Parked on the side stand at 20%, then the gauge jumps to 80% at the pump.
        stand(down = true)
        var at = hold(20, T0, 25_000)
        assertTrue(fillUps().isEmpty())
        at = hold(80, at + 60_000, 25_000)
        rule.waitUntil(5_000) { fillUps().isNotEmpty() }
        val fill = fillUps().single()
        assertEquals(6.5, fill.litres, 0.0)   // 60% of 11 L, to the half litre
        assertTrue(fill.auto)
        // Logged as the usual fuel at its price, with the gauge before and after.
        assertEquals("XP95", fill.fuel)
        assertEquals(132.5, fill.pricePerLitre!!, 0.0)
        assertEquals(20, fill.fromPct)
        assertEquals(80, fill.toPct)

        // The Fuel screen says it was logged for the rider, and counts what it cost.
        rule.onNodeWithTag("garage-tank").performScrollTo().performClick()
        rule.onNodeWithTag("fuel-jump").performScrollTo()
        rule.onNodeWithText("Fill-up logged for you").assertExists()
        rule.onNodeWithTag("fuel-spend").performScrollTo()

        // Standing the bike up reads differently, but that's no second fill-up, nor is waiting at the pump.
        stand(down = false)
        hold(74, at, 120_000)
        assertEquals(1, fillUps().size)
    }

    @Test fun gaugeReadingsThatDoNotHoldLogNothing() {
        FuelJump.reset()
        stand(down = false)
        var at = hold(40, T0, 25_000)
        // Key-on while the gauge settles: low, then high, a few seconds each, back to the real level.
        for (pct in listOf(10, 25, 58, 60)) at = hold(pct, at, 3_000)
        at = hold(40, at, 25_000)
        // The stand goes down and up again.
        stand(down = true); at = hold(48, at, 8_000)
        stand(down = false); at = hold(40, at, 25_000)
        // A reading that rises and falls back.
        at = hold(57, at, 12_000)
        at = hold(40, at, 25_000)
        // After the key-off event the module streams on; whatever it reads then is not a level.
        FuelJump.onKeyOff()
        at = hold(5, at, 60_000)
        FuelJump.onKeyOn()
        hold(40, at, 25_000)
        Thread.sleep(500)
        assertTrue(fillUps().isEmpty())
    }

    @Test fun ridingOffStraightFromThePumpIsLoggedOnce() {
        FuelJump.reset()
        stand(down = false)
        var at = hold(30, T0, 25_000)
        // Filled with the key off, then rode off as soon as it was on: the new level only holds on the move.
        at = hold(62, at + 120_000, 40_000, speedKmh = 40)
        rule.waitUntil(5_000) { fillUps().isNotEmpty() }
        assertEquals(3.5, fillUps().single().litres, 0.0)
        // The gauge drops as it burns and the next stop is long; still one fill-up.
        at = hold(57, at, 40_000, speedKmh = 40)
        hold(57, at, 90_000)
        Thread.sleep(500)
        assertEquals(1, fillUps().size)
    }

    @Test fun anAutoLoggedFillUpCanBeRemoved() {
        FuelJump.reset()
        stand(down = false)
        val at = hold(30, T0, 25_000)
        hold(55, at + 60_000, 25_000)
        rule.waitUntil(5_000) { fillUps().isNotEmpty() }
        rule.onNodeWithTag("garage-tank").performScrollTo().performClick()
        rule.onNodeWithTag("fuel-jump-dismiss").performScrollTo().performClick()
        rule.waitUntil(5_000) { fillUps().isEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("fuel-jump")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("fuel-jump").assertDoesNotExist()
    }

    @Test fun theSelfStartVoltageDipDoesNotRaiseABatteryAlert() {
        val t0 = System.currentTimeMillis()
        val battery = { runBlocking { PitwallDb.get(freshApp.context).garage().alerts().first().count { it.kind == AlertKind.BATTERY_LOW } } }
        bike(t0) { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 9, sideStandDown = false) }
        bike(t0 + 2_000) { FrameBuilder.live(it, 0, 120_000, fuelPct = 60, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0) }
        // The engine catches and the voltage comes back: nothing to say.
        bike(t0 + 4_000) { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 13, sideStandDown = false) }
        bike(t0 + 5_000) { FrameBuilder.live(it, 0, 120_000, fuelPct = 60, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 1_400) }
        Thread.sleep(500)
        assertEquals(0, battery())

        // A battery that stays low with the engine off is still caught, after the hold.
        bike(t0 + 60_000) { FrameBuilder.status(it, gear = 0, engineTempC = 30, batteryV = 9, sideStandDown = false) }
        bike(t0 + 61_000) { FrameBuilder.live(it, 0, 120_000, fuelPct = 60, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0) }
        bike(t0 + 80_000) { FrameBuilder.live(it, 0, 120_000, fuelPct = 60, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = 0) }
        rule.waitUntil(5_000) { battery() == 1 }
    }

    @Test fun walkingOffWithTheKeyOnRaisesAnAlertThatSaysWhenYouCameBack() {
        val dao = PitwallDb.get(freshApp.context).garage()
        fun walkAways() = runBlocking { dao.alerts().first() }.filter { it.kind == AlertKind.WALKED_AWAY }

        // Key-off: the cluster went quiet well before the link dropped. No alert.
        val t0 = System.currentTimeMillis() - 60_000
        parked(fuelPct = 60, now = t0)
        Watch.onLinkLost(t0 + 10_000)
        Thread.sleep(300)
        assertTrue(walkAways().isEmpty())

        // Streaming, stopped, and then the link times out: the rider walked off with the key on.
        val t1 = System.currentTimeMillis()
        parked(fuelPct = 61, now = t1)
        Watch.onLinkLost(t1 + 1_000)
        rule.waitUntil(5_000) { Watch.walkedAlertId != 0L }
        assertEquals("The link dropped with the cluster still on. Check the key.", walkAways().single().detail)

        // Frames again four minutes later: the rider is back.
        parked(fuelPct = 61, now = t1 + 1_000 + 4 * 60_000)
        rule.waitUntil(5_000) { walkAways().single().detail == "You were back in 4 min" }

        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts").assertExists()
        rule.waitUntil(10_000) { texts("Walked away, ignition on").isNotEmpty() }
        rule.waitUntil(5_000) { texts("You were back in 4 min", substring = true).isNotEmpty() }
        // Its rule sits behind the gear.
        rule.onNodeWithTag("alerts-settings").performClick()
        rule.onNodeWithText("The bike's signal fades or drops with the key on").performScrollTo().assertExists()
    }

    /** The phone's readings of the bike's signal, every 2 s from [fromMs], with a frame before each while [streaming]; returns the time after. */
    private fun walk(fromMs: Long, vararg dbm: Int, streaming: Boolean = true, rpm: Int = 0): Long {
        var at = fromMs
        for (d in dbm) {
            if (streaming) bike(at) { FrameBuilder.live(it, 0, 120_000, fuelPct = 60, topSpeedKmh = 0, throttlePct = 0, zeroTo60DeciS = -1, avgKmpl = 34, rpm = rpm) }
            rule.runOnUiThread { Watch.onSignal(d, at) }
            at += 2_000
        }
        return at
    }

    private val notes get() = freshApp.context.getSystemService(NotificationManager::class.java).activeNotifications
        .map { it.notification.extras.getString(Notification.EXTRA_TITLE) }

    @Test fun theFadingSignalSaysTheIgnitionIsOnBeforeTheLinkDrops() {
        val dao = PitwallDb.get(freshApp.context).garage()
        fun walkAways() = runBlocking { dao.alerts().first() }.filter { it.kind == AlertKind.WALKED_AWAY }

        // Beside the bike a body in the way costs 10 dB or more, and one bad reading means nothing.
        var at = walk(System.currentTimeMillis(), -62, -60, -63, -75, -74, -95, -73, -70, -61)
        Thread.sleep(300)
        assertTrue(walkAways().isEmpty())

        // Warming up while the rider opens the gate: far, but the engine is running.
        at = walk(at, -84, -86, -88, -87, -88, -60, -61, -62, rpm = 1_400)
        Thread.sleep(300)
        assertTrue(walkAways().isEmpty())

        // Walking off with the key on: said once, while the link is still up.
        at = walk(at, -70, -78, -84, -86, -88, -87, -90, -91)
        rule.waitUntil(5_000) { Watch.walkedAlertId != 0L }
        assertEquals("The bike's signal is fading and the ignition is still on. Check the key.", walkAways().single().detail)
        assertEquals(1, notes.count { it == "Walked away, ignition on" })
        // The link dropping and coming back while still far off isn't another walk-away, nor the rider's return.
        rule.runOnUiThread { Watch.onLinkLost(at) }
        at = walk(at + 60_000, -90, -91, -89, -90)
        Thread.sleep(300)
        assertEquals("The bike's signal is fading and the ignition is still on. Check the key.", walkAways().single().detail)

        // Back beside it.
        walk(at + 120_000, -75, -66, -64, -63)
        rule.waitUntil(5_000) { walkAways().single().detail.startsWith("You were back in ") }
    }

    @Test fun aLinkThatTakesLongToDieStillCountsWhenTheSignalWasFading() {
        val dao = PitwallDb.get(freshApp.context).garage()
        fun walkAways() = runBlocking { dao.alerts().first() }.filter { it.kind == AlertKind.WALKED_AWAY }

        // The bike lost its power beside the rider: the signal never fell.
        var at = walk(System.currentTimeMillis() - 600_000, -60, -61, -60, -62)
        rule.runOnUiThread { Watch.onLinkLost(at + 6_000) }
        Thread.sleep(300)
        assertTrue(walkAways().isEmpty())

        // Round a corner: a few falling readings, then nothing until the link times out.
        at = walk(at + 60_000, -60, -61, -60, -72, -76, -78)
        rule.runOnUiThread { Watch.onLinkLost(at + 18_000) }
        rule.waitUntil(5_000) { walkAways().size == 1 }
        assertEquals("The link dropped with the cluster still on. Check the key.", walkAways().single().detail)
    }

    @Test fun theKeyReminderComesOnceForEachStopWhenItIsOn() {
        val dao = PitwallDb.get(freshApp.context).garage()
        val leaving = intArrayOf(-61, -60, -62, -75, -84, -86, -88, -89, -90)
        fun reminders() = notes.count { it == "Got your key?" }

        // Off until asked for. The cluster streams on for a while after key-off, which must not read as "ignition on".
        var at = walk(System.currentTimeMillis() - 3_600_000, -60, -61, -60)
        rule.runOnUiThread { Watch.onKeyOff(at) }
        at = walk(at, *leaving)
        rule.runOnUiThread { Watch.onLinkLost(at + 1_000) }
        Thread.sleep(300)
        assertEquals(0, reminders())
        assertTrue(runBlocking { dao.alerts().first() }.isEmpty())

        // Switch it on behind the gear.
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts-settings").performClick()
        rule.onNodeWithText("Key reminder").performScrollTo().performClick()
        assertTrue(settings.alertKeyReminder)

        // The next stop: quiet after key-off, and the reminder comes on the way out, once.
        fun ride(from: Long): Long { rule.runOnUiThread { Watch.onKeyOn() }; parked(60, from, speedKmh = 40); return walk(from + 60_000, -60, -61, -60) }
        at = ride(at + 60_000)
        rule.runOnUiThread { Watch.onKeyOff(at) }
        assertTrue(Watch.keyReminderPending(at))
        at = walk(at, *leaving, -91, -92, streaming = false)
        assertEquals(1, reminders())
        assertTrue(!Watch.keyReminderPending(at))
        // It says nothing about the bike, so the alert history stays clean.
        Thread.sleep(300)
        assertTrue(runBlocking { dao.alerts().first() }.isEmpty())

        // Staying beside the bike until its Bluetooth goes to sleep: nothing to say.
        freshApp.context.getSystemService(NotificationManager::class.java).cancelAll()
        at = ride(at + 60_000)
        rule.runOnUiThread { Watch.onKeyOff(at) }
        at = walk(at, -60, -62, -64, -61, streaming = false)
        rule.runOnUiThread { Watch.onLinkLost(at) }
        assertEquals(0, reminders())
        assertTrue(!Watch.keyReminderPending(at + Watch.KEY_WATCH_MS))
    }
}
