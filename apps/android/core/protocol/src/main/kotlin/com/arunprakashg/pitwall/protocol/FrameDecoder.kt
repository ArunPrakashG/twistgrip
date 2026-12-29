package com.arunprakashg.pitwall.protocol

import com.arunprakashg.pitwall.protocol.Frame.u16
import com.arunprakashg.pitwall.protocol.Frame.u24
import com.arunprakashg.pitwall.protocol.Frame.u8
import com.arunprakashg.pitwall.protocol.Telemetry.Companion.UNKNOWN

/**
 * Decodes plain (already un-XORed) frames into a [Telemetry]. No allocation on the
 * 5A 10/11/12/5F paths, which carry nearly all traffic.
 */
object FrameDecoder {

    /** Merge [f] into [t]. Returns false for unknown, short or corrupt frames, leaving [t] untouched. */
    fun decode(f: ByteArray, t: Telemetry, nowMs: Long, model: ModelProfile = Models.DEFAULT): Boolean {
        if (f.size != Frame.SIZE) return false
        t.changed = 0L
        val handled = if (model.frames == ModelProfile.Frames.SCOOTER && u8(f, 0) == Frame.START_BIKE) scooter(f, t, model) else when (u8(f, 0)) {
            Frame.START_BIKE -> when (u8(f, 1)) {
                Frame.ID_LIVE -> Frame.checksumOk(f) && live(f, t, model)
                Frame.ID_STATUS -> Frame.checksumOk(f) && if (model.frames == ModelProfile.Frames.RONIN) roninStatus(f, t, model) else status(f, t, model)
                Frame.ID_TRIP -> Frame.checksumOk(f) && trip(f, t, model)
                Frame.ID_ENGINE -> model.frames == ModelProfile.Frames.RONIN && Frame.checksumOk(f) && engine(f, t)
                Frame.ID_TPMS -> Frame.checksumOk(f) && tpms(f, t, model)
                Frame.ID_VIN -> vin(f, t)            // no checksum on this frame
                else -> false
            }
            Frame.START_CLUSTER -> when (u8(f, 1)) {
                Frame.ID_CLUSTER_MAC -> clusterMac(f, t)   // no checksum on this frame
                else -> false
            }
            else -> false
        }
        if (handled) {
            t.updatedAtMs = nowMs
            if (t.changed != 0L) t.version++
        }
        return handled
    }

    private fun live(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        t.set(Field.SPEED_KMH, u8(f, 2))
        t.set(Field.ODO_DECI_KM, u24(f, 3))
        t.set(Field.FUEL_PCT, u8(f, 6))
        t.set(Field.TOP_SPEED_KMH, u8(f, 9))
        t.set(Field.THROTTLE_PCT, if (model.frames == ModelProfile.Frames.RONIN) u8(f, 10) / 2 else u8(f, 10))
        t.set(Field.HANDLEBAR, Handlebar.of(u8(f, 11), model))
        t.set(Field.ZERO_TO_60_DECI_S, u8(f, 12).let { if (it == 0xFF) UNKNOWN else it })
        t.set(Field.AVG_KMPL, u8(f, 13))
        t.set(Field.RPM, u16(f, 16))
        return true
    }

    private fun status(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        val sw = u8(f, 3)
        val lights = u8(f, 17)
        t.set(Field.SENSOR_FAULTS, u8(f, 2))
        t.set(Field.BRAKE, if (sw and 0x02 != 0) 1 else 0)
        t.set(Field.SIDE_STAND_DOWN, if (sw and 0x40 != 0) 1 else 0)
        t.set(Field.KILL_SWITCH_OFF, if (sw and 0x80 != 0) 1 else 0)
        t.set(Field.SERVICE_DUE, u8(f, 4))
        t.set(Field.GEAR, gear(u8(f, 5), model))
        t.set(Field.BATTERY_V, u8(f, 6))
        t.set(Field.CLUSTER_SW, u8(f, 7))
        t.set(Field.MIL, if (u8(f, 10) == 32) 1 else 0)
        t.set(Field.INDICATOR, u8(f, 12).let { if (it in 1..3) it else Indicator.OFF })
        t.set(Field.ENGINE_TEMP_RAW, u8(f, 13))
        t.set(Field.RIDE_MODE, rideMode(lights and 0x0F, model))
        t.set(Field.BACKLIGHT_PCT, (lights shr 4) * 10)
        return true
    }

