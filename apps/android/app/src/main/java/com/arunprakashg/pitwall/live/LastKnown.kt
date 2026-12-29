package com.arunprakashg.pitwall.live

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.data.PerBike
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Telemetry

/**
 * The slow-changing readings from the last time the bike was connected, kept across restarts so the
 * garage and health screens have something to show with the bike off. Kept for each of the rider's bikes,
 * and shown for the active one. Never fed back into [Live]: alerts and the recorder must only ever see
 * what the bike says now.
 */
object LastKnown {
    private const val PREFS = "last_known"
    private const val WRITE_EVERY_MS = 10_000L
    private val NAMES = setOf("odo", "fuel", "bars", "range", "battery", "service", "at", "front_psi", "front_temp", "front_at", "rear_psi", "rear_temp", "rear_at")

    val odoDeciKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val fuelPct = mutableIntStateOf(Telemetry.UNKNOWN)
    /** A scooter's fuel, which it sends as bars. */
    val fuelBars = mutableIntStateOf(Telemetry.UNKNOWN)
    val rangeKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val batteryV = mutableIntStateOf(Telemetry.UNKNOWN)
    val serviceDue = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Wall-clock time of the last reading; 0 = never connected. */
    val atMs = mutableLongStateOf(0L)

    /** The tyres keep a time of their own: their sensors sleep until the wheels turn, so they can be older than the rest. */
    internal val frontTyre = Tyre.Kept("front")
    internal val rearTyre = Tyre.Kept("rear")
    private val tyres = listOf(frontTyre, rearTyre)

    private var prefs: SharedPreferences? = null
    /** Whose readings these are: [Settings.bikeId]. */
    private var bike = 0L
    private var wroteMs = 0L

    /** Shows what the active bike last said, first keeping what the one before it did. Safe to call again. */
    @Synchronized
    fun follow(context: Context) {
        val now = Settings(context).bikeId
        if (prefs != null && now == bike) return
        flush()
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        PerBike.give(p, now) { it in NAMES }
        bike = now
        odoDeciKm.intValue = p.getInt(own("odo"), Telemetry.UNKNOWN)
        fuelPct.intValue = p.getInt(own("fuel"), Telemetry.UNKNOWN)
        fuelBars.intValue = p.getInt(own("bars"), Telemetry.UNKNOWN)
        rangeKm.intValue = p.getInt(own("range"), Telemetry.UNKNOWN)
        batteryV.intValue = p.getInt(own("battery"), Telemetry.UNKNOWN)
        serviceDue.intValue = p.getInt(own("service"), Telemetry.UNKNOWN)
        atMs.longValue = p.getLong(own("at"), 0L)
        for (t in tyres) {
            t.psi.intValue = p.getInt(own("${t.name}_psi"), Telemetry.UNKNOWN)
            t.tempC.intValue = p.getInt(own("${t.name}_temp"), Telemetry.UNKNOWN)
            t.atMs.longValue = p.getLong(own("${t.name}_at"), 0L)
        }
        wroteMs = 0L
    }

    /** When bike [bikeId] last sent something, whether or not it is the active one; null when it never did. */
    fun savedAt(context: Context, bikeId: Long): Long? =
        if (bikeId == bike && atMs.longValue > 0) atMs.longValue
        else context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(PerBike.key("at", bikeId), 0L).takeIf { it > 0 }

    private fun own(name: String) = PerBike.key(name, bike)

    /** Called for every changed frame from the real bike; unknown values leave the old reading alone. */
    @Synchronized
    fun offer(odo: Int, fuel: Int, range: Int, battery: Int, service: Int, now: Long = System.currentTimeMillis(), bars: Int = Telemetry.UNKNOWN) {
        var changed = false
        fun take(state: androidx.compose.runtime.MutableIntState, v: Int) {
            if (v != Telemetry.UNKNOWN && state.intValue != v) { state.intValue = v; changed = true }
        }
        take(odoDeciKm, odo); take(fuelPct, fuel); take(fuelBars, bars); take(rangeKm, range); take(batteryV, battery); take(serviceDue, service)
        if (!changed) return
        atMs.longValue = now
        if (now - wroteMs >= WRITE_EVERY_MS) flush(now)
    }

    /** The bike is gone: what it said still held at its last frame, at [seenMs], even if nothing had changed for an hour. */
    @Synchronized
    fun leave(seenMs: Long) {
        if (seenMs > atMs.longValue && odoDeciKm.intValue != Telemetry.UNKNOWN) atMs.longValue = seenMs
        flush()
    }

    /** The tyres as the real bike has them now, with each frame like [offer]; one it doesn't know keeps its old reading. */
    @Synchronized
    fun offerTyres(frontPsi: Int, frontTempC: Int, rearPsi: Int, rearTempC: Int, now: Long = System.currentTimeMillis()) {
        val front = frontTyre.take(frontPsi, frontTempC, now)
        val rear = rearTyre.take(rearPsi, rearTempC, now)
        if ((front || rear) && now - wroteMs >= WRITE_EVERY_MS) flush(now)
    }

    /** Write what we have now; called when the link drops so the last seconds are not lost. */
    @Synchronized
    fun flush(now: Long = System.currentTimeMillis()) {
        val p = prefs ?: return
        wroteMs = now
        val e = p.edit()
        for (t in tyres) e.putInt(own("${t.name}_psi"), t.psi.intValue).putInt(own("${t.name}_temp"), t.tempC.intValue).putLong(own("${t.name}_at"), t.atMs.longValue)
        e.putInt(own("odo"), odoDeciKm.intValue).putInt(own("fuel"), fuelPct.intValue).putInt(own("bars"), fuelBars.intValue).putInt(own("range"), rangeKm.intValue)
            .putInt(own("battery"), batteryV.intValue).putInt(own("service"), serviceDue.intValue).putLong(own("at"), atMs.longValue).apply()
    }

    /** The fuel in percent and the range in km [bikeId] last gave, as kept; for what draws without the app's screen. */
    fun savedFuel(context: Context, bikeId: Long): Pair<Int?, Int?> {
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun read(name: String) = p.getInt(PerBike.key(name, bikeId), Telemetry.UNKNOWN).takeIf { it != Telemetry.UNKNOWN }
        return read("fuel") to read("range")
    }

    /** The same for a scooter, in bars. */
    fun savedBars(context: Context, bikeId: Long): Int? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(PerBike.key("bars", bikeId), Telemetry.UNKNOWN).takeIf { it != Telemetry.UNKNOWN }

    /** The active bike is unpaired: what it last said goes. The other bikes' readings stay. */
    @Synchronized
    fun forget(context: Context) {
        follow(context)
        unknown()
        flush()
    }

    /** Every bike's readings gone and nothing loaded, for a fresh start in tests. */
    @Synchronized
    internal fun clear(context: Context) {
        prefs = null
        bike = 0L
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        unknown()
    }

    private fun unknown() {
        for (st in listOf(odoDeciKm, fuelPct, fuelBars, rangeKm, batteryV, serviceDue)) st.intValue = Telemetry.UNKNOWN
        tyres.forEach { it.clear() }
        atMs.longValue = 0L
        wroteMs = 0L
    }

    /** "2 h ago", "3 days ago"; null when never read. */
    fun ago(now: Long = System.currentTimeMillis()): String? {
        val at = atMs.longValue.takeIf { it > 0 } ?: return null
        val min = ((now - at) / 60_000).coerceAtLeast(0)
        return when {
            min < 1 -> "just now"
            min < 60 -> "$min min ago"
            min < 48 * 60 -> "${min / 60} h ago"
            else -> "${min / (24 * 60)} days ago"
        }
    }
}
