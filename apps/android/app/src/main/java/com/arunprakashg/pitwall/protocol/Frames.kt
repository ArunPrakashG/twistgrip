package com.arunprakashg.pitwall.protocol

import com.arunprakashg.pitwall.data.BikeState
import com.arunprakashg.pitwall.data.Indicator
import com.arunprakashg.pitwall.data.Tpms
import java.util.UUID

/**
 * Android-side glue for :core:protocol. Decoding lives in [FrameDecoder]; this
 * holds the platform UUIDs and the [Telemetry] to [BikeState] mapping the current screens still read.
 */
object Frames {
    val SERVICE: UUID = UUID.fromString(Frame.SERVICE_UUID)
    val RX: UUID = UUID.fromString(Frame.RX_UUID)
    val TX: UUID = UUID.fromString(Frame.TX_UUID)
    val CCCD: UUID = UUID.fromString(Frame.CCCD_UUID)

    const val KEEPALIVE_MS = Frame.KEEPALIVE_MS

    fun Telemetry.toBikeState(): BikeState {
        fun v(f: Int): Int? = this[f].takeIf { it != Telemetry.UNKNOWN }
        fun b(f: Int): Boolean? = v(f)?.let { it != 0 }
        fun tpms(paired: Int, psi: Int, temp: Int, batt: Int): Tpms? = when (v(paired)) {
            null -> null
            0 -> Tpms(present = false, psi = 0, tempC = 0, batteryV = 0.0)
            else -> v(psi)?.let { Tpms(true, it, v(temp) ?: 0, (v(batt) ?: 0) / 10.0) }
        }
        val hours = v(Field.TRIP_HOURS)
        val minutes = v(Field.TRIP_MINUTES)
        return BikeState(
            speedKmh = v(Field.SPEED_KMH),
            odoKm = v(Field.ODO_DECI_KM)?.let { it / 10.0 },
            fuelPct = v(Field.FUEL_PCT),
            topSpeedKmh = v(Field.TOP_SPEED_KMH),
            throttlePct = v(Field.THROTTLE_PCT),
            rpm = v(Field.RPM),
            zeroTo60s = v(Field.ZERO_TO_60_DECI_S)?.let { it / 10.0 },
            avgKmpl = v(Field.AVG_KMPL),
            sideStandDown = b(Field.SIDE_STAND_DOWN),
            brake = b(Field.BRAKE),
            killSwitchOff = b(Field.KILL_SWITCH_OFF),
            gear = v(Field.GEAR),
            batteryV = v(Field.BATTERY_V),
            clusterSw = v(Field.CLUSTER_SW),
            mil = b(Field.MIL),
            serviceDue = v(Field.SERVICE_DUE),
            sensorFaults = v(Field.SENSOR_FAULTS),
            indicator = when (v(Field.INDICATOR)) {
                com.arunprakashg.pitwall.protocol.Indicator.RIGHT -> Indicator.RIGHT
                com.arunprakashg.pitwall.protocol.Indicator.LEFT -> Indicator.LEFT
                com.arunprakashg.pitwall.protocol.Indicator.HAZARD -> Indicator.HAZARD
                else -> Indicator.OFF
            },
            engineTempC = if (has(Field.ENGINE_TEMP_RAW)) engineTempC else null,
            rideMode = v(Field.RIDE_MODE),
            backlight = v(Field.BACKLIGHT_PCT),
            rangeKm = v(Field.RANGE_KM),
            tripKm = v(Field.TRIP_DECI_KM)?.let { it / 10.0 },
            tripTime = if (hours != null && minutes != null) "%dh %02dm".format(hours, minutes) else null,
            tripKmpl = v(Field.TRIP_KMPL),
            fuelCounter = v(Field.FUEL_COUNTER),
            overspeedLimit = v(Field.OVERSPEED_LIMIT),
            overspeedOn = b(Field.OVERSPEED_ON),
            tpmsFront = tpms(Field.TPMS_FRONT_PAIRED, Field.TPMS_FRONT_PSI, Field.TPMS_FRONT_TEMP_C, Field.TPMS_FRONT_BATT_DECI_V),
            tpmsRear = tpms(Field.TPMS_REAR_PAIRED, Field.TPMS_REAR_PSI, Field.TPMS_REAR_TEMP_C, Field.TPMS_REAR_BATT_DECI_V),
            vin = vin,
            clusterMac = clusterMac,
            updatedAtMs = updatedAtMs,
        )
    }
}
