package com.arunprakashg.pitwall.ble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Re-arms companion presence after a reboot or an app update, when the system may have forgotten it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Pairing.refreshObserving(context)
    }
}
