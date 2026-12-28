package com.arunprakashg.pitwall.flows

import android.content.Context
import android.media.AudioManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.audio.Headset
import com.arunprakashg.pitwall.audio.HelmetVolume
import com.arunprakashg.pitwall.audio.Helmet
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The helmet's music getting louder with speed, and going back to where it was. */
@RunWith(AndroidJUnit4::class)
class HelmetVolumeFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context
    private val am get() = context.getSystemService(AudioManager::class.java)
    private val realOutputs = Helmet.outputs
    private val realPaired = Helmet.paired
    private val mine = Headset("Helmet intercom", "AA:BB:CC:00:12:34")
    private val speaker = Headset("Kitchen speaker", "AA:BB:CC:00:56:78")
    private var volume: Int
        get() = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        set(v) = am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    private val max get() = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    @Before fun aHelmetIsOn() {
        Helmet.outputs = { listOf(mine) }
        Settings(context).helmetVolume = true
        Live.switchTo(Source.Bike)
        volume = max / 2
    }

    @After fun restore() {
        HelmetVolume.stop(context)
        Thread.sleep(200)
        Helmet.outputs = realOutputs
        Helmet.paired = realPaired
    }

    /** Enough ticks to settle, from the rider's own clock so a hold can be stepped past. */
    private fun settle(kmh: Int, nowMs: Long = System.currentTimeMillis()) {
        Live.countFrame(Live.source)
        Live.speed.intValue = kmh
        repeat(max + 2) { HelmetVolume.tick(context, nowMs) }
    }

    @Test fun volumeClimbsBetweenTheTwoSpeedsAndStopsAtTheEnds() {
        val s = Settings(context)
        s.helmetVolumeMin = 20; s.helmetVolumeMax = 100; s.helmetSpeedLow = 40; s.helmetSpeedHigh = 100

        settle(0)
        val slow = volume
        assertEquals(max * 20 / 100f, slow.toFloat(), 1f)
        settle(70)
        val middle = volume
        assertEquals(max * 60 / 100f, middle.toFloat(), 1f)
        settle(140)
        assertEquals(max, volume)
        assertTrue(slow < middle)
    }

    @Test fun itMovesOneStepAtATime() {
        volume = 0
        Live.countFrame(Source.Bike)
        Live.speed.intValue = 120
        HelmetVolume.tick(context)
        assertEquals(1, volume)
    }

    @Test fun theRidersOwnChangeHoldsAndIsKeptAfterTheRide() {
        val t = System.currentTimeMillis()
        settle(120, t)
        val mine = 2
        volume = mine
        settle(120, t + 1_000)
        assertEquals("held", mine, volume)
        settle(120, t + 120_000)
        assertFalse("the hold ran out", volume == mine)

        volume = mine
        settle(120, t + 121_000)
        Live.switchTo(Source.None)
        HelmetVolume.tick(context)
        assertEquals("their volume stays", mine, volume)
    }

    @Test fun theVolumeComesBackWhenTheBikeGoes() {
        val before = volume
        settle(120)
        assertFalse(volume == before)
        Live.switchTo(Source.None)
        HelmetVolume.tick(context)
        assertEquals(before, volume)
    }

    @Test fun itHoldsStillWhileTheBikeIsQuiet() {
        settle(120)
        val loud = volume
        Live.speed.intValue = 0      // whatever is left over from the last frame
        Thread.sleep(Live.STALE_MS + 100)
        repeat(max + 2) { HelmetVolume.tick(context) }
        assertEquals("no frames, no change", loud, volume)
        settle(0)
        assertTrue("and it follows again", volume < loud)
    }

    @Test fun nothingMovesWithoutAHelmetOrWithTheDemo() {
        val before = volume
        Helmet.outputs = { emptyList() }
        settle(120)
        assertEquals(before, volume)

        Helmet.outputs = { listOf(mine) }
        Live.switchTo(Source.Demo)
        settle(120)
        assertEquals(before, volume)
    }

    @Test fun settingsShowTheRangesOnlyWithTheSwitchOn() {
        Live.switchTo(Source.None)
        Settings(context).helmetVolume = false
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("helmet-volume-range").assertDoesNotExist()

        rule.onNodeWithTag("helmet-volume-toggle").scrollTap()
        rule.waitUntil(5_000) { Settings(context).helmetVolume }
        rule.onNodeWithTag("helmet-volume-range-value").performScrollTo().assertIsDisplayed().assertTextEquals("40–80%")
        rule.onNodeWithTag("helmet-speed-range-value").performScrollTo().assertIsDisplayed().assertTextEquals("30–90 km/h")
    }

    @Test fun onlyTheHeadsetTheyRideWithFollows() {
        settle(120)
        assertEquals("the one connected on the first ride", mine, Settings(context).helmetHeadset)

        // Another speaker is left alone.
        Live.switchTo(Source.None)
        HelmetVolume.tick(context)
        Live.switchTo(Source.Bike)
        Helmet.outputs = { listOf(speaker) }
        val before = volume
        settle(0)
        settle(120)
        assertEquals(before, volume)

        // Theirs is known again when Android hides part of its address, or all of it.
        for (seen in listOf(mine.copy(address = "XX:XX:XX:XX:12:34"), mine.copy(address = ""))) {
            volume = 1
            Helmet.outputs = { listOf(speaker, seen) }
            settle(120, System.currentTimeMillis() + 600_000)
            assertTrue("follows with $seen", volume > 1)
            Live.switchTo(Source.None)
            HelmetVolume.tick(context)
            Live.switchTo(Source.Bike)
        }
    }

    @Test fun theHeadsetIsPickedFromThePairedOnes() {
        Live.switchTo(Source.None)
        Helmet.paired = { listOf(mine, speaker) }
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-calls-music").scrollTap()
        rule.onNodeWithTag("helmet-headset").assertTextContains("The first one you ride with")
        rule.onNodeWithTag("helmet-headset").scrollTap()
        rule.onNode(hasTestTag("helmet-headset-option") and hasText("Helmet intercom")).scrollTap()
        rule.waitUntil(5_000) { Settings(context).helmetHeadset == mine }
        rule.onNodeWithTag("helmet-headset").assertTextContains("Helmet intercom")
        rule.onNodeWithTag("helmet-headset-option").assertDoesNotExist()
    }
}
