package com.arunprakashg.pitwall.data

import android.content.Context
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import com.arunprakashg.pitwall.ui.common.EconomyText
import com.arunprakashg.pitwall.ui.fuel.TANK_LITRES
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What a ride burned and what it cost. The gauge reads in whole percent (0.11 L a step), so a
 * short ride's drop is mostly rounding: below [MIN_GAUGE_PCT] the litres come from the distance
 * and the bike's own average economy instead. The price comes from [FuelPrice].
 */
data class FuelCost(val litres: Double?, val price: FuelPrice) {
    val costRs: Double? get() = litres?.let { it * price.perLitre }

    companion object {
        const val MIN_GAUGE_PCT = 3

        fun litres(r: Ride, kmpl: Double?): Double? {
            r.fuelUsedPct?.takeIf { it >= MIN_GAUGE_PCT }?.let { return it / 100.0 * TANK_LITRES }
            return kmpl?.takeIf { it > 0 && r.distanceKm > 0 }?.let { r.distanceKm / it }
        }

        /** The bike's running average when it has sent one, else the logbook's. */
        fun longRunKmpl(rides: List<Ride>): Double? =
            Live.avgKmpl.intValue.takeIf { it != Telemetry.UNKNOWN && it > 0 }?.toDouble() ?: EconomyText.ofRides(rides)

        fun of(r: Ride, rides: List<Ride>, price: FuelPrice) = FuelCost(litres(r, longRunKmpl(rides)), price)

        /** Rupees one ride cost at [price], with [kmpl] from [longRunKmpl] worked out once for the list. */
        fun rupees(r: Ride, kmpl: Double?, price: FuelPrice): Double? = litres(r, kmpl)?.let { it * price.perLitre }

        /** Rupees of fuel [rides] burned at [price]; null when none of them gives a litre figure. */
        fun rupees(rides: List<Ride>, all: List<Ride>, price: FuelPrice): Double? {
            val kmpl = longRunKmpl(all)
            val litres = rides.mapNotNull { litres(it, kmpl) }
            return if (litres.isEmpty()) null else litres.sum() * price.perLitre
        }

        /** What a pump paid for: the fill-ups since [fromMs] that carry a price. */
        fun paid(fills: List<FillUp>, fromMs: Long = 0L): Double =
            fills.filter { it.atMs >= fromMs }.sumOf { (it.pricePerLitre ?: 0.0) * it.litres }

        suspend fun of(context: Context, r: Ride): FuelCost {
            val db = PitwallDb.get(context)
            val settings = Settings(context)
            return of(r, db.rides().finished().first(), FuelPrice.current(settings, db.garage().lastPriced(settings.usualFuel).first()))
        }
    }
}

/**
 * What a litre of the rider's usual fuel costs: the newer of its last fill-up with a price and the
 * price set for it. Rides are costed at this, so one tank of a premium fuel doesn't reprice the
 * logbook. India has no free, keyless fuel-price feed and the pump price differs by city, so until
 * the rider gives one it is [DEFAULT_PER_LITRE], Bengaluru's on [DEFAULT_AT_MS].
 */
data class FuelPrice(val perLitre: Double, val atMs: Long, val source: Source) {
    enum class Source { FillUp, Settings, Default }

    companion object {
        const val DEFAULT_PER_LITRE = 111.68
        const val DEFAULT_PLACE = "Bengaluru"
        const val DEFAULT_AT_MS = 1_792_348_200_000L   // 19 Oct 2026, IST
        const val MIN = 40.0
        const val MAX = 250.0

        /** The usual fuel's price; [lastPriced] is that fuel's last priced fill-up. */
        fun current(settings: Settings, lastPriced: FillUp?): FuelPrice =
            of(settings.usualFuel, settings, lastPriced) ?: FuelPrice(DEFAULT_PER_LITRE, DEFAULT_AT_MS, Source.Default)

        /** What [fuel] cost last: the newer of [lastPriced] (its last priced fill-up) and a price set for it. Null when neither. */
        fun of(fuel: String, settings: Settings, lastPriced: FillUp?): FuelPrice? {
            val set = settings.fuelPriceSet(fuel)?.let { (v, at) -> FuelPrice(v, at, Source.Settings) }
            val paid = lastPriced?.takeIf { it.fuel == fuel }?.pricePerLitre?.let { FuelPrice(it, lastPriced.atMs, Source.FillUp) }
            return listOfNotNull(set, paid).maxByOrNull { it.atMs }
        }

        /** [of] with the last priced fill-up of [fuel] found in [fills]. */
        fun of(fuel: String, settings: Settings, fills: List<FillUp>): FuelPrice? =
            of(fuel, settings, fills.filter { it.fuel == fuel && it.pricePerLitre != null }.maxByOrNull { it.atMs })
    }
}

/** Where a price came from, finishing "At ₹ 103.10 a litre, …". */
fun priceSource(p: FuelPrice): String {
    val day = SimpleDateFormat("d MMM", Locale.UK).format(Date(p.atMs))
    return when (p.source) {
        FuelPrice.Source.FillUp -> "your fill-up on $day"
        FuelPrice.Source.Settings -> "your price from $day"
        FuelPrice.Source.Default -> "${FuelPrice.DEFAULT_PLACE}'s on $day; set yours in Settings"
    }
}
