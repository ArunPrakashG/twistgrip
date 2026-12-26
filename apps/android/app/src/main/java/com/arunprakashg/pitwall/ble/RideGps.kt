package com.arunprakashg.pitwall.ble

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.rides.Recorder

/** Implemented by BikeService: switches the foreground-service type to include/exclude location. */
interface LocationFgs {
    /** Returns false if location can't be used (no permission / OS refused); rides then record without GPS. */
    fun enableLocation(): Boolean
    fun disableLocation()
}

/** GPS for bike rides: on while [Recorder] records a bike ride, off otherwise. Main thread only. */
internal class RideGps(context: Context, private val fgs: LocationFgs) {
    private val app = context.applicationContext
    private val lm: LocationManager? = app.getSystemService(LocationManager::class.java)
    private var fgsOn = false
    private var listening = false

    private val listener = LocationListener { loc: Location ->
        com.arunprakashg.pitwall.groups.GroupRide.onLocation(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null)
        com.arunprakashg.pitwall.routes.PlannedRide.onLocation(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null)
        Recorder.onLocation(System.currentTimeMillis(), loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else null, if (loc.hasAccuracy()) loc.accuracy else null)
    }

    fun start() {
        if (listening || !Settings(app).gpsLogging) return
        com.arunprakashg.pitwall.routes.PlannedRide.load(app)
        if (app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            BikeLog.i(TAG, "no fine-location permission; recording without GPS")
            return
        }
        val mgr = lm ?: return
        try {
            if (!fgs.enableLocation()) {
                BikeLog.i(TAG, "location not available from service; recording without GPS")
                return
            }
            fgsOn = true
            mgr.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            listening = true
        } catch (t: Throwable) {
            BikeLog.w(TAG, "GPS start failed: $t")
            stop()
        }
    }

    /**
     * Where the bike was left, taken at key-off even when no ride recorded. A ride's own GPS fix wins;
     * otherwise a recent last-known fix, otherwise one fresh fix (fused when the phone has it). Needs
     * location permission; without "all the time" it only works while the service may still use location.
     */
    fun parkFix(atMs: Long) {
        if (listening) { Recorder.onPark(atMs, null); return }   // the ride's fix is the best there is
        val mgr = lm ?: return
        val fine = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) { BikeLog.i(TAG, "key-off: no location permission, no parking spot"); return }
        val provider = when {
            Build.VERSION.SDK_INT >= 31 && mgr.hasProvider(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            fine -> LocationManager.GPS_PROVIDER
            else -> LocationManager.NETWORK_PROVIDER
        }
        try {
            val last = listOf(provider, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { runCatching { mgr.getLastKnownLocation(it) }.getOrNull() }
                .filter { System.currentTimeMillis() - it.time < LAST_KNOWN_MS && (!it.hasAccuracy() || it.accuracy <= PARK_ACCURACY_M) }
                .maxByOrNull { it.time }
            if (last != null) { park(atMs, last, "last known"); return }
            val tempFgs = !fgsOn && fgs.enableLocation()   // lets the fresh fix run while the app is in the background
            val cancel = CancellationSignal()
            val main = Handler(Looper.getMainLooper())
            val done = Runnable { cancel.cancel(); if (tempFgs && !listening) fgs.disableLocation() }
            main.postDelayed(done, PARK_TIMEOUT_MS)
            mgr.getCurrentLocation(provider, cancel, app.mainExecutor) { loc ->
                main.removeCallbacks(done)
                if (tempFgs && !listening) fgs.disableLocation()
                if (loc != null) park(atMs, loc, provider) else BikeLog.i(TAG, "key-off: no fix from $provider")
            }
        } catch (t: Throwable) {
            BikeLog.w(TAG, "key-off fix failed: $t")
        }
    }

    private fun park(atMs: Long, loc: Location, from: String) {
        BikeLog.i(TAG, "parking fix from $from, ±${if (loc.hasAccuracy()) loc.accuracy.toInt() else -1} m")
        Recorder.onPark(atMs, Recorder.Fix(loc.time, loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else null, if (loc.hasAccuracy()) loc.accuracy else null))
    }

    fun stop() {
        if (listening) {
            runCatching { lm?.removeUpdates(listener) }
            listening = false
        }
        if (fgsOn) {
            runCatching { fgs.disableLocation() }
            fgsOn = false
        }
    }

    private companion object {
        const val TAG = "RideGps"
        const val LAST_KNOWN_MS = 120_000L
        const val PARK_ACCURACY_M = 100f
        const val PARK_TIMEOUT_MS = 30_000L
    }
}
