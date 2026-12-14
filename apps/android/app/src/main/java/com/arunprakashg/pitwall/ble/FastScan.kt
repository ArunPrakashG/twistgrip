package com.arunprakashg.pitwall.ble

import kotlinx.coroutines.launch

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings

/**
 * Companion presence is the main way the app learns the bike is on, but with the screen off Android scans
 * for it slowly, and a phone in a pocket can take minutes. This adds a second, system-run scan filtered to
 * the paired bike's address alone: the Bluetooth chip matches it in hardware, wakes the app with a broadcast
 * the moment the bike is first heard, and nothing runs in between. It is armed while the bike is not
 * connected and disarmed once the link is up, so it costs nothing during a ride.
 */
@SuppressLint("MissingPermission")   // checked in arm()
object FastScan {
    private const val TAG = "FastScan"
    private const val REQUEST = 310

    fun arm(context: Context) {
        val app = context.applicationContext
        val s = Settings(app)
        val macs = s.pairedAddresses
        if (!s.fastConnect || !s.autoConnect || macs.isEmpty()) { disarm(app); return }
        if (com.arunprakashg.pitwall.data.BikeRepository.link.value == com.arunprakashg.pitwall.data.LinkState.STREAMING) return   // linked already
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
            BikeLog.i(TAG, "no BLUETOOTH_SCAN, not arming")
            return
        }
        val scanner = app.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return
        val filters = macs.map { ScanFilter.Builder().setDeviceAddress(it.uppercase()).build() }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_FIRST_MATCH)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_ONE_ADVERTISEMENT)
            .build()
        runCatching {
            scanner.stopScan(pending(app))
            val code = scanner.startScan(filters, settings, pending(app))
            BikeLog.i(TAG, if (code == 0) "armed" else "start failed ($code)")
        }.onFailure { BikeLog.w(TAG, "arm failed: $it") }
    }

    fun disarm(context: Context) {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) return
        runCatching {
            app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(pending(app))
        }
    }

    private fun pending(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app, REQUEST, Intent(app, BikeSightedReceiver::class.java).setAction("com.arunprakashg.twistgrip.BIKE_SIGHTED"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,   // the system fills in the scan results
    )
}

/** The bike was just heard advertising: link to it, as the presence service does. */
class BikeSightedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Settings(context).autoConnect) return
        BikeLog.i("FastScan", "bike sighted")
        val mac = runCatching {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<android.bluetooth.le.ScanResult>(android.bluetooth.le.BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT)?.firstOrNull()?.device?.address
        }.getOrNull()
        val app = context.applicationContext
        if (mac == null || mac.equals(Settings(app).bikeAddress, ignoreCase = true)) {
            BikeService.bikeGone = false
            BikeService.start(app)
            return
        }
        val done = goAsync()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                if (com.arunprakashg.pitwall.data.Bikes.heard(app, mac)) {
                    BikeService.bikeGone = false
                    BikeService.start(app)
                }
            } finally { done?.finish() }
        }
    }
}
