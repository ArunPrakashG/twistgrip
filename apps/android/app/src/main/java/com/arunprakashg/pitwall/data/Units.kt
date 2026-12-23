package com.arunprakashg.pitwall.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import kotlin.math.roundToInt

/**
 * km/h or mph for display. Everything stored and sent to the bike stays in km and km/h; only what the rider
 * reads or types is converted here, and the label always comes from the same place as the number. Compose
 * state, so flipping the switch redraws every screen that shows a speed.
 *
 * Kept in km and km/h whatever the setting: files that leave the app, the launch timer (its runs are to 60 and
 * 100 km/h), distances under a kilometre (in metres), and km/l, which has its own setting.
 */
object Units {
    private const val MILE_KM = 1.609344
    private const val NBSP = "\u00A0"
    var miles by mutableStateOf(false)
        private set

    fun load(context: Context) { miles = Settings(context).miles }
    fun set(value: Boolean) { miles = value }

    val speedUnit get() = if (miles) "mph" else "km/h"
    val distUnit get() = if (miles) "mi" else "km"

    fun speed(kmh: Int): Int = if (miles) (kmh / MILE_KM).roundToInt() else kmh
    fun dist(km: Double): Double = if (miles) km / MILE_KM else km
    fun dist(km: Int): Int = if (miles) (km / MILE_KM).roundToInt() else km

    /** "62 km/h" or "39 mph". The space doesn't break, so a figure never loses its unit to the next line. */
    fun speedText(kmh: Int, space: String = NBSP) = "${speed(kmh)}$space$speedUnit"

    /** "12,345 km" or "7,671 mi", in whole units. */
    fun distText(km: Int, space: String = NBSP) = "${whole(dist(km))}$space$distUnit"

    /** "12.4 km" or "7.7 mi". */
    fun distText(km: Double, space: String = NBSP) = "${"%,.1f".format(Locale.US, dist(km))}$space$distUnit"

    /** How far into a ride something happened: "km 12.4" or "mile 7.7". */
    fun mark(km: Double) = "${if (miles) "mile" else "km"}$NBSP${"%.1f".format(Locale.US, dist(km))}"

    /** The units as a screen reader says them. */
    val speedSpoken get() = "$distSpoken per hour"
    val distSpoken get() = if (miles) "miles" else "kilometres"

    /** What the rider typed or stepped to, back in the km and km/h everything is stored in. */
    fun toKm(shown: Int): Int = toKm(shown.toDouble()).roundToInt()
    fun toKm(shown: Double): Double = if (miles) shown * MILE_KM else shown

    /** Anything counted per kilometre (rupees, brake presses), per shown unit. */
    fun perDist(perKm: Double): Double = if (miles) perKm * MILE_KM else perKm

    private fun whole(v: Int) = "%,d".format(Locale.US, v)
}
