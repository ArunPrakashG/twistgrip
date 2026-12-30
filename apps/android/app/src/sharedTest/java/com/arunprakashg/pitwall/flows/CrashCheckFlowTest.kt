package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.alerts.CrashAnswer
import com.arunprakashg.pitwall.alerts.CrashCheck
import com.arunprakashg.pitwall.alerts.CrashChecks
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Frame
import com.arunprakashg.pitwall.protocol.FrameBuilder
import com.arunprakashg.pitwall.protocol.FrameDecoder
import com.arunprakashg.pitwall.protocol.Models
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Did you come off?": asked after a hard knock and a sudden stop, answered on screen, from the notification or by riding
 * on, and kept with the ride. The bike is played through the real decoder; the knock is handed over as the sensor would,
 * because no test phone can be thrown off a bike.
 */
@RunWith(AndroidJUnit4::class)
class CrashCheckFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val telemetry = Telemetry()
    private val frame = ByteArray(Frame.SIZE)
    /** The bike's clock, and its odometer in metres. */
    @Volatile private var now = System.currentTimeMillis() - 40 * 60_000L
    private var metres = 12_000_000.0

    @After fun restore() { Recorder.clock = System::currentTimeMillis }

    /** One frame, as the link hands it to the recorder and the rules. */
    private fun send(build: (ByteArray) -> Unit) {
        build(frame)
        if (FrameDecoder.decode(frame, telemetry, now) && telemetry.changed != 0L) {
            if (Live.source != Source.Bike) Live.switchTo(Source.Bike)
            Live.publish(telemetry, Source.Bike)
        }
        Recorder.onFrame(Source.Bike, frame, telemetry, now)
        Watch.onFrame(Source.Bike, telemetry, now)
        CrashCheck.onFrame(Source.Bike, telemetry, now)
    }

    /** The bike at [kmh] for [seconds], two readings a second. */
    private fun bike(kmh: Int, seconds: Int, gear: Int = 3) = repeat(seconds * 2) {
        rule.runOnUiThread {
            metres += kmh / 3.6 / 2
            send { FrameBuilder.status(it, gear = gear, engineTempC = 80, batteryV = 14, sideStandDown = false) }
            send {
                FrameBuilder.live(
                    it, kmh, (metres / 100).toInt(), fuelPct = 60, topSpeedKmh = 60, throttlePct = 10, zeroTo60DeciS = -1, avgKmpl = 34, rpm = if (kmh > 0) 4_000 else 0,
                )
            }
            now += 500
        }
    }

    /** Sets off and waits for the ride to record, so the check is feeling for knocks. */
    private fun setOff(seconds: Int) {
        Recorder.clock = { now }
        bike(46, 5)
        rule.waitUntil(5_000) { Recorder.recording.value == Source.Bike && CrashCheck.armed == Settings(freshApp.context).crashCheck }
        bike(46, seconds - 5)
    }

    private fun knock() = rule.runOnUiThread { CrashCheck.onKnock(now - 100) }

    private fun park() {
        Recorder.onSourceEnded(Source.Bike)
        rule.waitUntil(5_000) { Recorder.recording.value == null && Recorder.currentRideId == null }
    }

    private val alerts get() = runBlocking { PitwallDb.get(freshApp.context).garage().alerts().first() }.filter { it.kind == AlertKind.CRASH }
    private val rides get() = runBlocking { PitwallDb.get(freshApp.context).rides().allFinished() }
    private val notices get() = freshApp.context.getSystemService(NotificationManager::class.java).activeNotifications
        .map { it.notification }.filter { it.extras.getString(Notification.EXTRA_TITLE) == "Did you come off?" }

    private fun shown(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(tag: String) = rule.waitUntil("nothing tagged $tag", 5_000) { shown(tag) }

    private fun openExperimental() {
        rule.tab("Settings").performClick()
        rule.onNodeWithTag("open-experimental").scrollTap()
        waitFor("experimental")
    }

    private fun turnOn() {
        openExperimental()
        rule.onNodeWithTag("labs-crash").assertIsOff().scrollTap().assertIsOn()
        assertTrue(Settings(freshApp.context).crashCheck)
        rule.onNodeWithTag("crash-limits").assert(hasAnyDescendant(hasText("It doesn’t call or message anyone.", substring = true)))
    }

    private fun openAlerts() {
        rule.tab("Garage").performClick()
        rule.onNodeWithTag("garage-alerts").performClick()
        waitFor("alert-crash")
    }

    @Test fun cameOffIsLoggedWithTheRideAndCanBeChangedOrRemoved() {
        turnOn()
        setOff(90)
        knock()
        bike(0, 8)

        // Asked over the page that was open, with the bike's own figures from before the knock.
        waitFor("crash-question")
        rule.onNodeWithText("46\u00a0km/h", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("crash-moved").assert(hasText("Not moved"))
        assertEquals("Hard knock, not answered", alerts.single().title)
        assertTrue("it asks on screen or in a notification, not both", notices.isEmpty())

        rule.onNodeWithTag("crash-came-off").tap()
        waitFor("crash-note")
        rule.onNodeWithTag("crash-note-field").performTextInput("Gravel on a left turn")
        rule.onNodeWithTag("crash-note-save").scrollTap()
        // Back on the page it was asked over.
        waitFor("experimental")
        rule.waitUntil(5_000) { alerts.single().title == "You came off" }
        rule.onNodeWithContentDescription("Back").tap()

        park()
        openAlerts()
        rule.onNodeWithTag("alert-crash").assert(hasText("You came off")).assert(hasText("RIDE ›")).assert(hasText("from 46", substring = true)).scrollTap()

        // The ride's page has the record: the trace, the note and the figures.
        waitFor("ride-crash")
        rule.waitUntil(5_000) { shown("ride-crash-trace") }
        rule.onNodeWithTag("ride-crash-note").assert(hasText("“Gravel on a left turn”"))
        val tiles = hasAnyDescendant(hasText("3")) // third gear
        rule.onNodeWithTag("ride-crash").assert(tiles)
        assertFalse("no route, so no place to show", shown("ride-crash-map"))

        rule.onNodeWithTag("ride-crash-edit").scrollTap()
        waitFor("crash-note")
        rule.onNodeWithTag("crash-note-field").performTextReplacement("Gravel. Scratched the crash guard.")
        rule.onNodeWithTag("crash-note-save").scrollTap()
        waitFor("ride-crash")
        rule.onNodeWithTag("ride-crash-note").assert(hasText("“Gravel. Scratched the crash guard.”"))

        // A false alarm after all: one quiet row, which opens the question again.
        rule.onNodeWithTag("ride-crash-false").scrollTap()
        waitFor("ride-knock")
        assertFalse(shown("ride-crash"))
        rule.waitUntil(5_000) { alerts.single().title == "Hard knock, false alarm" }
        rule.onNodeWithTag("ride-knock").assert(hasText("Hard knock, false alarm")).scrollTap()
        waitFor("crash-question")
        rule.onNodeWithTag("crash-came-off").tap()
        waitFor("crash-note")
        rule.onNodeWithTag("crash-note-later").scrollTap()
        waitFor("ride-crash")

        rule.hold(rule.onNodeWithTag("ride-crash-remove").performScrollTo())
        rule.waitUntil(5_000) { !shown("ride-crash") && alerts.isEmpty() }
        assertTrue(CrashChecks.all.isEmpty())
        assertEquals("the ride itself stays", 1, rides.size)
    }

    @Test fun awayFromTheAppANotificationAsksAndAnswers() {
        turnOn()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        setOff(90)
        knock()
        bike(0, 8)
        rule.waitUntil(5_000) { notices.size == 1 }
        val asked = notices.single()
        assertTrue(asked.extras.getCharSequence(Notification.EXTRA_TEXT).toString().matches(Regex("A hard knock at .+, and the bike stopped\\.")))
        assertEquals(listOf("I’m fine", "Yes, I came off"), asked.actions.map { it.title.toString() })
        assertTrue("it stays until it is answered", asked.flags and Notification.FLAG_ONGOING_EVENT != 0)

        asked.actions[1].actionIntent.send()
        rule.waitUntil(5_000) { rule.waitForIdle(); CrashChecks.all.single().answer == CrashAnswer.CameOff && notices.isEmpty() }
        rule.waitUntil(5_000) { alerts.single().title == "You came off" }

        // Another, on the same ride: picked up and ridden away, which answers it.
        bike(40, 20)
        knock()
        bike(0, 8)
        rule.waitUntil(5_000) { notices.size == 1 }
        bike(30, 30)
        assertTrue(CrashChecks.all.last().moved)
        assertEquals("half a minute isn't riding on", CrashAnswer.Asked, CrashChecks.all.last().answer)
        bike(30, 35)
        rule.waitUntil(5_000) { CrashChecks.all.last().answer == CrashAnswer.FalseAlarm && notices.isEmpty() }
        assertEquals(CrashAnswer.CameOff, CrashChecks.all.first().answer)
    }

    @Test fun leftUnansweredItWaitsInAlertsAndKeepsAShortRide() {
        turnOn()
        // Under a minute: a ride too short for the logbook if nothing had happened on it.
        setOff(30)
        knock()
        bike(0, 8)
        waitFor("crash-question")
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor("experimental")
        park()
        rule.waitUntil(5_000) { rides.size == 1 }

        rule.onNodeWithContentDescription("Back").tap()
        openAlerts()
        rule.onNodeWithTag("alert-crash").assert(hasText("Hard knock, not answered")).assert(hasText("ANSWER")).scrollTap()
        waitFor("crash-question")
        rule.onNodeWithTag("crash-fine").tap()
        waitFor("alert-crash")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Hard knock, false alarm")).fetchSemanticsNodes().isNotEmpty() }

        // Deleting the ride takes what was logged on it along.
        rule.onNodeWithTag("alert-crash").assert(hasText("RIDE ›")).scrollTap()
        waitFor("ride-knock")
        rule.hold(rule.onNodeWithText("Hold to delete ride").performScrollTo())
        rule.waitUntil(5_000) { rides.isEmpty() && alerts.isEmpty() && CrashChecks.all.isEmpty() }
    }

    @Test fun aClusterThatGoesDarkRightAfterTheKnockIsStillAskedAbout() {
        turnOn()
        // Still riding at the last word from the bike: nothing says it stopped, and the ride is too short to keep.
        setOff(30)
        knock()
        bike(40, 1)
        park()
        rule.waitUntil(5_000) { !CrashCheck.armed }

        setOff(30)
        knock()
        bike(0, 1)
        park()
        rule.waitUntil(15_000) { shown("crash-question") }
        assertEquals("only the knock the bike stopped after", 1, CrashChecks.all.size)
        rule.onNodeWithTag("crash-came-off").tap()
        rule.waitUntil(5_000) { alerts.singleOrNull()?.title == "You came off" }
        assertEquals("the short ride it happened on is kept", alerts.single().rideId, rides.single().id)
    }

    @Test fun nothingIsAskedWithoutAKnockAStopAndTheSwitch() {
        // Off, as it comes.
        setOff(30)
        knock()
        bike(0, 8)
        assertTrue(CrashChecks.all.isEmpty())

        assertFalse(CrashCheck.armed)

        turnOn()
        assertTrue("feeling for knocks from here on, with the ride already recording", CrashCheck.armed)
        // Pulling up hard is not a knock.
        bike(46, 20)
        bike(0, 8)
        // A pothole, and riding on.
        bike(46, 20)
        knock()
        bike(44, 10)
        // The same, stopping for a light a little later.
        knock()
        bike(30, 6)
        bike(0, 8)
        // Stopped for a moment, then away again.
        bike(46, 20)
        knock()
        bike(0, 3)
        bike(20, 10)
        // Knocked while being walked.
        bike(6, 10)
        knock()
        bike(0, 8)
        rule.waitForIdle()
        assertTrue(CrashChecks.all.isEmpty())
        assertFalse(shown("crash-question"))
        assertTrue(notices.isEmpty())
    }

    @Test fun aBikeWithoutAClusterToShowThingsOnStillGetsTheCheck() {
        rule.runOnUiThread { Settings(freshApp.context).modelId = Models.RR_310.id; BikeRepository.modelFlow.value = Models.RR_310 }
        turnOn()
        assertFalse(shown("labs-nav"))
        rule.onNodeWithContentDescription("Back").tap()
        rule.onNodeWithTag("open-experimental").performScrollTo().assert(hasText("Crash check")).assert(hasText("1 ON"))
        rule.onNodeWithTag("open-integrations").scrollTap()
        rule.onNodeWithTag("integration-experimental").performScrollTo().assert(hasText("ON"))
    }
}
