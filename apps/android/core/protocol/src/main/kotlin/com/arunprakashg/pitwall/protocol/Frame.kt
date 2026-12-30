package com.arunprakashg.pitwall.protocol

/**
 * TVS Apache RTR 310 cluster frames (see docs/RTR310-BLE-PROTOCOL.md).
 *
 * 20 bytes: [0] start, [1] id, [2..17] payload, [18] checksum, [19] 0xFF.
 * Bytes 2..18 are XORed with the model's key on the wire (0xEA for the RTR 310, see [Models]). All helpers work in place so the
 * notification path never allocates.
 */
object Frame {
    const val SIZE = 20
    const val SERVICE_UUID = "5456534d-5647-5341-5342-454e544f5251"
    const val RX_UUID = "00005354-0000-1000-8000-00805f9b34fb"   // notify
    const val TX_UUID = "00005352-0000-1000-8000-00805f9b34fb"   // write with response
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    /** The cluster stops streaming about 9 s after the last status frame. */
    const val KEEPALIVE_MS = 2_000L

    const val START_BIKE = 0x5A
    const val START_CLUSTER = 0x5B
    const val ID_LIVE = 0x10
    const val ID_STATUS = 0x11
    const val ID_TRIP = 0x12
    const val ID_ENGINE = 0x18
    const val ID_TPMS = 0x5F
    const val ID_MUSIC_BUTTON = 0x6B
    const val ID_VIN = 0x7D
    const val ID_CLUSTER_MAC = 0x42
    const val ID_PHONE_STATUS = 0x4A

    const val DEFAULT_KEY = 0xEA

    /** Whether [f] is the frame with the speed, revs and throttle, about ten a second; the others leave those as they were. */
    fun isLive(f: ByteArray): Boolean = f[0].toInt() == START_BIKE && f[1].toInt() == ID_LIVE

    /** XOR bytes 2..18 with [key]. The same call encodes and decodes. */
    fun xorInPlace(f: ByteArray, key: Int = DEFAULT_KEY) {
        for (i in 2 until SIZE - 1) f[i] = (f[i].toInt() xor key).toByte()
    }

    /** Bytes 0..18 of a plain frame sum to 0xFF (mod 256). */
    fun checksumOk(f: ByteArray): Boolean {
        if (f.size != SIZE) return false
        var sum = 0
        for (i in 0 until SIZE - 1) sum += f[i].toInt() and 0xFF
        return sum and 0xFF == 0xFF
    }

    /**
     * Write the plain 5B 4A phone-status frame (clock, date, calls) into [out].
     * The link XORs it before writing. This frame doubles as the keep-alive.
     * [callStatus] is one of [CallStatus]; [missedCalls] is the count the cluster shows; [layout] is where the model wants the call state.
     * [signal] is the phone's bars, 0 to 4, and [batteryPct] its battery; the cluster shows both as icons.
     */
    fun writePhoneStatus(
        out: ByteArray, hour24: Int, minute: Int, second: Int, day: Int, month: Int, year: Int,
        callStatus: Int = CallStatus.IDLE, missedCalls: Int = 0,
        layout: ModelProfile.StatusLayout = ModelProfile.StatusLayout.CALL_STATE_AT_15,
        signal: Int = 4, batteryPct: Int = 100,
    ) {
        out.fill(0)
        val h12 = (hour24 % 12).let { if (it == 0) 12 else it }
        out[0] = START_CLUSTER.toByte()
        out[1] = ID_PHONE_STATUS.toByte()
        out[2] = (signal.coerceIn(0, 4) shl 4 or batteryStep(batteryPct)).toByte()
        out[3] = layout.overspeed.toByte()  // overspeed limit sent when the alert is off (the cluster keeps its own)
        out[6] = h12.toByte()
        out[7] = minute.toByte()
        out[8] = second.toByte()
        out[9] = if (hour24 < 12) 0 else 1
        out[10] = missedCalls.coerceIn(0, 99).toByte()
        out[12] = day.toByte()
        out[13] = month.toByte()
        out[14] = (year % 100).toByte()
        when (layout) {
            ModelProfile.StatusLayout.CALL_STATE_AT_15 -> out[15] = callStatus.toByte()
            ModelProfile.StatusLayout.NO_CALL_STATE -> {}
            ModelProfile.StatusLayout.CALL_STATE_AT_18 -> out[18] = callStatus.toByte()
            // The outside temperature as °C + 40. The official app sends 0 °C until it has the weather, which Twistgrip never has.
            ModelProfile.StatusLayout.SCOOTER, ModelProfile.StatusLayout.ZEST -> out[4] = 40
        }
        out[19] = 0xFF.toByte()
    }

    /** The phone's battery as the cluster takes it, 0 to 5, in the official app's steps. */
    fun batteryStep(pct: Int): Int = when {
        pct < 10 -> 0
        pct < 20 -> 1
        pct < 40 -> 2
        pct < 60 -> 3
        pct < 80 -> 4
        else -> 5
    }

    internal fun u8(f: ByteArray, i: Int): Int = f[i].toInt() and 0xFF
    internal fun u16(f: ByteArray, i: Int): Int = (u8(f, i) shl 8) or u8(f, i + 1)
    internal fun u24(f: ByteArray, i: Int): Int = (u8(f, i) shl 16) or (u8(f, i + 1) shl 8) or u8(f, i + 2)
}
