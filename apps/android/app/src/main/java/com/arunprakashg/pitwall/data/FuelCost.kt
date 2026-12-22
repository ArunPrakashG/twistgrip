package com.arunprakashg.pitwall.data

import android.content.Context
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.garage.FuelMath
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideOrigin
import com.arunprakashg.pitwall.ui.common.EconomyText
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The gauge's drop over the ride in litres, by what 1% holds on that bike ([GaugePoint]); null without a reading. */
val Ride.gaugeLitres: Double? get() = fuelUsedPct?.let { it * GaugePoint.litres(this) }

/**
 * What a ride burned and what it cost. The gauge reads in whole percent (0.11 L a step), so a
 * short ride's drop is mostly rounding: below [MIN_GAUGE_PCT] the litres come from the distance
 * and the bike's own average economy instead. The price comes from [FuelPrice]. Either way it is an
 * estimate, and is shown as one; only a fill-up the rider entered is money known to be spent.
 *
 * [atKmpl] is the economy the litres were worked out at, or null when the gauge gave them.
 */
data class FuelCost(val litres: Double?, val price: FuelPrice, val atKmpl: Double? = null) {
    val costRs: Double? get() = litres?.let { it * price.perLitre }

    companion object {
        const val MIN_GAUGE_PCT = 3

        fun litres(r: Ride, kmpl: Double?): Double? {
            if ((r.fuelUsedPct ?: 0) >= MIN_GAUGE_PCT) return r.gaugeLitres
            return kmpl?.takeIf { it > 0 && r.distanceKm > 0 }?.let { r.distanceKm / it }
        }

        /**
         * What the bike returns over the long run, from its own [rides] and [fills]: full tank to full tank when the
         * litres came from the pump, else the gauge over the logbook. A gauge measured against the pump ([GaugePoint])
         * comes first: it is what the rides' litres are worked out with, so the rupees a kilometre and the rupees
         * burned agree. Not the average the cluster shows: that is there only while the bike is connected, and an old
         * ride can't cost more for that.
         */
        fun longRunKmpl(rides: List<Ride>, fills: List<FillUp>): Double? {
            val pump = FuelMath.average(FuelMath.legs(fills).filter { it.measured })
            val gauge = EconomyText.ofRides(rides)
            return if (rides.any { GaugePoint.of(it) != null }) gauge ?: pump else pump ?: gauge
        }

        /** [rides] and [fills] may hold every bike's; only the ones of [r]'s bike count, with the ones that name no bike. A real ride never leans on the demo's. */
        fun of(r: Ride, rides: List<Ride>, fills: List<FillUp>, price: FuelPrice): FuelCost {
            fun own(bike: Long?) = bike == null || bike == r.bikeId
            val kmpl = longRunKmpl(rides.filter { own(it.bikeId) && (r.origin == RideOrigin.DEMO || it.origin != RideOrigin.DEMO) }, fills.filter { own(it.bikeId) })
            return FuelCost(litres(r, kmpl), price, kmpl.takeIf { (r.fuelUsedPct ?: 0) < MIN_GAUGE_PCT })
        }

        /**
         * Rupees of fuel [rides] burned at [price], with [kmpl] from [longRunKmpl]; null when nothing gives a litre
         * figure. The gauge is judged on what it dropped over all of them: picking out the rides where it happened to
         * show [MIN_GAUGE_PCT] would leave out the ones it rounded down.
         */
        fun rupees(rides: List<Ride>, kmpl: Double?, price: FuelPrice): Double? {
            val (read, unread) = rides.partition { it.fuelUsedPct != null }
            val gauge = if (read.sumOf { it.fuelUsedPct!! } >= MIN_GAUGE_PCT) read else emptyList()
            val litres = gauge.mapNotNull { it.gaugeLitres } +
                (if (gauge.isEmpty()) rides else unread).mapNotNull { litres(it, kmpl) }
            return if (litres.isEmpty()) null else litres.sum() * price.perLitre
        }

        /** What was paid at the pump: the fill-ups since [fromMs] the rider entered, or gave the pump's litres for. One read off the gauge is a guess. */
        fun paid(fills: List<FillUp>, fromMs: Long = 0L): Double =
            fills.filter { !it.auto && it.atMs >= fromMs }.sumOf { (it.pricePerLitre ?: 0.0) * it.litres }

        suspend fun of(context: Context, r: Ride): FuelCost {
            val db = PitwallDb.get(context)
            val settings = Settings(context)
            return of(r, db.rides().finished().first(), db.garage().fillUps().first(), FuelPrice.current(settings, db.garage().lastPriced(settings.usualFuel).first()))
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
            // A fill-up spotted from the gauge before the rider ever gave a price was logged at the default: that is no price they paid.
            val paid = lastPriced?.takeIf { it.fuel == fuel && !(it.auto && it.pricePerLitre == DEFAULT_PER_LITRE) }?.pricePerLitre?.let { FuelPrice(it, lastPriced.atMs, Source.FillUp) }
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
