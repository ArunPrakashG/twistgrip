package com.arunprakashg.pitwall.rides

import com.arunprakashg.pitwall.alerts.BreakReminder
import com.arunprakashg.pitwall.data.FuelCost
import com.arunprakashg.pitwall.data.FuelPrice
import com.arunprakashg.pitwall.data.garage.FillUp
import com.arunprakashg.pitwall.data.rides.Fix
import com.arunprakashg.pitwall.data.rides.LongTrip
import com.arunprakashg.pitwall.data.rides.Ride
import com.arunprakashg.pitwall.data.rides.RideDao
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The day a ride belongs to: the one it set off on, so one past midnight stays with the evening before. */
val Ride.day: Long get() = Instant.ofEpochMilli(startMs).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()

/** One day of a long trip, and its rides, oldest first. */
class TripDay(val day: Long, val rides: List<Ride>) {
    val km: Double get() = rides.sumOf { it.distanceKm }
    val ridingS: Long get() = rides.sumOf { it.durationS }
    val date: LocalDate get() = LocalDate.ofEpochDay(day)
}

/** What a day's readings say: where each ride went, and the longest stretch without a break. */
class DayTrack(val lines: List<List<Fix>>, val noRoute: Int, val longestS: Long?)

/** The fuel a trip used, what it cost, and what that is based on. */
class TripFuel(val litres: Double, val rs: Double, val basis: String)

object LongTrips {
    /** A trip can't be longer than this: past it, it is a season and not a trip. */
    const val MOST_DAYS = 60L
    /** Points kept of each ride's line: plenty for a drawing the width of a phone. */
    private const val POINTS = 400

    fun days(rides: List<Ride>, from: Long, to: Long): List<TripDay> =
        rides.filter { it.endMs != null && it.day in from..to }.groupBy { it.day }.toSortedMap().map { (d, r) -> TripDay(d, r.sortedBy { it.startMs }) }

    fun days(t: LongTrip, rides: List<Ride>) = days(rides, t.firstDay, t.lastDay).filter { t.has(it.day) }

    /** "18 to 20 Dec 2026", "30 Dec 2026 to 2 Jan 2027", "18 Dec 2026"; [year] is left out of this year's when false. */
    fun span(from: Long, to: Long, year: Boolean = true): String {
        val a = LocalDate.ofEpochDay(from); val b = LocalDate.ofEpochDay(to)
        fun f(d: LocalDate, p: String) = d.format(DateTimeFormatter.ofPattern(p, Locale.UK))
        val end = f(b, if (year) "d MMM yyyy" else "d MMM")
        return when {
            a == b -> end
            a.year != b.year -> "${f(a, "d MMM yyyy")} to ${f(b, "d MMM yyyy")}"
            a.month != b.month -> "${f(a, "d MMM")} to $end"
            else -> "${a.dayOfMonth} to $end"
        }
    }

    fun title(t: LongTrip) = t.name.ifBlank { span(t.firstDay, t.lastDay, year = false) }

    /** Reads a day's rides. Run off the main thread. */
    suspend fun track(dao: RideDao, day: TripDay): DayTrack {
        val lines = day.rides.map { r -> thin(dao.line(r.id)) }
        val moving = day.rides.flatMap { dao.movingAt(it.id, BreakReminder.MOVING_KMH) }
        return DayTrack(lines.filter { it.size > 1 }, lines.count { it.size < 2 }, longest(moving))
    }

    private fun thin(all: List<Fix>): List<Fix> {
        val step = (all.size + POINTS - 1) / POINTS
        return if (step <= 1) all else all.filterIndexed { i, _ -> i % step == 0 || i == all.lastIndex }
    }

    /** The longest stretch in [moving] without a real stop, by the break reminder's rule, in seconds; null with no readings. */
    private fun longest(moving: List<Long>): Long? {
        if (moving.isEmpty()) return null
        var since = moving.first(); var last = since; var best = 0L
        for (t in moving) {
            if (t - last >= BreakReminder.REST_MS) since = t
            last = t
            best = maxOf(best, t - since)
        }
        return best / 1000
    }

    /** The fuel [rides] used, priced at what the fill-ups on the way cost, or at [now] when there were none; null when nothing gives a litre figure. */
    fun fuel(rides: List<Ride>, fills: List<FillUp>, kmpl: Double?, now: FuelPrice): TripFuel? {
        if (rides.isEmpty()) return null
        val litres = FuelCost.rupees(rides, kmpl, now.copy(perLitre = 1.0)) ?: return null
        val days = rides.map { it.day }.toSet()
        val priced = fills.filter { f -> f.pricePerLitre != null && f.litres > 0 && Instant.ofEpochMilli(f.atMs).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() in days }
        val each = if (priced.isEmpty()) now.perLitre else priced.sumOf { it.litres * it.pricePerLitre!! } / priced.sumOf { it.litres }
        val from = if (rides.sumOf { it.fuelUsedPct ?: 0 } >= FuelCost.MIN_GAUGE_PCT) "the gauge" else "the distance"
        val basis = when (priced.size) {
            0 -> "From $from, at your usual price"
            1 -> "From 1 fill-up on the way and $from"
            else -> "From ${priced.size} fill-ups on the way and $from"
        }
        return TripFuel(litres, litres * each, basis)
    }
}