    /**
     * The Ronin's 5A 11. The kill switch and the sensor faults are left unknown: which way round the switch reads, and the
     * order of the fault bits, need a real bike.
     */
    private fun roninStatus(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        val sw = u8(f, 3)
        val telltales = u8(f, 13)
        val lights = u8(f, 17)
        val left = telltales and 0x02 != 0
        val right = telltales and 0x04 != 0
        t.set(Field.BRAKE, if (sw and 0x02 != 0) 1 else 0)
        t.set(Field.SIDE_STAND_DOWN, if (sw and 0x40 != 0) 1 else 0)
        t.set(Field.SERVICE_DUE, u8(f, 4))
        t.set(Field.GEAR, gear(u8(f, 5) and 0x0F, model))   // the high half is a shift hint
        t.set(Field.CLUSTER_SW, u8(f, 7))
        t.set(Field.MIL, if (u8(f, 10) and 0x20 != 0) 1 else 0)
        t.set(Field.INDICATOR, if (left && right) Indicator.HAZARD else if (left) Indicator.LEFT else if (right) Indicator.RIGHT else Indicator.OFF)
        val mode = lights and 0x0F
        if (mode <= 3) t.set(Field.RIDE_MODE, mode)
        t.set(Field.BACKLIGHT_PCT, (lights shr 4) * 10)
        return true
    }

    /** The Ronin's 5A 18: battery in 0.1 V and engine temperature as °C + 40, kept here the way the other bikes send them. */
    private fun engine(f: ByteArray, t: Telemetry): Boolean {
        t.set(Field.BATTERY_V, (u8(f, 11) + 5) / 10)
        t.set(Field.ENGINE_TEMP_RAW, (u8(f, 8) - EngineTemp.OFFSET_B + EngineTemp.offset).coerceAtLeast(0))
        return true
    }

    /** The scooters send no checksum: the revs run into its place. So a frame counts only when every value could be true. */
    private fun scooter(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        if (u8(f, 19) != 0xFF) return false
        return when (u8(f, 1)) {
            Frame.ID_LIVE -> scooterLive(f, t, model)
            Frame.ID_STATUS -> {
                t.set(Field.CLUSTER_SW, u8(f, 7))
                if (model.batteryInStatus) deciVolts(u8(f, 6), t)
                true
            }
            Frame.ID_ENGINE -> { deciVolts(u8(f, 11), t); true }
            Frame.ID_VIN -> vin(f, t)
            else -> false
        }
    }

    private fun scooterLive(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        val speed = u8(f, 2)
        val odo = u24(f, 3)
        val throttle = u8(f, 10)
        val rpm = u16(f, 17)
        if (speed > 150 || odo >= 10_000_000 || throttle > 200 || rpm > 12_000) return false
        t.set(Field.SPEED_KMH, speed)
        t.set(Field.ODO_DECI_KM, odo)
        val bars = u8(f, 6) and 0x0F   // the high half is a warning light on some and the backlight on others
        if (bars <= model.fuelBars) t.set(Field.FUEL_BARS, bars)
        t.set(Field.RIDE_MODE, if (u8(f, 8) and 0x0F == 1) 1 else 0)   // 1 power, else eco
        t.set(Field.TOP_SPEED_KMH, u8(f, 9))
        t.set(Field.THROTTLE_PCT, throttle / 2)
        t.set(Field.ZERO_TO_60_DECI_S, u8(f, 13).let { if (it in 1..150) it else UNKNOWN })
        t.set(Field.RPM, rpm)
        return true
    }

    /** A 12 V battery in 0.1 V; anything it could never read is no reading. */
    private fun deciVolts(raw: Int, t: Telemetry) {
        if (raw !in 80..170) return
        t.set(Field.BATTERY_DECI_V, raw)
        t.set(Field.BATTERY_V, (raw + 5) / 10)
    }

