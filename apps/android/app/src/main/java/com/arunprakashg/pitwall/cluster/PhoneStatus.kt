package com.arunprakashg.pitwall.cluster

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.telephony.SignalStrength
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.arunprakashg.pitwall.data.BikeLog

/**
 * The phone's battery and signal bars, for the icons at the top of the cluster. Listened to while the bike service
 * runs, and told to the bike with every keep-alive. Needs no permission, and goes nowhere but the bike.
 */
object PhoneStatus {
    private const val TAG = "PhoneStatus"

    private var telephony: TelephonyManager? = null
    private var signal: TelephonyCallback? = null

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onBattery(intent)
    }

    private fun onBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scale > 0) Cluster.phoneBatteryPct = level * 100 / scale
    }

    fun watch(context: Context) {
        val app = context.applicationContext
        if (signal != null) return
        app.registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::onBattery)   // answers at once with the last one

        val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                if (Cluster.phoneSignal != signalStrength.level) BikeLog.i(TAG, "signal ${signalStrength.level}")
                Cluster.phoneSignal = signalStrength.level
            }
        }
        signal = cb
        // With two SIMs, the one that carries the data.
        val sim = SubscriptionManager.getDefaultDataSubscriptionId()
        val tm = app.getSystemService(TelephonyManager::class.java)
            ?.let { if (sim == SubscriptionManager.INVALID_SUBSCRIPTION_ID) it else it.createForSubscriptionId(sim) }
        runCatching { tm?.registerTelephonyCallback(app.mainExecutor, cb); telephony = tm }
            .onFailure { BikeLog.w(TAG, "signal not heard: $it") }
    }

    fun unwatch(context: Context) {
        val cb = signal ?: return
        signal = null
        runCatching { context.applicationContext.unregisterReceiver(battery) }
        runCatching { telephony?.unregisterTelephonyCallback(cb) }
        telephony = null
    }
}
