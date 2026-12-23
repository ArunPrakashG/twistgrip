package com.arunprakashg.pitwall.protocol

/**
 * Builds plain bike-side frames. Used by the demo ride, tests and benchmarks;
 * the real cluster is the only thing that sends these on the wire.
 */
object FrameBuilder {

    fun live(
        out: ByteArray, speedKmh: Int, odoDeciKm: Int, fuelPct: Int, topSpeedKmh: Int,
        throttlePct: Int, zeroTo60DeciS: Int, avgKmpl: Int, rpm: Int, handlebar: Int = Handlebar.NONE,
    ) {
        begin(out, Frame.START_BIKE, Frame.ID_LIVE)
        out[2] = speedKmh.toByte()
        put24(out, 3, odoDeciKm)
        out[6] = fuelPct.toByte()
        out[9] = topSpeedKmh.toByte()
        out[10] = throttlePct.toByte()
        out[11] = handlebar.toByte()
        out[12] = (if (zeroTo60DeciS < 0) 0xFF else zeroTo60DeciS).toByte()
        out[13] = avgKmpl.toByte()
        put16(out, 16, rpm)
        seal(out)
    }

    /** Puts another odometer reading on a [live] frame. */
    fun odometer(out: ByteArray, odoDeciKm: Int) {
        put24(out, 3, odoDeciKm)
        seal(out)
    }

    fun status(
        out: ByteArray, gear: Int, engineTempC: Int, batteryV: Int, brake: Boolean = false,
        sideStandDown: Boolean = false, indicator: Int = Indicator.OFF, rideMode: Int = 1,
        backlightPct: Int = 80, mil: Boolean = false, sensorFaults: Int = 0,
    ) {
        begin(out, Frame.START_BIKE, Frame.ID_STATUS)
        out[2] = sensorFaults.toByte()
        var sw = 0
        if (brake) sw = sw or 0x02
        if (sideStandDown) sw = sw or 0x40
        out[3] = sw.toByte()
        out[5] = (if (gear == 0) 8 else gear).toByte()
        out[6] = batteryV.toByte()
        out[10] = (if (mil) 32 else 0).toByte()
        out[12] = indicator.toByte()
        out[13] = (engineTempC + 25).toByte()
        out[17] = (((backlightPct / 10) shl 4) or (rideMode and 0x0F)).toByte()
        seal(out)
    }

    fun trip(
        out: ByteArray, rangeKm: Int, tripDeciKm: Int, tripHours: Int, tripMinutes: Int,
        tripKmpl: Int, overspeedLimit: Int = 120, overspeedOn: Boolean = false,
    ) {
        begin(out, Frame.START_BIKE, Frame.ID_TRIP)
        put16(out, 3, if (rangeKm < 0) 0xFFFF else rangeKm)
        put16(out, 8, tripDeciKm)
        out[10] = tripHours.toByte()
        out[11] = tripMinutes.toByte()
        out[12] = tripKmpl.toByte()
        out[15] = overspeedLimit.toByte()
        out[16] = (if (overspeedOn) 1 else 0).toByte()
        seal(out)
    }

    /** [sensorId] is 6 bytes; [rear] picks the wheel. */
    fun tpms(out: ByteArray, sensorId: ByteArray, rear: Boolean, psi: Int, tempC: Int, battDeciV: Int) {
        begin(out, Frame.START_BIKE, Frame.ID_TPMS)
        sensorId.copyInto(out, 4, 0, 6)
        val deciPsi = psi * 10
        out[10] = battDeciV.toByte()
        out[11] = (tempC + 40).toByte()
        out[12] = (((deciPsi shr 8) and 0x0F) or (if (rear) 0x20 else 0)).toByte()
        out[13] = deciPsi.toByte()
        seal(out)
    }

    fun vin(out: ByteArray, vin: String) {
        require(vin.length == 17) { "VIN must be 17 chars" }
        begin(out, Frame.START_BIKE, Frame.ID_VIN)
        for (i in 0 until 17) out[2 + i] = vin[i].code.toByte()
        out[19] = 0xFF.toByte()
    }

    /** [mac] as aa:bb:cc:dd:ee:ff; the frame stores it byte-reversed at 7..12. */
    fun clusterMac(out: ByteArray, mac: String) {
        begin(out, Frame.START_CLUSTER, Frame.ID_CLUSTER_MAC)
        val parts = mac.split(':')
        require(parts.size == 6)
        for (k in 0 until 6) out[12 - k] = parts[k].toInt(16).toByte()
        out[19] = 0xFF.toByte()
    }

    private fun begin(out: ByteArray, start: Int, id: Int) {
        out.fill(0)
        out[0] = start.toByte()
        out[1] = id.toByte()
    }

    /** Set [18] so bytes 0..18 sum to 0xFF. */
    private fun seal(out: ByteArray) {
        var sum = 0
        for (i in 0 until 18) sum += out[i].toInt() and 0xFF
        out[18] = (0xFF - (sum and 0xFF)).toByte()
        out[19] = 0xFF.toByte()
    }

    private fun put16(out: ByteArray, i: Int, v: Int) {
        out[i] = (v shr 8).toByte(); out[i + 1] = v.toByte()
    }

    private fun put24(out: ByteArray, i: Int, v: Int) {
        out[i] = (v shr 16).toByte(); out[i + 1] = (v shr 8).toByte(); out[i + 2] = v.toByte()
    }
}
