package com.arunprakashg.pitwall.wear

import com.arunprakashg.pitwall.protocol.WearLink
import java.util.Locale
import kotlin.math.roundToInt

/** Speeds and distances in the rider's units. The phone always sends km and km/h, and says when the rider reads miles. */
internal class Shown(private val miles: Boolean) {
    val speedUnit get() = if (miles) "mph" else "km/h"
    val distUnit get() = if (miles) "mi" else "km"
    val distSpoken get() = if (miles) "miles" else "kilometres"

    fun whole(km: Int): Int = if (miles) (km / MILE_KM).roundToInt() else km
    fun tenths(deciKm: Int): String = "%.1f".format(Locale.US, if (miles) deciKm / 10.0 / MILE_KM else deciKm / 10.0)

    private companion object { const val MILE_KM = 1.609344 }
}

internal val WearLink.Ride.shown get() = Shown(miles)
internal val WearLink.Ride.gearText get() = when (gear) { null -> "--"; 0 -> "N"; else -> gear.toString() }
internal val WearLink.Ride.gearSpoken get() = when (gear) { null -> "Gear unknown"; 0 -> "Neutral"; else -> "Gear $gear" }
internal val WearLink.Parked?.shown get() = Shown(this?.miles == true)
