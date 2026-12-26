package com.arunprakashg.pitwall.report

import android.content.Context
import com.arunprakashg.pitwall.data.BikeRepository
import com.arunprakashg.pitwall.data.BikeScope
import com.arunprakashg.pitwall.data.ServicePlan
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.data.garage.Expense
import com.arunprakashg.pitwall.data.garage.ExpenseKind
import com.arunprakashg.pitwall.data.garage.FuelMath
import com.arunprakashg.pitwall.data.rides.PitwallDb
import com.arunprakashg.pitwall.live.LastKnown
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the bike's odometer said, and when. */
data class Reading(val atMs: Long, val km: Double) {
    val day: LocalDate get() = day(atMs)
}

/** A service the owner logged: [km] is known when the odometer was read that day, or typed with it. */
data class ServiceDone(val day: LocalDate, val km: Double?, val what: String)

private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

/**
 * What the phone holds on the active bike that a buyer or a workshop may want to see. Routes, places, speeds and crash
 * checks aren't read here at all, so no switch can let them out.
 */
class BikeHistory(
    val bike: String,
    val readings: List<Reading>,
    val services: List<ServiceDone>,
    /** Between full tanks the owner logged litres for; null without two of them. */
    val kmpl: Double?, val kmplOverKm: Double, val fillUps: Int,
    /** Tyres, repairs and parts, newest first. Never insurance. */
    val spending: List<Expense>,
    val owner: String,
) {
    /** The most whole days that went by with no reading. */
    val longestGapDays: Long get() = readings.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.day, b.day) }.maxOrNull() ?: 0

    /** Where the odometer read less than it had before: another cluster, or something a buyer should ask about. */
    val drops: List<Reading> get() = readings.zipWithNext { a, b -> b.takeIf { b.km < a.km - DROP_KM } }.filterNotNull()

    companion object {
        /** The odometer reads in tenths, and a ride's first and last readings can cross over by one. */
        private const val DROP_KM = 1.0
        private val SPENDING = setOf(ExpenseKind.Tyres, ExpenseKind.Repairs, ExpenseKind.Parts)

        suspend fun read(context: Context, scope: BikeScope): BikeHistory {
            val db = PitwallDb.get(context)
            val settings = Settings(context)
            val fills = db.garage().fillUps().first().filter { scope.own(it.bikeId) }
            val expenses = db.expenses().all().first().filter { scope.own(it.bikeId) }

            val readings = ArrayList<Reading>()
            db.rides().odometers().filter { scope.own(it.bikeId) }.forEach { readings += Reading(it.startMs, it.firstKm); readings += Reading(it.endMs, it.lastKm) }
            fills.forEach { f -> f.odoKm?.let { readings += Reading(f.atMs, it) } }
            val last = LastKnown.odoDeciKm.intValue
            if (last != Telemetry.UNKNOWN && LastKnown.atMs.longValue > 0) readings += Reading(LastKnown.atMs.longValue, last / 10.0)
            readings.sortBy { it.atMs }

            // The odometer that day, from whatever read it last.
            val byDay = readings.associate { it.day to it.km }
            val services = expenses.filter { it.what == ExpenseKind.Service }.map { ServiceDone(it.paidOn, byDay[it.paidOn], it.note ?: "Service") }.toMutableList()
            ServicePlan.of(settings)?.takeIf { it.lastMs > 0 }?.let { p ->
                val on = day(p.lastMs)
                val same = services.indexOfFirst { it.day == on }
                if (same < 0) services += ServiceDone(on, p.lastKm, "Service") else services[same] = services[same].copy(km = p.lastKm)
            }

            val legs = FuelMath.legs(fills).filter { it.measured }
            return BikeHistory(
                bike = BikeRepository.modelFlow.value.name,
                readings = readings, services = services.sortedByDescending { it.day },
                kmpl = FuelMath.average(legs), kmplOverKm = legs.sumOf { it.km }, fillUps = legs.sumOf { it.fills },
                spending = expenses.filter { it.what in SPENDING }, owner = settings.riderName.trim(),
            )
        }
    }
}

/** What the owner chose to put in. The amounts and the name start off. */
data class ReportChoice(
    val odometer: Boolean = true, val services: Boolean = true, val economy: Boolean = true, val spending: Boolean = false, val name: Boolean = false,
)
