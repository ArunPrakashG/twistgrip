package com.arunprakashg.pitwall.ble

import com.arunprakashg.pitwall.data.Bikes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings

/**
 * The system binds this when the associated bike starts or stops advertising (ignition on/off).
 * This replaces the official app's 3-minute LOW_LATENCY scan loop.
 *
 * A connected bike stops advertising, so "disappeared" can arrive while we are happily streaming.
 * It must not tear down a live link; the service stops later, when the link itself drops.
 */
class BikePresenceService : CompanionDeviceService() {
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        BikeLog.i(TAG, "bike appeared")
        if (!Settings(this).autoConnect) {
            BikeLog.i(TAG, "auto-connect is off, not linking")
            return
        }
        val mac = associationInfo.deviceMacAddress?.toString()
        val app = applicationContext
        scope.launch {
            // With two bikes, the one switched on becomes the active one, unless the other is being ridden.
            if (mac != null && !Bikes.heard(app, mac)) { BikeLog.i(TAG, "another bike is linked, not switching"); return@launch }
            BikeService.bikeGone = false
            BikeService.start(app)
        }
    }

    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        val mac = associationInfo.deviceMacAddress?.toString()
        if (mac != null && !mac.equals(Settings(this).bikeAddress, ignoreCase = true)) return   // not the bike we follow
        BikeService.bikeGone = true
        if (BikeRepository.link.value == LinkState.STREAMING) {
            BikeLog.i(TAG, "bike disappeared but link is streaming, keeping it")
            return
        }
        BikeLog.i(TAG, "bike disappeared, stopping")
        BikeService.stop(this)
    }

    companion object {
        private const val TAG = "BikePresence"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}
