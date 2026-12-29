package com.arunprakashg.pitwall.live

import com.arunprakashg.pitwall.protocol.Telemetry

/** One tyre as the bike last gave it: [live] now, or kept from [atMs], when the bike was on or its sensor awake. */
data class Tyre(val psi: Int, val tempC: Int, val live: Boolean, val atMs: Long) {
    /** Under the rider's own alert level, which the low-tyre alert uses too. */
    fun low(alertPsi: Int) = psi < alertPsi

    companion object {
        /** The front or [rear] tyre; null when the bike has never sent one. The demo never shows the rider's own bike's. */
        fun of(rear: Boolean): Tyre? {
            val psi = (if (rear) Live.tpmsRearPsi else Live.tpmsFrontPsi).intValue
            if (psi > 0) return Tyre(psi, (if (rear) Live.tpmsRearTempC else Live.tpmsFrontTempC).intValue, live = true, atMs = 0L)
            return if (Live.source == Source.Demo) null else (if (rear) LastKnown.rearTyre else LastKnown.frontTyre).reading()
        }
    }

    /** A tyre's last reading, kept for each bike beside the others in [LastKnown]. */
    internal class Kept(val name: String) {
        val psi = androidx.compose.runtime.mutableIntStateOf(Telemetry.UNKNOWN)
        val tempC = androidx.compose.runtime.mutableIntStateOf(Telemetry.UNKNOWN)
        val atMs = androidx.compose.runtime.mutableLongStateOf(0L)

        fun reading() = psi.intValue.takeIf { it > 0 }?.let { Tyre(it, tempC.intValue, live = false, atMs = atMs.longValue) }

        /** True when the reading changed; the time moves on with every frame the sensor still holds for. */
        fun take(newPsi: Int, newTempC: Int, now: Long): Boolean {
            if (newPsi <= 0) return false
            val changed = psi.intValue != newPsi || tempC.intValue != newTempC
            psi.intValue = newPsi
            tempC.intValue = newTempC
            atMs.longValue = now
            return changed
        }

        fun clear() { psi.intValue = Telemetry.UNKNOWN; tempC.intValue = Telemetry.UNKNOWN; atMs.longValue = 0L }
    }
}
