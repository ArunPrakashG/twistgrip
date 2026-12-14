package com.arunprakashg.pitwall.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager

object Helmet {
    /** True when a Bluetooth headset is connected. Swapped in tests, where no such device exists. */
    var connected: (Context) -> Boolean = { context ->
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }
    }
}
