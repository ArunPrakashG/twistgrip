package com.arunprakashg.pitwall.live

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import com.arunprakashg.pitwall.protocol.Telemetry

/**
 * The slow-changing readings from the last time the bike was connected, kept across restarts so the
 * garage and health screens have something to show with the bike off. Never fed back into [Live]:
 * alerts and the recorder must only ever see what the bike says now.
 */
object LastKnown {
    private const val PREFS = "last_known"
    private const val WRITE_EVERY_MS = 10_000L

    val odoDeciKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val fuelPct = mutableIntStateOf(Telemetry.UNKNOWN)
    val rangeKm = mutableIntStateOf(Telemetry.UNKNOWN)
    val batteryV = mutableIntStateOf(Telemetry.UNKNOWN)
    val serviceDue = mutableIntStateOf(Telemetry.UNKNOWN)
    /** Wall-clock time of the last reading; 0 = never connected. */
    val atMs = mutableLongStateOf(0L)

    private var prefs: SharedPreferences? = null
    private var wroteMs = 0L

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        odoDeciKm.intValue = p.getInt("odo", Telemetry.UNKNOWN)
        fuelPct.intValue = p.getInt("fuel", Telemetry.UNKNOWN)
        rangeKm.intValue = p.getInt("range", Telemetry.UNKNOWN)
        batteryV.intValue = p.getInt("battery", Telemetry.UNKNOWN)
        serviceDue.intValue = p.getInt("service", Telemetry.UNKNOWN)
        atMs.longValue = p.getLong("at", 0L)
    }

    /** Called for every changed frame from the real bike; unknown values leave the old reading alone. */
    fun offer(odo: Int, fuel: Int, range: Int, battery: Int, service: Int, now: Long = System.currentTimeMillis()) {
        var changed = false
        fun take(state: androidx.compose.runtime.MutableIntState, v: Int) {
            if (v != Telemetry.UNKNOWN && state.intValue != v) { state.intValue = v; changed = true }
        }
        take(odoDeciKm, odo); take(fuelPct, fuel); take(rangeKm, range); take(batteryV, battery); take(serviceDue, service)
        if (!changed) return
        atMs.longValue = now
        if (now - wroteMs >= WRITE_EVERY_MS) flush(now)
    }

    /** The bike is gone: what it said still held at its last frame, at [seenMs], even if nothing had changed for an hour. */
    fun leave(seenMs: Long) {
        if (seenMs > atMs.longValue && odoDeciKm.intValue != Telemetry.UNKNOWN) atMs.longValue = seenMs
        flush()
    }

    /** Write what we have now; called when the link drops so the last seconds are not lost. */
    fun flush(now: Long = System.currentTimeMillis()) {
        val p = prefs ?: return
        wroteMs = now
        p.edit().putInt("odo", odoDeciKm.intValue).putInt("fuel", fuelPct.intValue).putInt("range", rangeKm.intValue)
            .putInt("battery", batteryV.intValue).putInt("service", serviceDue.intValue).putLong("at", atMs.longValue).apply()
    }

    /** Forget everything, for when the bike is unpaired and for a fresh start in tests. */
    fun clear(context: Context) {
        prefs = null
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        for (st in listOf(odoDeciKm, fuelPct, rangeKm, batteryV, serviceDue)) st.intValue = Telemetry.UNKNOWN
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
