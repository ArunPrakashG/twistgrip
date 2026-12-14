package com.arunprakashg.pitwall.data

import androidx.compose.runtime.mutableIntStateOf

/**
 * The next service, counted from the one the rider logged. The cluster's service byte is only a
 * flag, so the distance comes from the odometer at the last service plus the interval.
 */
data class ServicePlan(val lastKm: Double, val lastMs: Long, val intervalKm: Int) {
    val nextKm: Double get() = lastKm + intervalKm

    fun toGoKm(odoKm: Double): Double = nextKm - odoKm

    /** 0 just after a service, 1 when it is due. */
    fun progress(odoKm: Double): Float = ((odoKm - lastKm) / intervalKm).toFloat().coerceIn(0f, 1f)

    companion object {
        const val SOON_KM = 300.0

        /** Bumped when the rider logs a service, so screens re-read the plan. */
        val changes = mutableIntStateOf(0)

        fun of(s: Settings): ServicePlan? = s.serviceLastKm?.let { ServicePlan(it.toDouble(), s.serviceLastMs, s.serviceIntervalKm) }
    }
}
