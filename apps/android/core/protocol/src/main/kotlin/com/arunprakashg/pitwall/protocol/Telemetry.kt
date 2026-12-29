package com.arunprakashg.pitwall.protocol

/**
 * Latest known value of every cluster field, as plain ints in one reused array.
 *
 * Values keep the wire's fixed-point scale (odometer in 0.1 km, TPMS battery in 0.1 V)
 * so decoding never boxes or allocates. [UNKNOWN] means the field has not been
 * seen yet or the cluster reported "no value". [changed] has one bit per field
 * touched by the last [FrameDecoder.decode]; [version] ticks on every change.
 *
 * Not thread-safe: one writer (the link thread), readers take a [copyInto] snapshot.
 */
class Telemetry {
    val values = IntArray(Field.COUNT) { UNKNOWN }
    var changed = 0L
        internal set
    var version = 0L
        internal set
    var updatedAtMs = 0L
        internal set

    /** 17-char VIN once the cluster sends it. Rare frame, so a String is fine. */
    var vin: String? = null
        internal set

    /** Cluster's own BT address, aa:bb:cc:dd:ee:ff. */
    var clusterMac: String? = null
        internal set

    operator fun get(field: Int): Int = values[field]

    fun has(field: Int): Boolean = values[field] != UNKNOWN

    fun wasChanged(field: Int): Boolean = changed and (1L shl field) != 0L

    internal fun set(field: Int, v: Int) {
        if (values[field] != v) {
            values[field] = v
            changed = changed or (1L shl field)
        }
    }

    fun copyInto(other: Telemetry) {
        values.copyInto(other.values)
        other.changed = changed
        other.version = version
        other.updatedAtMs = updatedAtMs
        other.vin = vin
        other.clusterMac = clusterMac
    }

    fun reset() {
        values.fill(UNKNOWN)
        changed = 0L
        version = 0L
        updatedAtMs = 0L
        vin = null
        clusterMac = null
    }

    // Derived, human-scale readers. Callers on hot paths read [values] directly.
    val odoKm: Double get() = scaled(Field.ODO_DECI_KM, 10.0)
    val tripKm: Double get() = scaled(Field.TRIP_DECI_KM, 10.0)
    val engineTempC: Int get() = EngineTemp.celsius(values[Field.ENGINE_TEMP_RAW])

    private fun scaled(field: Int, div: Double) = values[field].let { if (it == UNKNOWN) Double.NaN else it / div }

    companion object {
        const val UNKNOWN = -1
    }
}

/** Indices into [Telemetry.values]. At most 64 so [Telemetry.changed] fits a Long. */
/**
 * The cluster sends engine temperature as a raw byte with an offset that isn't documented: °C + 25
 * or °C + 40. Pitwall reads +25 until the rider confirms one with a cold-start check (Health), and
 * then uses theirs everywhere.
 */
object EngineTemp {
    const val OFFSET_A = 25
    const val OFFSET_B = 40

    @Volatile var offset = OFFSET_A
    /** True once a cold-start check settled [offset]. */
    @Volatile var confirmed = false

    fun celsius(raw: Int): Int = if (raw == Telemetry.UNKNOWN) Telemetry.UNKNOWN else (raw - offset).coerceAtLeast(0)
}

object Field {
    // 5A 10 live
    const val SPEED_KMH = 0
    const val ODO_DECI_KM = 1
    const val FUEL_PCT = 2
    const val TOP_SPEED_KMH = 3
    const val THROTTLE_PCT = 4
    const val ZERO_TO_60_DECI_S = 5
    const val AVG_KMPL = 6
    const val RPM = 7

    // 5A 11 status
    const val SENSOR_FAULTS = 8
    const val BRAKE = 9
    const val SIDE_STAND_DOWN = 10
    const val KILL_SWITCH_OFF = 11
    const val SERVICE_DUE = 12
    const val GEAR = 13               // 0 = neutral
    const val BATTERY_V = 14         // whole volts
    const val CLUSTER_SW = 15
    const val MIL = 16
    const val INDICATOR = 17          // see [Indicator]
    const val ENGINE_TEMP_RAW = 18    // °C + 25
    const val RIDE_MODE = 19
    const val BACKLIGHT_PCT = 20

    // 5A 12 trip
    const val RANGE_KM = 21
    const val TRIP_DECI_KM = 22
    const val TRIP_HOURS = 23
    const val TRIP_MINUTES = 24
    const val TRIP_KMPL = 25
    const val FUEL_COUNTER = 26
    const val OVERSPEED_LIMIT = 27
    const val OVERSPEED_ON = 28

    // 5A 5F TPMS (front / rear)
    const val TPMS_FRONT_PSI = 29
    const val TPMS_FRONT_TEMP_C = 30
    const val TPMS_FRONT_BATT_DECI_V = 31
    const val TPMS_REAR_PSI = 32
    const val TPMS_REAR_TEMP_C = 33
    const val TPMS_REAR_BATT_DECI_V = 34
    const val TPMS_FRONT_PAIRED = 35   // 0 = cluster reports no sensor
    const val TPMS_REAR_PAIRED = 36

    // 5A 10 live, byte 11: the handlebar button held right now (see [Handlebar])
    const val HANDLEBAR = 37

    // Scooters: fuel arrives as a number of bars, and the battery in 0.1 V
    const val FUEL_BARS = 38
    const val BATTERY_DECI_V = 39

    const val COUNT = 40
}

object Indicator {
    const val OFF = 0
    const val RIGHT = 1
    const val LEFT = 2
    const val HAZARD = 3
}
