package com.arunprakashg.pitwall.cameras

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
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
import java.util.regex.Pattern

/**
 * Pairs an action camera through Android's own device picker, as the bike is paired. The camera's presence is
 * not observed: it connects only while a ride or the camera page needs it.
 */
object CameraPairing {
    private const val TAG = "CameraPairing"
    private const val ANDROID_12_SCAN_MS = 25_000L

    private fun request(kind: CameraKind): AssociationRequest {
        val b = AssociationRequest.Builder().setSingleDevice(false)
        when (kind) {
            // DJI cameras mark their adverts with maker data AA 08 .. .. FA (DJI's remote demo, Q&A 4).
            // The name pattern is a second way in, for firmware that advertises differently.
            CameraKind.DJI -> {
                b.addDeviceFilter(
                    BluetoothLeDeviceFilter.Builder().setScanFilter(
                        ScanFilter.Builder()
                            .setManufacturerData(0x08AA, byteArrayOf(0, 0, 0xFA.toByte()), byteArrayOf(0, 0, 0xFF.toByte()))
                            .build(),
                    ).build(),
                )
                b.addDeviceFilter(BluetoothLeDeviceFilter.Builder().setNamePattern(Pattern.compile("(?i).*osmo.*")).build())
            }
            CameraKind.GOPRO -> b.addDeviceFilter(
                BluetoothLeDeviceFilter.Builder()
                    .setScanFilter(ScanFilter.Builder().setServiceUuid(ParcelUuid(GoProProtocol.SERVICE)).build())
                    .build(),
            )
        }
        return b.build()
    }

    /** Shows the picker for [kind]; on a pick the camera is saved and, for a GoPro, bonded. */
    fun associate(activity: ComponentActivity, kind: CameraKind, onResult: (ok: Boolean, message: String?) -> Unit) {
        val cdm = activity.getSystemService(CompanionDeviceManager::class.java)
        val old = CameraSettings(activity).address
        fun created(mac: String, name: String?) {
            if (old != null && !old.equals(mac, ignoreCase = true)) drop(activity, old)
            val s = CameraSettings(activity)
            if (!mac.equals(old, ignoreCase = true) || s.kind != kind) s.djiAllowed = false
            s.address = mac
            s.kind = kind
            s.name = name
            // GoPro's characteristics need an encrypted link, so it bonds now, with the system's pairing prompt.
            if (kind == CameraKind.GOPRO) bond(activity, mac)
            onResult(true, null)
        }

        if (Build.VERSION.SDK_INT < 33) {
            associateOnAndroid12(activity, cdm, request(kind), ::created, onResult)
            return
        }
        cdm.associate(request(kind), activity.mainExecutor, object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) {
                runCatching { activity.startIntentSenderForResult(intentSender, 0, null, 0, 0, 0) }
                    .onFailure { onResult(false, it.message) }
            }

            override fun onAssociationCreated(info: AssociationInfo) {
                val mac = info.deviceMacAddress?.toString()?.uppercase()
                if (mac == null) { onResult(false, "No device address returned"); return }
                created(mac, info.displayName?.toString())
            }

            override fun onFailure(error: CharSequence?) {
                onResult(false, error?.toString() ?: "Pairing cancelled")
            }
        })
    }

    @SuppressLint("MissingPermission")
    private fun bond(context: Context, mac: String) {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val device = runCatching { adapter.getRemoteDevice(mac) }.getOrNull() ?: return
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        runCatching { device.createBond() }.onFailure { BikeLog.w(TAG, "bond: $it") }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun associateOnAndroid12(
        activity: ComponentActivity,
        cdm: CompanionDeviceManager,
        request: AssociationRequest,
        created: (mac: String, name: String?) -> Unit,
        onResult: (ok: Boolean, message: String?) -> Unit,
    ) {
        lateinit var launcher: ActivityResultLauncher<IntentSenderRequest>
        launcher = activity.activityResultRegistry.register("pair-camera-${System.nanoTime()}", ActivityResultContracts.StartIntentSenderForResult()) { result ->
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
        var found = false
        var settled = false
        Handler(Looper.getMainLooper()).postDelayed({
            if (!found && !settled) {
                settled = true
                launcher.unregister()
                onResult(false, "No camera found. Switch it on, keep it close and try again.")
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

    private fun drop(context: Context, mac: String) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                cdm.myAssociations.filter { it.deviceMacAddress?.toString()?.equals(mac, ignoreCase = true) == true }.forEach { cdm.disassociate(it.id) }
            } else @Suppress("DEPRECATION") run {
                cdm.associations.filter { it.equals(mac, ignoreCase = true) }.forEach { cdm.disassociate(it) }
            }
        }.onFailure { BikeLog.w(TAG, "drop: $it") }
    }

    /** Unpairs the camera. A GoPro's bond stays in Android's Bluetooth settings, where the rider can remove it. */
    fun forget(context: Context) {
        ActionCamera.disconnect()
        val s = CameraSettings(context)
        s.address?.let { drop(context, it) }
        s.forget()
    }
}
