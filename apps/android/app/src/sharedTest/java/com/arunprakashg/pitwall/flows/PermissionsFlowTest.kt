package com.arunprakashg.pitwall.flows

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ble.BikePresenceService
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

private const val MAC = "02:00:00:00:00:01"

/** Whatever needs a permission asks for it where it's used, and says what's lost while it's refused. */
@RunWith(AndroidJUnit4::class)
class PermissionsFlowTest {
    @get:Rule(order = 0) val permissions = grantAppPermissions()
    @get:Rule(order = 1) val freshApp = FreshApp()
    @get:Rule(order = 2) val rule = createAndroidComposeRule<MainActivity>()

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val settings get() = Settings(app)
    private val notifications get() = app.getSystemService(NotificationManager::class.java)

    private val location = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)

    private fun refuse(vararg p: String) = shadowOf(app).denyPermissions(*p)

    /** Whether Android has seen one refusal of [p] and would still show the prompt once more. */
    private fun refusedOnce(p: String, once: Boolean) = shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(p, once)

    private fun asked(): List<String>? = shadowOf(rule.activity).lastRequestedPermission?.requestedPermissions?.toList()

    /** Answers the prompt on screen, allowing only [allowed]. */
    private fun answer(vararg allowed: String) {
        rule.activityRule.scenario.onActivity { a ->
            val r = shadowOf(a).lastRequestedPermission
            shadowOf(app).grantPermissions(*allowed)
            // Android clears this as it hands the answer over; while it is set, a new request is dropped.
            ReflectionHelpers.setField(android.app.Activity::class.java, a, "mHasCurrentPermissionsRequest", false)
            a.onRequestPermissionsResult(
                r.requestCode, r.requestedPermissions,
                IntArray(r.requestedPermissions.size) { if (r.requestedPermissions[it] in allowed) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED },
            )
        }
        rule.waitForIdle()
    }

    /** The page of Android's settings that was opened, leaving out the permission prompts themselves. */
    private fun opened(): Intent? {
        rule.waitForIdle()
        return generateSequence { shadowOf(app).nextStartedActivity }.firstOrNull { it.action?.startsWith("android.settings") == true }
    }

    /** Goes to Android's settings and back, with [change] made there. */
    private fun visitAndroidSettings(change: () -> Unit) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        change()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun openSettings() { rule.tab("Settings").performClick(); rule.waitForIdle() }

    private fun pairedWithoutNearby() {
        settings.bikeAddress = MAC
        refuse(*nearby)
        BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
    }

    @Test fun ridesWithoutLocationSaySoAndAskUntilAndroidStopsAsking() {
        refuse(*location)
        openSettings()
        rule.onNodeWithTag("gps-permission").performScrollTo().assertTextContains("Location not allowed")

        // Exact location is only ever asked for together with approximate: Android 12 ignores it alone.
        rule.onNodeWithTag("gps-permission").scrollTap()
        assertEquals(location.toList(), asked())
        refusedOnce(location[0], true)
        answer()
        rule.onNodeWithTag("gps-permission").assertExists()
        assertNull("a refusal isn't answered with a settings page", opened())

        // The second refusal is Android's last prompt.
        rule.onNodeWithTag("gps-permission").scrollTap()
        refusedOnce(location[0], false)
        answer()
        assertNull(opened())

        // After it a tap would show nothing, so it opens the app's page in Android's settings.
        rule.onNodeWithTag("gps-permission").scrollTap()
        assertEquals(ACTION_APPLICATION_DETAILS_SETTINGS, opened()?.action)
        visitAndroidSettings { shadowOf(app).grantPermissions(*location) }
        rule.onNodeWithTag("gps-permission").assertDoesNotExist()
    }

    @Test fun aPromptAndroidNeverShowsOpensItsSettings() {
        refuse(*location)   // refused for good on an earlier run: this one has never asked
        openSettings()
        rule.onNodeWithTag("gps-permission").scrollTap()
        answer()            // back at once, with nothing shown
        assertEquals(ACTION_APPLICATION_DETAILS_SETTINGS, opened()?.action)
    }

    @Test fun aDoubleTapDoesntOpenTheSettingsBehindThePrompt() {
        refuse(*location)
        openSettings()
        rule.onNodeWithTag("gps-permission").scrollTap()
        rule.onNodeWithTag("gps-permission").scrollTap()
        assertNull(opened())
    }

    @Test fun approximateLocationIsNotEnough() {
        refuse(*location)
        openSettings()
        rule.onNodeWithTag("gps-permission").scrollTap()
        refusedOnce(location[0], true)
        answer(Manifest.permission.ACCESS_COARSE_LOCATION)
        rule.onNodeWithTag("gps-permission").assertTextContains("Precise location is off")
        rule.onNodeWithTag("gps-permission").scrollTap()
        answer(*location)
        rule.onNodeWithTag("gps-permission").assertDoesNotExist()
    }

    @Test fun switchingGpsOnAsksForLocation() {
        settings.gpsLogging = false
        refuse(*location)
        openSettings()
        rule.onNodeWithTag("gps-permission").assertDoesNotExist()   // nothing is lost while the rider doesn't want it
        rule.onNodeWithTag("gps-rides").performScrollTo().assertIsOff()
        rule.onNodeWithTag("gps-rides").scrollTap()
        rule.onNodeWithTag("gps-rides").assertIsOn()
        assertEquals(location.toList(), asked())
        answer(*location)
        rule.onNodeWithTag("gps-permission").assertDoesNotExist()
    }

    @Test fun backgroundLocationAsksForLocationFirstThenItself() {
        refuse(*location, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        openSettings()
        rule.onNodeWithTag("background-location").scrollTap()
        rule.onNodeWithTag("background-continue").scrollTap()
        assertEquals(location.toList(), asked())
        answer(*location)
        assertEquals(listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), asked())
        answer(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        rule.onNodeWithTag("background-location").assertTextContains("Allowed all the time")
    }

    @Test fun theGarageSaysItCantReachTheBikeAndATapAsks() {
        pairedWithoutNearby()
        rule.onNodeWithText("Waiting for the bike").assertDoesNotExist()
        rule.onNodeWithTag("ride-status").assertTextContains("Can't reach the bike")
        rule.onNodeWithTag("ride-status").scrollTap()
        assertEquals(nearby.toList(), asked())
        answer(*nearby)
        rule.onNodeWithText("Waiting for the bike").assertExists()

        // Allowed again, the pill opens the cockpit as before.
        rule.onNodeWithTag("ride-status").scrollTap()
        rule.waitUntil(5_000) { rule.onAllNodesWithTag("cockpit").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun theConnectionSettingsAskForNearbyDevices() {
        pairedWithoutNearby()
        openSettings()
        rule.onNodeWithTag("nearby-permission").scrollTap()
        assertEquals(nearby.toList(), asked())
        answer(*nearby)
        rule.onNodeWithTag("nearby-permission").assertDoesNotExist()
    }

    @Test fun pairingAsksForNearbyDevicesFirst() {
        refuse(*nearby)
        openSettings()
        rule.onNodeWithTag("pair-bike").scrollTap()
        rule.onNodeWithTag("pair-connect").scrollTap()
        assertEquals(nearby.toList(), asked())
        refusedOnce(nearby[0], true)
        answer()
        rule.onNodeWithTag("pair-error", useUnmergedTree = true).assertTextContains("Twistgrip needs Nearby devices to connect to your bike")
    }

    @Test fun comingBackFromSettingsWithoutAllowingSaysWhyPairingStopped() {
        refuse(*nearby)
        openSettings()
        rule.onNodeWithTag("pair-bike").scrollTap()
        rule.onNodeWithTag("pair-connect").scrollTap()
        refusedOnce(nearby[0], false)
        answer()   // at once and with no prompt, as Android does after two refusals
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened()?.action)
        rule.onNodeWithTag("pair-error", useUnmergedTree = true).assertDoesNotExist()
        visitAndroidSettings { }
        rule.onNodeWithTag("pair-error", useUnmergedTree = true).assertTextContains("Twistgrip needs Nearby devices to connect to your bike")
    }

    @Test fun alertsSayWhenTheyCantPopUp() {
        shadowOf(notifications).setNotificationsEnabled(false)
        refuse(Manifest.permission.POST_NOTIFICATIONS)
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts-permission").assertTextContains("Notifications are off")
        rule.onNodeWithTag("alerts-settings").performClick()
        rule.onNodeWithTag("alert-settings-permission").scrollTap()
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), asked())
        shadowOf(notifications).setNotificationsEnabled(true)
        answer(Manifest.permission.POST_NOTIFICATIONS)
        rule.onNodeWithTag("alert-settings-permission").assertDoesNotExist()
    }

    /** Android 12 has no prompt for notifications, only the switch in its settings. */
    @Config(sdk = [31])
    @Test fun androidTwelveOpensTheNotificationSettings() {
        assumeTrue(Build.VERSION.SDK_INT < 33)
        shadowOf(notifications).setNotificationsEnabled(false)
        rule.onNodeWithTag("garage-alerts").performClick()
        rule.onNodeWithTag("alerts-permission").scrollTap()
        assertEquals(ACTION_APP_NOTIFICATION_SETTINGS, opened()?.action)
        visitAndroidSettings { shadowOf(notifications).setNotificationsEnabled(true) }
        rule.onNodeWithTag("alerts-permission").assertDoesNotExist()
    }

    @Test fun findMyBikeAsksForLocation() {
        refuse(*location)
        rule.onNodeWithTag("tool-find-bike").scrollTap()
        rule.awaitNode(hasTestTag("find-permission")).scrollTap()
        assertEquals(location.toList(), asked())
        answer(*location)
        rule.onNodeWithTag("find-permission").assertDoesNotExist()
    }

    /** The bike is switched on with the phone in a pocket: a link that can't start says so instead of the ride going missing. */
    @Config(sdk = [31])
    @Test fun aBikeThatCantBeReachedRaisesANotification() {
        assumeTrue(Build.VERSION.SDK_INT < 33)   // from 13 the system's own AssociationInfo carries the call
        settings.bikeAddress = MAC
        refuse(*nearby)
        @Suppress("DEPRECATION")
        fun switchedOn() {
            Robolectric.buildService(BikePresenceService::class.java).get().onDeviceAppeared(MAC)
            rule.waitForIdle()
        }
        switchedOn()
        rule.waitUntil(5_000) { shadowOf(notifications).allNotifications.isNotEmpty() }
        assertNull("nothing started that Android would end the app for", shadowOf(app).nextStartedService)
        val n = shadowOf(notifications).allNotifications.single()
        assertEquals("Can't connect to your bike", n.extras.getString("android.title"))
        assertNotNull(n.contentIntent)

        // Allowed, the next switch-on links as usual and the notification goes.
        shadowOf(app).grantPermissions(*nearby)
        switchedOn()
        rule.waitUntil(5_000) { shadowOf(app).nextStartedService != null }
        assertTrue(shadowOf(notifications).allNotifications.isEmpty())
    }
}
