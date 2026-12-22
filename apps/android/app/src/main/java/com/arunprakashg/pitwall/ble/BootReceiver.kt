package com.arunprakashg.pitwall.ble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arunprakashg.pitwall.documents.DocumentReminders

/** Re-arms companion presence and the document reminder after a reboot or an app update, when the system may have forgotten them. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Pairing.refreshObserving(context)
        val done = goAsync()
        DocumentReminders.check(context) { done?.finish() }
    }
}
