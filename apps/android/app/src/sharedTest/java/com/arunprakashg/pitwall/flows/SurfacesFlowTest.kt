package com.arunprakashg.pitwall.flows

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.rides.Recorder
import com.arunprakashg.pitwall.surfaces.RideNotification
import com.arunprakashg.pitwall.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The ride as a Live Update: it appears when the demo bike pulls away, and its buttons work. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SurfacesFlowTest {

    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val context: Context get() = freshApp.context
    private val nm get() = context.getSystemService(NotificationManager::class.java)

    private fun rideNotification(): Notification? =
        nm.activeNotifications.firstOrNull { it.id == RideNotification.RIDE_ID }?.notification

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
    private fun Notification.actionTitles() = actions.orEmpty().map { it.title.toString() }

    /** Tap a notification button. Idling lets Robolectric deliver the broadcast; a device does anyway. */
    private fun press(action: Notification.Action) {
        action.actionIntent.send()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    @Test fun demoRideRunsAsALiveUpdate() {
        rule.onNodeWithTag("demo-toggle").scrollTap()

        // The demo idles for a few seconds, pulls away, and a ride starts recording: up comes the notification.
        rule.waitUntil(30_000) { rideNotification() != null }
        val n = rideNotification()!!
        assertEquals("Demo ride", n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertTrue(n.text(), n.text().contains("km so far"))
        assertTrue("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(listOf("Mark spot", "Mute alerts"), n.actionTitles())

        // Mute: alerts stay quiet for the rest of the ride, and the button says how to undo it.
        press(n.actions[1])
        rule.waitUntil(10_000) { rideNotification()?.actionTitles()?.contains("Unmute alerts") == true }
        assertTrue(Watch.muted)

        // Mark spot: saves where the bike is now, against this ride.
        val ride = Recorder.currentRideId
        press(rideNotification()!!.actions[0])
        rule.waitUntil(10_000) { runBlocking { PitwallDb.get(context).garage().latestSpot() }?.rideId == ride }

        // Stopping the demo ends the ride: the notification goes, and mute resets.
        rule.onNodeWithTag("demo-toggle").scrollTap()
        rule.waitUntil(10_000) { rideNotification() == null }
        rule.waitUntil(10_000) { !Watch.muted }
    }
}
