package com.arunprakashg.pitwall.data

import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseKind
import com.arunprakashg.pitwall.data.garage.FillUp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** How much of [Expense] counts so far: [days] of the [ofDays] an insurance covers, or all of it. */
class Counted(val rs: Double, val days: Long? = null, val ofDays: Long? = null)

/**
 * What the bike costs a kilometre, from the first full tank logged with an odometer reading until now.
 *
 * A fill-up is money for riding still to come, so adding them all up would count a tank too many. Up to the last full
 * tank the pump says exactly what was burned; since then it is the distance at the bike's own economy.
 */
class RunningCost(
    val since: LocalDate,
    /** It starts at the very first fill-up logged, and not at a later one that was the first to fill the tank. */
    val fromFirstFill: Boolean,
    val riddenKm: Double,
    /** Null when no fill-up or ride says what the fuel cost. */
    val fuelRs: Double?,
    val otherRs: Double,
    /** Much of [fuelRs] is from the gauge or the average economy, and not from the pump. */
    val estimated: Boolean,
) {
    val spentRs: Double? get() = fuelRs?.plus(otherRs)
    val ready: Boolean get() = riddenKm >= MIN_KM && fuelRs != null
    fun perKm(rs: Double) = rs / riddenKm

    companion object {
        /** One tank over a few kilometres gives a wild figure, so it waits for this many. */
        const val MIN_KM = 500
        /** With more than this part of the distance worked out from the economy, the figure is marked as an estimate. */
        private const val GUESSED_PART = 0.25

        /** All of them one bike's. [odoKm] is its odometer now, [kmpl] what it returns, [perLitre] what a litre costs now. */
        fun of(fills: List<FillUp>, expenses: List<Expense>, odoKm: Double?, kmpl: Double?, perLitre: Double, today: LocalDate): RunningCost? {
            val byTime = fills.sortedBy { it.atMs }
            val withOdo = byTime.filter { it.odoKm != null }
            val first = withOdo.firstOrNull { it.full } ?: withOdo.firstOrNull() ?: return null
            val after = byTime.filter { it.atMs > first.atMs }
            val now = maxOf(odoKm ?: 0.0, withOdo.maxOf { it.odoKm!! })
            val ridden = (now - first.odoKm!!).coerceAtLeast(0.0)
            // Only a tank that was full at both ends says what went in between was burned.
            val lastFull = if (first.full) after.lastOrNull { it.full && it.odoKm != null && it.odoKm!! >= first.odoKm!! } else null
            val pumped = if (lastFull == null) emptyList() else after.filter { it.atMs <= lastFull.atMs }
            val rest = (now - (lastFull ?: first).odoKm!!).coerceAtLeast(0.0)
            val burnedSince = when {
                rest <= 0 -> 0.0
                kmpl != null && kmpl > 0 -> rest / kmpl * perLitre
                else -> null
            }
            val since = Instant.ofEpochMilli(first.atMs).atZone(ZoneId.systemDefault()).toLocalDate()
            return RunningCost(
                since, fromFirstFill = byTime.first() == first, riddenKm = ridden,
                fuelRs = burnedSince?.plus(pumped.sumOf { it.litres * (it.pricePerLitre ?: perLitre) }),
                otherRs = expenses.sumOf { counted(it, since, today).rs },
                estimated = pumped.any { it.auto || it.pricePerLitre == null } || rest > ridden * GUESSED_PART,
            )
        }

        /**
         * What [e] adds to a figure that runs from [since] to [today]. Insurance is spread over the days it covers;
         * anything else counts in full on its date. With no [since] yet, everything up to today does.
         */
        fun counted(e: Expense, since: LocalDate?, today: LocalDate): Counted {
            if (e.what == ExpenseKind.Insurance) {
                val start = LocalDate.ofEpochDay(e.startDay ?: e.paidDay)
                val end = start.plusMonths((e.months ?: 12).coerceAtLeast(1).toLong())   // the first day it no longer covers
                val whole = ChronoUnit.DAYS.between(start, end)
                val from = if (since != null && since > start) since else start
                val to = minOf(today.plusDays(1), end)
                val days = ChronoUnit.DAYS.between(from, to).coerceAtLeast(0)
                return Counted(e.amountRs * days / whole, days, whole)
            }
            val counts = e.paidOn <= today && (since == null || e.paidOn >= since)
            return Counted(if (counts) e.amountRs else 0.0)
        }
    }
}
