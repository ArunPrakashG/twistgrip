package com.arunprakashg.pitwall.cameras

import android.content.Context
import kotlin.random.Random

enum class CameraKind(val label: String) {
    DJI("DJI Osmo Action"),
    GOPRO("GoPro"),
}

/** The paired action camera and what it does on a ride. Kept beside the app's other settings. */
class CameraSettings(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("rtr310", Context.MODE_PRIVATE)

    var address: String?
        get() = p.getString("camera_address", null)
        set(v) = p.edit().putString("camera_address", v).apply()

    var kind: CameraKind?
        get() = p.getString("camera_kind", null)?.let { runCatching { CameraKind.valueOf(it) }.getOrNull() }
        set(v) = p.edit().putString("camera_kind", v?.name).apply()

    /** The name the camera advertised when it was paired, or its model once a DJI camera has said which it is. */
    var name: String?
        get() = p.getString("camera_name", null)
        set(v) = p.edit().putString("camera_name", v).apply()

    /** Start recording when a ride starts. */
    var startWithRide: Boolean
        get() = p.getBoolean("camera_start_with_ride", true)
        set(v) = p.edit().putBoolean("camera_start_with_ride", v).apply()

    /** Stop recording when the ride ends. */
    var stopWithRide: Boolean
        get() = p.getBoolean("camera_stop_with_ride", true)
        set(v) = p.edit().putBoolean("camera_stop_with_ride", v).apply()

    /** A DJI camera has allowed this phone once, so later connections needn't ask the rider again. */
    var djiAllowed: Boolean
        get() = p.getBoolean("camera_dji_allowed", false)
        set(v) = p.edit().putBoolean("camera_dji_allowed", v).apply()

    /**
     * How this phone names itself to a DJI camera, which remembers remotes by it. Android keeps the phone's own
     * Bluetooth address from apps, so this is made up once and kept.
     */
    val djiRemoteId: Int
        get() = p.getInt("camera_dji_id", 0).takeIf { it != 0 }
            ?: Random.nextInt(1, Int.MAX_VALUE).also { p.edit().putInt("camera_dji_id", it).apply() }

    val djiRemoteMac: ByteArray
        get() {
            val hex = p.getString("camera_dji_mac", null) ?: Random.nextBytes(6).let { b ->
                b[0] = ((b[0].toInt() and 0xFC) or 0x02).toByte()   // a locally made address, not a maker's
                b.joinToString("") { "%02x".format(it) }
            }.also { p.edit().putString("camera_dji_mac", it).apply() }
            return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        }

    val paired: Boolean get() = address != null && kind != null

    fun forget() {
        p.edit().remove("camera_address").remove("camera_kind").remove("camera_name").remove("camera_dji_allowed").apply()
    }
}
