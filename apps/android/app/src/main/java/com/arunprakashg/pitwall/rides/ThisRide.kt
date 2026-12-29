package com.arunprakashg.pitwall.rides

import android.os.SystemClock
import com.arunprakashg.pitwall.analytics.FuelFlow
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.live.Source
import com.arunprakashg.pitwall.protocol.Telemetry

/**
 * The ride under way, for the screens that show it while it happens. It is the ride being recorded, so the
 * cockpit agrees with the notification, the widget and the logbook. With ride logging off there is no such
 * ride, and the figures count from when the bike connected. Null means nothing to show: no bike.
 */
object ThisRide {
    private val recording: Boolean get() = Recorder.currentRideId != null
    private val sinceConnected: Boolean get() = !recording && !Recorder.logging

    /** In 0.1 km. 0 until the bike moves off. */
    fun deciKm(): Int? {
        val odo = Live.odoDeciKm.intValue
        if (Live.source == Source.None || odo == Telemetry.UNKNOWN) return null
        return when {
            recording -> Recorder.currentRideStartOdo.takeIf { it != Telemetry.UNKNOWN }?.let { (odo - it).coerceAtLeast(0) }
            sinceConnected -> Live.sessionDeciKm
            else -> 0
        }
    }

    fun topKmh(): Int? = when {
        Live.source == Source.None -> null
        recording -> Recorder.currentRideTopKmh
        sinceConnected -> Live.topSpeed.intValue
        else -> 0
    }

    /** Estimated fuel burned, in millilitres. */
    fun usedMl(): Int? = when {
        Live.source == Source.None || !FuelFlow.fits(Live.source) -> null
        recording -> Recorder.currentRideUsedMl
        sinceConnected -> Live.fuelUsedMl.intValue
        else -> 0
    }

    /** Seconds since it began, stops included, as the notification counts it. Not state: read it on a tick. */
    fun seconds(): Long = when {
        recording -> (System.currentTimeMillis() - Recorder.currentRideStartMs) / 1000
        sinceConnected && Live.sessionStartMs.longValue != 0L -> (SystemClock.elapsedRealtime() - Live.sessionStartMs.longValue) / 1000
        else -> 0L
    }.coerceAtLeast(0L)
}
