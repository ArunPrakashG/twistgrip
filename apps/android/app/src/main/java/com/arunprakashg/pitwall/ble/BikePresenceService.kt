package com.arunprakashg.pitwall.ble

import com.arunprakashg.pitwall.data.Bikes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import android.app.NotificationManager
import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.arunprakashg.pitwall.R
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.surfaces.DeepLink

/**
 * The system binds this when the associated bike starts or stops advertising (ignition on/off).
 * This replaces the official app's 3-minute LOW_LATENCY scan loop.
 *
 * A connected bike stops advertising, so "disappeared" can arrive while we are happily streaming.
 * It must not tear down a live link; the service stops later, when the link itself drops.
 */
class BikePresenceService : CompanionDeviceService() {
    @RequiresApi(33)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) = appeared(associationInfo.deviceMacAddress?.toString())

    @RequiresApi(33)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) = disappeared(associationInfo.deviceMacAddress?.toString())

    /** Android 12 calls these with the address; 13 and later call the AssociationInfo ones above. */
    @Deprecated("Android 12 path")
    override fun onDeviceAppeared(address: String) { if (Build.VERSION.SDK_INT < 33) appeared(address) }

    @Deprecated("Android 12 path")
    override fun onDeviceDisappeared(address: String) { if (Build.VERSION.SDK_INT < 33) disappeared(address) }

    private fun appeared(mac: String?) {
        BikeLog.i(TAG, "bike appeared")
        if (!Settings(this).autoConnect) {
            BikeLog.i(TAG, "auto-connect is off, not linking")
            return
        }
        val app = applicationContext
        scope.launch {
            // With two bikes, the one switched on becomes the active one, unless the other is being ridden.
            if (mac != null && !Bikes.heard(app, mac)) { BikeLog.i(TAG, "another bike is linked, not switching"); return@launch }
            BikeService.bikeGone = false
            val nm = app.getSystemService(NotificationManager::class.java)
            if (BikeService.start(app)) nm.cancel(BLOCKED_ID) else tellBlocked(app, nm)
        }
    }

    /** The bike is on and the app isn't allowed to connect: say so, or the ride just goes missing. Opens the Garage, which asks. */
    private fun tellBlocked(app: Context, nm: NotificationManager) {
        Watch.start(app)   // makes the channel
        nm.notify(
            BLOCKED_ID,
            NotificationCompat.Builder(app, Watch.CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_pitwall)
                .setContentTitle("Can't connect to your bike")
                .setContentText("Tap to allow Nearby devices")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(DeepLink.pending(app, DeepLink.GARAGE))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build(),
        )
    }

    private fun disappeared(mac: String?) {
        if (mac != null && !mac.equals(Settings(this).bikeAddress, ignoreCase = true)) return   // not the bike we follow
        BikeService.bikeGone = true
        if (BikeRepository.link.value == LinkState.STREAMING) {
            BikeLog.i(TAG, "bike disappeared but link is streaming, keeping it")
            return
        }
        if (Watch.keyReminderPending(System.currentTimeMillis())) {   // BikeService stops itself once that is settled
            BikeLog.i(TAG, "bike disappeared, waiting for the key reminder")
            return
        }
        BikeLog.i(TAG, "bike disappeared, stopping")
        BikeService.stop(this)
    }

    companion object {
        private const val TAG = "BikePresence"
        private const val BLOCKED_ID = 4
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
