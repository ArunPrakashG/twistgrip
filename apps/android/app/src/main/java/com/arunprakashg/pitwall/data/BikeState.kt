package com.arunprakashg.pitwall.data

/** Latest decoded telemetry. Every field is null until the frame carrying it has arrived. */
data class BikeState(
    // 5A 10, about every 0.3 s
    val speedKmh: Int? = null,
    val odoKm: Double? = null,
    val fuelPct: Int? = null,
    val topSpeedKmh: Int? = null,
    val throttlePct: Int? = null,
    val rpm: Int? = null,
    val zeroTo60s: Double? = null,
    val avgKmpl: Int? = null,
    // 5A 11, sent only when one of its values changes
    val sideStandDown: Boolean? = null,
    val brake: Boolean? = null,
    val killSwitchOff: Boolean? = null,
    val gear: Int? = null,               // 0 = neutral
    val batteryV: Int? = null,           // whole volts
    val clusterSw: Int? = null,
    val mil: Boolean? = null,
    val serviceDue: Int? = null,
    val sensorFaults: Int? = null,
    val indicator: Indicator = Indicator.OFF,
    val engineTempC: Int? = null,        // raw - 25, offset not yet confirmed against the cluster
    val rideMode: Int? = null,
    val backlight: Int? = null,
    // 5A 12, about every 0.3 s
    val rangeKm: Int? = null,
    val tripKm: Double? = null,
    val tripTime: String? = null,
    val tripKmpl: Int? = null,
    val fuelCounter: Int? = null,        // live counter, unit unverified
    val overspeedLimit: Int? = null,
    val overspeedOn: Boolean? = null,
    // 5A 5F
    val tpmsFront: Tpms? = null,
    val tpmsRear: Tpms? = null,
    // once per connect
    val vin: String? = null,
    val clusterMac: String? = null,
    val updatedAtMs: Long = 0,
)

enum class Indicator { OFF, LEFT, RIGHT, HAZARD }

/** [present] is false when the cluster reports no sensor paired for that wheel. */
data class Tpms(val present: Boolean, val psi: Int, val tempC: Int, val batteryV: Double)

enum class LinkState { NOT_PAIRED, WAITING_FOR_BIKE, CONNECTING, STREAMING, DISCONNECTED }
