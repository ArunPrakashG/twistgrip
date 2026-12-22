package com.arunprakashg.pitwall.alerts

import com.arunprakashg.pitwall.data.BikeLog
import com.arunprakashg.pitwall.data.GaugePoint
import com.arunprakashg.pitwall.data.Settings
import com.arunprakashg.pitwall.protocol.Telemetry
import kotlin.math.roundToInt

/**
 * Spots a fill-up from the fuel reading; [Watch] logs it. The sender reads high on the side stand,
 * so a level is only compared with the last one taken the same way (upright or on the stand);
 * both baselines are kept in Settings so a fill-up with the app closed or the link down is still
 * caught at the next key-on. Driven by [Watch] from the real bike only.
 *
 * Only a settled level counts, for the baseline and for the fill-up: one that holds within a point
 * for [HOLD_MS], in one position, either parked or moving the whole time. Readings while the
 * gauge settles after key-on, while the stand goes up or down, or a reading that rises and falls
 * back, never hold that long, so they move nothing. Riding off straight from the pump still counts:
 * the new level holds on the move, and the gauge is steady while riding.
 */
object FuelJump {
    private const val TAG = "FuelJump"
    /** 15% of an 11 L tank is about 1.7 L; a settled level wanders less than that. */
    const val MIN_PTS = 15
    /** A jump to this level or above is taken as a brimmed tank. */
    const val FULL_PCT = 95
    /** How long a level has to hold before it counts. */
    const val HOLD_MS = 20_000L
    private const val WOBBLE_PTS = 1

    class Jump(val fromPct: Int, val toPct: Int, val atMs: Long, private val pointLitres: Double) {
        /** What the jump says went in, to the nearest half litre. */
        val litres: Double get() = ((toPct - fromPct) * pointLitres * 2).roundToInt() / 2.0
        val full: Boolean get() = toPct >= FULL_PCT
    }

    /** The level being watched to see if it holds. */
    private var level = -1
    private var levelOnStand = false
    private var levelMoving = false
    private var levelSinceMs = 0L
    private var levelCounted = false

    /** After the key-off event the module streams for about a minute more; those readings are not a level. */
    private var keyOff = false

    /** Forgets the level being watched, as after the link drops. The baselines stay. */
    @Synchronized
    fun reset() { level = -1; levelCounted = false }

    /** The cluster said the key went off: ignore readings until it comes back on. */
    @Synchronized
    fun onKeyOff() { keyOff = true; reset() }

    /** The key is on again (the cluster restarted or the engine runs). */
    @Synchronized
    fun onKeyOn() { if (keyOff) { keyOff = false; reset() } }

    /** One reading. Returns the fill-up it spots, if any. */
    @Synchronized
    internal fun onFrame(s: Settings, fuel: Int, stand: Int, speed: Int, now: Long): Jump? {
        if (keyOff || fuel == Telemetry.UNKNOWN || stand == Telemetry.UNKNOWN) return null
        val onStand = stand == 1
        val moving = speed > 0
        if (level < 0 || onStand != levelOnStand || moving != levelMoving || kotlin.math.abs(fuel - level) > WOBBLE_PTS || now < levelSinceMs) {
            level = fuel; levelOnStand = onStand; levelMoving = moving; levelSinceMs = now; levelCounted = false
            return null
        }
        if (levelCounted || now - levelSinceMs < HOLD_MS) return null
        levelCounted = true
        return settled(s, fuel, onStand, levelSinceMs)
    }

    private fun settled(s: Settings, fuel: Int, onStand: Boolean, sinceMs: Long): Jump? {
        val base = if (onStand) s.fuelBaselineStand else s.fuelBaselineUpright
        fun keep(v: Int) { if (onStand) s.fuelBaselineStand = v else s.fuelBaselineUpright = v }
        keep(fuel)
        if (base < 0 || fuel - base < MIN_PTS) return null
        BikeLog.i(TAG, "$base% -> $fuel% (${if (onStand) "stand" else "upright"}, settled)")
        // The other baseline is from before the fill-up too; let it start over rather than jump again.
        if (onStand) s.fuelBaselineUpright = -1 else s.fuelBaselineStand = -1
        return Jump(base, fuel, sinceMs, GaugePoint.litres(s))
    }
}
