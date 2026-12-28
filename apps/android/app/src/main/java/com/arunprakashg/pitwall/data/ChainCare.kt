package com.arunprakashg.pitwall.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import com.arunprakashg.pitwall.alerts.Watch
import com.arunprakashg.pitwall.data.garage.AlertKind
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.Telemetry
import org.json.JSONArray
import org.json.JSONObject

/** One time the chain was lubed. [atMs] is 0 when an older version kept only the odometer. */
data class Lube(val atMs: Long, val km: Double) {
    companion object {
        /** The list as kept, the latest on the odometer first. */
        fun parse(s: String): List<Lube> = runCatching {
            val a = JSONArray(s)
            List(a.length()) { a.getJSONObject(it).run { Lube(getLong("at"), getDouble("km")) } }.sortedByDescending { it.km }
        }.getOrDefault(emptyList())

        fun write(all: List<Lube>): String = JSONArray().apply { all.forEach { put(JSONObject().put("at", it.atMs).put("km", it.km)) } }.toString()
    }
}

/**
 * The active bike's chain: the lubes the rider logged, latest first, and how far apart they should be. The bike
 * knows nothing about its chain, so all of it is counted on the odometer.
 */
data class ChainCare(val lubes: List<Lube>, val everyKm: Int) {
    val last: Lube? get() = lubes.firstOrNull()

    /** How far each lube came after the one before it, oldest first. */
    val gaps: List<Double> get() = lubes.zipWithNext { later, earlier -> later.km - earlier.km }.reversed()

    fun late(gapKm: Double) = gapKm > everyKm * LATE

    fun sinceKm(odoKm: Double): Double? = last?.let { (odoKm - it.km).coerceAtLeast(0.0) }
    fun toGoKm(odoKm: Double): Double? = sinceKm(odoKm)?.let { everyKm - it }

    /** "5 of the last 6 on time"; null until there are two lubes to measure between. */
    fun onTime(of: Int = SHOWN): String? {
        val recent = gaps.takeLast(of).ifEmpty { return null }
        val good = recent.count { !late(it) }
        return if (recent.size == 1) (if (good == 1) "The last one was on time" else "The last one was late") else "$good of the last ${recent.size} on time"
    }

    companion object {
        /** The alert comes when the distance is up, so a lube within a tenth of it more is still on time. */
        private const val LATE = 1.1
        /** Lubes the charts and the count look back on. */
        const val SHOWN = 6
        const val SOON_KM = 100
        /** What "Remind me in 50 km" waits for. */
        const val AGAIN_KM = 50
        val STEPS = listOf(300, 400, 500, 600, 800)
        /** The same choice for a rider who thinks in miles. */
        val STEPS_MI = listOf(200, 250, 300, 400, 500)
        val RANGE = 100..5_000

        /** Bumped when a lube or the distance changes, so screens read it again. */
        val changes = mutableIntStateOf(0)

        fun of(s: Settings) = ChainCare(s.chainLubes, s.chainLubeIntervalKm)

        /** Keeps [new], in place of [old] when the rider changed one. */
        fun save(context: Context, new: Lube, old: Lube? = null) = keep(context) { all -> all.filterNot { it == old || kotlin.math.abs(it.km - new.km) < 1 } + new }

        fun remove(context: Context, lube: Lube) = keep(context) { it - lube }

        fun setEvery(context: Context, km: Int) {
            val s = Settings(context)
            if (km == s.chainLubeIntervalKm) return
            s.chainLubeIntervalKm = km
            // The reminder was for the old distance.
            s.chainAlertedFor = -1f
            s.chainRemindAtKm = -1f
            Watch.clearNotice(context, AlertKind.CHAIN_LUBE)
            changes.intValue++
        }

        /** "Lubed it" on the reminder: now, at the odometer the bike last gave. */
        fun lubedNow(context: Context) {
            val odo = Live.ownOdoDeciKm()
            if (odo != Telemetry.UNKNOWN) save(context, Lube(System.currentTimeMillis(), odo / 10.0))
        }

        /** "Remind me in 50 km" on the reminder. */
        fun remindAgain(context: Context) {
            val odo = Live.ownOdoDeciKm()
            if (odo != Telemetry.UNKNOWN) Settings(context).chainRemindAtKm = odo / 10f + AGAIN_KM
            Watch.clearNotice(context, AlertKind.CHAIN_LUBE)
        }

        private fun keep(context: Context, edit: (List<Lube>) -> List<Lube>) {
            val s = Settings(context)
            s.chainLubes = edit(s.chainLubes)
            Watch.clearNotice(context, AlertKind.CHAIN_LUBE)
            changes.intValue++
        }
    }
}
