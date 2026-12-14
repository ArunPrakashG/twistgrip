package com.arunprakashg.pitwall.health

import android.content.Context
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.live.Live
import com.arunprakashg.pitwall.protocol.EngineTemp
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlin.math.abs

/**
 * Settles the engine-temperature offset with a cold start: after the bike has stood for hours,
 * the engine sits at air temperature, so the right offset turns the raw byte into roughly the air
 * temperature the rider reads off a weather app. The two candidates are 15 °C apart, so at most
 * one can land within [FIT_C]; when neither does, the engine was probably still warm.
 */
object EngineTempCheck {
    const val FIT_C = 6
    const val DEFAULT_AIR_C = 25
    const val AIR_MIN_C = -10
    const val AIR_MAX_C = 50

    /** The rider's confirmed offset, read at start-up so every screen uses it. */
    fun load(context: Context) {
        val confirmed = Settings(context).engineTempOffset
        EngineTemp.offset = confirmed ?: EngineTemp.OFFSET_A
        EngineTemp.confirmed = confirmed != null
    }

    /** The offset that fits [raw] at [airC], or null when neither does. */
    fun judge(raw: Int, airC: Int): Int? = listOf(EngineTemp.OFFSET_A, EngineTemp.OFFSET_B).firstOrNull { abs(raw - it - airC) <= FIT_C }

    fun confirm(context: Context, offset: Int, raw: Int, airC: Int, nowMs: Long = System.currentTimeMillis()) {
        val s = Settings(context)
        s.engineTempOffset = offset
        s.engineTempCheck = "$nowMs:$raw:$airC"
        apply(offset, confirmed = true)
    }

    fun forget(context: Context) {
        val s = Settings(context)
        s.engineTempOffset = null
        s.engineTempCheck = ""
        apply(EngineTemp.OFFSET_A, confirmed = false)
    }

    /** The last check as (atMs, raw, airC), or null. */
    fun last(context: Context): Triple<Long, Int, Int>? =
        Settings(context).engineTempCheck.split(':').takeIf { it.size == 3 }
            ?.let { (a, r, t) -> Triple(a.toLongOrNull() ?: return null, r.toIntOrNull() ?: return null, t.toIntOrNull() ?: return null) }

    private fun apply(offset: Int, confirmed: Boolean) {
        EngineTemp.offset = offset
        EngineTemp.confirmed = confirmed
        val raw = Live.engineTempRaw.intValue
        if (raw != Telemetry.UNKNOWN) Live.engineTempC.intValue = EngineTemp.celsius(raw)
    }
}
