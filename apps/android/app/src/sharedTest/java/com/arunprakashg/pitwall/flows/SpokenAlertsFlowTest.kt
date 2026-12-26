package com.arunprakashg.pitwall.flows

import android.media.AudioManager
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.Voice
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Indicator
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Alerts read out in the headset, from the switch to the words. The phone's voice is swapped for one that writes them down. */
@RunWith(AndroidJUnit4::class)
class SpokenAlertsFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val settings get() = Settings(freshApp.context)
    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)
    private val realHelmet = Helmet.connected
    private val realSpeaker = Voice.speaker

    private val said = ArrayList<String>()
    private var speaking: (() -> Unit)? = null
    private var hasVoice = true

    @Before fun aVoiceThatWritesDown() {
        Voice.speaker = {
            object : Voice.Speaker {
                override fun open(ready: (Boolean) -> Unit) = ready(hasVoice)
                override fun say(text: String, done: () -> Unit) { said += text; speaking = done }
                override fun close() = Unit
            }
        }
        Helmet.connected = { true }
    }

    @After fun putBack() {
        Voice.release(freshApp.context)
        Voice.speaker = realSpeaker
        Helmet.connected = realHelmet
        freshApp.context.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        Watch.muted = false
    }

    /** The words are over, and whatever waited behind them starts. */
    private fun finish() = speaking!!.also { speaking = null }.invoke()

    private fun ride(speed: Int, fuel: Int = 60, indicator: Int = Indicator.OFF, faults: Int = 0, at: Long = System.currentTimeMillis()) = rule.runOnUiThread {
        FrameBuilder.live(frame, speed, 120_000, fuelPct = fuel, topSpeedKmh = 120, throttlePct = 40, zeroTo60DeciS = 48, avgKmpl = 34, rpm = 6_000)
        FrameDecoder.decode(frame, telemetry, at)
        telemetry.values[com.arunprakashg.pitwall.protocol.Field.INDICATOR] = indicator
        telemetry.values[com.arunprakashg.pitwall.protocol.Field.SENSOR_FAULTS] = faults
        telemetry.values[com.arunprakashg.pitwall.protocol.Field.SIDE_STAND_DOWN] = 0
        Watch.onFrame(Source.Bike, telemetry, at)
    }

    private fun openSpokenAlerts() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-alerts").scrollTap()
        rule.onNodeWithContentDescription("Alert settings").tap()
        rule.onNodeWithTag("open-spoken-alerts").scrollTap()
    }

    @Test fun alertsAreReadOutOnlyAsTheRiderPicked() {
        settings.speedAlertKmh = 80
        // Off to start with.
        ride(90)
        ride(60)
        assertEquals(emptyList<String>(), said)

        openSpokenAlerts()
        rule.onNodeWithTag("voice-on").scrollTap()
        rule.awaitNode(hasText("“Over 80.”"), unmerged = true)
        rule.onNodeWithTag("voice-sample").assertIsEnabled()
        rule.onNodeWithTag("voice-sample").scrollTap()
        assertEquals(listOf("Fuel is at 10 percent."), said)
        finish()
        said.clear()

        // Once each time, not on every frame.
        repeat(3) { ride(90) }
        assertEquals(listOf("Over 80."), said)

        // Fuel and a fault come while it's still talking: the fault goes first, whatever came first.
        ride(90, fuel = 9)
        ride(90, fuel = 9, faults = 1)
        assertEquals(1, said.size)
        finish()
        assertEquals("The bike reports a sensor fault.", said.last())
        finish()
        assertEquals("Fuel is at 9 percent.", said.last())
        finish()
        assertEquals(3, said.size)

        // One the rider switched off is still an alert, but says nothing.
        rule.onNodeWithTag("voice-indicator").scrollTap()
        val t0 = System.currentTimeMillis()
        ride(60, indicator = Indicator.LEFT, at = t0)
        ride(60, indicator = Indicator.LEFT, at = t0 + 60_000)
        assertEquals(3, said.size)
    }

    @Test fun itStaysQuietWithoutAHeadsetInACallAndWhenMuted() {
        settings.speedAlertKmh = 80
        settings.voiceOn = true
        fun pass() { ride(60); ride(90) }

        Helmet.connected = { false }
        pass()
        assertEquals(0, said.size)
        settings.voiceHeadsetOnly = false
        pass()
        assertEquals(1, said.size)
        finish()

        val audio = freshApp.context.getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_IN_CALL
        pass()
        assertEquals(1, said.size)
        audio.mode = AudioManager.MODE_NORMAL
        Watch.muted = true
        pass()
        assertEquals(1, said.size)
        Watch.muted = false
        pass()
        assertEquals(2, said.size)
    }

    @Test fun aPhoneWithNoOfflineVoiceSaysSo() {
        hasVoice = false
        openSpokenAlerts()
        rule.onNodeWithTag("voice-on").scrollTap()
        rule.awaitNode(hasTestTag("voice-missing"))
        rule.onNodeWithTag("voice-settings").assertIsEnabled()
        assertFalse(rule.onAllNodes(hasTestTag("voice-sample")).fetchSemanticsNodes().isNotEmpty())
    }
}
