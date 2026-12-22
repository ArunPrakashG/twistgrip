package com.arunprakashg.pitwall.flows

import android.app.NotificationManager
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.arunprakashg.pitwall.ble.BikeService
import com.arunprakashg.pitwall.ble.BikeSightedReceiver
import com.arunprakashg.pitwall.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** The system tells the app the paired bike was just heard advertising: it links, unless auto-connect is off. */
@RunWith(AndroidJUnit4::class)
class FastConnectFlowTest {

    @get:Rule val freshApp = FreshApp()
    private val context get() = freshApp.context

    private fun sighted() = BikeSightedReceiver().onReceive(context, Intent("com.arunprakashg.twistgrip.BIKE_SIGHTED"))

    @Test fun fasterConnectIsOffUntilTheRiderTurnsItOn() {
        assertFalse(Settings(context).fastConnect)
    }

    @Test fun aSightingStartsTheBikeService() {
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT)
        Settings(context).bikeAddress = "AA:BB:CC:DD:EE:FF"
        sighted()
        val started = shadowOf(context as android.app.Application).nextStartedService
        assertNotNull("service started", started)
        assertEquals(BikeService::class.java.name, started.component?.className)
    }

    /** The link notification Android requires stays out of the way: no sound, no status-bar icon, and the old louder channel is gone. */
    @Test fun theLinkNotificationIsSilent() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(android.app.NotificationChannel("link", "Bike link", NotificationManager.IMPORTANCE_LOW))
        Robolectric.buildService(BikeService::class.java).create()
        assertNull("old channel removed", nm.getNotificationChannel("link"))
        val ch = nm.getNotificationChannel("link_quiet")
        assertNotNull(ch)
        assertEquals(NotificationManager.IMPORTANCE_MIN, ch.importance)
        assertNull(ch.sound)
    }

    @Test fun withAutoConnectOffNothingStarts() {
        Settings(context).apply { bikeAddress = "AA:BB:CC:DD:EE:FF"; autoConnect = false }
        sighted()
        assertNull(shadowOf(context as android.app.Application).nextStartedService)
    }
}
