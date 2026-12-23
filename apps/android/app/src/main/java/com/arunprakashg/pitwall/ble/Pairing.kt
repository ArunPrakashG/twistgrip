package com.arunprakashg.pitwall.ble

import com.arunprakashg.pitwall.data.Bikes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.Parcelable
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
    private const val ANDROID_12_SCAN_MS = 25_000L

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
        fun created(mac: String, name: String?) {
            if (onAssociated != null) {
                @Suppress("DEPRECATION")
                runCatching { cdm.startObservingDevicePresence(mac) }
                onAssociated(mac, name)
                onResult(true, null)
                return
            }
            val s = Settings(activity)
            s.bikeAddress = mac
            s.bikeName = name
            // The bike already added with this address, or a new one of the model picked at first run.
            val app = activity.applicationContext
            scope.launch {
                runCatching { Bikes.adopt(app, mac, name) }
                refreshObserving(app)   // every paired bike watched again, and the fast scan armed with this one in it
            }
            @Suppress("DEPRECATION")   // String overload is the API 31-35 path
            runCatching { cdm.startObservingDevicePresence(mac) }
                .onFailure { BikeLog.w(TAG, "presence observe failed: $it") }
            BikeRepository.linkFlow.value = LinkState.WAITING_FOR_BIKE
            BikeService.start(activity)   // the bike is advertising right now, connect immediately
            onResult(true, null)
        }

        if (Build.VERSION.SDK_INT < 33) {
            associateOnAndroid12(activity, cdm, request, ::created, onResult)
            return
        }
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
                created(mac, info.displayName?.toString())
            }

            override fun onFailure(error: CharSequence?) {
                onResult(false, error?.toString() ?: "Pairing cancelled")
            }
        })
    }

    /**
     * Android 12 has no AssociationInfo: the picker hands back the chosen device in its activity result,
     * as a ScanResult for a Bluetooth LE filter.
     */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")   // the name read is wrapped: without Nearby devices it is just left out
    private fun associateOnAndroid12(
        activity: ComponentActivity,
        cdm: CompanionDeviceManager,
        request: AssociationRequest,
        created: (mac: String, name: String?) -> Unit,
        onResult: (ok: Boolean, message: String?) -> Unit,
    ) {
        lateinit var launcher: ActivityResultLauncher<IntentSenderRequest>
        launcher = activity.activityResultRegistry.register("pair-bike-${System.nanoTime()}", ActivityResultContracts.StartIntentSenderForResult()) { result ->
            launcher.unregister()
            if (result.resultCode != Activity.RESULT_OK) { onResult(false, "Pairing cancelled"); return@register }
            val picked = result.data?.getParcelableExtra<Parcelable>(CompanionDeviceManager.EXTRA_DEVICE)
            val device = when (picked) {
                is ScanResult -> picked.device
                is BluetoothDevice -> picked
                else -> null
            }
            val mac = device?.address?.uppercase()
            if (mac == null) { onResult(false, "No device address returned"); return@register }
            val name = (picked as? ScanResult)?.scanRecord?.deviceName ?: runCatching { device.name }.getOrNull()
            created(mac, name)
        }
        // Android 12 scans for about 20 s and shows its picker only once a bike turns up. When none does it says
        // nothing, so without this the screen would wait for good.
        var found = false
        var settled = false
        Handler(Looper.getMainLooper()).postDelayed({
            if (!found && !settled) {
                settled = true
                launcher.unregister()
                onResult(false, "No bike found. Turn the key to ON, keep the phone close and try again.")
            }
        }, ANDROID_12_SCAN_MS)
        cdm.associate(request, object : CompanionDeviceManager.Callback() {
            override fun onDeviceFound(chooserLauncher: IntentSender) {
                if (settled) return
                found = true
                runCatching { launcher.launch(IntentSenderRequest.Builder(chooserLauncher).build()) }
                    .onFailure { launcher.unregister(); onResult(false, it.message) }
            }

            override fun onFailure(error: CharSequence?) {
                if (settled) return
                settled = true
                launcher.unregister()
                onResult(false, error?.toString() ?: "Pairing cancelled")
            }
        }, null)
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

    private fun disassociate(cdm: CompanionDeviceManager, mac: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            cdm.myAssociations.filter { it.deviceMacAddress?.toString()?.equals(mac, ignoreCase = true) == true }.forEach { cdm.disassociate(it.id) }
        } else @Suppress("DEPRECATION") run {
            cdm.associations.filter { it.equals(mac, ignoreCase = true) }.forEach { cdm.disassociate(it) }
        }
    }

    /** Undoes a pairing that was never finished: the rider paired a bike in Add a bike, then left. */
    fun drop(context: Context, mac: String) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching {
            @Suppress("DEPRECATION")
            runCatching { cdm.stopObservingDevicePresence(mac) }
            disassociate(cdm, mac)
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
            if (mac != null) disassociate(cdm, mac)
        }.onFailure { BikeLog.w(TAG, "forget: $it") }
        FastScan.disarm(context)
        s.bikeAddress = null
        com.arunprakashg.pitwall.live.LastKnown.forget(context)   // another bike's readings stay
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
