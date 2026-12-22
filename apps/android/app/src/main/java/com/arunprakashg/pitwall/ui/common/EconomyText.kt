package com.arunprakashg.pitwall.ui.common

import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.gaugeLitres
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.ui.Appearance
import java.util.Locale

/** How economy reads everywhere in the app. Stored in Settings by name. */
enum class EconomyUnit(val label: String, val spoken: String) {
    KmPerLitre("km/l", "kilometres per litre"),
    LitresPer100Km("L/100 km", "litres per 100 kilometres"),
}

/**
 * The one place economy becomes text. Pitwall works in km/l (the bike sends it, and rides are
 * measured that way); every readout passes through here so it shows in the rider's unit.
 * Readers in composition follow [Appearance.economy], so a change in Settings shows at once.
 */
object EconomyText {
    /** km/l in [unit]: unchanged, or litres per 100 km. */
    fun convert(kmpl: Double, unit: EconomyUnit = Appearance.economy): Double = when (unit) {
        EconomyUnit.KmPerLitre -> kmpl
        EconomyUnit.LitresPer100Km -> 100.0 / kmpl
    }

    /** The number alone, one decimal place: "30.6", or "3.3" in L/100 km. */
    fun value(kmpl: Double, unit: EconomyUnit = Appearance.economy): String =
        String.format(Locale.US, "%.1f", convert(kmpl, unit))

    /** A whole km/l from the cluster: "34", or "2.9" in L/100 km. */
    fun value(kmpl: Int, unit: EconomyUnit = Appearance.economy): String =
        if (unit == EconomyUnit.KmPerLitre) kmpl.toString() else value(kmpl.toDouble(), unit)

    /** Number and unit: "30.6 km/l" or "3.3 L/100 km". */
    fun text(kmpl: Double, unit: EconomyUnit = Appearance.economy): String = "${value(kmpl, unit)} ${unit.label}"

    /** For screen readers: "30.6 kilometres per litre". */
    fun spoken(kmpl: Double, unit: EconomyUnit = Appearance.economy): String = "${value(kmpl, unit)} ${unit.spoken}"

    val unit: String get() = Appearance.economy.label

    /**
     * Distance over fuel for every ride with a gauge reading, or null when the gauge hardly moved over all of them.
     * A short ride counts even when it shows no drop: the next one shows a step too many, and leaving out only the
     * ones that read low would make the bike look thirsty.
     */
    fun ofRides(rides: List<Ride>): Double? {
        val read = rides.filter { it.fuelUsedPct != null }
        if (read.sumOf { it.fuelUsedPct!! } < FuelCost.MIN_GAUGE_PCT) return null
        return (read.sumOf { it.distanceKm } / read.sumOf { it.gaugeLitres!! }).takeIf { it <= MAX_BELIEVABLE_KMPL }
    }

    /**
     * One ride's economy from the fuel it used, or null when the gauge can't tell. It reads in whole
     * percent (0.11 L a step) and lags, so a 15 km ride showing a 1% drop would claim 138 km/l.
     */
    fun ofRide(r: Ride): Double? = r.fuelUsedPct?.takeIf { it >= FuelCost.MIN_GAUGE_PCT }
        ?.let { r.distanceKm / r.gaugeLitres!! }?.takeIf { it <= MAX_BELIEVABLE_KMPL }

    /** No road bike gets near this; a figure above it is the gauge lagging behind the ride. */
    private const val MAX_BELIEVABLE_KMPL = 70.0
}
