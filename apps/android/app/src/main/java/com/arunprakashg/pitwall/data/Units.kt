package com.arunprakashg.pitwall.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt

/**
 * km/h or mph for display. Everything stored and sent to the bike stays in km and km/h; only what the rider
 * reads is converted here. Compose state, so flipping the switch redraws every screen that shows a speed.
 */
object Units {
    private const val MILE_KM = 1.609344

    var miles by mutableStateOf(false)
        private set

    fun load(context: Context) { miles = Settings(context).miles }
    fun set(value: Boolean) { miles = value }

    val speedUnit get() = if (miles) "mph" else "km/h"
    val distUnit get() = if (miles) "mi" else "km"

    fun speed(kmh: Int): Int = if (miles) (kmh / MILE_KM).roundToInt() else kmh
    fun dist(km: Double): Double = if (miles) km / MILE_KM else km
    fun dist(km: Int): Int = if (miles) (km / MILE_KM).roundToInt() else km
}