    /** 5A 11 byte 5: 0 or 8 is neutral. A number above the bike's top gear is no reading at all. */
    internal fun gear(raw: Int, model: ModelProfile): Int = when (raw) {
        0, 8 -> 0
        in 1..model.gears -> raw
        else -> UNKNOWN
    }

    /** The official app's two maps: premium keeps 0-4 and folds 10 into 4; standard keeps 0-3 and folds 9-12 into 3; anything else is 0. */
    internal fun rideMode(raw: Int, model: ModelProfile): Int =
        if (model.premiumRideModes) when (raw) { in 0..4 -> raw; 10 -> 4; else -> 0 }
        else when (raw) { in 0..3 -> raw; in 9..12 -> 3; else -> 0 }

    private fun trip(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        t.set(Field.RANGE_KM, u16(f, 3).let { if (it == 0xFFFF) UNKNOWN else it })
        t.set(Field.TRIP_DECI_KM, u16(f, 8))
        t.set(Field.TRIP_HOURS, u8(f, 10))
        t.set(Field.TRIP_MINUTES, u8(f, 11))
        t.set(Field.TRIP_KMPL, u8(f, 12))
        t.set(Field.FUEL_COUNTER, u16(f, 13))
        if (model.frames == ModelProfile.Frames.RONIN) return true   // no overspeed setting in the Ronin's
        t.set(Field.OVERSPEED_LIMIT, u8(f, 15))
        t.set(Field.OVERSPEED_ON, u8(f, 16) and 1)
        return true
    }

    private fun tpms(f: ByteArray, t: Telemetry, model: ModelProfile): Boolean {
        val flags = u8(f, 12)
        val rear = flags and 0x20 != 0
        var id = 0
        for (i in 4..9) id = id or u8(f, i)
        val word = ((flags and 0x0F) shl 8) or u8(f, 13)
        // No sensor id and no pressure: that wheel has no sensor. A pressure counts without an id, as in the stock app.
        val sensor = id != 0 || (word != 0 && word != 0xFFF)
        t.set(if (rear) Field.TPMS_REAR_PAIRED else Field.TPMS_FRONT_PAIRED, if (sensor) 1 else 0)
        if (!sensor) return true
        // The RTR 310 sends 0.1 psi; the other Apaches send kPa (x 0.145038 to psi).
        val psi = if (model.tpmsKpa) Math.round(word * 0.145038).toInt() else (word + 5) / 10
        val temp = u8(f, 11) - 40
        val batt = u8(f, 10)
        if (rear) {
            t.set(Field.TPMS_REAR_PSI, psi); t.set(Field.TPMS_REAR_TEMP_C, temp); t.set(Field.TPMS_REAR_BATT_DECI_V, batt)
        } else {
            t.set(Field.TPMS_FRONT_PSI, psi); t.set(Field.TPMS_FRONT_TEMP_C, temp); t.set(Field.TPMS_FRONT_BATT_DECI_V, batt)
        }
        return true
    }

    private fun vin(f: ByteArray, t: Telemetry): Boolean {
        for (i in 2 until 19) {
            val c = u8(f, i)
            if (c !in 0x30..0x5A) return false   // VINs are 0-9 / A-Z only
        }
        if (t.vin == null || !sameAscii(t.vin!!, f, 2)) t.vin = String(f, 2, 17, Charsets.US_ASCII)
        return true
    }

    private fun clusterMac(f: ByteArray, t: Telemetry): Boolean {
        val sb = StringBuilder(17)
        for (i in 12 downTo 7) {
            if (sb.isNotEmpty()) sb.append(':')
            val b = u8(f, i)
            sb.append(HEX[b shr 4]).append(HEX[b and 0xF])
        }
        val mac = sb.toString()
        if (t.clusterMac != mac) t.clusterMac = mac
        return true
    }

    private fun sameAscii(s: String, f: ByteArray, off: Int): Boolean {
        if (s.length != 17) return false
        for (i in 0 until 17) if (s[i].code != u8(f, off + i)) return false
        return true
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
