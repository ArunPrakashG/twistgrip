package com.arunprakashg.pitwall.protocol

import java.io.File

// Writes shared/protocol-fixtures from the Kotlin core. regenerate.sh copies this into core/protocol, runs it and
// removes it again, so it never ships in the app.
fun main(args: Array<String>) {
    val out = File(args[0])
    fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }
    File(out, "demo-ride-1min.txt").printWriter().use { w ->
        w.println("# DemoRide.frames(1) from the Kotlin core: offset in ms, then the 20 plain bytes")
        DemoRide.frames(1).forEach { w.println("${it.atMs} ${hex(it.bytes)}") }
    }
    fun dump(name: String, frames: List<TimedFrame>) = File(out, name).printWriter().use { w ->
        w.println("# Telemetry after every 100th frame, decoded by the Kotlin core: frame count, accepted count, 38 field values, VIN, cluster address")
        val t = Telemetry(); var ok = 0
        frames.forEachIndexed { i, f ->
            if (FrameDecoder.decode(f.bytes, t, f.atMs)) ok++
            if ((i + 1) % 100 == 0 || i == frames.size - 1)
                w.println("${i + 1} $ok ${t.values.joinToString(",")} ${t.vin ?: "-"} ${t.clusterMac ?: "-"}")
        }
    }
    dump("demo-ride-1min.decoded.txt", DemoRide.frames(1))
    dump("guided.decoded.txt", CaptureReader.parse(File(args[1]).readLines().asSequence()))
    File(out, "handlebar.txt").printWriter().use { w ->
        w.println("# 5A 10 byte 11 on each model, from the Kotlin core: model id, raw byte, decoded handlebar value, then the plain bytes")
        val f = ByteArray(Frame.SIZE)
        for (m in Models.all) for (raw in listOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x0D, 0x80, 0x85)) {
            FrameBuilder.live(f, 0, 123_456, 60, 100, 0, -1, 30, 1_400, handlebar = raw)
            val t = Telemetry()
            FrameDecoder.decode(f, t, 0, m)
            w.println("${m.id} $raw ${t[Field.HANDLEBAR]} ${hex(f)}")
        }
    }
    File(out, "gear.txt").printWriter().use { w ->
        w.println("# 5A 11 byte 5 on each model, from the Kotlin core: model id, gear sent (0 goes out as 8), decoded gear (0 neutral, -1 no reading), then the plain bytes")
        val f = ByteArray(Frame.SIZE)
        for (m in Models.all) for (raw in listOf(0, 1, 5, 6, 7, 9, 15, 255)) {
            FrameBuilder.status(f, gear = raw, engineTempC = 60, batteryV = 14)
            val t = Telemetry()
            FrameDecoder.decode(f, t, 0, m)
            w.println("${m.id} $raw ${t[Field.GEAR]} ${hex(f)}")
        }
    }
    val ka = ByteArray(Frame.SIZE)
    File(out, "keep-alive.txt").printWriter().use { w ->
        w.println("# 5B 4A keep-alives from the Kotlin core: hour24 minute second day month year call missed layout, then the plain bytes")
        for ((h, layout) in listOf(0 to ModelProfile.StatusLayout.CALL_STATE_AT_15, 9 to ModelProfile.StatusLayout.CALL_STATE_AT_15,
                12 to ModelProfile.StatusLayout.NO_CALL_STATE, 23 to ModelProfile.StatusLayout.CALL_STATE_AT_18)) {
            Frame.writePhoneStatus(ka, h, 7, 42, 15, 12, 2026, CallStatus.IN_CALL, 3, layout)
            w.println("$h 7 42 15 12 2026 1 3 $layout ${hex(ka)}")
        }
    }
}
