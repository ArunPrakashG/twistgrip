package com.arunprakashg.pitwall.live

import com.arunprakashg.pitwall.alerts.Watch

/**
 * What the battery reading says. One rule for the alerts, the cockpit, Garage and Health, so they never disagree.
 * The bike sends whole volts only.
 */
enum class Charge {
    /** No reading. */
    Unknown,
    /** Engine off, and the battery is holding. */
    Resting,
    /** Engine off, and the battery is weak. */
    Low,
    /** Cranking or idling under 13 V. Neither says whether it charges, so this is no verdict. */
    Running,
    Charging,
    NotCharging;

    companion object {
        /** The verdict on one reading. A single reading can be a dip, so [ChargeRule] or the caller waits before acting on a bad one. */
        fun of(volts: Int, rpm: Int): Charge = when {
            volts <= 0 || rpm < 0 -> Unknown
            rpm == 0 -> if (volts <= Watch.WEAK_V) Low else Resting
            rpm < Watch.ENGINE_RUNNING_RPM -> Running
            volts >= Watch.CHARGED_V -> Charging
            rpm > Watch.CHARGING_RPM -> NotCharging
            else -> Running
        }
    }
}

/**
 * [Charge] over time, with the waits the alerts use: a bad reading counts once it has held, and a battery found not
 * charging stays so until it has charged again for a moment. Easing to idle isn't a recovery.
 */
class ChargeRule {
    private var last = Charge.Unknown
    private var sinceMs = 0L
    private var shown = Charge.Unknown

    fun push(volts: Int, rpm: Int, nowMs: Long): Charge {
        val now = Charge.of(volts, rpm)
        if (now != last) { last = now; sinceMs = nowMs }
        val held = nowMs - sinceMs
        shown = when {
            now == Charge.Unknown -> Charge.Unknown
            shown == Charge.NotCharging -> if (now == Charge.Charging && held >= RECOVERED_MS) Charge.Charging else Charge.NotCharging
            now == Charge.NotCharging -> if (held >= Watch.NOT_CHARGING_MS) Charge.NotCharging else Charge.Running
            now == Charge.Low -> if (held >= Watch.WEAK_BATTERY_MS) Charge.Low else Charge.Resting
            else -> now
        }
        return shown
    }

    fun reset() { last = Charge.Unknown; sinceMs = 0L; shown = Charge.Unknown }

    companion object {
        /** How long a recovered reading has to hold. */
        const val RECOVERED_MS = 5_000L
    }
}
