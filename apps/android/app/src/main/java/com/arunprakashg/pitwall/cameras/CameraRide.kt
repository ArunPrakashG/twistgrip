package com.arunprakashg.pitwall.cameras

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.live.Source

/**
 * Ties the camera to the ride: recording starts when a ride on the bike starts and stops when it ends, each if the
 * rider left it on. Demo rides leave the camera alone. A camera that is off or out of range never holds up the ride.
 */
object CameraRide {
    private const val TAG = "CameraRide"
    /** Time for the stop command to reach the camera before the link is let go. */
    private const val LET_GO_MS = 4_000L

    private val main = Handler(Looper.getMainLooper())
    /** A ride on the bike is recording, so the camera page leaves the link up when it closes. */
    var riding = false
        private set
    private val letGo = Runnable { ActionCamera.disconnect() }

    /** Called whenever what the recorder is recording changes. */
    fun onRecording(context: Context, source: Source?) {
        if (source == Source.Bike) started(context) else ended(context)
    }

    private fun started(context: Context) {
        if (riding) return
        riding = true
        val s = CameraSettings(context)
        if (!s.paired || !s.startWithRide) return
        BikeLog.i(TAG, "ride started: camera on")
        main.removeCallbacks(letGo)
        ActionCamera.connect(context)
        ActionCamera.record(true)
    }

    fun ended(context: Context) {
        if (!riding) return
        riding = false
        val s = CameraSettings(context)
        if (!s.paired) return
        if (s.stopWithRide) {
            BikeLog.i(TAG, "ride ended: camera off")
            ActionCamera.connect(context)
            ActionCamera.record(false)
        }
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, LET_GO_MS)
    }
}
