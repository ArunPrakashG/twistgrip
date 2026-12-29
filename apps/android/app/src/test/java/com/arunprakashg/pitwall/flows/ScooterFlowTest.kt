package com.arunprakashg.pitwall.flows

import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.alerts.Voice
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.data.Bikes
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.surfaces.Snapshots
import com.arunprakashg.pitwall.surfaces.rideLine
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A scooter: fuel in bars, no gear and no range, on every page that shows them, and an alert that counts bars. */
@RunWith(AndroidJUnit4::class)
class ScooterFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp(seed = { ctx ->
        runBlocking { Bikes.add(ctx, "02:00:00:31:00:09", "JUPITER_0009", "My Jupiter", Models.JUPITER.id) }
        Settings(ctx).bikeAddress = "02:00:00:31:00:09"
        runBlocking {
            // Full to full: 192.8 km on 4 litres.
            val day = 86_400_000L; val now = System.currentTimeMillis(); val bike = Settings(ctx).bikeId
            PitwallDb.get(ctx).garage().insert(FillUp(atMs = now - 9 * day, odoKm = 1_000.0, litres = 4.5, bikeId = bike))
            PitwallDb.get(ctx).garage().insert(FillUp(atMs = now - 2 * day, odoKm = 1_192.8, litres = 4.0, bikeId = bike))
        }
    })
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)
    private val t = Telemetry()

    private val said = ArrayList<String>()
    private val realSpeaker = Voice.speaker
    private val realHelmet = Helmet.connected

    @Before fun aVoiceThatWritesDown() {
        Voice.speaker = {
            object : Voice.Speaker {
                override fun open(ready: (Boolean) -> Unit) = ready(true)
                override fun say(text: String, done: () -> Unit) { said += text; done() }
                override fun close() = Unit
            }
        }
        Helmet.connected = { true }
    }

    @After fun putBack() {
        Voice.release(freshApp.context)
        Voice.speaker = realSpeaker
        Helmet.connected = realHelmet
        Live.switchTo(Source.None)
    }

    private fun frame(id: Int, vararg at: Pair<Int, Int>) = ByteArray(Frame.SIZE).also { b ->
        b[0] = 0x5A; b[1] = id.toByte(); b[19] = 0xFF.toByte()
        at.forEach { (i, v) -> b[i] = v.toByte() }
    }

    /** The scooter says it has [bars] at [at] ms, riding at 42 with 5,200 rpm and 14.1 V, in Power. */
    private fun says(bars: Int, at: Long = System.currentTimeMillis(), speed: Int = 42) = rule.runOnUiThread {
        if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
        listOf(
            frame(0x10, 2 to speed, 4 to 0x30, 5 to 0x39, 6 to bars, 8 to 1, 10 to 90, 17 to 0x14, 18 to 0x50),
            frame(0x18, 11 to 141),
        ).forEach {
            assertTrue(FrameDecoder.decode(it, t, at, Models.JUPITER))
            Live.publish(t, Source.Bike)
        }
        Watch.onFrame(Source.Bike, t, at)
    }

    private fun alerts() = runBlocking { PitwallDb.get(freshApp.context).garage().alerts().first() }.filter { it.kind == AlertKind.FUEL_LOW }
    private fun on(tag: String, text: String) = rule.onNode(hasText(text, substring = true).and(hasAnyAncestor(hasTestTag(tag)).or(hasTestTag(tag))), useUnmergedTree = true)

    @Test fun theCockpitShowsWhatAScooterSends() {
        says(4)
        rule.tab("Cockpit").performClick()
        rule.onNodeWithTag("cockpit-scooter").assertExists()
        rule.onNodeWithTag("scooter-fuel").assertContentDescriptionEquals("Fuel, 4 of 6 bars")
        on("scooter-revs", "5,200").assertExists()
        on("scooter-mode", "Power").assertExists()
        on("scooter-battery", "14.1").assertExists()
        rule.onNodeWithTag("eco-bar").assertDoesNotExist()
        rule.onNodeWithText("GEAR").assertDoesNotExist()
        rule.onNodeWithText("RANGE").assertDoesNotExist()

        // What it does not send is never made up, and what it has not sent yet is a dash.
        rule.runOnUiThread { Live.switchTo(Source.None) }
        rule.onNodeWithTag("scooter-fuel").assertContentDescriptionEquals("Fuel unknown")
    }

    @Test fun theFuelPageCountsBarsAndTakesTheMileageFromThePump() {
        says(4)
        rule.onNodeWithTag("garage-tank").scrollTap()
        rule.onNodeWithTag("fuel-bars").assertContentDescriptionEquals("Fuel, 4 of 6 bars")
        on("pump-mileage", "48.2").assertExists()
        rule.onNodeWithTag("bars-coarse").performScrollTo().assertExists()
        rule.onAllNodes(hasText("TANK", substring = true)).assertCountEquals(0)

        // Switched off, the last reading stays and says so.
        rule.runOnUiThread { Live.switchTo(Source.None) }
        rule.onNodeWithTag("fuel-bars").assertContentDescriptionEquals("Fuel, 4 of 6 bars, last read at key-off")
    }

    @Test fun lowFuelIsPickedInBarsAndTellsOnce() {
        settings.voiceOn = true
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-alerts").scrollTap()
        rule.onNodeWithContentDescription("Alert settings").tap()
        rule.onNodeWithTag("open-low-fuel").scrollTap()
        on("low-fuel-preview", "Fuel: 1 bar left").assertExists()
        rule.onNodeWithTag("low-fuel-2").tap()
        on("low-fuel-preview", "Fuel: 2 bars left").assertExists()
        assertEquals(2, settings.lowFuelBars)

        // Fuel moves in the tank: a moment at two bars says nothing, ten seconds of it does, and only once.
        val t0 = System.currentTimeMillis()
        says(3, t0); says(2, t0 + 1_000); says(2, t0 + 9_000); says(3, t0 + 10_000); says(2, t0 + 12_000)
        assertEquals(emptyList<String>(), said)
        says(2, t0 + 23_000); says(2, t0 + 60_000); says(1, t0 + 90_000)
        rule.waitUntil(5_000) { alerts().size == 1 }
        assertEquals("Fuel: 2 bars left", alerts().single().title)
        assertEquals(listOf("Fuel has 2 bars left."), said)

        rule.onNodeWithTag("low-fuel-0").tap()
        rule.onNodeWithTag("low-fuel-preview").assertDoesNotExist()
        assertFalse(settings.alertFuel)
    }

    @Test fun theNotificationAndWidgetsSayBars() {
        says(4)
        val s = runBlocking { Snapshots.read(freshApp.context) }
        assertEquals("4 of 6", s.fuelShort)
        assertNull(s.fuelPct)
        assertNull(s.rangeKm)
        assertTrue(rideLine(s).endsWith("fuel 4 of 6 bars"))
    }

    @Test fun bikeHealthLeavesOutWhatAScooterNeverSends() {
        says(4)
        rule.onNodeWithTag("chip-engine").assertDoesNotExist()
        rule.onNodeWithTag("chip-battery").scrollTap()
        rule.onNodeWithTag("health-overview").assertExists()
        rule.onNode(hasText("OF 2 NORMAL", substring = true), useUnmergedTree = true).assertExists()
        rule.onNode(hasText("14.1 V"), useUnmergedTree = true).assertExists()
        listOf("chain", "Chain", "whole volts only", "Engine temperature", "Sensors & lamps", "ENGINE LIGHT").forEach {
            rule.onAllNodes(hasText(it, substring = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    /** Large text on a narrow phone: the cockpit, the Fuel page and the low fuel page keep every word. */
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi")
    fun everyPageFitsANarrowPhoneWithLargeText() {
        RuntimeEnvironment.setFontScale(1.5f)
        rule.activityRule.scenario.recreate()
        says(4)
        rule.onNodeWithTag("garage-tank").scrollTap()
        rule.assertTextFits("fuel-bars", 2)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.tab("Cockpit").performClick()
        rule.assertTextFits("cockpit-scooter", 10)
    }
}
