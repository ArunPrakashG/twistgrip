package com.arunprakashg.pitwall.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import com.arunprakashg.pitwall.data.Settings

/** A Bluetooth headset or speaker, as the phone knows it. */
data class Headset(val name: String, val address: String) {
    /**
     * Whether this is [other]. Newer Android versions hide most of the address of a connected device
     * ("XX:XX:XX:XX:12:AB") or all of it, so it goes by as much as both sides show, and by the name when there is none.
     */
    fun same(other: Headset): Boolean = when {
        address.isBlank() || other.address.isBlank() -> name.equals(other.name, ignoreCase = true)
        address.startsWith(HIDDEN) || other.address.startsWith(HIDDEN) -> address.takeLast(5).equals(other.address.takeLast(5), ignoreCase = true)
        else -> address.equals(other.address, ignoreCase = true)
    }

    private companion object { const val HIDDEN = "XX:" }
}

object Helmet {
    /** The Bluetooth headsets and speakers connected now. Swapped in tests, where there are none. */
    var outputs: (Context) -> List<Headset> = { context ->
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }.map { Headset(it.productName?.toString().orEmpty(), it.address) }
    }

    /** The headsets and speakers paired with the phone, for the rider to choose from. Swapped in tests. */
    var paired: (Context) -> List<Headset> = ::pairedAudio

    /** True when a Bluetooth headset is connected. Swapped in tests, where no such device exists. */
    var connected: (Context) -> Boolean = { outputs(it).isNotEmpty() }

    /** True when the rider would hear the phone in their ears: [connected], or something plugged in. */
    fun listening(context: Context): Boolean = connected(context) ||
        context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

    /** True when the headset the rider chose is connected. */
    fun chosenConnected(context: Context): Boolean = Settings(context).helmetHeadset?.let { mine -> outputs(context).any { it.same(mine) } } ?: false

    /** With none chosen yet, the headset the rider is riding with becomes the one. */
    fun chooseIfNone(context: Context) {
        val s = Settings(context)
        if (s.helmetHeadset == null) outputs(context).firstOrNull()?.let { s.helmetHeadset = it }
    }

    @SuppressLint("MissingPermission")   // checked on the first line
    private fun pairedAudio(context: Context): List<Headset> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().filter(::playsSound).map { Headset(it.alias ?: it.name ?: it.address, it.address) }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    /** Says it's audio, or offers to play music or take calls. */
    @SuppressLint("MissingPermission")
    private fun playsSound(d: BluetoothDevice): Boolean = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.AUDIO_VIDEO ||
        d.uuids.orEmpty().any { it.uuid.toString().take(8) in SOUND }

    /** Bluetooth's numbers for a music receiver and a hands-free unit. */
    private val SOUND = setOf("0000110b", "0000111e")
}
