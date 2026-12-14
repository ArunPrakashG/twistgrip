package com.arunprakashg.pitwall.ble

import com.arunprakashg.pitwall.data.Bikes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.ParcelUuid
import androidx.activity.ComponentActivity
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.LinkState
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Frames

/**
 * Companion-device association. The system shows its own picker filtered to the TVS service UUID,
 * and afterwards tells [BikePresenceService] whenever the bike is in range. No OS bond is needed.
 */
object Pairing {
    private const val TAG = "Pairing"

    /**
     * Shows the system's picker. With [onAssociated], for adding a bike: the address goes to it and nothing else
     * changes until the rider finishes adding. Without, as at first run: the bike is adopted and linked straight away.
     */
    fun associate(
        activity: ComponentActivity,
        onAssociated: ((address: String, pairedAs: String?) -> Unit)? = null,
        onResult: (ok: Boolean, message: String?) -> Unit,
    ) {
        val cdm = activity.getSystemService(CompanionDeviceManager::class.java)
        val filter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setServiceUuid(ParcelUuid(Frames.SERVICE)).build())
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(false)
            .build()
        cdm.associate(request, activity.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                runCatching { activity.startIntentSenderForResult(intentSender, 0, null, 0, 0, 0) }
                    .onFailure { onResult(false, it.message) }
            }

            override fun onAssociationCreated(info: AssociationInfo) {
                val mac = info.deviceMacAddress?.toString()?.uppercase()
                if (mac == null) {
                    onResult(false, "No device address returned")
                    return
                }
                if (onAssociated != null) {
                    @Suppress("DEPRECATION")
                    runCatching { cdm.startObservingDevicePresence(mac) }
                    onAssociated(mac, info.displayName?.toString())
                    onResult(true, null)
                    return
                }
                val s = Settings(activity)
                s.bikeAddress = mac
                s.bikeName = info.displayName?.toString()
                // The bike already added with this address, or a new one of the model picked at first run.
                scope.launch { runCatching { Bikes.adopt(activity.applicationContext, mac, info.displayName?.toString()) } }
                @Suppress("DEPRECATION")   // String overload is the API 33-35 path
                runCatching { cdm.startObservingDevicePresence(mac) }
                    .onFailure { BikeLog.w(TAG, "presence observe failed: $it") }
                BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
                BikeService.start(activity)   // the bike is advertising right now, connect immediately
                onResult(true, null)
            }

            override fun onFailure(error: CharSequence?) {
                onResult(false, error?.toString() ?: "Pairing cancelled")
            }
        })
    }

    /**
     * Re-registers presence observing for the paired bike. The system drops the registration after a
     * reboot on some phones (Pixel, OnePlus, Nothing), and it can go quiet after hours, so this runs on boot,
     * after an app update and whenever the app opens. Stop then start is what revives it.
     */
    fun refreshObserving(context: Context) {
        val macs = Settings(context).pairedAddresses
        if (macs.isEmpty()) return
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching {
            @Suppress("DEPRECATION")
            for (mac in macs) {
                runCatching { cdm.stopObservingDevicePresence(mac) }
                runCatching { cdm.startObservingDevicePresence(mac) }
            }
            BikeLog.i(TAG, "presence observing refreshed")
            FastScan.arm(context)
        }.onFailure { BikeLog.w(TAG, "presence refresh failed: $it") }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Undoes a pairing that was never finished: the rider paired a bike in Add a bike, then left. */
    fun drop(context: Context, mac: String) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching {
            @Suppress("DEPRECATION")
            runCatching { cdm.stopObservingDevicePresence(mac) }
            cdm.myAssociations.filter { it.deviceMacAddress?.toString()?.equals(mac, ignoreCase = true) == true }.forEach { cdm.disassociate(it.id) }
        }.onFailure { BikeLog.w(TAG, "drop: $it") }
    }

    /** Unpairs the active bike. Its rides and fill-ups stay; another paired bike, if any, becomes the active one. */
    fun forget(context: Context, onDone: () -> Unit = {}) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        val s = Settings(context)
        val mac = s.bikeAddress
        BikeService.stop(context)
        runCatching {
            @Suppress("DEPRECATION")
            if (mac != null) cdm.stopObservingDevicePresence(mac)
            cdm.myAssociations.filter { it.deviceMacAddress?.toString()?.equals(mac, ignoreCase = true) == true }
                .forEach { cdm.disassociate(it.id) }
        }.onFailure { BikeLog.w(TAG, "forget: $it") }
        FastScan.disarm(context)
        s.bikeAddress = null
        com.arunprakashg.pitwall.live.LastKnown.clear(context)   // a different bike next time
        s.bikeName = null
        BikeRepository.linkFlow.value = LinkState.NOT_PAIRED
        val app = context.applicationContext
        scope.launch {
            runCatching {
                val next = Bikes.active(app)?.let { Bikes.forgotten(app, it) }
                if (next?.paired == true) {
                    BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
                    refreshObserving(app)
                }
            }.onFailure { BikeLog.w(TAG, "forget: $it") }
            withContext(Dispatchers.Main) { onDone() }
        }
    }
}
