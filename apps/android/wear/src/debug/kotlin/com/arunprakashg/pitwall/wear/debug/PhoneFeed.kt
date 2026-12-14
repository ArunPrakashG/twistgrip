package com.arunprakashg.pitwall.wear.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.arunprakashg.pitwall.protocol.WearLink
import com.arunprakashg.pitwall.wear.WearState

/**
 * Hands WearState what the phone would send, so the watch app can be tried on an unpaired emulator:
 *
 *     adb shell am broadcast -a com.arunprakashg.pitwall.wear.debug.FEED -p com.arunprakashg.twistgrip \
 *         --es path /pitwall/ride --es data "speed=62;gear=3;fuel=35;range=118;dkm=124;demo=true"
 *
 * `;` stands for the payload's line breaks. The parked path goes to [WearState.onParked].
 */
class PhoneFeed : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // A receiver's own context can't bind the tile updater; PhoneListener, a service, can.
        val app = context.applicationContext
        val path = intent.getStringExtra("path") ?: return
        val data = intent.getStringExtra("data").orEmpty().replace(';', '\n').toByteArray()
        if (path == WearLink.PATH_PARKED) WearState.onParked(app, data) else WearState.onMessage(app, path, data)
    }
}
